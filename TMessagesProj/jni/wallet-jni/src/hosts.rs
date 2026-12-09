//! Engine host implementations that do not touch Java.
//!
//! - [`PlatformHost`] makes the recovery phrase readable only for the duration of one
//!   native call and only for the reasons that call needs, and stores the send journal.
//! - [`OfflineTransport`] refuses every provider request; it backs local-only clients.

use std::fs::{self, File, OpenOptions};
use std::io::{ErrorKind, Read as _, Write as _};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use async_trait::async_trait;
use sha2::{Digest as _, Sha256};
use wallet_engine::{
    HttpRequest, HttpRequestId, JournalCompareExchange, JournalCompareExchangeResult,
    JournalHostError, JournalHostErrorKind, JournalKey, JournalRecord, ProtectedSecretHostError,
    ProtectedSecretHostErrorKind, ProtectedSecretRead, ProtectedSecretRef, ProtectedSecretStore,
    SecretAccessReason, StatuslessHostError, StatuslessHostErrorKind, WalletPlatformHost,
    WalletStatuslessHost,
};
use zeroize::Zeroizing;

const NOT_AUTHORIZED: &str = "No recovery phrase authorized for this operation";

/// The recovery phrase made readable for one native call.
struct SecretScope {
    secret_ref: String,
    bytes: Zeroizing<Vec<u8>>,
    reasons: &'static [SecretAccessReason],
}

/// Protected-secret and journal host.
///
/// Nothing secret is kept at rest: Java owns the phrase and passes it into every call that
/// needs it. A long-lived client host only answers reads while a [`ScopeGuard`] is alive;
/// an ephemeral host (used for wallet import inside one call) keeps what the lifecycle
/// stores in memory until it is dropped.
pub struct PlatformHost {
    ephemeral: bool,
    journal: Option<FileJournal>,
    scope: Mutex<Option<SecretScope>>,
    stored: Mutex<Vec<(String, Zeroizing<Vec<u8>>)>>,
}

impl PlatformHost {
    /// A host for a long-lived [`wallet_engine::WalletClient`].
    pub fn client(journal: Option<FileJournal>) -> Self {
        Self {
            ephemeral: false,
            journal,
            scope: Mutex::new(None),
            stored: Mutex::new(Vec::new()),
        }
    }

    /// An in-memory host for one wallet import performed inside a single native call.
    pub fn ephemeral() -> Self {
        Self {
            ephemeral: true,
            journal: None,
            scope: Mutex::new(None),
            stored: Mutex::new(Vec::new()),
        }
    }

    /// Returns a copy of the secret the lifecycle stored under `secret_ref`.
    pub fn stored_secret(&self, secret_ref: &str) -> Option<Zeroizing<Vec<u8>>> {
        let stored = self.stored.lock().ok()?;
        stored
            .iter()
            .find(|(reference, _)| reference == secret_ref)
            .map(|(_, bytes)| Zeroizing::new(bytes.to_vec()))
    }

    /// Makes `bytes` readable as `secret_ref` for `reasons` until the guard is dropped.
    pub fn authorize<'a>(
        &'a self,
        secret_ref: &str,
        bytes: Zeroizing<Vec<u8>>,
        reasons: &'static [SecretAccessReason],
    ) -> ScopeGuard<'a> {
        if let Ok(mut scope) = self.scope.lock() {
            *scope = Some(SecretScope {
                secret_ref: secret_ref.to_owned(),
                bytes,
                reasons,
            });
        }
        ScopeGuard { host: self }
    }

    fn clear_scope(&self) {
        let mut scope = match self.scope.lock() {
            Ok(scope) => scope,
            Err(poisoned) => poisoned.into_inner(),
        };
        *scope = None;
    }
}

/// Clears (and zeroizes) the authorized secret on every exit path.
pub struct ScopeGuard<'a> {
    host: &'a PlatformHost,
}

impl Drop for ScopeGuard<'_> {
    fn drop(&mut self) {
        self.host.clear_scope();
    }
}

fn secret_error(kind: ProtectedSecretHostErrorKind, diagnostic: &str) -> ProtectedSecretHostError {
    ProtectedSecretHostError::Failed {
        kind,
        diagnostic: diagnostic.to_owned(),
    }
}

fn journal_error(kind: JournalHostErrorKind, diagnostic: &str) -> JournalHostError {
    JournalHostError::Failed {
        kind,
        diagnostic: diagnostic.to_owned(),
    }
}

#[async_trait]
impl WalletPlatformHost for PlatformHost {
    async fn read_protected_secret(
        &self,
        request: ProtectedSecretRead,
    ) -> Result<Vec<u8>, ProtectedSecretHostError> {
        if self.ephemeral {
            return self
                .stored_secret(&request.secret_ref.value)
                .map(|bytes| bytes.to_vec())
                .ok_or_else(|| secret_error(ProtectedSecretHostErrorKind::NotFound, NOT_AUTHORIZED));
        }
        let scope = self
            .scope
            .lock()
            .map_err(|_| secret_error(ProtectedSecretHostErrorKind::Unavailable, NOT_AUTHORIZED))?;
        match scope.as_ref() {
            Some(scope)
                if scope.secret_ref == request.secret_ref.value
                    && scope.reasons.contains(&request.reason) =>
            {
                Ok(scope.bytes.to_vec())
            }
            Some(_) => Err(secret_error(
                ProtectedSecretHostErrorKind::PolicyViolation,
                NOT_AUTHORIZED,
            )),
            None => Err(secret_error(ProtectedSecretHostErrorKind::NotFound, NOT_AUTHORIZED)),
        }
    }

    async fn store_protected_secret(
        &self,
        request: ProtectedSecretStore,
    ) -> Result<(), ProtectedSecretHostError> {
        if !self.ephemeral {
            return Err(secret_error(
                ProtectedSecretHostErrorKind::Unavailable,
                "Unsupported adapter operation",
            ));
        }
        let mut stored = self
            .stored
            .lock()
            .map_err(|_| secret_error(ProtectedSecretHostErrorKind::Unavailable, "Unsupported adapter operation"))?;
        stored.retain(|(reference, _)| reference != &request.secret_ref.value);
        stored.push((request.secret_ref.value, Zeroizing::new(request.bytes)));
        Ok(())
    }

    async fn delete_protected_secret(
        &self,
        secret_ref: ProtectedSecretRef,
    ) -> Result<(), ProtectedSecretHostError> {
        if let Ok(mut stored) = self.stored.lock() {
            stored.retain(|(reference, _)| reference != &secret_ref.value);
        }
        Ok(())
    }

    async fn load_journal(&self, key: JournalKey) -> Result<Option<JournalRecord>, JournalHostError> {
        match &self.journal {
            Some(journal) => journal.load(&key),
            None => Err(journal_error(
                JournalHostErrorKind::Unavailable,
                "Local wallet operation does not use a journal",
            )),
        }
    }

    async fn compare_exchange_journal(
        &self,
        mutation: JournalCompareExchange,
    ) -> Result<JournalCompareExchangeResult, JournalHostError> {
        match &self.journal {
            Some(journal) => journal.compare_exchange(mutation),
            None => Err(journal_error(
                JournalHostErrorKind::Unavailable,
                "Local wallet operation does not use a journal",
            )),
        }
    }
}

/// Serializes journal access within the process (one process owns the data directory).
static JOURNAL_LOCK: Mutex<()> = Mutex::new(());

const JOURNAL_FAILED: &str = "Wallet journal storage failed";

/// A durable compare-and-swap record store: one file per `(record_id, slot)`, holding
/// `version (u64 LE) || payload`, replaced atomically (temp file, fsync, rename, fsync dir).
pub struct FileJournal {
    dir: PathBuf,
}

impl FileJournal {
    pub fn new(dir: impl Into<PathBuf>) -> std::io::Result<Self> {
        let dir = dir.into();
        fs::create_dir_all(&dir)?;
        Ok(Self { dir })
    }

    fn path(&self, key: &JournalKey) -> PathBuf {
        let mut hasher = Sha256::new();
        hasher.update(key.record_id.as_bytes());
        hasher.update([0_u8]);
        hasher.update(key.slot.as_bytes());
        self.dir
            .join(format!("{}.journal", hex::encode(hasher.finalize())))
    }

    fn read(path: &Path) -> Result<Option<JournalRecord>, JournalHostError> {
        let mut file = match File::open(path) {
            Ok(file) => file,
            Err(error) if error.kind() == ErrorKind::NotFound => return Ok(None),
            Err(_) => return Err(journal_error(JournalHostErrorKind::Unavailable, JOURNAL_FAILED)),
        };
        let mut content = Vec::new();
        file.read_to_end(&mut content)
            .map_err(|_| journal_error(JournalHostErrorKind::Unavailable, JOURNAL_FAILED))?;
        let Some((version, payload)) = content.split_first_chunk::<8>() else {
            return Err(journal_error(JournalHostErrorKind::CorruptData, JOURNAL_FAILED));
        };
        Ok(Some(JournalRecord {
            version: u64::from_le_bytes(*version),
            payload: payload.to_vec(),
        }))
    }

    pub fn load(&self, key: &JournalKey) -> Result<Option<JournalRecord>, JournalHostError> {
        let _lock = JOURNAL_LOCK.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        Self::read(&self.path(key))
    }

    pub fn compare_exchange(
        &self,
        mutation: JournalCompareExchange,
    ) -> Result<JournalCompareExchangeResult, JournalHostError> {
        let _lock = JOURNAL_LOCK.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        let path = self.path(&mutation.key);
        let current = Self::read(&path)?;
        let matches = match (&current, mutation.expected_version) {
            (None, None) => true,
            (Some(record), Some(expected)) => record.version == expected,
            _ => false,
        };
        if !matches {
            return Ok(JournalCompareExchangeResult {
                applied: false,
                current,
            });
        }
        self.write(&path, &mutation.replacement)
            .map_err(|_| journal_error(JournalHostErrorKind::Unavailable, JOURNAL_FAILED))?;
        Ok(JournalCompareExchangeResult {
            applied: true,
            current: Some(mutation.replacement),
        })
    }

    fn write(&self, path: &Path, record: &JournalRecord) -> std::io::Result<()> {
        let mut temporary = path.as_os_str().to_owned();
        temporary.push(".tmp");
        let temporary = PathBuf::from(temporary);
        {
            let mut file = OpenOptions::new()
                .write(true)
                .create(true)
                .truncate(true)
                .open(&temporary)?;
            file.write_all(&record.version.to_le_bytes())?;
            file.write_all(&record.payload)?;
            file.sync_all()?;
        }
        fs::rename(&temporary, path)?;
        if let Ok(dir) = File::open(&self.dir) {
            let _ = dir.sync_all();
        }
        Ok(())
    }
}

/// A provider transport for local-only operations.
pub struct OfflineTransport;

#[async_trait]
impl WalletStatuslessHost for OfflineTransport {
    async fn execute_statusless(&self, _request: HttpRequest) -> Result<Vec<u8>, StatuslessHostError> {
        Err(StatuslessHostError::Failed {
            kind: StatuslessHostErrorKind::PolicyViolation,
            diagnostic: "Local wallet operation cannot access the network".to_owned(),
        })
    }

    async fn cancel_statusless(&self, _request_id: HttpRequestId) {}
}
