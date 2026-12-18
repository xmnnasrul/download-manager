use std::collections::HashMap;
use std::fs::File;
use std::io::Write;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

use aes::cipher::{block_padding::Pkcs7, BlockDecryptMut, KeyIvInit};
use reqwest::blocking::Client;
use url::Url;

type Aes128CbcDec = cbc::Decryptor<aes::Aes128>;

#[derive(Clone)]
struct Key {
    uri: String,
    iv: Option<[u8; 16]>,
}

#[derive(Clone)]
struct Segment {
    url: String,
    key: Option<Key>,
    seq: u64,
}

pub struct HlsHandle {
    client: Client,
    segments: Vec<Segment>,
    idx: usize,
    out: File,
    written: u64,
    key_cache: HashMap<String, Vec<u8>>,
    is_fmp4: bool,
}

static HANDLES: OnceLock<Mutex<HashMap<i64, HlsHandle>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn handles() -> &'static Mutex<HashMap<i64, HlsHandle>> {
    HANDLES.get_or_init(|| Mutex::new(HashMap::new()))
}

fn fetch_bytes(client: &Client, url: &str) -> Result<Vec<u8>, String> {
    let resp = client
        .get(url)
        .send()
        .map_err(crate::download::reqwest_error)?;
    if !resp.status().is_success() {
        return Err(format!("HTTP {}", resp.status()));
    }
    Ok(resp.bytes().map_err(|e| e.to_string())?.to_vec())
}

fn fetch_text(client: &Client, url: &str) -> Result<String, String> {
    let bytes = fetch_bytes(client, url)?;
    Ok(String::from_utf8_lossy(&bytes).to_string())
}

fn resolve(base: &Url, rel: &str) -> String {
    base.join(rel)
        .map(|u| u.to_string())
        .unwrap_or_else(|_| rel.to_string())
}

/// Ambil nilai atribut dari baris playlist, mis. URI="x.mp4" atau BANDWIDTH=800000.
fn attr(s: &str, name: &str) -> Option<String> {
    let mut rest = s;
    loop {
        let eq = rest.find('=')?;
        let key_raw = &rest[..eq];
        let key = key_raw.rsplit(':').next().unwrap_or(key_raw).trim();
        let after = &rest[eq + 1..];
        let (value, next) = if let Some(stripped) = after.strip_prefix('"') {
            let end = stripped.find('"')?;
            (stripped[..end].to_string(), &stripped[end + 1..])
        } else {
            match after.find(',') {
                Some(c) => (after[..c].to_string(), &after[c..]),
                None => (after.to_string(), ""),
            }
        };
        if key.eq_ignore_ascii_case(name) {
            return Some(value);
        }
        if next.is_empty() {
            return None;
        }
        rest = next.trim_start_matches(',');
        if rest.is_empty() {
            return None;
        }
    }
}

fn parse_iv(s: &str) -> Option<[u8; 16]> {
    let hex = s.trim().trim_start_matches("0x").trim_start_matches("0X");
    if hex.len() != 32 {
        return None;
    }
    let mut out = [0u8; 16];
    for i in 0..16 {
        out[i] = u8::from_str_radix(&hex[i * 2..i * 2 + 2], 16).ok()?;
    }
    Some(out)
}

fn seq_iv(seq: u64) -> [u8; 16] {
    let mut iv = [0u8; 16];
    iv[8..].copy_from_slice(&seq.to_be_bytes());
    iv
}

fn decrypt(data: &[u8], key: &[u8], iv: [u8; 16]) -> Result<Vec<u8>, String> {
    let mut buf = data.to_vec();
    let dec = Aes128CbcDec::new_from_slices(key, &iv).map_err(|e| e.to_string())?;
    let pt = dec
        .decrypt_padded_mut::<Pkcs7>(&mut buf)
        .map_err(|e| e.to_string())?;
    Ok(pt.to_vec())
}

struct Playlist {
    segments: Vec<Segment>,
    map_url: Option<String>,
    map_key: Option<Key>,
}

fn parse(text: &str, base: &Url) -> Playlist {
    let mut segments = Vec::new();
    let mut current_key: Option<Key> = None;
    let mut map_url: Option<String> = None;
    let mut map_key: Option<Key> = None;
    let mut media_sequence = 0u64;

    for line in text.lines() {
        let line = line.trim();
        if let Some(v) = line.strip_prefix("#EXT-X-MEDIA-SEQUENCE:") {
            media_sequence = v.trim().parse().unwrap_or(0);
        } else if let Some(v) = line.strip_prefix("#EXT-X-MAP:") {
            if let Some(uri) = attr(v, "URI") {
                map_url = Some(resolve(base, &uri));
                map_key = current_key.clone();
            }
        } else if let Some(v) = line.strip_prefix("#EXT-X-KEY:") {
            let method = attr(v, "METHOD").unwrap_or_default();
            if method.eq_ignore_ascii_case("NONE") {
                current_key = None;
            } else if method.eq_ignore_ascii_case("AES-128") {
                if let Some(uri) = attr(v, "URI") {
                    let iv = attr(v, "IV").and_then(|s| parse_iv(&s));
                    current_key = Some(Key {
                        uri: resolve(base, &uri),
                        iv,
                    });
                }
            }
        } else if !line.is_empty() && !line.starts_with('#') {
            let seq = media_sequence + segments.len() as u64;
            segments.push(Segment {
                url: resolve(base, line),
                key: current_key.clone(),
                seq,
            });
        }
    }
    Playlist {
        segments,
        map_url,
        map_key,
    }
}

fn pick_variant(text: &str, base: &Url) -> Option<String> {
    let mut best: Option<(u64, String)> = None;
    let mut lines = text.lines();
    while let Some(line) = lines.next() {
        if let Some(rest) = line.trim().strip_prefix("#EXT-X-STREAM-INF:") {
            let bw = attr(rest, "BANDWIDTH")
                .and_then(|v| v.parse::<u64>().ok())
                .unwrap_or(0);
            for l in lines.by_ref() {
                let l = l.trim();
                if l.is_empty() || l.starts_with('#') {
                    continue;
                }
                let url = resolve(base, l);
                if best.as_ref().map(|(b, _)| bw > *b).unwrap_or(true) {
                    best = Some((bw, url));
                }
                break;
            }
        }
    }
    best.map(|(_, u)| u)
}

pub fn create(playlist_url: &str, out_path: &str, ua: &str, referer: &str) -> Result<i64, String> {
    let mut builder = Client::builder()
        .user_agent(ua)
        .connect_timeout(Duration::from_secs(20));
    if !referer.is_empty() {
        let mut headers = reqwest::header::HeaderMap::new();
        if let Ok(v) = reqwest::header::HeaderValue::from_str(referer) {
            headers.insert(reqwest::header::REFERER, v);
        }
        builder = builder.default_headers(headers);
    }
    let client = builder.build().map_err(|e| e.to_string())?;

    let mut text = fetch_text(&client, playlist_url)?;
    let mut base = Url::parse(playlist_url).map_err(|e| e.to_string())?;
    if text.contains("#EXT-X-STREAM-INF") {
        if let Some(variant) = pick_variant(&text, &base) {
            text = fetch_text(&client, &variant)?;
            base = Url::parse(&variant).map_err(|e| e.to_string())?;
        }
    }
    let playlist = parse(&text, &base);
    if playlist.segments.is_empty() {
        return Err("Playlist kosong".into());
    }

    let mut out = File::create(out_path).map_err(|e| e.to_string())?;
    let mut written = 0u64;
    let mut key_cache = HashMap::new();
    let is_fmp4 = playlist.map_url.is_some();

    if let Some(map) = &playlist.map_url {
        let mut data = fetch_bytes(&client, map)?;
        if let Some(key) = &playlist.map_key {
            let key_bytes = fetch_bytes(&client, &key.uri)?;
            if key_bytes.len() == 16 {
                let iv = key.iv.unwrap_or([0u8; 16]);
                if let Ok(pt) = decrypt(&data, &key_bytes, iv) {
                    data = pt;
                }
            }
            key_cache.insert(key.uri.clone(), key_bytes);
        }
        out.write_all(&data).map_err(|e| e.to_string())?;
        written += data.len() as u64;
    }

    let id = NEXT_ID.fetch_add(1, Ordering::SeqCst);
    handles().lock().unwrap().insert(
        id,
        HlsHandle {
            client,
            segments: playlist.segments,
            idx: 0,
            out,
            written,
            key_cache,
            is_fmp4,
        },
    );
    Ok(id)
}

/// "mp4" untuk fMP4 (ada EXT-X-MAP), "ts" untuk MPEG-TS.
pub fn media_type(handle: i64) -> &'static str {
    let map = handles().lock().unwrap();
    match map.get(&handle) {
        Some(h) if h.is_fmp4 => "mp4",
        _ => "ts",
    }
}

/// Unduh satu segmen. Return byte yang ditulis, 0 kalau selesai, -1 kalau error.
pub fn next(handle: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    let Some(h) = map.get_mut(&handle) else {
        return -1;
    };
    if h.idx >= h.segments.len() {
        return 0;
    }
    let (seg_url, seg_key, seg_seq) = {
        let s = &h.segments[h.idx];
        (s.url.clone(), s.key.clone(), s.seq)
    };
    let mut data = match fetch_bytes(&h.client, &seg_url) {
        Ok(d) => d,
        Err(_) => return -1,
    };
    if let Some(key) = seg_key {
        let key_bytes = if let Some(k) = h.key_cache.get(&key.uri) {
            k.clone()
        } else {
            match fetch_bytes(&h.client, &key.uri) {
                Ok(k) => {
                    h.key_cache.insert(key.uri.clone(), k.clone());
                    k
                }
                Err(_) => return -1,
            }
        };
        if key_bytes.len() != 16 {
            return -1;
        }
        let iv = key.iv.unwrap_or_else(|| seq_iv(seg_seq));
        data = match decrypt(&data, &key_bytes, iv) {
            Ok(d) => d,
            Err(_) => return -1,
        };
    }
    if h.out.write_all(&data).is_err() {
        return -1;
    }
    h.written += data.len() as u64;
    h.idx += 1;
    data.len() as i64
}

pub fn segments(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    map.get(&handle).map(|h| h.segments.len() as i64).unwrap_or(-1)
}

pub fn done(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    map.get(&handle).map(|h| h.idx as i64).unwrap_or(-1)
}

pub fn progress(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    map.get(&handle).map(|h| h.written as i64).unwrap_or(-1)
}

pub fn close(handle: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    match map.remove(&handle) {
        Some(h) => h.written as i64,
        None => -1,
    }
}
