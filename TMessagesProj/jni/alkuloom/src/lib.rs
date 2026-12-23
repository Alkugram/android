//! AlkuGram's Android host for loom-rs: the engine plus the JNI glue in loom_jni.c.
//!
//! The glue registers its methods from JNI_OnLoad, so nothing but JNI_OnLoad has to be exported from the library.

pub use loom_engine;

use std::ffi::c_void;

unsafe extern "C" {
    fn alkuloom_onload(vm: *mut c_void) -> i32;
}

#[unsafe(no_mangle)]
pub extern "system" fn JNI_OnLoad(vm: *mut c_void, _reserved: *mut c_void) -> i32 {
    unsafe { alkuloom_onload(vm) }
}
