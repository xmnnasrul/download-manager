mod adblock;
mod download;
mod hls;
#[cfg(test)]
mod test_util;

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Mutex, OnceLock};

use jni::objects::{JClass, JObject, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::JNIEnv;

fn get_string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s)
        .map(|v| v.into())
        .unwrap_or_default()
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|v| v.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn last_error() -> &'static Mutex<String> {
    static LAST_ERROR: OnceLock<Mutex<String>> = OnceLock::new();
    LAST_ERROR.get_or_init(|| Mutex::new(String::new()))
}

fn store_error(message: String) -> i64 {
    if let Ok(mut slot) = last_error().lock() {
        *slot = message;
    }
    -1
}

fn guarded<T>(fallback: T, f: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(fallback)
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeInit(
    env: JNIEnv,
    _class: JClass,
    context: JObject,
) {
    guarded((), || {
        // Inisialisasi rustls-platform-verifier (dipakai reqwest) dengan context Android,
        // supaya TLS memakai certificate store sistem. Bridge pakai jni 0.22 karena
        // versi itu yang dipakai crate verifier-nya.
        #[cfg(target_os = "android")]
        {
            let raw_env = env.get_native_interface();
            let raw_context = context.as_raw();
            let mut unowned = unsafe {
                jni22::EnvUnowned::from_raw(raw_env as *mut jni22::sys::JNIEnv)
            };
            let outcome = unowned.with_env(|env22| -> Result<(), jni22::errors::Error> {
                let context22 = unsafe { jni22::objects::JObject::from_raw(env22, raw_context) };
                match rustls_platform_verifier::android::init_with_env(env22, context22) {
                    Ok(()) => Ok(()),
                    Err(err) => {
                        // Simpan juga ke nativeLastError() biar kegagalan init nggak
                        // hilang diam-diam dan muncul sebagai error membingungkan nanti.
                        if let Ok(mut slot) = last_error().lock() {
                            *slot = format!("Init TLS gagal: {err}");
                        }
                        Err(err)
                    }
                }
            });
            outcome.resolve::<jni22::errors::LogErrorAndDefault>();
        }
        #[cfg(not(target_os = "android"))]
        {
            let _ = (&env, &context);
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeLastError(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let message = last_error()
        .lock()
        .map(|m| m.clone())
        .unwrap_or_default();
    to_jstring(&mut env, &message)
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeSetFilters(
    mut env: JNIEnv,
    _class: JClass,
    rules: JString,
) -> jint {
    guarded(0, || {
        let text = get_string(&mut env, &rules);
        adblock::set_rules(&text)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeCheckAd(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    source: JString,
    resource_type: JString,
) -> jboolean {
    guarded(0u8, || {
        let url = get_string(&mut env, &url);
        let source = get_string(&mut env, &source);
        let rtype = get_string(&mut env, &resource_type);
        if adblock::check(&url, &source, &rtype) {
            1
        } else {
            0
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeCosmeticCss(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let url = get_string(&mut env, &url);
        let css = adblock::cosmetic_css(&url);
        to_jstring(&mut env, &css)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeCosmeticScript(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let url = get_string(&mut env, &url);
        let js = adblock::cosmetic_script(&url);
        to_jstring(&mut env, &js)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeCosmeticGeneric(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    classes: JString,
    ids: JString,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let url = get_string(&mut env, &url);
        let classes_raw = get_string(&mut env, &classes);
        let ids_raw = get_string(&mut env, &ids);
        let classes: Vec<String> = classes_raw
            .split('\n')
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .take(500)
            .map(str::to_string)
            .collect();
        let ids: Vec<String> = ids_raw
            .split('\n')
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .take(500)
            .map(str::to_string)
            .collect();
        let css = adblock::cosmetic_generic(&url, &classes, &ids);
        to_jstring(&mut env, &css)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeDownloadCreate(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    path: JString,
    user_agent: JString,
    referer: JString,
) -> jlong {
    guarded(-1i64, || {
        let url = get_string(&mut env, &url);
        let path = get_string(&mut env, &path);
        let ua = get_string(&mut env, &user_agent);
        let referer = get_string(&mut env, &referer);
        download::create(&url, &path, &ua, &referer).unwrap_or_else(|e| store_error(e))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeDownloadNext(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    max_bytes: jlong,
) -> jlong {
    guarded(-1i64, || download::next(handle, max_bytes))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeDownloadTotal(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || download::total(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeDownloadWritten(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || download::written(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeDownloadClose(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || download::close(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeSetSpeedLimit(
    _env: JNIEnv,
    _class: JClass,
    bytes_per_sec: jlong,
) {
    guarded((), || download::set_speed_limit(bytes_per_sec.max(0) as u64))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsCreate(
    mut env: JNIEnv,
    _class: JClass,
    playlist_url: JString,
    out_path: JString,
    user_agent: JString,
    referer: JString,
) -> jlong {
    guarded(-1i64, || {
        let url = get_string(&mut env, &playlist_url);
        let path = get_string(&mut env, &out_path);
        let ua = get_string(&mut env, &user_agent);
        let referer = get_string(&mut env, &referer);
        hls::create(&url, &path, &ua, &referer).unwrap_or_else(|e| store_error(e))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsNext(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || hls::next(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsSegments(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || hls::segments(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsDone(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || hls::done(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsProgress(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || hls::progress(handle))
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsMediaType(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let media_type = hls::media_type(handle);
        to_jstring(&mut env, media_type)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_down_app_core_RustCore_nativeHlsClose(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    guarded(-1i64, || hls::close(handle))
}
