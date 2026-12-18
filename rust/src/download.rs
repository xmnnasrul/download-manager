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
/// Jumlah koneksi paralel maksimal. Blok dibagi dinamis ke worker-worker ini.
const PARALLEL_WORKERS: usize = 15;
/// Satu blok dicoba maksimal sekian kali (bisa oleh worker berbeda).
const MAX_BLOCK_ATTEMPTS: u32 = 6;

enum State {
    Streaming {
        resp: Response,
        file: File,
        written: u64,
        total: u64,
    },
    Parallel(ParallelState),
}

/// Satu potongan file yang diunduh oleh worker mana pun yang sedang kosong.
struct Block {
    start: u64,
    end: u64,
    /// Byte berikutnya yang harus ditulis (posisi resume).
    offset: u64,
    attempts: u32,
    taken: bool,
    done: bool,
}

struct ParallelState {
    threads: Vec<JoinHandle<()>>,
    written: Arc<AtomicU64>,
    cancel: Arc<AtomicBool>,
    done: Arc<AtomicU64>,
    total: u64,
    block_size: u64,
    progress_file: PathBuf,
    url: String,
    blocks: Arc<Mutex<Vec<Block>>>,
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

/// Ukuran blok adaptif: sekitar 8 blok per worker, dibatasi 1-8 MB.
fn block_size(total: u64) -> u64 {
    (total / (PARALLEL_WORKERS as u64 * 8)).clamp(1024 * 1024, 8 * 1024 * 1024)
}

fn start_parallel(
    client: &Client,
    url: &str,
    path: &PathBuf,
    progress_file: &PathBuf,
    total: u64,
    referer: &str,
) -> Result<i64, String> {
    let size = block_size(total);
    let count = total.div_ceil(size) as usize;
    let mut blocks: Vec<Block> = (0..count)
        .map(|i| {
            let start = i as u64 * size;
            let end = ((i as u64 + 1) * size - 1).min(total - 1);
            Block {
                start,
                end,
                offset: start,
                attempts: 0,
                taken: false,
                done: false,
            }
        })
        .collect();

    // Resume dari progress v2 kalau URL, ukuran file, dan ukuran blok masih cocok.
    let mut resume = false;
    if path.exists() {
        if let Ok(meta) = std::fs::read_to_string(progress_file) {
            let mut lines = meta.lines();
            if lines.next() == Some("v2") {
                let saved_url = lines.next().unwrap_or("");
                let saved_total: u64 = lines.next().and_then(|v| v.parse().ok()).unwrap_or(0);
                let saved_size: u64 = lines.next().and_then(|v| v.parse().ok()).unwrap_or(0);
                if saved_url == url && saved_total == total && saved_size == size {
                    for (i, line) in lines.enumerate().take(count) {
                        if let Ok(v) = line.parse::<u64>() {
                            blocks[i].offset = v.clamp(blocks[i].start, blocks[i].end + 1);
                            blocks[i].done = blocks[i].offset > blocks[i].end;
                        }
                    }
                    resume = true;
                }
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
        OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(true)
            .open(path)
            .map_err(|e| e.to_string())?
    };
    let file = Arc::new(file);
    let initial: u64 = blocks.iter().map(|b| b.offset - b.start).sum();
    let written = Arc::new(AtomicU64::new(initial));
    let cancel = Arc::new(AtomicBool::new(false));
    let done = Arc::new(AtomicU64::new(0));
    let blocks = Arc::new(Mutex::new(blocks));
    let mut threads = Vec::new();

    for _ in 0..PARALLEL_WORKERS {
        let client = client.clone();
        let url = url.to_string();
        let referer = referer.to_string();
        let file = file.clone();
        let written = written.clone();
        let cancel = cancel.clone();
        let done = done.clone();
        let blocks = blocks.clone();
        threads.push(std::thread::spawn(move || {
            let mut buf = vec![0u8; 64 * 1024];
            loop {
                if cancel.load(Ordering::Relaxed) {
                    break;
                }
                // Ambil blok berikutnya yang belum selesai dan belum dipegang worker lain.
                let picked = {
                    let mut guard = blocks.lock().unwrap();
                    guard.iter_mut().enumerate().find_map(|(index, block)| {
                        if block.done || block.taken || block.offset > block.end {
                            None
                        } else {
                            block.taken = true;
                            Some((index, block.offset, block.end))
                        }
                    })
                };
                let Some((index, begin, end)) = picked else {
                    // Nggak ada blok siap sekarang. Kalau masih ada blok yang
                    // dipegang worker lain, tunggu di sini - nanti kalau blok itu
                    // gagal, worker ini yang bantu mengulang.
                    let settled = {
                        let guard = blocks.lock().unwrap();
                        guard.iter().all(|b| b.done || b.offset > b.end)
                    };
                    if settled {
                        break;
                    }
                    std::thread::sleep(Duration::from_millis(100));
                    continue;
                };

                let mut pos = begin;
                let mut req = client
                    .get(&url)
                    .header(RANGE, format!("bytes={}-{}", pos, end))
                    // Koneksi yang menggantung tanpa data dilepas setelah 60 detik,
                    // supaya bloknya bisa diulang worker lain.
                    .timeout(Duration::from_secs(60));
                if !referer.is_empty() {
                    req = req.header(REFERER, &referer);
                }
                let mut connected = false;
                if let Ok(mut resp) = req.send() {
                    // Wajib 206: kalau server abaikan Range dan kirim 200,
                    // isinya dari awal file dan bakal menimpa blok lain.
                    if resp.status() == StatusCode::PARTIAL_CONTENT {
                        connected = true;
                        loop {
                            if cancel.load(Ordering::Relaxed) || pos > end {
                                break;
                            }
                            match resp.read(&mut buf) {
                                Ok(0) => break,
                                Ok(n) => {
                                    let n = n.min((end - pos + 1) as usize);
                                    if file.write_at(&buf[..n], pos).is_err() {
                                        break;
                                    }
                                    pos += n as u64;
                                    written.fetch_add(n as u64, Ordering::Relaxed);
                                    blocks.lock().unwrap()[index].offset = pos;
                                    throttle(n as u64);
                                }
                                Err(_) => break,
                            }
                        }
                    }
                }

                let mut guard = blocks.lock().unwrap();
                let block = &mut guard[index];
                block.taken = false;
                if pos > end {
                    block.done = true;
                } else {
                    // Percobaan cuma dihitung kalau nggak ada progres sama sekali,
                    // jadi koneksi lambat yang terus jalan nggak menyerah di tengah.
                    block.attempts = if pos > begin { 0 } else { block.attempts + 1 };
                    if block.attempts >= MAX_BLOCK_ATTEMPTS {
                        // Menyerah buat blok ini; blok lain tetap jalan.
                        block.done = true;
                    }
                }
                drop(guard);
                if !connected && !cancel.load(Ordering::Relaxed) {
                    // Kasih kesempatan worker lain ambil alih.
                    std::thread::sleep(Duration::from_millis(200));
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
                block_size: size,
                progress_file: progress_file.clone(),
                url: url.to_string(),
                blocks,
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
            // Tunggu semua worker benar-benar keluar: worker yang masih
            // nyangkut di satu blok nggak boleh dianggap selesai.
            if p.done.load(Ordering::SeqCst) >= p.threads.len() as u64 {
                let blocks = p.blocks.lock().unwrap();
                let complete = blocks.iter().all(|b| b.offset > b.end);
                drop(blocks);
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
                let blocks = p.blocks.lock().unwrap();
                if blocks.iter().all(|b| b.offset > b.end) {
                    let _ = std::fs::remove_file(&p.progress_file);
                } else {
                    let mut meta = String::from("v2\n");
                    meta.push_str(&p.url);
                    meta.push('\n');
                    meta.push_str(&p.total.to_string());
                    meta.push('\n');
                    meta.push_str(&p.block_size.to_string());
                    meta.push('\n');
                    for block in blocks.iter() {
                        meta.push_str(&block.offset.to_string());
                        meta.push('\n');
                    }
                    let _ = std::fs::write(&p.progress_file, meta);
                }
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
    fn block_size_is_adaptive() {
        assert_eq!(block_size(4 * 1024 * 1024), 1024 * 1024);
        assert_eq!(block_size(1024 * 1024 * 1024), 8 * 1024 * 1024);
        let mid = block_size(120 * 1024 * 1024);
        assert!((1024 * 1024..=8 * 1024 * 1024).contains(&mid));
    }

    #[test]
    fn parallel_resume_continues_from_saved_offsets() {
        let data: Vec<u8> = (0..8 * 1024 * 1024).map(|i| (i % 251) as u8).collect();
        let addr = crate::test_util::serve_slow(vec![("/slow.bin".to_string(), data.clone())], 50);
        let dir = std::env::temp_dir().join(format!("dl_resume_test_{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("slow.bin");
        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(format!("{}.parts", path.display()));
        let url = format!("http://{}/slow.bin", addr);

        let handle = create(&url, path.to_str().unwrap(), "down-test", "").unwrap();
        assert!(next(handle, 256 * 1024) > 0);
        let saved = close(handle);
        assert!(saved > 0 && (saved as u64) < data.len() as u64, "harusnya baru sebagian");
        assert!(
            std::path::Path::new(&format!("{}.parts", path.display())).exists(),
            "progress harus tersimpan"
        );

        // Buka lagi: harus melanjutkan dari offset yang tersimpan.
        let handle = create(&url, path.to_str().unwrap(), "down-test", "").unwrap();
        let mut guard = 0;
        while next(handle, 256 * 1024) > 0 {
            guard += 1;
            assert!(guard < 5000, "download nggak pernah selesai");
        }
        close(handle);
        assert_eq!(std::fs::read(&path).unwrap(), data);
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
