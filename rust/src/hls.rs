use std::collections::HashMap;
use std::fs::{File, OpenOptions};
use std::io::Write;
use std::path::PathBuf;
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
    playlist_url: String,
    progress_file: PathBuf,
}

static HANDLES: OnceLock<Mutex<HashMap<i64, HlsHandle>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn handles() -> &'static Mutex<HashMap<i64, HlsHandle>> {
    HANDLES.get_or_init(|| Mutex::new(HashMap::new()))
}

fn fetch_bytes(client: &Client, url: &str) -> Result<Vec<u8>, String> {
    let resp = client
        .get(url)
        .timeout(Duration::from_secs(120))
        .send()
        .map_err(crate::download::reqwest_error)?;
    if !resp.status().is_success() {
        return Err(format!("HTTP {}", resp.status()));
    }
    Ok(resp.bytes().map_err(|e| e.to_string())?.to_vec())
}

/// Fetch dengan retry dan backoff eksponensial buat gangguan jaringan sesaat.
fn fetch_bytes_retry(client: &Client, url: &str) -> Result<Vec<u8>, String> {
    let mut last = String::new();
    for attempt in 0..3u32 {
        match fetch_bytes(client, url) {
            Ok(data) => return Ok(data),
            Err(e) => {
                last = e;
                if attempt < 2 {
                    std::thread::sleep(Duration::from_millis(500 << attempt));
                }
            }
        }
    }
    Err(last)
}

fn fetch_text(client: &Client, url: &str) -> Result<String, String> {
    let bytes = fetch_bytes_retry(client, url)?;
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

    let progress_file = PathBuf::from(format!("{}.progress", out_path));
    let mut start_idx = 0usize;
    let mut written = 0u64;
    let mut out = if std::path::Path::new(out_path).exists() {
        let saved = std::fs::read_to_string(&progress_file).unwrap_or_default();
        let mut lines = saved.lines();
        let saved_url = lines.next().unwrap_or("");
        let saved_idx: usize = lines.next().and_then(|v| v.parse().ok()).unwrap_or(0);
        if saved_url == playlist_url && saved_idx > 0 && saved_idx < playlist.segments.len() {
            written = std::fs::metadata(out_path).map(|m| m.len()).unwrap_or(0);
            start_idx = saved_idx;
            OpenOptions::new()
                .append(true)
                .open(out_path)
                .map_err(|e| e.to_string())?
        } else {
            let _ = std::fs::remove_file(&progress_file);
            File::create(out_path).map_err(|e| e.to_string())?
        }
    } else {
        File::create(out_path).map_err(|e| e.to_string())?
    };
    let mut key_cache = HashMap::new();
    let is_fmp4 = playlist.map_url.is_some();

    if start_idx == 0 {
        if let Some(map) = &playlist.map_url {
            let mut data = fetch_bytes_retry(&client, map)?;
            if let Some(key) = &playlist.map_key {
                let key_bytes = fetch_bytes_retry(&client, &key.uri)?;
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
    }

    let id = NEXT_ID.fetch_add(1, Ordering::SeqCst);
    handles().lock().unwrap().insert(
        id,
        HlsHandle {
            client,
            segments: playlist.segments,
            idx: start_idx,
            out,
            written,
            key_cache,
            is_fmp4,
            playlist_url: playlist_url.to_string(),
            progress_file,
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

/// Berapa segmen diunduh barengan per panggilan `next`.
const PARALLEL_SEGMENTS: usize = 4;

/// Unduh satu batch segmen secara paralel, lalu tulis berurutan.
/// Return byte yang ditulis, 0 kalau selesai, -1 kalau error.
pub fn next(handle: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    let Some(h) = map.get_mut(&handle) else {
        return -1;
    };
    if h.idx >= h.segments.len() {
        return 0;
    }
    let count = PARALLEL_SEGMENTS.min(h.segments.len() - h.idx);
    let batch: Vec<Segment> = h.segments[h.idx..h.idx + count].to_vec();
    let client = h.client.clone();

    // Fetch paralel dulu, simpan sesuai urutan. Penulisan tetap berurutan
    // supaya hasil gabungannya sama persis dengan playlist.
    let mut fetched: Vec<Result<Vec<u8>, String>> = Vec::with_capacity(count);
    std::thread::scope(|scope| {
        let mut joins = Vec::with_capacity(count);
        for seg in &batch {
            let client = &client;
            joins.push(scope.spawn(move || fetch_bytes_retry(client, &seg.url)));
        }
        for join in joins {
            fetched.push(join.join().unwrap_or_else(|_| Err("thread panic".into())));
        }
    });

    let mut total_written = 0i64;
    for (i, seg) in batch.iter().enumerate() {
        let mut data = match &fetched[i] {
            Ok(d) => d.clone(),
            Err(_) => return -1,
        };
        if let Some(key) = &seg.key {
            let key_bytes = if let Some(k) = h.key_cache.get(&key.uri) {
                k.clone()
            } else {
                match fetch_bytes_retry(&client, &key.uri) {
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
            let iv = key.iv.unwrap_or_else(|| seq_iv(seg.seq));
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
        total_written += data.len() as i64;
        crate::download::throttle(data.len() as u64);
        let _ = std::fs::write(&h.progress_file, format!("{}\n{}", h.playlist_url, h.idx));
    }
    // Minimal 1 biar pemanggil nggak salah kira selesai saat segmen kosong.
    total_written.max(1)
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
        Some(h) => {
            if h.idx >= h.segments.len() {
                let _ = std::fs::remove_file(&h.progress_file);
            }
            h.written as i64
        }
        None => -1,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn base() -> Url {
        Url::parse("https://example.com/path/master.m3u8").unwrap()
    }

    #[test]
    fn parses_media_playlist_with_sequence() {
        let text = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:10\n#EXTINF:4,\nseg0.ts\n#EXTINF:4,\nseg1.ts\n#EXT-X-ENDLIST\n";
        let playlist = parse(text, &base());
        assert_eq!(playlist.segments.len(), 2);
        assert_eq!(playlist.segments[0].url, "https://example.com/path/seg0.ts");
        assert_eq!(playlist.segments[0].seq, 10);
        assert_eq!(playlist.segments[1].seq, 11);
        assert!(playlist.map_url.is_none());
    }

    #[test]
    fn parses_key_map_and_iv() {
        let text = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x000102030405060708090a0b0c0d0e0f\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\nseg0.m4s\n";
        let playlist = parse(text, &base());
        let key = playlist.segments[0].key.as_ref().unwrap();
        assert_eq!(key.uri, "https://example.com/path/key.bin");
        let iv = key.iv.unwrap();
        assert_eq!(iv[0], 0);
        assert_eq!(iv[15], 15);
        assert_eq!(
            playlist.map_url.unwrap(),
            "https://example.com/path/init.mp4"
        );
    }

    #[test]
    fn key_none_resets() {
        let text = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:4,\na.ts\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:4,\nb.ts\n";
        let playlist = parse(text, &base());
        assert!(playlist.segments[0].key.is_some());
        assert!(playlist.segments[1].key.is_none());
    }

    #[test]
    fn parses_attributes_with_commas_in_quotes() {
        let value = r#"METHOD=AES-128,URI="https://x/y?a=1,2",IV=0xAA"#;
        assert_eq!(attr(value, "URI").unwrap(), "https://x/y?a=1,2");
        assert_eq!(attr(value, "METHOD").unwrap(), "AES-128");
        assert_eq!(attr(value, "IV").unwrap(), "0xAA");
        assert_eq!(attr(value, "NOPE"), None);
    }

    #[test]
    fn seq_iv_is_big_endian() {
        let iv = seq_iv(258);
        assert_eq!(&iv[..14], &[0u8; 14]);
        assert_eq!(&iv[14..], &258u16.to_be_bytes());
    }

    #[test]
    fn picks_highest_bandwidth_variant() {
        let text = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=640x360\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\nhigh.m3u8\n";
        assert_eq!(
            pick_variant(text, &base()).unwrap(),
            "https://example.com/path/high.m3u8"
        );
    }

    #[test]
    fn parses_iv_hex() {
        assert_eq!(parse_iv("0x000102030405060708090a0b0c0d0e0f").unwrap()[1], 1);
        assert!(parse_iv("0xZZ").is_none());
    }

    #[test]
    fn parallel_segments_keep_playlist_order() {
        // 10 segmen, masing-masing isinya beda. Batch paralel harus tetap
        // ditulis sesuai urutan playlist.
        let mut playlist = String::from("#EXTM3U\n");
        let mut routes = vec![("/many.m3u8".to_string(), Vec::new())];
        for i in 0..10u8 {
            playlist.push_str(&format!("#EXTINF:1,\ns{i}.ts\n"));
            routes.push((format!("/s{i}.ts"), vec![i; 500 + i as usize]));
        }
        routes[0].1 = playlist.into_bytes();
        let addr = crate::test_util::serve(routes);
        let dir = std::env::temp_dir().join(format!("hls_par_test_{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("out.ts");
        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(format!("{}.progress", path.display()));

        let url = format!("http://{}/many.m3u8", addr);
        let handle = create(&url, path.to_str().unwrap(), "down-test", "").unwrap();
        assert_eq!(segments(handle), 10);
        while next(handle) > 0 {}
        assert_eq!(done(handle), 10);
        close(handle);

        let result = std::fs::read(&path).unwrap();
        let expected: Vec<u8> = (0..10u8)
            .flat_map(|i| std::iter::repeat(i).take(500 + i as usize))
            .collect();
        assert_eq!(result, expected);
    }

    #[test]
    fn hls_resume_does_not_duplicate_segments() {
        let seg = |b: u8| vec![b; 1000];
        let playlist = "#EXTM3U\n#EXTINF:1,\nseg0.ts\n#EXTINF:1,\nseg1.ts\n#EXTINF:1,\nseg2.ts\n";
        let addr = crate::test_util::serve(vec![
            ("/list.m3u8".to_string(), playlist.as_bytes().to_vec()),
            ("/seg0.ts".to_string(), seg(1)),
            ("/seg1.ts".to_string(), seg(2)),
            ("/seg2.ts".to_string(), seg(3)),
        ]);
        let dir = std::env::temp_dir().join(format!("hls_test_{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("out.ts");
        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(format!("{}.progress", path.display()));

        let url = format!("http://{}/list.m3u8", addr);
        // Mulai, selesaikan satu segmen, lalu pause.
        let handle = create(&url, path.to_str().unwrap(), "down-test", "").unwrap();
        assert!(next(handle) > 0);
        close(handle);

        // Lanjut lagi: harus mulai dari segmen kedua, bukan mengulang dari awal.
        let handle = create(&url, path.to_str().unwrap(), "down-test", "").unwrap();
        while next(handle) > 0 {}
        close(handle);

        let result = std::fs::read(&path).unwrap();
        assert_eq!(result.len(), 3000);
        assert_eq!(&result[..1000], &seg(1)[..]);
        assert_eq!(&result[1000..2000], &seg(2)[..]);
        assert_eq!(&result[2000..], &seg(3)[..]);
    }
}
