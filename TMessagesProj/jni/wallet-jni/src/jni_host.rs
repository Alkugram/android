//! `WalletStatuslessHost` backed by `WalletEngine2.HttpTransport` (the MTProto
//! `toncenter.performApiRequest` relay).
//!
//! `HttpTransport.execute` is blocking Java. The engine calls the host from inside the
//! `block_on` of the native call, on the same Java thread, so the call goes straight back
//! into the JVM without a thread hop.

use async_trait::async_trait;
use jni::objects::{GlobalRef, JByteArray, JObject, JValue};
use jni::{JNIEnv, JavaVM};
use wallet_engine::{
    HttpMethod, HttpRequest, HttpRequestId, StatuslessHostError, StatuslessHostErrorKind,
    WalletStatuslessHost,
};

pub const EXECUTE_SIGNATURE: &str = "(JLjava/lang/String;Z[BJ)[B";
pub const CANCEL_SIGNATURE: &str = "(J)V";
pub const HOST_EXCEPTION_CLASS: &str =
    "org/telegram/ui/Wallet/WalletEngine2$HttpTransport$HostException";

pub struct JavaStatuslessHost {
    vm: JavaVM,
    transport: GlobalRef,
    host_exception: GlobalRef,
}

fn failure(kind: StatuslessHostErrorKind, diagnostic: impl Into<String>) -> StatuslessHostError {
    StatuslessHostError::Failed {
        kind,
        diagnostic: diagnostic.into(),
    }
}

/// `HostException.kind` is `StatuslessHostErrorKind` ordinal + 1.
fn kind_from_java(kind: i32) -> StatuslessHostErrorKind {
    match kind {
        1 => StatuslessHostErrorKind::Offline,
        2 => StatuslessHostErrorKind::Timeout,
        3 => StatuslessHostErrorKind::ConnectionLost,
        4 => StatuslessHostErrorKind::PolicyViolation,
        5 => StatuslessHostErrorKind::ResponseTooLarge,
        6 => StatuslessHostErrorKind::Cancelled,
        _ => StatuslessHostErrorKind::Other,
    }
}

impl JavaStatuslessHost {
    /// Verifies the callbacks exist and keeps global references to what the host needs.
    pub fn new(env: &mut JNIEnv, transport: &JObject) -> Result<Self, &'static str> {
        const CALLBACKS: &str = "Could not resolve wallet transport callbacks";
        const ERROR: &str = "Could not resolve wallet transport error";
        let class = env.get_object_class(transport).map_err(|_| CALLBACKS)?;
        let resolved = env.get_method_id(&class, "execute", EXECUTE_SIGNATURE).is_ok()
            && env.get_method_id(&class, "cancel", CANCEL_SIGNATURE).is_ok();
        if !resolved {
            let _ = env.exception_clear();
            return Err(CALLBACKS);
        }
        let host_exception = match env.find_class(HOST_EXCEPTION_CLASS) {
            Ok(class) => class,
            Err(_) => {
                let _ = env.exception_clear();
                return Err(ERROR);
            }
        };
        if env.get_field_id(&host_exception, "kind", "I").is_err() {
            let _ = env.exception_clear();
            return Err(ERROR);
        }
        Ok(Self {
            vm: env.get_java_vm().map_err(|_| CALLBACKS)?,
            transport: env.new_global_ref(transport).map_err(|_| CALLBACKS)?,
            host_exception: env.new_global_ref(host_exception).map_err(|_| ERROR)?,
        })
    }

    fn execute_blocking(&self, request: &HttpRequest) -> Result<Vec<u8>, StatuslessHostError> {
        let mut env = self.vm.attach_current_thread().map_err(|_| {
            failure(StatuslessHostErrorKind::Other, "Could not attach wallet callback thread")
        })?;
        let outcome = env.with_local_frame(16, |env| -> jni::errors::Result<Result<Vec<u8>, StatuslessHostError>> {
            let url = env.new_string(&request.url)?;
            let body = env.byte_array_from_slice(&request.body)?;
            let id = i64::try_from(request.id.value).unwrap_or(i64::MAX);
            let timeout = i64::try_from(request.timeout_ms).unwrap_or(i64::MAX);
            let result = env.call_method(
                self.transport.as_obj(),
                "execute",
                EXECUTE_SIGNATURE,
                &[
                    JValue::Long(id),
                    JValue::Object(&url),
                    JValue::Bool(u8::from(request.method == HttpMethod::Post)),
                    JValue::Object(&body),
                    JValue::Long(timeout),
                ],
            );
            match result {
                Ok(value) => {
                    let object = value.l()?;
                    if object.is_null() {
                        return Ok(Err(failure(
                            StatuslessHostErrorKind::Other,
                            "Wallet provider returned no response",
                        )));
                    }
                    let bytes = env.convert_byte_array(JByteArray::from(object))?;
                    Ok(Ok(bytes))
                }
                Err(jni::errors::Error::JavaException) => Ok(Err(Self::take_exception(env, &self.host_exception))),
                Err(other) => Err(other),
            }
        });
        match outcome {
            Ok(result) => result,
            Err(_) => {
                if env.exception_check().unwrap_or(false) {
                    let _ = env.exception_clear();
                }
                Err(failure(StatuslessHostErrorKind::Other, "Wallet provider request failed"))
            }
        }
    }

    fn take_exception(env: &mut JNIEnv, host_exception: &GlobalRef) -> StatuslessHostError {
        let throwable = env.exception_occurred();
        let _ = env.exception_clear();
        let Ok(throwable) = throwable else {
            return failure(StatuslessHostErrorKind::Other, "Wallet provider request failed");
        };
        if env.is_instance_of(&throwable, host_exception).unwrap_or(false) {
            let kind = env
                .get_field(&throwable, "kind", "I")
                .and_then(|value| value.i())
                .unwrap_or(7);
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
            return failure(kind_from_java(kind), "Wallet provider request failed");
        }
        let name = env
            .get_object_class(&throwable)
            .ok()
            .and_then(|class| {
                env.call_method(&class, "getName", "()Ljava/lang/String;", &[])
                    .ok()
                    .and_then(|value| value.l().ok())
            })
            .and_then(|name| {
                let name = jni::objects::JString::from(name);
                env.get_string(&name).ok().map(String::from)
            });
        if env.exception_check().unwrap_or(false) {
            let _ = env.exception_clear();
        }
        failure(
            StatuslessHostErrorKind::Other,
            name.unwrap_or_else(|| "Wallet provider request failed".to_owned()),
        )
    }

    fn cancel_blocking(&self, request_id: HttpRequestId) {
        let Ok(mut env) = self.vm.attach_current_thread() else {
            return;
        };
        let id = i64::try_from(request_id.value).unwrap_or(i64::MAX);
        let result = env.call_method(self.transport.as_obj(), "cancel", CANCEL_SIGNATURE, &[JValue::Long(id)]);
        if result.is_err() && env.exception_check().unwrap_or(false) {
            let _ = env.exception_clear();
        }
    }
}

#[async_trait]
impl WalletStatuslessHost for JavaStatuslessHost {
    async fn execute_statusless(&self, request: HttpRequest) -> Result<Vec<u8>, StatuslessHostError> {
        // Headers are dropped: the MTProto relay carries none.
        self.execute_blocking(&request)
    }

    async fn cancel_statusless(&self, request_id: HttpRequestId) {
        self.cancel_blocking(request_id);
    }
}
