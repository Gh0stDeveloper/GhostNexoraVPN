//! JNI entry points for `com.ghostnexora.vpn.security.NexoraGuard`.
//!
//! Every function converts Java inputs, calls the core API and wipes the
//! temporary copies. Results that can fail are returned as a byte array whose
//! first byte is a status code (0 = success, otherwise a `GuardError`).

use crate::{guard, inspect, open, seal, GuardError};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jbyteArray, jint, jlong, JNI_VERSION_1_6};
use jni::sys::jint as raw_jint;
use jni::JavaVM;
use jni::JNIEnv;
use std::ffi::c_void;
use zeroize::Zeroizing;

/// Runs when the library is loaded: installs the panic hook that hides every
/// panic message behind zeros before anything else can call into the library.
#[no_mangle]
#[allow(non_snake_case)]
pub extern "system" fn JNI_OnLoad(_vm: JavaVM, _reserved: *mut c_void) -> raw_jint {
    guard::install_panic_hook();
    JNI_VERSION_1_6
}

/// Bitmask of the detected tamper signals (debugger, root, emulator); 0 is clean.
#[no_mangle]
pub extern "system" fn Java_com_ghostnexora_vpn_security_NexoraGuard_nativeGuardStatus<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jint {
    guard::status() as jint
}

fn read_bytes(env: &mut JNIEnv, array: &JByteArray) -> Option<Zeroizing<Vec<u8>>> {
    if array.is_null() {
        return None;
    }
    env.convert_byte_array(array).ok().map(Zeroizing::new)
}

fn read_string(env: &mut JNIEnv, value: &JString) -> Option<String> {
    if value.is_null() {
        return None;
    }
    env.get_string(value).ok().map(Into::into)
}

fn status_result(env: &mut JNIEnv, result: Result<&[u8], GuardError>) -> jbyteArray {
    let mut buffer = Zeroizing::new(Vec::new());
    match result {
        Ok(bytes) => {
            buffer.reserve(bytes.len() + 1);
            buffer.push(0);
            buffer.extend_from_slice(bytes);
        }
        Err(error) => buffer.push(error as u8),
    }
    env.byte_array_from_slice(&buffer)
        .map(|array| array.into_raw())
        .unwrap_or(core::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_ghostnexora_vpn_security_NexoraGuard_nativeSeal<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JByteArray<'local>,
    password: JByteArray<'local>,
    device_id: JString<'local>,
    expires_at: jlong,
) -> jbyteArray {
    let Some(plaintext) = read_bytes(&mut env, &input) else {
        return status_result(&mut env, Err(GuardError::InvalidInput));
    };
    let password = read_bytes(&mut env, &password);
    let device = read_string(&mut env, &device_id);
    let expiry = if expires_at > 0 { Some(expires_at as u64) } else { None };
    let sealed = seal(plaintext.as_slice(), password.as_deref().map(Vec::as_slice), device.as_deref(), expiry);
    match sealed {
        Ok(bytes) => status_result(&mut env, Ok(&bytes)),
        Err(error) => status_result(&mut env, Err(error)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ghostnexora_vpn_security_NexoraGuard_nativeOpen<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JByteArray<'local>,
    password: JByteArray<'local>,
    device_id: JString<'local>,
    now: jlong,
) -> jbyteArray {
    let Some(data) = read_bytes(&mut env, &input) else {
        return status_result(&mut env, Err(GuardError::Format));
    };
    let password = read_bytes(&mut env, &password);
    let device = read_string(&mut env, &device_id);
    let now = if now > 0 { now as u64 } else { 0 };
    match open(data.as_slice(), password.as_deref().map(Vec::as_slice), device.as_deref(), now) {
        Ok(plaintext) => status_result(&mut env, Ok(plaintext.as_slice())),
        Err(error) => status_result(&mut env, Err(error)),
    }
}

/// Returns the header flags of an NXT1 file, or -1 when it is not one.
#[no_mangle]
pub extern "system" fn Java_com_ghostnexora_vpn_security_NexoraGuard_nativeInspect<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JByteArray<'local>,
) -> jint {
    let Some(data) = read_bytes(&mut env, &input) else {
        return -1;
    };
    inspect(data.as_slice()).map(|header| jint::from(header.flags)).unwrap_or(-1)
}

/// Returns the expiry of an NXT1 file in Unix seconds, 0 when it has none and
/// -1 when it is not an NXT1 file.
#[no_mangle]
pub extern "system" fn Java_com_ghostnexora_vpn_security_NexoraGuard_nativeExpiry<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JByteArray<'local>,
) -> jlong {
    let Some(data) = read_bytes(&mut env, &input) else {
        return -1;
    };
    match inspect(data.as_slice()) {
        Ok(header) => header.expires_at.map_or(0, |value| value.min(i64::MAX as u64) as jlong),
        Err(_) => -1,
    }
}
