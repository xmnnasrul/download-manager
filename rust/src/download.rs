use std::collections::HashMap;
use std::fs::{File, OpenOptions};
use std::io::{Read, Write};
use std::os::unix::fs::FileExt;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

use reqwest::blocking::{Client, Response};
use reqwest::header::{CONTENT_RANGE, RANGE, REFERER};
use reqwest::StatusCode;

/// File lebih besar dari ini didownload dengan beberapa koneksi paralel (kalau server mendukung).
const PARALLEL_THRESHOLD: u64 = 4 * 1024 * 1024;
const PARALLEL_PARTS: usize = 4;

enum State {
    Streaming {
        resp: Response,
        file: File,
        written: u64,
        total: u64,
    },
    Parallel(ParallelState),
}

struct ParallelState {
    threads: Vec<JoinHandle<()>>,
    written: Arc<AtomicU64>,
    cancel: Arc<AtomicBool>,
    done: Arc<AtomicU64>,
    total: u64,
    path: PathBuf,
    progress_file: PathBuf,
    url: String,
    offsets: Arc<Mutex<Vec<u64>>>,
    expected_ends: Vec<u64>,
}

pub struct DlHandle {
    state: State,
}

static HANDLES: OnceLock<Mutex<HashMap<i64, DlHandle>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

/// Batas kecepatan global dalam byte/detik. 0 = tanpa batas.
static SPEED_LIMIT: AtomicU64 = AtomicU64::new(0);
static THROTTLE: OnceLock<Mutex<(Instant, u64)>> = OnceLock::new();

pub fn set_speed_limit(bytes_per_sec: u64) {
    SPEED_LIMIT.store(bytes_per_sec, Ordering::Relaxed);
    if let Some(slot) = THROTTLE.get() {
        if let Ok(mut state) = slot.lock() {
            *state = (Instant::now(), 0);
        }
    }
}

/// Tahan thread sebentar supaya rata-rata kecepatan nggak lewat batas.
/// Dipanggil setelah tiap potong data yang dibaca dari jaringan.
pub(crate) fn throttle(bytes: u64) {
    let limit = SPEED_LIMIT.load(Ordering::Relaxed);
    if limit == 0 {
        return;
    }
    let slot = THROTTLE.get_or_init(|| Mutex::new((Instant::now(), 0)));
    let sleep_for = {
        let mut state = slot.lock().unwrap();
        let now = Instant::now();
        let elapsed = now.duration_since(state.0).as_secs_f64();
        if elapsed > 2.0 {
            *state = (now, 0);
        }
        state.1 += bytes;
        let expected = state.1 as f64 / limit as f64;
        let elapsed = now.duration_since(state.0).as_secs_f64();
        if expected > elapsed {
            Duration::from_secs_f64(expected - elapsed)
        } else {
            Duration::ZERO
        }
    };
    if !sleep_for.is_zero() {
        std::thread::sleep(sleep_for);
    }
}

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

fn parse_content_range_total(value: &str) -> Option<u64> {
    // Format: "bytes 0-0/12345"
    value.rsplit('/').next()?.trim().parse().ok()
}

pub fn create(url: &str, path: &str, ua: &str, referer: &str) -> Result<i64, String> {
    let client = build_client(ua)?;
    let path_buf = PathBuf::from(path);
    let progress_file = PathBuf::from(format!("{}.parts", path));

    // Probe dulu: server mendukung range request atau tidak, dan total ukurannya.
    let mut probe_req = client.get(url).header(RANGE, "bytes=0-0");
    if !referer.is_empty() {
        probe_req = probe_req.header(REFERER, referer);
    }
    let probe = probe_req.send().map_err(reqwest_error)?;
    let partial = probe.status() == StatusCode::PARTIAL_CONTENT;
    let total = if partial {
        probe
            .headers()
            .get(CONTENT_RANGE)
            .and_then(|v| v.to_str().ok())
            .and_then(parse_content_range_total)
            .unwrap_or(0)
    } else {
        probe.content_length().unwrap_or(0)
    };
    drop(probe);

    if partial && total > PARALLEL_THRESHOLD {
        if let Ok(id) = start_parallel(&client, url, &path_buf, &progress_file, total, referer) {
            return Ok(id);
        }
        // Fallback ke satu koneksi kalau sesuatu gagal.
    }
    start_streaming(client, url, path, referer)
}

fn start_streaming(client: Client, url: &str, path: &str, referer: &str) -> Result<i64, String> {
    let existing = std::fs::metadata(path).map(|m| m.len()).unwrap_or(0);
    let mut req = client.get(url);
    if existing > 0 {
        req = req.header(RANGE, format!("bytes={}-", existing));
    }
    if !referer.is_empty() {
        req = req.header(REFERER, referer);
    }
    let resp = req.send().map_err(reqwest_error)?;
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
            state: State::Streaming {
                resp,
                file,
                written: offset,
                total,
            },
        },
    );
    Ok(id)
}

fn start_parallel(
    client: &Client,
    url: &str,
    path: &PathBuf,
    progress_file: &PathBuf,
    total: u64,
    referer: &str,
) -> Result<i64, String> {
    let parts = PARALLEL_PARTS;
    let chunk = total / parts as u64;
    let ranges: Vec<(u64, u64)> = (0..parts)
        .map(|i| {
            let start = i as u64 * chunk;
            let end = if i == parts - 1 {
                total - 1
            } else {
                start + chunk - 1
            };
            (start, end)
        })
        .collect();
    let expected_ends: Vec<u64> = ranges.iter().map(|(_, e)| *e).collect();

    // Resume dari meta kalau URL dan ukuran file masih cocok.
    let mut offsets: Vec<u64> = ranges.iter().map(|(s, _)| *s).collect();
    let mut resume = false;
    if path.exists() {
        if let Ok(meta) = std::fs::read_to_string(progress_file) {
            let mut lines = meta.lines();
            let saved_url = lines.next().unwrap_or("");
            let saved_total: u64 = lines.next().and_then(|v| v.parse().ok()).unwrap_or(0);
            if saved_url == url && saved_total == total {
                for (i, line) in lines.enumerate().take(parts) {
                    if let Ok(v) = line.parse::<u64>() {
                        offsets[i] = v.clamp(ranges[i].0, ranges[i].1 + 1);
                    }
                }
                resume = true;
            }
        }
    }

    let file = if resume {
        OpenOptions::new()
            .read(true)
            .write(true)
            .open(path)
            .map_err(|e| e.to_string())?
    } else {
        let f = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(true)
            .open(path)
            .map_err(|e| e.to_string())?;
        f
    };
    let file = Arc::new(file);
    let initial: u64 = offsets
        .iter()
        .zip(&ranges)
        .map(|(o, (s, _))| o.saturating_sub(*s))
        .sum();
    let offsets = Arc::new(Mutex::new(offsets));
    let written = Arc::new(AtomicU64::new(initial));
    let cancel = Arc::new(AtomicBool::new(false));
    let done = Arc::new(AtomicU64::new(0));
    let mut threads = Vec::new();

    for (i, (_, range_end)) in ranges.iter().enumerate() {
        let client = client.clone();
        let url = url.to_string();
        let referer = referer.to_string();
        let file = file.clone();
        let offsets = offsets.clone();
        let written = written.clone();
        let cancel = cancel.clone();
        let done = done.clone();
        let begin = offsets.lock().unwrap()[i];
        let range_end = *range_end;
        threads.push(std::thread::spawn(move || {
            // Tiap bagian punya retry sendiri: kalau koneksi putus di tengah,
            // sambung lagi dari posisi terakhir, bukan mengulang dari awal.
            let mut pos = begin;
            let mut attempts = 0u32;
            while pos <= range_end && attempts < 3 && !cancel.load(Ordering::Relaxed) {
                let mut req = client
                    .get(&url)
                    .header(RANGE, format!("bytes={}-{}", pos, range_end));
                if !referer.is_empty() {
                    req = req.header(REFERER, &referer);
                }
                if let Ok(mut resp) = req.send() {
                    // Wajib 206: kalau server abaikan Range dan kirim 200,
                    // isinya dari awal file dan bakal menimpa bagian lain.
                    if resp.status() == StatusCode::PARTIAL_CONTENT {
                        let mut buf = vec![0u8; 64 * 1024];
                        loop {
                            if cancel.load(Ordering::Relaxed) {
                                break;
                            }
                            match resp.read(&mut buf) {
                                Ok(0) => break,
                                Ok(n) => {
                                    if file.write_at(&buf[..n], pos).is_err() {
                                        break;
                                    }
                                    pos += n as u64;
                                    written.fetch_add(n as u64, Ordering::Relaxed);
                                    offsets.lock().unwrap()[i] = pos;
                                    throttle(n as u64);
                                }
                                Err(_) => break,
                            }
                        }
                    }
                }
                if pos > range_end {
                    break;
                }
                attempts += 1;
                if attempts < 3 {
                    std::thread::sleep(Duration::from_millis(500 << (attempts - 1)));
                }
            }
            done.fetch_add(1, Ordering::SeqCst);
        }));
    }

    let id = NEXT_ID.fetch_add(1, Ordering::SeqCst);
    handles().lock().unwrap().insert(
        id,
        DlHandle {
            state: State::Parallel(ParallelState {
                threads,
                written,
                cancel,
                done,
                total,
                path: path.clone(),
                progress_file: progress_file.clone(),
                url: url.to_string(),
                offsets,
                expected_ends,
            }),
        },
    );
    Ok(id)
}

/// Lanjutkan unduhan. Return > 0 = masih jalan (nilai = total byte tertulis),
/// 0 = selesai, -1 = error.
pub fn next(handle: i64, max_bytes: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    let Some(h) = map.get_mut(&handle) else {
        return -1;
    };
    match &mut h.state {
        State::Streaming {
            resp,
            file,
            written,
            ..
        } => {
            let cap = max_bytes.clamp(16 * 1024, 4 * 1024 * 1024) as usize;
            let mut buf = vec![0u8; cap];
            match resp.read(&mut buf) {
                Ok(0) => 0,
                Ok(n) => {
                    if file.write_all(&buf[..n]).is_err() {
                        return -1;
                    }
                    *written += n as u64;
                    throttle(n as u64);
                    *written as i64
                }
                Err(_) => -1,
            }
        }
        State::Parallel(p) => {
            if p.done.load(Ordering::SeqCst) >= p.threads.len() as u64 {
                let offsets = p.offsets.lock().unwrap();
                let complete = offsets
                    .iter()
                    .zip(&p.expected_ends)
                    .all(|(offset, end)| offset > end);
                drop(offsets);
                if complete {
                    let _ = std::fs::remove_file(&p.progress_file);
                    return 0;
                }
                return -1;
            }
            std::thread::sleep(Duration::from_millis(100));
            (p.written.load(Ordering::Relaxed) as i64).max(1)
        }
    }
}

pub fn total(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    match map.get(&handle) {
        Some(h) => match &h.state {
            State::Streaming { total, .. } => *total as i64,
            State::Parallel(p) => p.total as i64,
        },
        None => -1,
    }
}

pub fn written(handle: i64) -> i64 {
    let map = handles().lock().unwrap();
    match map.get(&handle) {
        Some(h) => match &h.state {
            State::Streaming { written, .. } => *written as i64,
            State::Parallel(p) => p.written.load(Ordering::Relaxed) as i64,
        },
        None => -1,
    }
}

pub fn close(handle: i64) -> i64 {
    let mut map = handles().lock().unwrap();
    match map.remove(&handle) {
        None => -1,
        Some(mut h) => match &mut h.state {
            State::Streaming { written, .. } => *written as i64,
            State::Parallel(p) => {
                p.cancel.store(true, Ordering::SeqCst);
                for t in p.threads.drain(..) {
                    let _ = t.join();
                }
                let offsets = p.offsets.lock().unwrap().clone();
                let mut meta = String::new();
                meta.push_str(&p.url);
                meta.push('\n');
                meta.push_str(&p.total.to_string());
                meta.push('\n');
                for offset in offsets {
                    meta.push_str(&offset.to_string());
                    meta.push('\n');
                }
                let _ = std::fs::write(&p.progress_file, meta);
                p.written.load(Ordering::Relaxed) as i64
            }
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_content_range_total() {
        assert_eq!(parse_content_range_total("bytes 0-0/12345"), Some(12345));
        assert_eq!(parse_content_range_total("bytes 100-199/200"), Some(200));
        assert_eq!(parse_content_range_total("bytes */500"), Some(500));
        assert_eq!(parse_content_range_total("garbage"), None);
    }

    #[test]
    fn parallel_download_completes_integrity() {
        let data: Vec<u8> = (0..6 * 1024 * 1024).map(|i| (i % 251) as u8).collect();
        let addr = crate::test_util::serve(vec![("/big.bin".to_string(), data.clone())]);
        let dir = std::env::temp_dir().join(format!("dl_test_{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("big.bin");
        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(format!("{}.parts", path.display()));

        let url = format!("http://{}/big.bin", addr);
        let handle = create(&url, path.to_str().unwrap(), "down-test", "").unwrap();
        assert_eq!(total(handle), data.len() as i64);

        let mut guard = 0;
        while next(handle, 256 * 1024) > 0 {
            guard += 1;
            assert!(guard < 2000, "download nggak pernah selesai");
        }
        close(handle);

        let result = std::fs::read(&path).unwrap();
        assert_eq!(result.len(), data.len());
        assert!(result == data, "isi file tidak sama dengan sumber");
    }
}
