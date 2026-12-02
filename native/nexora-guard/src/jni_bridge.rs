//! JNI entry points for `com.ghostnexora.vpn.security.NexoraGuard`.
//!
//! Every function converts Java inputs, calls the core API and wipes the
//! temporary copies. Results that can fail are returned as a byte array whose
//! first byte is a status code (0 = success, otherwise a `GuardError`).

use crate::{inspect, open, seal, GuardError};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jbyteArray, jint};
use jni::JNIEnv;
use zeroize::Zeroizing;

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
) -> jbyteArray {
    let Some(plaintext) = read_bytes(&mut env, &input) else {
        return status_result(&mut env, Err(GuardError::InvalidInput));
    };
    let password = read_bytes(&mut env, &password);
    let device = read_string(&mut env, &device_id);
    let sealed = seal(plaintext.as_slice(), password.as_deref().map(Vec::as_slice), device.as_deref());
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
) -> jbyteArray {
    let Some(data) = read_bytes(&mut env, &input) else {
        return status_result(&mut env, Err(GuardError::Format));
    };
    let password = read_bytes(&mut env, &password);
    let device = read_string(&mut env, &device_id);
    match open(data.as_slice(), password.as_deref().map(Vec::as_slice), device.as_deref()) {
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
