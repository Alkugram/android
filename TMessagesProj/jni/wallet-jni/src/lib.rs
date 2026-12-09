//! Native half of `org.telegram.ui.Wallet.WalletEngine2` (`libwalletengine.so`).
//!
//! Every `native` method of `WalletEngine2` is implemented here on top of the
//! `wallet-engine` crate. Each entry point runs inside `catch_unwind`, blocks on the
//! engine with `futures::executor::block_on`, and reports failures as
//! `IllegalArgumentException` (bad input) or `IllegalStateException` (engine or host
//! failure). The Java-side members this library relies on are listed in
//! `NATIVE_CONTRACT.md` next to the port notes and must survive R8.

#![allow(clippy::not_unsafe_ptr_arg_deref, reason = "JNI entry points receive raw handles")]

pub mod body_hash;
pub mod core;
pub mod error;
pub mod hosts;
pub mod jni_host;
pub mod ton_connect_crypto;

use std::collections::HashMap;
use std::ffi::c_void;
use std::panic::{self, AssertUnwindSafe};
use std::path::PathBuf;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, LazyLock, Mutex};

use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JObjectArray, JString, JValue};
use jni::signature::{Primitive, ReturnType};
use jni::sys::{
    JNI_ERR, JNI_FALSE, JNI_TRUE, JNI_VERSION_1_6, jboolean, jbyteArray, jint, jlong, jobject,
    jobjectArray, jstring, jvalue,
};
use jni::{JNIEnv, JavaVM};
use zeroize::Zeroizing;

use crate::core::{
    EngineHandle, PreparedRotationData, PreparedSendData, SendState, TransactionInfo,
};
use crate::error::{NativeError, NativeResult, argument, state};
use crate::jni_host::JavaStatuslessHost;

const ENGINE_CLASS: &str = "org/telegram/ui/Wallet/WalletEngine2";
const CREATE_TRANSACTION_SIGNATURE: &str =
    "(Ljava/lang/String;J)Lorg/telegram/tgnet/tl/TL_wallet$walletTransaction;";
const SET_PHASE_SIGNATURE: &str = "(Lorg/telegram/tgnet/tl/TL_wallet$walletTransaction;I)V";
const PREPARED_SEND_CLASS: &str = "org/telegram/ui/Wallet/WalletEngine2$PreparedSend";
const PREPARED_SEND_SIGNATURE: &str = "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V";
const PREPARED_ROTATION_CLASS: &str = "org/telegram/ui/Wallet/WalletEngine2$PreparedRotation";
const PREPARED_ROTATION_SIGNATURE: &str = "(Ljava/lang/String;Ljava/lang/String;[B[B)V";
const SEND_RESOLUTION_CLASS: &str = "org/telegram/ui/Wallet/WalletEngine2$SendResolution";
const SEND_RESOLUTION_SIGNATURE: &str =
    "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;J)V";
const IMPORTED_PROOF_CLASS: &str = "org/telegram/ui/Wallet/WalletEngine2$ImportedWalletProof";
const IMPORTED_PROOF_SIGNATURE: &str = "([BI[B)V";
const SEND_CALLBACKS_STATE_SIGNATURE: &str = "(ILjava/lang/String;Ljava/lang/String;)V";
const ROTATION_CALLBACKS_CLASS: &str = "org/telegram/ui/Wallet/WalletEngine2$RotationCallbacks";
const ROTATION_REPLACEMENT_SIGNATURE: &str = "([B[B)V";

const NO_ENGINE: &str = "NO_WALLET_ENGINE";
const STRING_MISSING: &str = "Required string is missing";

// ---------------------------------------------------------------------------------------------
// Entry-point plumbing

#[unsafe(no_mangle)]
pub extern "system" fn JNI_OnLoad(vm: JavaVM, _reserved: *mut c_void) -> jint {
    if vm.get_env().is_ok() { JNI_VERSION_1_6 } else { JNI_ERR }
}

fn throw(env: &mut JNIEnv, error: &NativeError) {
    let (class, message) = match error {
        NativeError::Argument(message) => ("java/lang/IllegalArgumentException", message.as_str()),
        NativeError::State(message) => ("java/lang/IllegalStateException", message.as_str()),
        NativeError::JavaPending => {
            if env.exception_check().unwrap_or(false) {
                return;
            }
            ("java/lang/IllegalStateException", "Wallet engine callback failed")
        }
    };
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
    let _ = env.throw_new(class, message);
}

/// Runs one native call: panics and errors become Java exceptions, `fallback` is returned.
fn run<'local, T>(
    env: &mut JNIEnv<'local>,
    fallback: T,
    body: impl FnOnce(&mut JNIEnv<'local>) -> NativeResult<T>,
) -> T {
    let error = match panic::catch_unwind(AssertUnwindSafe(|| body(env))) {
        Ok(Ok(value)) => return value,
        Ok(Err(error)) => error,
        Err(_) => state("Wallet engine failed unexpectedly"),
    };
    throw(env, &error);
    fallback
}

fn optional_string(env: &mut JNIEnv, value: &JString) -> NativeResult<Option<String>> {
    if value.is_null() {
        return Ok(None);
    }
    Ok(Some(env.get_string(value)?.into()))
}

fn required_string(env: &mut JNIEnv, value: &JString) -> NativeResult<String> {
    optional_string(env, value)?.ok_or_else(|| argument(STRING_MISSING))
}

/// Copies a Java `byte[]` into a buffer that is wiped when dropped.
fn optional_bytes(env: &mut JNIEnv, value: &JByteArray) -> NativeResult<Option<Zeroizing<Vec<u8>>>> {
    if value.is_null() {
        return Ok(None);
    }
    let length = usize::try_from(env.get_array_length(value)?).unwrap_or(0);
    let mut signed = Zeroizing::new(vec![0_i8; length]);
    env.get_byte_array_region(value, 0, &mut signed)?;
    let bytes = Zeroizing::new(signed.iter().map(|byte| byte.to_ne_bytes()[0]).collect());
    Ok(Some(bytes))
}

fn phrase_bytes(env: &mut JNIEnv, value: &JByteArray) -> NativeResult<Zeroizing<Vec<u8>>> {
    optional_bytes(env, value)?
        .filter(|bytes| !bytes.is_empty())
        .ok_or_else(|| argument(core::PHRASE_REQUIRED))
}

fn string_array(env: &mut JNIEnv, value: &JObjectArray) -> NativeResult<Vec<Option<String>>> {
    if value.is_null() {
        return Err(state("Missing transfer fields"));
    }
    let length = env.get_array_length(value)?;
    let mut result = Vec::with_capacity(usize::try_from(length).unwrap_or(0));
    for index in 0..length {
        let element = env.get_object_array_element(value, index)?;
        let element = JString::from(element);
        result.push(optional_string(env, &element)?);
        env.delete_local_ref(element)?;
    }
    Ok(result)
}

fn new_java_string<'local>(env: &mut JNIEnv<'local>, value: Option<&str>) -> NativeResult<JObject<'local>> {
    match value {
        Some(value) => Ok(env.new_string(value)?.into()),
        None => Ok(JObject::null()),
    }
}

// ---------------------------------------------------------------------------------------------
// Handles

static HANDLES: LazyLock<Mutex<HashMap<i64, Arc<EngineHandle>>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));
static NEXT_HANDLE: AtomicI64 = AtomicI64::new(1);

fn register(handle: EngineHandle) -> NativeResult<i64> {
    let id = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
    if id <= 0 {
        return Err(state("Wallet engine handles exhausted"));
    }
    let mut handles = HANDLES.lock().map_err(|_| state("Could not resolve wallet engine"))?;
    let _ = handles.insert(id, Arc::new(handle));
    Ok(id)
}

fn resolve(ptr: jlong) -> NativeResult<Arc<EngineHandle>> {
    let handles = HANDLES.lock().map_err(|_| state("Could not resolve wallet engine"))?;
    handles.get(&ptr).cloned().ok_or_else(|| state(NO_ENGINE))
}

fn unregister(ptr: jlong) -> Option<Arc<EngineHandle>> {
    HANDLES.lock().ok()?.remove(&ptr)
}

// ---------------------------------------------------------------------------------------------
// Java result objects

fn transaction_object<'local>(env: &mut JNIEnv<'local>, info: &TransactionInfo) -> NativeResult<JObject<'local>> {
    let peer = env.new_string(&info.peer)?;
    let transaction = env
        .call_static_method(
            ENGINE_CLASS,
            "createTransaction",
            CREATE_TRANSACTION_SIGNATURE,
            &[JValue::Object(&peer), JValue::Long(info.amount)],
        )?
        .l()?;
    if transaction.is_null() {
        return Err(state("Could not create wallet transaction"));
    }
    let set = |env: &mut JNIEnv<'local>, name: &str, signature: &str, value: JValue| -> NativeResult<()> {
        env.set_field(&transaction, name, signature, value)
            .map_err(|error| match error {
                jni::errors::Error::JavaException => {
                    let _ = env.exception_clear();
                    state("Could not resolve transaction field")
                }
                _ => state("Could not resolve transaction field"),
            })
    };
    set(env, "preview", "Z", JValue::Bool(u8::from(info.preview)))?;
    set(env, "fee", "J", JValue::Long(info.fee))?;
    set(env, "feeUnknown", "Z", JValue::Bool(u8::from(info.fee_unknown)))?;
    let trace_fees = new_java_string(env, info.trace_fees_nanograms.as_deref())?;
    set(env, "traceFeesNanograms", "Ljava/lang/String;", JValue::Object(&trace_fees))?;
    set(env, "validUntil", "J", JValue::Long(info.valid_until))?;
    set(env, "traceSucceeded", "Z", JValue::Bool(u8::from(info.trace_succeeded)))?;
    set(env, "traceIncomplete", "Z", JValue::Bool(u8::from(info.trace_incomplete)))?;
    if let Some(operation_id) = info.operation_id.as_deref() {
        let value = env.new_string(operation_id)?;
        set(env, "operationId", "Ljava/lang/String;", JValue::Object(&value))?;
    }
    if let Some(message_hash) = info.message_hash.as_deref() {
        let value = env.new_string(message_hash)?;
        set(env, "messageHash", "Ljava/lang/String;", JValue::Object(&value))?;
    }
    // `setTransactionPhase` derives `pending` from `preview`, so it runs last.
    let _ = env.call_static_method(
        ENGINE_CLASS,
        "setTransactionPhase",
        SET_PHASE_SIGNATURE,
        &[JValue::Object(&transaction), JValue::Int(info.phase)],
    )?;
    Ok(transaction)
}

fn prepared_send_object<'local>(env: &mut JNIEnv<'local>, data: &PreparedSendData) -> NativeResult<JObject<'local>> {
    let normal = env.new_string(&data.normal)?;
    let gasless = new_java_string(env, data.gasless.as_deref())?;
    let encrypted = new_java_string(env, data.encrypted_comment_body.as_deref())?;
    Ok(env.new_object(
        PREPARED_SEND_CLASS,
        PREPARED_SEND_SIGNATURE,
        &[JValue::Object(&normal), JValue::Object(&gasless), JValue::Object(&encrypted)],
    )?)
}

fn prepared_rotation_object<'local>(
    env: &mut JNIEnv<'local>,
    data: &PreparedRotationData,
) -> NativeResult<JObject<'local>> {
    let normal = env.new_string(&data.normal)?;
    let gasless = new_java_string(env, data.gasless.as_deref())?;
    // Java copies the phrase into its own holder and zero-fills this array.
    let phrase = env.byte_array_from_slice(&data.phrase)?;
    let public_key = env.byte_array_from_slice(&data.new_public_key)?;
    Ok(env.new_object(
        PREPARED_ROTATION_CLASS,
        PREPARED_ROTATION_SIGNATURE,
        &[
            JValue::Object(&normal),
            JValue::Object(&gasless),
            JValue::Object(&phrase),
            JValue::Object(&public_key),
        ],
    )?)
}

fn byte_array(env: &mut JNIEnv, bytes: &[u8]) -> NativeResult<jbyteArray> {
    Ok(env.byte_array_from_slice(bytes)?.into_raw())
}

/// Calls back into Java through the VM so callbacks do not borrow the call's `JNIEnv`.
fn with_attached_env<R>(vm: &JavaVM, body: impl FnOnce(&mut JNIEnv) -> R) -> Option<R> {
    let mut env = vm.attach_current_thread().ok()?;
    Some(body(&mut env))
}

fn report_state(vm: &JavaVM, callbacks: &GlobalRef, send_state: &SendState) {
    let _ = with_attached_env(vm, |env| {
        let result = (|| -> NativeResult<()> {
            let error = new_java_string(env, send_state.error.as_deref())?;
            let hash = new_java_string(env, send_state.transaction_hash.as_deref())?;
            env.call_method(
                callbacks.as_obj(),
                "state",
                SEND_CALLBACKS_STATE_SIGNATURE,
                &[JValue::Int(send_state.phase), JValue::Object(&error), JValue::Object(&hash)],
            )?;
            Ok(())
        })();
        // A failing UI callback must not abort a send that may already be on chain.
        if result.is_err() && env.exception_check().unwrap_or(false) {
            let _ = env.exception_clear();
        }
    });
}

// ---------------------------------------------------------------------------------------------
// Static natives without a handle

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_mnemonicWordlist<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jobjectArray {
    run(&mut env, std::ptr::null_mut(), |env| {
        let words = wallet_engine::mnemonic_wordlist();
        if words.is_empty() {
            return Err(state("Could not load mnemonic word list"));
        }
        let length = i32::try_from(words.len()).map_err(|_| state("Could not load mnemonic word list"))?;
        let array = env.new_object_array(length, "java/lang/String", JObject::null())?;
        for (index, word) in (0..length).zip(words.iter()) {
            let value = env.new_string(word)?;
            env.set_object_array_element(&array, index, &value)?;
            env.delete_local_ref(value)?;
        }
        Ok(array.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeIsValidAddress<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    address: JString<'local>,
) -> jboolean {
    run(&mut env, JNI_FALSE, |env| {
        let address = required_string(env, &address)?;
        Ok(if wallet_engine::is_valid_ton_address(address) { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_isValidCellBoc<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    boc: JString<'local>,
) -> jboolean {
    run(&mut env, JNI_FALSE, |env| {
        let boc = required_string(env, &boc)?;
        Ok(if core::is_valid_cell_boc(&boc) { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeTransactionAddress<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    address: JString<'local>,
) -> jstring {
    run(&mut env, std::ptr::null_mut(), |env| {
        let address = required_string(env, &address)?;
        let formatted =
            core::transaction_address(&address).ok_or_else(|| argument("Invalid transaction address"))?;
        Ok(env.new_string(formatted)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeMessageBodyHash<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    boc: JString<'local>,
) -> jstring {
    run(&mut env, std::ptr::null_mut(), |env| {
        let boc = required_string(env, &boc)?;
        let hash = body_hash::message_body_hash(&boc).ok_or_else(|| state("Could not hash message body"))?;
        Ok(env.new_string(hash)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeSecretPhraseToPublicKey<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    phrase: JByteArray<'local>,
) -> jbyteArray {
    run(&mut env, std::ptr::null_mut(), |env| {
        let phrase = phrase_bytes(env, &phrase)?;
        let public_key = core::secret_phrase_to_public_key(&phrase)?;
        byte_array(env, &public_key)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeSecretPhraseToAddress<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    phrase: JByteArray<'local>,
) -> jstring {
    run(&mut env, std::ptr::null_mut(), |env| {
        let phrase = phrase_bytes(env, &phrase)?;
        let address = core::secret_phrase_to_address(&phrase).map_err(|error| match error {
            NativeError::State(_) => state("Could not derive wallet address"),
            other => other,
        })?;
        Ok(env.new_string(address)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeCreateImportProof<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    phrase: JByteArray<'local>,
    domain: JByteArray<'local>,
    payload: JByteArray<'local>,
    timestamp: jint,
    _import_mode: jboolean,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let missing = || argument("Recovery phrase and proof challenge are required");
        let phrase = optional_bytes(env, &phrase)?.filter(|bytes| !bytes.is_empty()).ok_or_else(missing)?;
        let domain = optional_bytes(env, &domain)?.ok_or_else(missing)?;
        let payload = optional_bytes(env, &payload)?.ok_or_else(missing)?;
        let (public_key, timestamp, signature) = core::create_import_proof(&phrase, &domain, &payload, timestamp)
            .map_err(|error| match error {
                NativeError::State(_) => state("Could not create wallet ownership proof"),
                other => other,
            })?;
        let public_key = env.byte_array_from_slice(&public_key)?;
        let signature = env.byte_array_from_slice(&signature)?;
        let proof = env.new_object(
            IMPORTED_PROOF_CLASS,
            IMPORTED_PROOF_SIGNATURE,
            &[JValue::Object(&public_key), JValue::Int(timestamp), JValue::Object(&signature)],
        )?;
        Ok(proof.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeDecryptRawComment<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    phrase: JByteArray<'local>,
    sender: JString<'local>,
    body: JString<'local>,
) -> jbyteArray {
    run(&mut env, std::ptr::null_mut(), |env| {
        let missing = || argument("Recovery phrase, sender and message body are required");
        let phrase = optional_bytes(env, &phrase)?.filter(|bytes| !bytes.is_empty()).ok_or_else(missing)?;
        let sender = optional_string(env, &sender)?.ok_or_else(missing)?;
        let body = optional_string(env, &body)?.ok_or_else(missing)?;
        let comment = core::decrypt_raw_comment(&phrase, &sender, &body)?;
        byte_array(env, &comment)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeTonConnectCrypto<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    phrase: JByteArray<'local>,
    params: JByteArray<'local>,
) -> jbyteArray {
    run(&mut env, std::ptr::null_mut(), |env| {
        let missing = || argument("Missing TON Connect approval data");
        let phrase = optional_bytes(env, &phrase)?.filter(|bytes| !bytes.is_empty()).ok_or_else(missing)?;
        let params = optional_bytes(env, &params)?.ok_or_else(missing)?;
        let output = ton_connect_crypto::ton_connect_crypto(&phrase, &params)?;
        byte_array(env, &output)
    })
}

// ---------------------------------------------------------------------------------------------
// Lifecycle

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeCreate<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    current_account: jint,
    address: JString<'local>,
    public_key: JByteArray<'local>,
    transport: JObject<'local>,
    data_dir: JString<'local>,
) -> jlong {
    run(&mut env, 0, |env| {
        let invalid = || argument("Wallet address and a 32-byte public key are required");
        let address = optional_string(env, &address)?.ok_or_else(invalid)?;
        let public_key = optional_bytes(env, &public_key)?.ok_or_else(invalid)?;
        if transport.is_null() {
            return Err(argument("Wallet transport is required"));
        }
        let data_dir = optional_string(env, &data_dir)?.map(PathBuf::from);
        let host = JavaStatuslessHost::new(env, &transport).map_err(state)?;
        let handle = EngineHandle::create(
            current_account,
            &address,
            &public_key,
            Arc::new(host),
            data_dir.as_deref(),
        )
        .map_err(|error| match error {
            NativeError::State(_) => state("Could not initialize wallet engine"),
            other => other,
        })?;
        register(handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeClose<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) {
    run(&mut env, (), |_env| match unregister(ptr) {
        Some(handle) => handle.close(),
        None => Ok(()),
    });
}

// ---------------------------------------------------------------------------------------------
// Read / preview

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeBalance<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jlong {
    run(&mut env, 0, |_env| resolve(ptr)?.balance())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeEmulateSend<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    recipient: JString<'local>,
    amount: jlong,
    comment: JByteArray<'local>,
    encrypted: jboolean,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let recipient = required_string(env, &recipient)?;
        let comment = optional_bytes(env, &comment)?;
        let info = handle
            .emulate_send(&recipient, amount, comment.as_deref().map(Vec::as_slice), encrypted != JNI_FALSE)
            .map_err(|error| fallback_state(error, "Could not preview transfer"))?;
        Ok(transaction_object(env, &info)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeEmulateSendNFT<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    recipient: JString<'local>,
    nft_address: JString<'local>,
    comment: JByteArray<'local>,
    operation_id: JString<'local>,
    attached: jlong,
    forward: jlong,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let recipient = required_string(env, &recipient)?;
        let nft_address = required_string(env, &nft_address)?;
        let comment = optional_bytes(env, &comment)?;
        let operation_id = required_string(env, &operation_id)?;
        let info = handle
            .emulate_send_nft(
                &recipient,
                &nft_address,
                comment.as_deref().map(Vec::as_slice),
                &operation_id,
                attached,
                forward,
            )
            .map_err(|error| fallback_state(error, "Could not preview NFT transfer"))?;
        Ok(transaction_object(env, &info)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeEmulateRotateKey<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    address: JString<'local>,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let address = required_string(env, &address)?;
        let info = handle
            .emulate_rotate_key(&address)
            .map_err(|error| fallback_state(error, "Could not emulate key rotation"))?;
        Ok(transaction_object(env, &info)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativePreviewTonConnect<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    messages: JObjectArray<'local>,
    valid_until: jlong,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let messages = string_array(env, &messages)?;
        let info = handle
            .preview_ton_connect(&messages, valid_until)
            .map_err(|error| fallback_state(error, "Could not preview TON Connect transaction"))?;
        Ok(transaction_object(env, &info)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativePreviewSignMessage<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    messages: JObjectArray<'local>,
    valid_until: jlong,
) {
    run(&mut env, (), |env| {
        let handle = resolve(ptr)?;
        let messages = string_array(env, &messages)?;
        handle
            .preview_sign_message(&messages, valid_until)
            .map_err(|error| fallback_state(error, "Could not preview message signing"))
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeResolvePending<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let resolution = handle
            .resolve_pending()
            .map_err(|error| fallback_state(error, "Could not resolve wallet send"))?;
        let operation_id = new_java_string(env, resolution.operation_id.as_deref())?;
        let hash = new_java_string(env, resolution.transaction_hash.as_deref())?;
        let error = new_java_string(env, resolution.error.as_deref())?;
        let object = env.new_object(
            SEND_RESOLUTION_CLASS,
            SEND_RESOLUTION_SIGNATURE,
            &[
                JValue::Object(&operation_id),
                JValue::Int(resolution.phase),
                JValue::Object(&hash),
                JValue::Object(&error),
                JValue::Long(resolution.retry_after_ms),
            ],
        )?;
        Ok(object.into_raw())
    })
}

/// Keeps argument errors and the engine's own text; replaces an empty state message.
fn fallback_state(error: NativeError, fallback: &str) -> NativeError {
    match error {
        NativeError::State(message) if message.is_empty() => state(fallback),
        other => other,
    }
}

// ---------------------------------------------------------------------------------------------
// Signing

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativePrepareSend<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    recipient: JString<'local>,
    amount: jlong,
    comment: JByteArray<'local>,
    recipient_public_key: JByteArray<'local>,
    relayer_address: JString<'local>,
    operation_id: JString<'local>,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let phrase = phrase_bytes(env, &phrase)?;
        let recipient = optional_string(env, &recipient)?
            .ok_or_else(|| argument("Valid destination address is required"))?;
        let comment = optional_bytes(env, &comment)?;
        let recipient_public_key = optional_bytes(env, &recipient_public_key)?;
        let relayer_address = optional_string(env, &relayer_address)?;
        let operation_id = required_string(env, &operation_id)?;
        let prepared = handle
            .prepare_send(
                &phrase,
                &recipient,
                amount,
                comment.as_deref().map(Vec::as_slice),
                recipient_public_key.as_deref().map(Vec::as_slice),
                relayer_address.as_deref(),
                &operation_id,
            )
            .map_err(|error| fallback_state(error, "Could not prepare transfer"))?;
        Ok(prepared_send_object(env, &prepared)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativePrepareSendNFT<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    recipient: JString<'local>,
    nft_address: JString<'local>,
    comment: JByteArray<'local>,
    operation_id: JString<'local>,
    attached: jlong,
    forward: jlong,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let phrase = phrase_bytes(env, &phrase)?;
        let recipient = required_string(env, &recipient)?;
        let nft_address = required_string(env, &nft_address)?;
        let comment = optional_bytes(env, &comment)?;
        let operation_id = required_string(env, &operation_id)?;
        let prepared = handle
            .prepare_send_nft(
                &phrase,
                &recipient,
                &nft_address,
                comment.as_deref().map(Vec::as_slice),
                &operation_id,
                attached,
                forward,
            )
            .map_err(|error| fallback_state(error, "Could not prepare NFT transfer"))?;
        Ok(prepared_send_object(env, &prepared)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativePrepareTonConnectTransfer<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    messages: JObjectArray<'local>,
    valid_until: jlong,
    operation_id: JString<'local>,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let phrase = phrase_bytes(env, &phrase)?;
        let messages = string_array(env, &messages)?;
        let operation_id = required_string(env, &operation_id)?;
        let prepared = handle
            .prepare_ton_connect_transfer(&phrase, &messages, valid_until, &operation_id)
            .map_err(|error| fallback_state(error, "Could not prepare TON Connect transaction"))?;
        Ok(prepared_send_object(env, &prepared)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeSignMessage<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    messages: JObjectArray<'local>,
    valid_until: jlong,
    operation_id: JString<'local>,
) -> jstring {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let phrase = phrase_bytes(env, &phrase)?;
        let messages = string_array(env, &messages)?;
        let operation_id = required_string(env, &operation_id)?;
        let boc = handle
            .sign_message(&phrase, &messages, valid_until, &operation_id)
            .map_err(|error| fallback_state(error, "Could not sign internal message"))?;
        Ok(env.new_string(boc)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeDecryptComment<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    sender: JString<'local>,
    body: JString<'local>,
) -> jbyteArray {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let missing = || argument("Recovery phrase, sender and message body are required");
        let phrase = optional_bytes(env, &phrase)?.filter(|bytes| !bytes.is_empty()).ok_or_else(missing)?;
        let sender = optional_string(env, &sender)?.ok_or_else(missing)?;
        let body = optional_string(env, &body)?.ok_or_else(missing)?;
        let comment = handle
            .decrypt_comment(&phrase, &sender, &body)
            .map_err(|error| fallback_state(error, "Could not decrypt transaction comment"))?;
        byte_array(env, &comment)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativePrepareRotateKey<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    relayer_address: JString<'local>,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        let phrase = phrase_bytes(env, &phrase)?;
        let relayer_address = optional_string(env, &relayer_address)?;
        let prepared = handle
            .prepare_rotate_key(&phrase, relayer_address.as_deref())
            .map_err(|error| fallback_state(error, "Could not prepare key rotation"))?;
        Ok(prepared_rotation_object(env, &prepared)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeSend<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    recipient: JString<'local>,
    amount: jlong,
    comment: JByteArray<'local>,
    recipient_public_key: JByteArray<'local>,
    operation_id: JString<'local>,
    callbacks: JObject<'local>,
) -> jobject {
    run(&mut env, std::ptr::null_mut(), |env| {
        let handle = resolve(ptr)?;
        if callbacks.is_null() {
            return Err(argument("Recovery phrase and callbacks are required"));
        }
        let phrase = optional_bytes(env, &phrase)?
            .filter(|bytes| !bytes.is_empty())
            .ok_or_else(|| argument("Recovery phrase and callbacks are required"))?;
        let recipient = required_string(env, &recipient)?;
        let comment = optional_bytes(env, &comment)?;
        let recipient_public_key = optional_bytes(env, &recipient_public_key)?;
        let operation_id = required_string(env, &operation_id)?;
        let vm = env.get_java_vm()?;
        let callbacks = env.new_global_ref(&callbacks)?;
        let mut on_state = |send_state: &SendState| report_state(&vm, &callbacks, send_state);
        let info = handle
            .send(
                &phrase,
                &recipient,
                amount,
                comment.as_deref().map(Vec::as_slice),
                recipient_public_key.as_deref().map(Vec::as_slice),
                &operation_id,
                &mut on_state,
            )
            .map_err(|error| fallback_state(error, "Could not send transfer"))?;
        Ok(transaction_object(env, &info)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_telegram_ui_Wallet_WalletEngine2_nativeRotateKey<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    ptr: jlong,
    phrase: JByteArray<'local>,
    operation_id: JString<'local>,
    callbacks: JObject<'local>,
) {
    run(&mut env, (), |env| {
        let handle = resolve(ptr)?;
        if callbacks.is_null() {
            return Err(argument("Recovery phrase and callbacks are required"));
        }
        let phrase = optional_bytes(env, &phrase)?
            .filter(|bytes| !bytes.is_empty())
            .ok_or_else(|| argument("Recovery phrase and callbacks are required"))?;
        let operation_id = required_string(env, &operation_id)?;
        let replacement = env.get_method_id(ROTATION_CALLBACKS_CLASS, "replacement", ROTATION_REPLACEMENT_SIGNATURE)?;
        let vm = env.get_java_vm()?;
        let callbacks = env.new_global_ref(&callbacks)?;
        let mut on_state = |send_state: &SendState| report_state(&vm, &callbacks, send_state);
        let mut on_replacement = |new_phrase: &[u8], new_public_key: &[u8]| -> NativeResult<()> {
            with_attached_env(&vm, |env| -> NativeResult<()> {
                let phrase_array = env.byte_array_from_slice(new_phrase)?;
                let key_array = env.byte_array_from_slice(new_public_key)?;
                let arguments = [
                    jvalue { l: phrase_array.as_raw() },
                    jvalue { l: key_array.as_raw() },
                ];
                // SAFETY: `replacement` was resolved on RotationCallbacks with the
                // `([B[B)V` signature and both arguments are live `byte[]` references.
                let result = unsafe {
                    env.call_method_unchecked(
                        callbacks.as_obj(),
                        replacement,
                        ReturnType::Primitive(Primitive::Void),
                        &arguments,
                    )
                };
                // `replacement` zero-fills the phrase array itself (also on failure).
                result?;
                Ok(())
            })
            .unwrap_or_else(|| Err(state("Could not attach wallet callback thread")))
        };
        handle
            .rotate_key(&phrase, &operation_id, &mut on_replacement, &mut on_state)
            .map_err(|error| fallback_state(error, "Could not rotate wallet key"))
    });
}

#[cfg(test)]
mod tests;
