use std::cell::RefCell;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};

use adblock::request::Request;
use adblock::Engine;

/// Engine adblock-rust mengandung Rc/RefCell sehingga tidak Send/Sync.
/// Strategi: simpan hasil serialisasi engine secara global, lalu tiap thread
/// punya instance sendiri yang di-deserialize dari data itu.
struct SharedRules {
    serialized: Vec<u8>,
}

fn shared() -> &'static Mutex<SharedRules> {
    static SHARED: OnceLock<Mutex<SharedRules>> = OnceLock::new();
    SHARED.get_or_init(|| Mutex::new(SharedRules { serialized: Vec::new() }))
}

static GENERATION: AtomicU64 = AtomicU64::new(1);

thread_local! {
    static LOCAL: RefCell<Option<(u64, Engine)>> = const { RefCell::new(None) };
}

fn with_engine<T>(f: impl FnOnce(Option<&Engine>) -> T) -> T {
    let generation = GENERATION.load(Ordering::Acquire);
    LOCAL.with(|cell| {
        let mut local = cell.borrow_mut();
        let stale = match local.as_ref() {
            Some((g, _)) => *g != generation,
            None => true,
        };
        if stale {
            let bytes = shared()
                .lock()
                .map(|s| s.serialized.clone())
                .unwrap_or_default();
            if bytes.is_empty() {
                *local = None;
            } else {
                let mut engine = Engine::default();
                if engine.deserialize(&bytes).is_ok() {
                    *local = Some((generation, engine));
                } else {
                    *local = None;
                }
            }
        }
        f(local.as_ref().map(|(_, e)| e))
    })
}

/// Bangun ulang engine dari teks filter list. Return jumlah rule non-komentar.
pub fn set_rules(text: &str) -> i32 {
    let engine = Engine::new_with_list_text(text);
    let serialized = engine.serialize();
    if let Ok(mut shared) = shared().lock() {
        shared.serialized = serialized;
    }
    GENERATION.fetch_add(1, Ordering::Release);
    text.lines()
        .filter(|l| {
            let l = l.trim();
            !l.is_empty() && !l.starts_with('!') && !l.starts_with('[')
        })
        .count() as i32
}

pub fn check(url: &str, source_url: &str, resource_type: &str) -> bool {
    let source = if source_url.is_empty() { url } else { source_url };
    let request = match Request::new(url, source, resource_type, "GET") {
        Ok(r) => r,
        Err(_) => return false,
    };
    with_engine(|engine| match engine {
        Some(e) => e.check_network_request(&request).should_block(),
        None => false,
    })
}

pub fn cosmetic_css(url: &str) -> String {
    with_engine(|engine| {
        let Some(engine) = engine else {
            return String::new();
        };
        let resources = engine.url_cosmetic_resources(url);
        if resources.hide_selectors.is_empty() {
            return String::new();
        }
        let selectors: Vec<String> = resources.hide_selectors.into_iter().collect();
        format!("{} {{ display: none !important; }}", selectors.join(", "))
    })
}

pub fn cosmetic_script(url: &str) -> String {
    with_engine(|engine| match engine {
        Some(e) => e.url_cosmetic_resources(url).injected_script,
        None => String::new(),
    })
}

/// Selector CSS generik berdasarkan class/id yang ada di halaman.
pub fn cosmetic_generic(url: &str, classes: &[String], ids: &[String]) -> String {
    with_engine(|engine| {
        let Some(engine) = engine else {
            return String::new();
        };
        let resources = engine.url_cosmetic_resources(url);
        let selectors = engine.hidden_class_id_selectors(
            classes.iter().map(|c| c.as_str()),
            ids.iter().map(|i| i.as_str()),
            &resources.exceptions,
        );
        if selectors.is_empty() {
            return String::new();
        }
        format!("{} {{ display: none !important; }}", selectors.join(", "))
    })
}
