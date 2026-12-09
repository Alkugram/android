//! Engine operations behind the `WalletEngine2` natives, free of JNI types.
//!
//! Every function blocks the calling thread (`futures::executor::block_on`); host
//! callbacks run synchronously inside that call on the same thread.

use std::future::Future;
use std::path::Path;
use std::pin::pin;
use std::sync::Arc;
use std::task::Poll;
use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine as _;
use base64::engine::general_purpose::STANDARD;
use futures::executor::block_on;
use futures::future::poll_fn;
use sha2::{Digest as _, Sha256};
use wallet_engine::{
    Boc, CreateEncryptedCommentRequest, DecryptCommentRequest, ImportWalletRequest,
    KeyRotationMessageKind, Network, NftTransferFunding, NftTransferIntent, NftTransferPayload,
    NftTransferPreviewRequest, NonEmptyString, PrepareKeyRotationRequest, PrepareTransferRequest,
    ProtectedSecretRef, ProviderConfig, SecretAccessReason, SendAmount, SendBocRequest,
    SendExpiration, SendIntent, SendMessage, SendMessageBody, SendPhase, SendPreview,
    SendPreviewRequest, SendRequest, SendSnapshot, SignMessageRequest, TonAddressFormat,
    TonAddressString, UnsignedDecimalString, WalletClient, WalletClientConfig, WalletDescriptor,
    WalletLifecycle, WalletLifecycleError, WalletStatuslessHost, convert_ton_address,
    parse_ton_address,
};
use zeroize::Zeroizing;

use crate::error::{NativeError, NativeResult, argument, engine, state};
use crate::hosts::{FileJournal, OfflineTransport, PlatformHost};

pub const IMPORT_RECORD_ID: &str = "import-proof";
pub const TON_CONNECT_RECORD_ID: &str = "ton-connect";
pub const TONCENTER_BASE_URL: &str = "https://toncenter.com";
pub const SEND_VALIDITY_SECONDS: u64 = 300;
pub const RESOLUTION_MARGIN_SECONDS: u64 = 60;
pub const PROVIDER_TIMEOUT_MS: u64 = 15_000;
pub const KEY_ROTATION_VALIDITY_SECONDS: u64 = 300;
pub const MAX_COMMENT_BYTES: usize = 960;

pub const PHRASE_REQUIRED: &str = "Recovery phrase is required";
pub const INVALID_PHRASE: &str = "Invalid Rotation recovery phrase";
pub const PHRASE_MISMATCH: &str = "Recovery phrase does not match the current wallet";

const SIGN_TRANSFER: &[SecretAccessReason] = &[SecretAccessReason::SignTransfer];
pub(crate) const SIGN_TRANSFER_WITH_COMMENT: &[SecretAccessReason] =
    &[SecretAccessReason::EncryptComment, SecretAccessReason::SignTransfer];
pub(crate) const DECRYPT_COMMENT: &[SecretAccessReason] = &[SecretAccessReason::DecryptComment];
const PREPARE_KEY_ROTATION: &[SecretAccessReason] = &[SecretAccessReason::PrepareKeyRotation];

// ---------------------------------------------------------------------------------------------
// Recovery phrase

/// Splits a UTF-8 recovery phrase into lowercase words, keeping their order.
pub fn phrase_words(phrase: &[u8]) -> NativeResult<Zeroizing<Vec<String>>> {
    if phrase.iter().all(u8::is_ascii_whitespace) {
        return Err(argument(PHRASE_REQUIRED));
    }
    let text = std::str::from_utf8(phrase).map_err(|_| argument(INVALID_PHRASE))?;
    Ok(Zeroizing::new(
        text.split_ascii_whitespace()
            .map(str::to_ascii_lowercase)
            .collect(),
    ))
}

/// A wallet imported into an in-memory host for the duration of one native call.
pub struct ImportedWallet {
    pub lifecycle: Arc<WalletLifecycle>,
    pub descriptor: WalletDescriptor,
    /// The exact secret bytes the engine stored for this wallet.
    pub secret: Zeroizing<Vec<u8>>,
    _host: Arc<PlatformHost>,
}

impl ImportedWallet {
    /// The recovery words of the stored secret.
    pub fn words(&self) -> Zeroizing<Vec<String>> {
        Zeroizing::new(
            String::from_utf8_lossy(&self.secret)
                .split_ascii_whitespace()
                .map(str::to_owned)
                .collect(),
        )
    }
}

/// Imports `phrase` with an ephemeral host and captures the secret bytes the engine stores.
pub fn import_ephemeral(phrase: &[u8], record_id: &str) -> NativeResult<ImportedWallet> {
    let mut words = phrase_words(phrase)?;
    let host = Arc::new(PlatformHost::ephemeral());
    let lifecycle = WalletLifecycle::new(host.clone());
    let descriptor = block_on(lifecycle.import_wallet(ImportWalletRequest {
        record_id: record_id.to_owned(),
        network: Network::Mainnet,
        recovery_words: std::mem::take(&mut *words),
    }))
    .map_err(|error| match error {
        WalletLifecycleError::InvalidRecoveryPhrase => argument(INVALID_PHRASE),
        other => engine(other),
    })?;
    let secret = host
        .stored_secret(&descriptor.secret_ref.value)
        .ok_or_else(|| state("Could not import recovery phrase"))?;
    Ok(ImportedWallet {
        lifecycle,
        descriptor,
        secret,
        _host: host,
    })
}

// ---------------------------------------------------------------------------------------------
// Addresses, amounts, messages

pub fn raw_address(address: &str) -> Option<String> {
    convert_ton_address(address.to_owned(), TonAddressFormat::Raw).ok()
}

/// The `UQ…` display form `WalletEngine2.createTransaction` puts on transactions.
pub fn transaction_address(address: &str) -> Option<String> {
    convert_ton_address(
        address.to_owned(),
        TonAddressFormat::UserFriendly {
            bounceable: false,
            testnet: false,
        },
    )
    .ok()
}

pub struct Recipient {
    pub destination: TonAddressString,
    pub bounce: bool,
}

/// Parses a transfer recipient: mainnet only, `bounce` follows the friendly form's flag.
pub fn parse_recipient(address: &str, invalid_message: &str) -> NativeResult<Recipient> {
    let info = parse_ton_address(address.to_owned()).map_err(|_| argument(invalid_message))?;
    let bounce = match info.format {
        TonAddressFormat::Raw => false,
        TonAddressFormat::UserFriendly {
            bounceable,
            testnet,
        } => {
            if testnet {
                return Err(argument("Testnet-only recipient is not allowed"));
            }
            bounceable
        }
    };
    let normalized = convert_ton_address(
        address.to_owned(),
        TonAddressFormat::UserFriendly {
            bounceable: bounce,
            testnet: false,
        },
    )
    .map_err(|_| argument(invalid_message))?;
    let destination =
        TonAddressString::try_from(normalized).map_err(|_| argument(invalid_message))?;
    Ok(Recipient {
        destination,
        bounce,
    })
}

pub fn exact_amount(amount: i64) -> NativeResult<SendAmount> {
    if amount < 0 {
        return Err(argument("Transfer amount must not be negative"));
    }
    SendAmount::exact(amount.to_string()).map_err(engine)
}

pub fn decimal(value: i64) -> NativeResult<UnsignedDecimalString> {
    if value < 0 {
        return Err(argument("Transfer amount must not be negative"));
    }
    UnsignedDecimalString::try_from(value.to_string()).map_err(engine)
}

fn utf8_comment(bytes: &[u8], message: &str) -> NativeResult<String> {
    String::from_utf8(bytes.to_vec()).map_err(|_| argument(message))
}

fn expiration(valid_until: i64) -> SendExpiration {
    match u64::try_from(valid_until) {
        Ok(timestamp) if timestamp > 0 => SendExpiration::Exact {
            unix_timestamp: timestamp,
        },
        _ => SendExpiration::EngineDefault,
    }
}

/// Fields of one TON Connect message: `[address, amount, payload?, stateInit?, bounce]`.
pub const TON_CONNECT_MESSAGE_FIELDS: usize = 5;

/// Builds the intent of a TON Connect `sendTransaction` from Java's flattened message list.
pub fn ton_connect_intent(fields: &[Option<String>], valid_until: i64) -> NativeResult<SendIntent> {
    if fields.is_empty() || fields.len() % TON_CONNECT_MESSAGE_FIELDS != 0 {
        return Err(state("Missing transfer fields"));
    }
    let invalid = || state("Invalid TON Connect transaction");
    let mut messages = Vec::with_capacity(fields.len() / TON_CONNECT_MESSAGE_FIELDS);
    for chunk in fields.chunks_exact(TON_CONNECT_MESSAGE_FIELDS) {
        let [address, amount, payload, state_init, bounce] = chunk else {
            return Err(state("Missing transfer fields"));
        };
        let (Some(address), Some(amount), Some(bounce)) = (address, amount, bounce) else {
            return Err(state("Missing transfer fields"));
        };
        let destination = TonAddressString::try_from(address.clone()).map_err(|_| invalid())?;
        let amount = SendAmount::exact(amount.clone()).map_err(|_| invalid())?;
        let body = match payload {
            Some(payload) if !payload.is_empty() => SendMessageBody::RawPayload {
                boc: Boc::try_from(payload.as_str()).map_err(|_| invalid())?,
            },
            _ => SendMessageBody::Empty,
        };
        let state_init = match state_init {
            Some(state_init) if !state_init.is_empty() => {
                Some(Boc::try_from(state_init.as_str()).map_err(|_| invalid())?)
            }
            _ => None,
        };
        let bounce = match bounce.as_str() {
            "1" | "true" => true,
            "0" | "false" => false,
            _ => return Err(invalid()),
        };
        messages.push(SendMessage {
            destination,
            amount,
            body,
            bounce,
            state_init,
        });
    }
    Ok(SendIntent {
        expiration: expiration(valid_until),
        messages,
    })
}

fn intent_peer_and_amount(intent: &SendIntent) -> NativeResult<(String, i64)> {
    let first = intent
        .messages
        .first()
        .ok_or_else(|| state("Missing transfer fields"))?;
    let mut total: i64 = 0;
    for message in &intent.messages {
        if let SendAmount::Exact { nanograms } = &message.amount {
            let value: i64 = nanograms
                .to_string()
                .parse()
                .map_err(|_| state("Transfer amount exceeds the supported range"))?;
            total = total
                .checked_add(value)
                .ok_or_else(|| state("Transfer amount exceeds the supported range"))?;
        }
    }
    Ok((first.destination.as_str().to_owned(), total))
}

/// `SendPhase` as `WalletEngine2.SendPhase.nativeValue` (UniFFI ordinal + 1).
pub const fn phase_value(phase: SendPhase) -> i32 {
    match phase {
        SendPhase::Idle => 1,
        SendPhase::Validating => 2,
        SendPhase::Authorizing => 3,
        SendPhase::Preparing => 4,
        SendPhase::Persisting => 5,
        SendPhase::ReadyToSubmit => 6,
        SendPhase::Submitting => 7,
        SendPhase::SubmissionUnknown => 8,
        SendPhase::Submitted => 9,
        SendPhase::HandedOff => 10,
        SendPhase::Confirmed => 11,
        SendPhase::Replaced => 12,
        SendPhase::SequenceNumberConsumed => 13,
        SendPhase::Expired => 14,
        SendPhase::Superseded => 15,
        SendPhase::Failed => 16,
        SendPhase::Cancelled => 17,
    }
}

// ---------------------------------------------------------------------------------------------
// Results handed to the JNI layer

/// The content of a `TL_wallet.walletTransaction` built through `createTransaction`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TransactionInfo {
    pub peer: String,
    pub amount: i64,
    pub preview: bool,
    pub fee: i64,
    pub fee_unknown: bool,
    pub trace_fees_nanograms: Option<String>,
    pub valid_until: i64,
    pub trace_succeeded: bool,
    pub trace_incomplete: bool,
    pub operation_id: Option<String>,
    pub message_hash: Option<String>,
    pub phase: i32,
}

fn preview_transaction(peer: String, amount: i64, preview: &SendPreview) -> NativeResult<TransactionInfo> {
    let fee: i64 = preview
        .emulation
        .wallet_fees_nanograms
        .to_string()
        .parse()
        .map_err(|_| state("Estimated fee exceeds the supported range"))?;
    Ok(TransactionInfo {
        peer,
        amount,
        preview: true,
        fee,
        fee_unknown: false,
        trace_fees_nanograms: Some(preview.emulation.trace_fees_nanograms.to_string()),
        valid_until: i64::try_from(preview.valid_until).unwrap_or(i64::MAX),
        trace_succeeded: preview.emulation.trace_succeeded,
        trace_incomplete: preview.emulation.is_incomplete,
        operation_id: None,
        message_hash: None,
        phase: phase_value(SendPhase::Idle),
    })
}

/// `new PreparedSend(normal, gasless, encryptedCommentBody)`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PreparedSendData {
    pub normal: String,
    pub gasless: Option<String>,
    pub encrypted_comment_body: Option<String>,
}

/// `new PreparedRotation(normal, gasless, phraseBytes, newPublicKey)`.
pub struct PreparedRotationData {
    pub normal: String,
    pub gasless: Option<String>,
    pub phrase: Zeroizing<Vec<u8>>,
    pub new_public_key: Vec<u8>,
    pub seqno: u32,
    pub valid_until: u64,
}

/// `new SendResolution(operationId, phase, transactionHash, error, retryAfterMs)`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Resolution {
    pub operation_id: Option<String>,
    pub phase: i32,
    pub transaction_hash: Option<String>,
    pub error: Option<String>,
    pub retry_after_ms: i64,
}

/// One `SendCallbacks.state(phase, error, transactionHash)` report.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SendState {
    pub phase: i32,
    pub error: Option<String>,
    pub transaction_hash: Option<String>,
}

impl From<&SendSnapshot> for SendState {
    fn from(snapshot: &SendSnapshot) -> Self {
        Self {
            phase: phase_value(snapshot.phase),
            error: snapshot.error_message.clone(),
            transaction_hash: snapshot
                .resolution
                .as_ref()
                .and_then(|resolution| resolution.transaction_hash.as_ref())
                .map(ToString::to_string),
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Engine handle

/// One `WalletEngine2` instance.
pub struct EngineHandle {
    pub client: Arc<WalletClient>,
    pub platform: Arc<PlatformHost>,
    pub record_id: String,
    pub secret_ref: String,
    pub address: String,
    pub raw_address: String,
}

/// The journal record of `(account, wallet)`: a different wallet on the same account never
/// meets this wallet's journal.
pub fn record_id(current_account: i32, raw_address: &str) -> String {
    let digest = Sha256::digest(raw_address.as_bytes());
    format!("telegram-{current_account}-{}", hex::encode(&digest[..4]))
}

fn client_config(
    record_id: &str,
    address: TonAddressString,
    public_key: Vec<u8>,
    secret_ref: &str,
) -> NativeResult<WalletClientConfig> {
    Ok(WalletClientConfig {
        record_id: NonEmptyString::try_from(record_id).map_err(engine)?,
        address,
        public_key,
        local_secret_ref: Some(ProtectedSecretRef {
            value: secret_ref.to_owned(),
        }),
        network: Network::Mainnet,
        send_validity_seconds: SEND_VALIDITY_SECONDS,
        resolution_margin_seconds: RESOLUTION_MARGIN_SECONDS,
        providers: ProviderConfig {
            toncenter_base_url: TONCENTER_BASE_URL.to_owned(),
            dns_root_address: None,
            request_timeout_ms: PROVIDER_TIMEOUT_MS,
        },
    })
}

impl EngineHandle {
    pub fn create(
        current_account: i32,
        address: &str,
        public_key: &[u8],
        transport: Arc<dyn WalletStatuslessHost>,
        data_dir: Option<&Path>,
    ) -> NativeResult<Self> {
        let invalid = || argument("Wallet address and a 32-byte public key are required");
        if public_key.len() != 32 {
            return Err(invalid());
        }
        let raw_address = raw_address(address).ok_or_else(invalid)?;
        let wallet_address = TonAddressString::try_from(address.to_owned()).map_err(|_| invalid())?;
        let record_id = record_id(current_account, &raw_address);
        let secret_ref = format!("wallet:{record_id}:mnemonic");
        let journal = match data_dir {
            Some(dir) => Some(
                FileJournal::new(dir).map_err(|_| state("Could not initialize wallet engine"))?,
            ),
            None => None,
        };
        let platform = Arc::new(PlatformHost::client(journal));
        let config = client_config(&record_id, wallet_address, public_key.to_vec(), &secret_ref)?;
        let client = WalletClient::new_statusless(config, transport, platform.clone())
            .map_err(engine)?;
        Ok(Self {
            client,
            platform,
            record_id,
            secret_ref,
            address: address.to_owned(),
            raw_address,
        })
    }

    /// Runs `operation` with the recovery phrase readable for `reasons` only.
    pub(crate) fn with_secret<T>(
        &self,
        phrase: &[u8],
        reasons: &'static [SecretAccessReason],
        operation: impl FnOnce() -> NativeResult<T>,
    ) -> NativeResult<T> {
        let imported = import_ephemeral(phrase, IMPORT_RECORD_ID)?;
        if raw_address(imported.descriptor.address.as_str()).as_deref() != Some(&self.raw_address) {
            return Err(state(PHRASE_MISMATCH));
        }
        let secret = Zeroizing::new(imported.secret.to_vec());
        drop(imported);
        let _scope = self.platform.authorize(&self.secret_ref, secret, reasons);
        operation()
    }

    pub fn close(&self) -> NativeResult<()> {
        block_on(self.client.shutdown()).map_err(|_| state("Could not close wallet engine"))
    }

    pub fn balance(&self) -> NativeResult<i64> {
        let update = block_on(self.client.refresh()).map_err(engine)?;
        let account = update
            .snapshot
            .account
            .ok_or_else(|| state("Could not load wallet balance"))?;
        account
            .balance_nanograms
            .to_string()
            .parse()
            .map_err(|_| state("Wallet balance exceeds the supported range"))
    }

    fn preview(&self, intent: SendIntent) -> NativeResult<SendPreview> {
        block_on(self.client.preview_send(SendPreviewRequest { intent })).map_err(engine)
    }

    pub fn emulate_send(
        &self,
        recipient: &str,
        amount: i64,
        comment_or_preview_boc: Option<&[u8]>,
        encrypted: bool,
    ) -> NativeResult<TransactionInfo> {
        let target = parse_recipient(recipient, "Valid destination address is required")?;
        let body = match comment_or_preview_boc {
            Some(bytes) if encrypted => SendMessageBody::RawPayload {
                boc: Boc::try_from(utf8_comment(bytes, "Invalid encrypted comment preview")?)
                    .map_err(engine)?,
            },
            Some(bytes) => SendMessageBody::Comment {
                text: utf8_comment(bytes, "Could not read transfer comment")?,
            },
            None => SendMessageBody::Empty,
        };
        let preview = self.preview(SendIntent {
            expiration: SendExpiration::EngineDefault,
            messages: vec![SendMessage {
                destination: target.destination,
                amount: exact_amount(amount)?,
                body,
                bounce: target.bounce,
                state_init: None,
            }],
        })?;
        preview_transaction(recipient.to_owned(), amount, &preview)
    }

    fn nft_intent(
        recipient: &str,
        nft_address: &str,
        comment: Option<&[u8]>,
        attached: i64,
        forward: i64,
    ) -> NativeResult<NftTransferIntent> {
        let invalid = || argument("Valid recipient and NFT addresses are required");
        let recipient = parse_recipient(recipient, "Valid recipient and NFT addresses are required")
            .map_err(|_| invalid())?;
        let nft_address = TonAddressString::try_from(nft_address.to_owned()).map_err(|_| invalid())?;
        if attached <= forward || forward < 0 {
            return Err(argument("NFT attached amount must exceed its forward amount"));
        }
        let payload = match comment {
            Some(bytes) => {
                let text = utf8_comment(bytes, "Could not read NFT comment")?;
                if text.len() > MAX_COMMENT_BYTES {
                    return Err(argument("Comment exceeds 960 UTF-8 bytes"));
                }
                if text.is_empty() {
                    NftTransferPayload::Empty
                } else {
                    NftTransferPayload::Comment { text }
                }
            }
            None => NftTransferPayload::Empty,
        };
        Ok(NftTransferIntent {
            nft_address,
            recipient: recipient.destination,
            funding: NftTransferFunding::Exact {
                attached_nanograms: decimal(attached)?,
                forward_nanograms: decimal(forward)?,
            },
            payload,
            expiration: SendExpiration::EngineDefault,
        })
    }

    pub fn emulate_send_nft(
        &self,
        recipient: &str,
        nft_address: &str,
        comment: Option<&[u8]>,
        operation_id: &str,
        attached: i64,
        forward: i64,
    ) -> NativeResult<TransactionInfo> {
        let intent = Self::nft_intent(recipient, nft_address, comment, attached, forward)?;
        let preview = block_on(self.client.preview_nft_transfer(NftTransferPreviewRequest {
            operation_id: operation_id_value(operation_id)?,
            intent,
        }))
        .map_err(engine)?;
        preview_transaction(recipient.to_owned(), 0, &preview)
    }

    /// Without the secret the rotation itself cannot be signed; a zero-value message to
    /// the wallet itself gives a realistic external-message fee.
    pub fn emulate_rotate_key(&self, address: &str) -> NativeResult<TransactionInfo> {
        let target = parse_recipient(address, "Valid destination address is required")?;
        let preview = self.preview(SendIntent {
            expiration: SendExpiration::EngineDefault,
            messages: vec![SendMessage {
                destination: target.destination,
                amount: exact_amount(0)?,
                body: SendMessageBody::Empty,
                bounce: false,
                state_init: None,
            }],
        })?;
        preview_transaction(address.to_owned(), 0, &preview)
    }

    pub fn preview_ton_connect(
        &self,
        fields: &[Option<String>],
        valid_until: i64,
    ) -> NativeResult<TransactionInfo> {
        let intent = ton_connect_intent(fields, valid_until)?;
        let (peer, amount) = intent_peer_and_amount(&intent)?;
        let preview = block_on(self.client.preview_ton_connect(SendRequest {
            operation_id: operation_id_value("ton-connect-preview")?,
            force: false,
            intent,
        }))
        .map_err(engine)?;
        preview_transaction(peer, amount, &preview)
    }

    pub fn preview_sign_message(&self, fields: &[Option<String>], valid_until: i64) -> NativeResult<()> {
        let intent = ton_connect_intent(fields, valid_until)?;
        block_on(self.client.preview_sign_message(SendPreviewRequest { intent }))
            .map(|_| ())
            .map_err(engine)
    }

    pub fn resolve_pending(&self) -> NativeResult<Resolution> {
        let snapshot = block_on(self.client.resolve_pending()).map_err(engine)?;
        let retry_after_ms = snapshot
            .resolution
            .as_ref()
            .and_then(|resolution| resolution.retry_after_hint_ms)
            .map_or(0, |value| i64::try_from(value).unwrap_or(i64::MAX));
        let send_state = SendState::from(&snapshot);
        Ok(Resolution {
            operation_id: snapshot.operation_id.as_ref().map(ToString::to_string),
            phase: send_state.phase,
            transaction_hash: send_state.transaction_hash,
            error: send_state.error,
            retry_after_ms,
        })
    }

    /// Builds the single-message intent of an ordinary transfer, encrypting the comment
    /// when the recipient's public key is known. Returns the encrypted body, if any.
    pub(crate) fn transfer_intent(
        &self,
        recipient: &str,
        amount: i64,
        comment: Option<&[u8]>,
        recipient_public_key: Option<&[u8]>,
    ) -> NativeResult<(SendIntent, Option<Boc>)> {
        let target = parse_recipient(recipient, "Valid destination address is required")?;
        if let Some(key) = recipient_public_key
            && key.len() != 32
        {
            return Err(argument("Recipient public key must be 32 bytes"));
        }
        let amount = exact_amount(amount)?;
        let mut encrypted_body = None;
        let body = match (comment, recipient_public_key) {
            (Some(comment), Some(key)) => {
                let boc = block_on(self.client.create_encrypted_comment(
                    CreateEncryptedCommentRequest {
                        recipient: target.destination.clone(),
                        comment: utf8_comment(comment, "Could not read transfer comment")?,
                        recipient_public_key: Some(key.to_vec()),
                    },
                ))
                .map_err(engine)?;
                encrypted_body = Some(boc.clone());
                SendMessageBody::RawPayload { boc }
            }
            (Some(comment), None) => SendMessageBody::Comment {
                text: utf8_comment(comment, "Could not read transfer comment")?,
            },
            (None, _) => SendMessageBody::Empty,
        };
        Ok((
            SendIntent {
                expiration: SendExpiration::EngineDefault,
                messages: vec![SendMessage {
                    destination: target.destination,
                    amount,
                    body,
                    bounce: target.bounce,
                    state_init: None,
                }],
            },
            encrypted_body,
        ))
    }

    #[allow(clippy::too_many_arguments, reason = "mirrors the Java native signature")]
    pub fn prepare_send(
        &self,
        phrase: &[u8],
        recipient: &str,
        amount: i64,
        comment: Option<&[u8]>,
        recipient_public_key: Option<&[u8]>,
        relayer_address: Option<&str>,
        operation_id: &str,
    ) -> NativeResult<PreparedSendData> {
        if let Some(relayer) = relayer_address {
            parse_recipient(relayer, "Valid relayer address is required")?;
        }
        let operation_id = operation_id_value(operation_id)?;
        self.with_secret(phrase, SIGN_TRANSFER_WITH_COMMENT, || {
            let (intent, encrypted_body) =
                self.transfer_intent(recipient, amount, comment, recipient_public_key)?;
            let prepared = block_on(
                self.client
                    .prepare_transfer(PrepareTransferRequest { operation_id, intent }),
            )
            .map_err(engine)?;
            Ok(PreparedSendData {
                normal: prepared.external_boc.to_base64(),
                gasless: relayer_address.map(|_| prepared.internal_boc.to_base64()),
                encrypted_comment_body: encrypted_body.map(|boc| boc.to_base64()),
            })
        })
    }

    #[allow(clippy::too_many_arguments, reason = "mirrors the Java native signature")]
    pub fn prepare_send_nft(
        &self,
        phrase: &[u8],
        recipient: &str,
        nft_address: &str,
        comment: Option<&[u8]>,
        operation_id: &str,
        attached: i64,
        forward: i64,
    ) -> NativeResult<PreparedSendData> {
        let intent = Self::nft_intent(recipient, nft_address, comment, attached, forward)?;
        let operation_id = operation_id_value(operation_id)?;
        self.with_secret(phrase, SIGN_TRANSFER, || {
            let preview = block_on(self.client.preview_nft_transfer(NftTransferPreviewRequest {
                operation_id: operation_id.clone(),
                intent,
            }))
            .map_err(engine)?;
            let prepared = block_on(self.client.prepare_transfer(PrepareTransferRequest {
                operation_id,
                intent: SendIntent {
                    expiration: SendExpiration::EngineDefault,
                    messages: preview.messages,
                },
            }))
            .map_err(engine)?;
            Ok(PreparedSendData {
                normal: prepared.external_boc.to_base64(),
                gasless: None,
                encrypted_comment_body: None,
            })
        })
    }

    pub fn prepare_ton_connect_transfer(
        &self,
        phrase: &[u8],
        fields: &[Option<String>],
        valid_until: i64,
        operation_id: &str,
    ) -> NativeResult<PreparedSendData> {
        let intent = ton_connect_intent(fields, valid_until)?;
        let operation_id = operation_id_value(operation_id)?;
        self.with_secret(phrase, SIGN_TRANSFER, || {
            let prepared = block_on(
                self.client
                    .prepare_transfer(PrepareTransferRequest { operation_id, intent }),
            )
            .map_err(engine)?;
            Ok(PreparedSendData {
                normal: prepared.external_boc.to_base64(),
                gasless: None,
                encrypted_comment_body: None,
            })
        })
    }

    pub fn sign_message(
        &self,
        phrase: &[u8],
        fields: &[Option<String>],
        valid_until: i64,
        operation_id: &str,
    ) -> NativeResult<String> {
        let intent = ton_connect_intent(fields, valid_until)?;
        let operation_id = operation_id_value(operation_id)?;
        self.with_secret(phrase, SIGN_TRANSFER, || {
            let result = block_on(self.client.sign_message(SignMessageRequest {
                operation_id,
                force: false,
                intent,
            }))
            .map_err(engine)?;
            Ok(result.internal_boc.to_base64())
        })
    }

    pub fn decrypt_comment(&self, phrase: &[u8], sender: &str, body: &str) -> NativeResult<Zeroizing<Vec<u8>>> {
        let request = decrypt_request(sender, body)?;
        self.with_secret(phrase, DECRYPT_COMMENT, || {
            let comment = block_on(self.client.decrypt_comment(request)).map_err(engine)?;
            Ok(Zeroizing::new(comment.into_bytes()))
        })
    }

    fn rotation_valid_until(&self) -> NativeResult<u64> {
        let provider_time = block_on(self.client.refresh())
            .ok()
            .and_then(|update| update.snapshot.account)
            .map(|account| account.sync_utime)
            .filter(|time| *time > 0);
        let now = match provider_time {
            Some(time) => time,
            None => SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .map_err(|_| state("Could not load wallet account"))?
                .as_secs(),
        };
        let valid_until = now
            .checked_add(KEY_ROTATION_VALIDITY_SECONDS)
            .ok_or_else(|| state("Key rotation expiration exceeds the supported range"))?;
        if u32::try_from(valid_until).is_err() {
            return Err(state("Key rotation expiration exceeds the supported range"));
        }
        Ok(valid_until)
    }

    pub fn prepare_rotate_key(
        &self,
        phrase: &[u8],
        relayer_address: Option<&str>,
    ) -> NativeResult<PreparedRotationData> {
        if let Some(relayer) = relayer_address {
            parse_recipient(relayer, "Valid relayer address is required")?;
        }
        let valid_until = self.rotation_valid_until()?;
        self.with_secret(phrase, PREPARE_KEY_ROTATION, || {
            let prepared = block_on(self.client.prepare_key_rotation(PrepareKeyRotationRequest {
                valid_until,
                message_kind: KeyRotationMessageKind::External,
            }))
            .map_err(engine)?;
            if prepared.new_public_key.len() != 32 {
                return Err(state("Unexpected signing public key size"));
            }
            let phrase = Zeroizing::new(prepared.replacement_recovery_phrase.phrase.clone().into_bytes());
            Ok(PreparedRotationData {
                normal: prepared.signed_boc.to_base64(),
                gasless: None,
                phrase,
                new_public_key: prepared.new_public_key.clone(),
                seqno: prepared.seqno,
                valid_until: prepared.valid_until,
            })
        })
    }

    #[allow(clippy::too_many_arguments, reason = "mirrors the Java native signature")]
    pub fn send(
        &self,
        phrase: &[u8],
        recipient: &str,
        amount: i64,
        comment: Option<&[u8]>,
        recipient_public_key: Option<&[u8]>,
        operation_id: &str,
        on_state: &mut dyn FnMut(&SendState),
    ) -> NativeResult<TransactionInfo> {
        let operation_id = operation_id_value(operation_id)?;
        self.with_secret(phrase, SIGN_TRANSFER_WITH_COMMENT, || {
            let (intent, _) = self.transfer_intent(recipient, amount, comment, recipient_public_key)?;
            let result = drive_with_progress(
                &self.client,
                self.client.send(SendRequest {
                    operation_id: operation_id.clone(),
                    force: false,
                    intent,
                }),
                on_state,
            )
            .map_err(engine)?;
            Ok(TransactionInfo {
                peer: recipient.to_owned(),
                amount,
                preview: false,
                fee: 0,
                fee_unknown: true,
                trace_fees_nanograms: None,
                valid_until: 0,
                trace_succeeded: false,
                trace_incomplete: false,
                operation_id: Some(result.operation_id.to_string()),
                message_hash: Some(result.message_hash.to_string()),
                phase: phase_value(result.phase),
            })
        })
    }

    /// Prepares a key rotation, hands the replacement phrase to Java (which must save it
    /// before anything is submitted), then submits the signed rotation.
    pub fn rotate_key(
        &self,
        phrase: &[u8],
        operation_id: &str,
        on_replacement: &mut dyn FnMut(&[u8], &[u8]) -> NativeResult<()>,
        on_state: &mut dyn FnMut(&SendState),
    ) -> NativeResult<()> {
        let operation_id = operation_id_value(operation_id)?;
        let prepared = self.prepare_rotate_key(phrase, None)?;
        on_replacement(&prepared.phrase, &prepared.new_public_key)?;
        let signed_boc = Boc::try_from(prepared.normal.as_str()).map_err(engine)?;
        drive_with_progress(
            &self.client,
            self.client.send_boc(SendBocRequest {
                operation_id,
                force: false,
                signed_boc,
                seqno: prepared.seqno,
                valid_until: prepared.valid_until,
            }),
            on_state,
        )
        .map(|_| ())
        .map_err(engine)
    }
}

fn operation_id_value(operation_id: &str) -> NativeResult<NonEmptyString> {
    NonEmptyString::try_from(operation_id).map_err(|_| argument("Operation ID is required"))
}

fn decrypt_request(sender: &str, body: &str) -> NativeResult<DecryptCommentRequest> {
    let missing = || argument("Recovery phrase, sender and message body are required");
    Ok(DecryptCommentRequest {
        sender: TonAddressString::try_from(sender.to_owned()).map_err(|_| missing())?,
        body: Boc::try_from(body).map_err(|_| missing())?,
    })
}

/// Polls `operation` to completion, reporting the send snapshot after every poll.
fn drive_with_progress<T>(
    client: &WalletClient,
    operation: impl Future<Output = T>,
    on_state: &mut dyn FnMut(&SendState),
) -> T {
    let mut operation = pin!(operation);
    let mut last: Option<SendState> = None;
    block_on(poll_fn(|context| {
        let result = operation.as_mut().poll(context);
        if let Ok(snapshot) = client.snapshot() {
            let current = SendState::from(&snapshot.send);
            if last.as_ref() != Some(&current) {
                on_state(&current);
                last = Some(current);
            }
        }
        match result {
            Poll::Ready(value) => Poll::Ready(value),
            Poll::Pending => Poll::Pending,
        }
    }))
}

// ---------------------------------------------------------------------------------------------
// Static operations

/// The current signing public key of a 12- or 24-word phrase.
pub fn secret_phrase_to_public_key(phrase: &[u8]) -> NativeResult<Vec<u8>> {
    let imported = import_ephemeral(phrase, IMPORT_RECORD_ID)?;
    let proof = block_on(imported.lifecycle.sign_ton_connect_proof(
        wallet_engine::TonConnectProofSignRequest {
            descriptor: imported.descriptor.clone(),
            domain: "wallet.local".to_owned(),
            timestamp: 1,
            payload: String::new(),
        },
    ))
    .map_err(|_| state("Could not derive wallet public key"))?;
    if proof.public_key.len() != 32 {
        return Err(state("Unexpected public key size"));
    }
    Ok(proof.public_key)
}

pub fn secret_phrase_to_address(phrase: &[u8]) -> NativeResult<String> {
    let imported = import_ephemeral(phrase, IMPORT_RECORD_ID)?;
    Ok(imported.descriptor.address.as_str().to_owned())
}

/// `(publicKey, timestamp, signature)` of a TON proof over `(domain, timestamp, payload)`.
pub fn create_import_proof(
    phrase: &[u8],
    domain: &[u8],
    payload: &[u8],
    timestamp: i32,
) -> NativeResult<(Vec<u8>, i32, Vec<u8>)> {
    let missing = || argument("Recovery phrase and proof challenge are required");
    let domain = String::from_utf8(domain.to_vec()).map_err(|_| missing())?;
    let payload = String::from_utf8(payload.to_vec()).map_err(|_| missing())?;
    let timestamp_value = u64::try_from(timestamp).map_err(|_| missing())?;
    if domain.is_empty() || timestamp_value == 0 {
        return Err(missing());
    }
    let imported = import_ephemeral(phrase, IMPORT_RECORD_ID)?;
    let proof = block_on(imported.lifecycle.sign_ton_connect_proof(
        wallet_engine::TonConnectProofSignRequest {
            descriptor: imported.descriptor.clone(),
            domain,
            timestamp: timestamp_value,
            payload,
        },
    ))
    .map_err(engine)?;
    if proof.public_key.len() != 32 || proof.signature.len() != 64 {
        return Err(state("Unexpected ownership proof size"));
    }
    Ok((proof.public_key, timestamp, proof.signature))
}

/// Decrypts an encrypted comment with the phrase's current and anchor keys, offline.
pub fn decrypt_raw_comment(phrase: &[u8], sender: &str, body: &str) -> NativeResult<Zeroizing<Vec<u8>>> {
    let request = decrypt_request(sender, body)?;
    let imported = import_ephemeral(phrase, IMPORT_RECORD_ID)?;
    let platform = Arc::new(PlatformHost::client(None));
    let secret_ref = imported.descriptor.secret_ref.value.clone();
    let config = client_config(
        IMPORT_RECORD_ID,
        imported.descriptor.address.clone(),
        imported.descriptor.public_key.clone(),
        &secret_ref,
    )?;
    let client = WalletClient::new_statusless(config, Arc::new(OfflineTransport), platform.clone())
        .map_err(engine)?;
    let secret = Zeroizing::new(imported.secret.to_vec());
    drop(imported);
    let result = {
        let _scope = platform.authorize(&secret_ref, secret, DECRYPT_COMMENT);
        block_on(client.decrypt_comment(request))
    };
    let _ = block_on(client.shutdown());
    result
        .map(|comment| Zeroizing::new(comment.into_bytes()))
        .map_err(engine)
}

pub fn is_valid_cell_boc(value: &str) -> bool {
    Boc::try_from(value).is_ok()
}

pub fn base64_standard(bytes: &[u8]) -> String {
    STANDARD.encode(bytes)
}

impl From<NativeError> for String {
    fn from(error: NativeError) -> Self {
        error.to_string()
    }
}
