//! Errors crossing the JNI boundary.

use std::fmt;

/// What a native call reports to Java.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum NativeError {
    /// Thrown as `java.lang.IllegalArgumentException` (invalid input).
    Argument(String),
    /// Thrown as `java.lang.IllegalStateException` (engine or host failure).
    State(String),
    /// A Java exception is already pending; it is left for Java to observe.
    JavaPending,
}

pub type NativeResult<T> = Result<T, NativeError>;

pub fn argument(message: impl Into<String>) -> NativeError {
    NativeError::Argument(message.into())
}

pub fn state(message: impl Into<String>) -> NativeError {
    NativeError::State(message.into())
}

/// Maps an engine error to an `IllegalStateException` carrying the engine's text.
pub fn engine(error: impl fmt::Display) -> NativeError {
    NativeError::State(error.to_string())
}

impl fmt::Display for NativeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Argument(message) | Self::State(message) => f.write_str(message),
            Self::JavaPending => f.write_str("Java exception pending"),
        }
    }
}

impl From<jni::errors::Error> for NativeError {
    fn from(error: jni::errors::Error) -> Self {
        match error {
            jni::errors::Error::JavaException => Self::JavaPending,
            other => Self::State(other.to_string()),
        }
    }
}
