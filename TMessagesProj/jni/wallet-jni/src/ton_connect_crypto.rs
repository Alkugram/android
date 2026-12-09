//! `nativeTonConnectCrypto`: the MTProto-relayed TON Connect adapter.
//!
//! Java sends one JSON object (`dappClientId`, `sessionNonce`, `clientId`,
//! `walletPublicKey`, `walletAddress` plus one operation) and gets one JSON object back.
//!
//! The engine's `TonConnectDerivedSession` covers the challenge, the account reply, proofs
//! and signed data, but its raw `encrypt`/`decrypt` of an arbitrary JSON body is private.
//! Rather than patching the engine, the session key is derived here exactly as the engine
//! derives it (signing half -> BIP-39 seed -> SLIP-0010 `m/44'/607'/0'` -> HMAC session
//! secret) and checked against the engine's own session public key before any use, so a
//! divergence can never encrypt with a wrong key.

use std::str::FromStr as _;

use base64::Engine as _;
use base64::engine::general_purpose::STANDARD;
use ed25519_dalek::SigningKey;
use futures::executor::block_on;
use hmac::{Hmac, Mac as _};
use pbkdf2::pbkdf2_hmac;
use serde_json::{Map, Value, json};
use sha2::Sha512;
use ton_connect_core::{ClientId, SessionCrypto};
use wallet_engine::{
    TonConnectDerivedSessionRequest, TonConnectProofSignRequest, TonConnectSignDataPayload,
    TonConnectSignDataRequest, TonConnectSignDataSignRequest,
};
use zeroize::Zeroizing;

use crate::core::{TON_CONNECT_RECORD_ID, import_ephemeral, raw_address};
use crate::error::{NativeError, NativeResult, argument, engine, state};

const MISSING: &str = "Missing TON Connect approval data";
const MIN_BODY_BYTES: usize = 40;
const MAX_BODY_BYTES: usize = 1024 * 1024;
const SESSION_LABEL: &[u8] = b"tonconnect/session/v1";
const TON_ACCOUNT_PATH: [u32; 3] = [44, 607, 0];
const HALF_WORDS: usize = 12;

fn hmac_sha512(key: &[u8], parts: &[&[u8]]) -> Zeroizing<[u8; 64]> {
    let mut mac = <Hmac<Sha512> as hmac::Mac>::new_from_slice(key)
        .unwrap_or_else(|_| unreachable_hmac());
    for part in parts {
        mac.update(part);
    }
    let mut output = Zeroizing::new([0_u8; 64]);
    output.copy_from_slice(&mac.finalize().into_bytes());
    output
}

#[cold]
fn unreachable_hmac() -> Hmac<Sha512> {
    // HMAC accepts keys of any length; this is never reached.
    panic!("HMAC-SHA512 rejected its key")
}

/// The Ed25519 seed of the current signing key (words 13-24, or 1-12 before rotation).
pub fn signing_key_seed(words: &[String]) -> NativeResult<Zeroizing<[u8; 32]>> {
    let half = match words.len() {
        HALF_WORDS => words,
        24 => words.get(HALF_WORDS..).unwrap_or_default(),
        _ => return Err(argument("Invalid Rotation recovery phrase")),
    };
    let phrase = Zeroizing::new(half.join(" "));
    let mut seed = Zeroizing::new([0_u8; 64]);
    pbkdf2_hmac::<Sha512>(phrase.as_bytes(), b"mnemonic", 2048, seed.as_mut_slice());

    let mut node = hmac_sha512(b"ed25519 seed", &[seed.as_slice()]);
    for index in TON_ACCOUNT_PATH {
        let hardened = (index | 0x8000_0000).to_be_bytes();
        let (key, chain) = node.split_at(32);
        node = hmac_sha512(chain, &[&[0_u8], key, &hardened]);
    }
    let mut private_key = Zeroizing::new([0_u8; 32]);
    private_key.copy_from_slice(&node[..32]);
    Ok(private_key)
}

/// `clamp(HMAC-SHA512(HMAC-SHA512(seed, label), A || nonce)[0..32])`.
fn session_secret(seed: &[u8; 32], dapp_client_id: &[u8; 32], nonce: &[u8]) -> Zeroizing<[u8; 32]> {
    let prk = hmac_sha512(seed, &[SESSION_LABEL]);
    let okm = hmac_sha512(prk.as_slice(), &[dapp_client_id.as_slice(), nonce]);
    let mut secret = Zeroizing::new([0_u8; 32]);
    secret.copy_from_slice(&okm[..32]);
    secret[0] &= 0xf8;
    secret[31] &= 0x7f;
    secret[31] |= 0x40;
    secret
}

/// The session crypto of `(words, dApp, nonce)` and the signing public key it belongs to.
pub fn derive_session_crypto(
    words: &[String],
    dapp: ClientId,
    nonce: &[u8],
) -> NativeResult<(SessionCrypto, [u8; 32])> {
    let seed = signing_key_seed(words)?;
    let signing_public_key = SigningKey::from_bytes(&seed).verifying_key().to_bytes();
    let secret = session_secret(&seed, &dapp.to_bytes(), nonce);
    Ok((SessionCrypto::from_secret_key(*secret), signing_public_key))
}

fn string_field<'a>(params: &'a Map<String, Value>, name: &str) -> Option<&'a str> {
    params.get(name).and_then(Value::as_str).filter(|value| !value.is_empty())
}

fn base64_field(params: &Map<String, Value>, name: &str) -> NativeResult<Option<Vec<u8>>> {
    string_field(params, name)
        .map(|value| STANDARD.decode(value).map_err(|_| argument(MISSING)))
        .transpose()
}

fn timestamp_field(params: &Map<String, Value>, missing: &str) -> NativeResult<u64> {
    params
        .get("timestamp")
        .and_then(|value| value.as_u64().or_else(|| value.as_str()?.parse().ok()))
        .filter(|value| *value > 0)
        .ok_or_else(|| argument(missing))
}

fn sign_data_payload(value: &Value) -> NativeResult<TonConnectSignDataPayload> {
    let field = |name: &str| {
        value
            .get(name)
            .and_then(Value::as_str)
            .map(str::to_owned)
            .ok_or_else(|| argument(MISSING))
    };
    match value.get("type").and_then(Value::as_str) {
        Some("text") => Ok(TonConnectSignDataPayload::Text { text: field("text")? }),
        Some("binary") => Ok(TonConnectSignDataPayload::Binary {
            bytes: field("bytes")?,
        }),
        Some("cell") => Ok(TonConnectSignDataPayload::Cell {
            schema: field("schema")?,
            cell: field("cell")?,
        }),
        _ => Err(argument(MISSING)),
    }
}

/// Runs one TON Connect crypto operation; `params` is Java's UTF-8 JSON object.
pub fn ton_connect_crypto(phrase: &[u8], params: &[u8]) -> NativeResult<Zeroizing<Vec<u8>>> {
    let params: Value = serde_json::from_slice(params).map_err(|_| argument(MISSING))?;
    let params = params.as_object().ok_or_else(|| argument(MISSING))?;
    let dapp_client_id = string_field(params, "dappClientId").ok_or_else(|| argument(MISSING))?;
    let nonce = base64_field(params, "sessionNonce")?.ok_or_else(|| argument(MISSING))?;
    let wallet_public_key = base64_field(params, "walletPublicKey")?.ok_or_else(|| argument(MISSING))?;
    let wallet_address = string_field(params, "walletAddress").ok_or_else(|| argument(MISSING))?;
    let registered_client_id = string_field(params, "clientId");
    let dapp = ClientId::from_str(dapp_client_id).map_err(|_| argument(MISSING))?;

    let imported = import_ephemeral(phrase, TON_CONNECT_RECORD_ID)?;
    let descriptor = imported.descriptor.clone();
    let own_raw_address = raw_address(descriptor.address.as_str())
        .ok_or_else(|| state("Could not prepare TON Connect approval"))?;
    if raw_address(wallet_address).as_deref() != Some(own_raw_address.as_str()) {
        return Err(state("Recovery phrase does not match the current wallet"));
    }

    let session = block_on(imported.lifecycle.derive_ton_connect_session(
        TonConnectDerivedSessionRequest {
            descriptor: descriptor.clone(),
            dapp_client_id: dapp_client_id.to_owned(),
            nonce: nonce.clone(),
        },
    ))
    .map_err(engine)?;
    let signing_public_key = session.signing_public_key();
    if signing_public_key != wallet_public_key {
        return Err(state("Recovery phrase does not match the current wallet signing key"));
    }
    let client_id = session.public_key_hex();
    if let Some(registered) = registered_client_id
        && !registered.eq_ignore_ascii_case(&client_id)
    {
        return Err(state("Derived session key does not match the registered client ID"));
    }

    let output = if let Some(plaintext) = params.get("encrypt") {
        let crypto = verified_crypto(&imported.words(), dapp, &nonce, &client_id, &signing_public_key)?;
        let plaintext = Zeroizing::new(serde_json::to_vec(plaintext).map_err(engine)?);
        let body = crypto.encrypt(dapp, &plaintext).map_err(engine)?;
        json!({ "clientId": client_id, "body": STANDARD.encode(body) })
    } else if let Some(body) = string_field(params, "decrypt") {
        let body = STANDARD.decode(body).map_err(|_| argument(MISSING))?;
        if body.len() < MIN_BODY_BYTES || body.len() > MAX_BODY_BYTES {
            return Err(argument("Encrypted body must be between 40 bytes and 1 MiB"));
        }
        let crypto = verified_crypto(&imported.words(), dapp, &nonce, &client_id, &signing_public_key)?;
        let plaintext = Zeroizing::new(crypto.decrypt(dapp, &body).map_err(engine)?);
        let text = std::str::from_utf8(&plaintext).map_err(|_| state("Decrypt request"))?;
        json!({ "plaintext": text })
    } else if let Some(payload) = params.get("signData") {
        let domain = string_field(params, "signDomain").ok_or_else(|| argument("Missing signing domain"))?;
        let timestamp = timestamp_field(params, "Missing signing timestamp")?;
        let signed = block_on(imported.lifecycle.sign_ton_connect_data(TonConnectSignDataSignRequest {
            descriptor: descriptor.clone(),
            request: TonConnectSignDataRequest {
                payload: sign_data_payload(payload)?,
                network: None,
                from: None,
            },
            domain: domain.to_owned(),
            timestamp,
        }))
        .map_err(engine)?;
        json!({ "signature": STANDARD.encode(signed.signature), "address": own_raw_address })
    } else if let Some(domain) = string_field(params, "proofDomain") {
        if domain.eq_ignore_ascii_case("telegram.org") {
            return Err(argument("The telegram.org proof domain is reserved for wallet import"));
        }
        let payload = params
            .get("proofPayload")
            .and_then(Value::as_str)
            .unwrap_or_default();
        let timestamp = timestamp_field(params, MISSING)?;
        let proof = block_on(imported.lifecycle.sign_ton_connect_proof(TonConnectProofSignRequest {
            descriptor: descriptor.clone(),
            domain: domain.to_owned(),
            timestamp,
            payload: payload.to_owned(),
        }))
        .map_err(engine)?;
        json!({ "signature": STANDARD.encode(proof.signature) })
    } else if params.contains_key("account") || params.contains_key("challenge") {
        let mut result = Map::new();
        let _ = result.insert("clientId".to_owned(), Value::String(client_id.clone()));
        if params.get("account").and_then(Value::as_bool) == Some(true) {
            let info = imported.lifecycle.ton_connect_account(descriptor.clone()).map_err(engine)?;
            let _ = result.insert(
                "account".to_owned(),
                json!({
                    "name": "ton_addr",
                    "address": info.address,
                    "network": info.network,
                    "walletStateInit": info.wallet_state_init,
                    "publicKey": hex::encode(&signing_public_key),
                }),
            );
        }
        if let Some(challenge) = base64_field(params, "challenge")? {
            let answer = session.open_challenge(challenge).map_err(engine)?;
            let _ = result.insert("challengeAnswer".to_owned(), Value::String(STANDARD.encode(answer)));
        }
        Value::Object(result)
    } else {
        return Err(state("Unsupported adapter operation"));
    };
    serde_json::to_vec(&output)
        .map(Zeroizing::new)
        .map_err(|_| state("Could not prepare TON Connect approval"))
}

fn verified_crypto(
    words: &[String],
    dapp: ClientId,
    nonce: &[u8],
    engine_client_id: &str,
    engine_signing_key: &[u8],
) -> NativeResult<SessionCrypto> {
    let (crypto, signing_public_key) = derive_session_crypto(words, dapp, nonce)?;
    if signing_public_key.as_slice() != engine_signing_key
        || !crypto.client_id().to_string().eq_ignore_ascii_case(engine_client_id)
    {
        return Err(NativeError::State(
            "Derived session key does not match the registered client ID".to_owned(),
        ));
    }
    Ok(crypto)
}
