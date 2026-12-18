use std::collections::HashMap;
use std::fs::{File, OpenOptions};
use std::io::{Read, Write};
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

use reqwest::blocking::{Client, Response};
use reqwest::header::{RANGE, REFERER};
use reqwest::StatusCode;

pub struct DlHandle {
    resp: Response,
    file: File,
    total: u64,
    written: u64,
}

static HANDLES: OnceLock<Mutex<HashMap<i64, DlHandle>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn handles() -> &'static Mutex<HashMap<i64, DlHandle>> {
    HANDLES.get_or_init(|| Mutex::new(HashMap::new()))
}

fn build_client(ua: &str) -> Result<Client, String> {
    Client::builder()
        .user_agent(ua)
        .connect_timeout(Duration::from_secs(20))
        .build()
        .map_err(|e| e.to_string())
}

/// Rangkai pesan error reqwest beserta rantai penyebabnya (TLS, DNS, dsb).
pub fn reqwest_error(e: reqwest::Error) -> String {
    let mut message = e.to_string();
    let mut source: Option<&dyn std::error::Error> = std::error::Error::source(&e);
    while let Some(cause) = source {
        message.push_str(" <- ");
        message.push_str(&cause.to_string());
        source = cause.source();
    }
    message
}

pub fn create(url: &str, path: &str, ua: &str, referer: &str) -> Result<i64, String> {
    let client = build_client(ua)?;
    let existing = std::fs::metadata(path).map(|m| m.len()).unwrap_or(0);
    let mut req = client.get(url);
    if existing > 0 {
        req = req.header(RANGE, format!("bytes={}-", existing));
    }
    if !referer.is_empty() {
        req = req.header(REFERER, referer);
    }
    let resp = req.send().map_err(crate::download::reqwest_error)?;
    if !resp.status().is_success() {
        return Err(format!("HTTP {}", resp.status()));
    }
    let partial = resp.status() == StatusCode::PARTIAL_CONTENT && existing > 0;
    let offset = if partial { existing } else { 0 };
    let file = if partial {
        OpenOptions::new()
            .append(true)
            .open(path)
            .map_err(|e| e.to_string())?
    } else {
        File::create(path).map_err(|e| e.to_string())?
    };
    let total = resp.content_length().unwrap_or(0) + offset;
    let id = NEXT_ID.fetch_add(1, Ordering::SeqCst);
    handles().lock().unwrap().insert(
        id,
        DlHandle {
            resp,
            file,
            total,
            written: offset,
        },
    );
    Ok(id)
}

/// Baca maksimal `max_bytes` lalu tulis ke file. 0 = selesai, -1 = error.
pub fn next(handle: i64, max_bytes: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    let Some(h) = map.get_mut(&handle) else {
        return -1;
    };
    let cap = max_bytes.clamp(16 * 1024, 4 * 1024 * 1024) as usize;
    let mut buf = vec![0u8; cap];
    match h.resp.read(&mut buf) {
        Ok(0) => 0,
        Ok(n) => {
            if h.file.write_all(&buf[..n]).is_err() {
                return -1;
            }
            h.written += n as u64;
            n as i64
        }
        Err(_) => -1,
    }
}

pub fn total(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    map.get(&handle).map(|h| h.total as i64).unwrap_or(-1)
}

pub fn close(handle: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    match map.remove(&handle) {
        Some(h) => h.written as i64,
        None => -1,
    }
}

pub fn written(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    map.get(&handle).map(|h| h.written as i64).unwrap_or(-1)
}
