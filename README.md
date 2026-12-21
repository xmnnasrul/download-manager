# Down

Browser + download manager buat Android, dengan adblock dan penangkap video streaming.

Buka situs kayak browser biasa, dan kalau ada video yang nggak punya tombol download, Down bisa ngambil sendiri.

## Fitur

- **Browser**: banyak tab, tab incognito, riwayat, bookmark, tab dipulihkan setelah app ditutup,
  cari di halaman, mode desktop per situs, long-press link buat buka tab baru / unduh / salin,
  link yang membuka jendela baru otomatis jadi tab baru, dan unduh langsung dari clipboard.
  Tombol back sekali = back biasa, dua kali cepat = keluar app (dengan toast konfirmasi).
- **Incognito terisolasi**: tab incognito jalan di proses terpisah dengan direktori data WebView sendiri - cookie, cache, dan storage-nya terpisah dari sesi normal, dan dibersihkan saat ditutup.
- **Tampilan**: mode terang, gelap, atau ikut sistem - bisa diganti kapan aja dari Setelan,
  dan konten web di WebView ikut tema app (`prefers-color-scheme` + algorithmic darkening).
- **Adblock**: filter EasyList + EasyPrivacy + ABPindo + uBlock Origin filters/badware, update
  otomatis tiap 24 jam, whitelist per situs, element hiding dinamis (ikut perubahan DOM), tipe
  resource dibaca dari `Sec-Fetch-Dest` biar aturan `$script`/`$xhr`/`$image` kena, dan popup
  tanpa interaksi user diblokir. Semua matching jalan di Rust (`adblock-rust`).
- **Sniffing media**: video langsung (mp4/webm), HLS (m3u8), DASH (mpd), gambar, audio, plus tangkapan `blob:`/MSE lewat hook JavaScript. Daftar media punya thumbnail kecil (frame video/gambar), filter "sudah diputar" yang aktif default, dan tombol media bisa digeser bebas.
- **Preview media**: video, audio, dan gambar bisa dilihat/diputar dulu sebelum diunduh - player-nya pakai User-Agent, Referer, dan cookie sesi WebView yang sama dengan halaman, dan tombol unduh ada di atas player biar nggak kepotong navigation bar.
- **Extractor YouTube**: halaman watch YouTube diisi otomatis ke daftar media selama YouTube mengirim URL format langsung.
- **Download manager**: antrean, pause/resume, retry otomatis dengan backoff, batas kecepatan,
  background service + notifikasi dengan aksi jeda/lanjut semua, progres per segmen,
  plus deteksi unduhan duplikat - URL yang masih di antrean atau pernah diunduh dikonfirmasi dulu
  sebelum diunduh ulang. Tap item yang sudah selesai langsung membuka/memutar file (video, audio,
  gambar), dan stream `blob:` yang belum selesai direkam otomatis diantrekan sampai rekamannya lengkap.
  Ada notice singkat saat media masuk antrean. Antrean disimpan ke disk dan dipulihkan saat app
  dibuka lagi - unduhan tetap jalan di background lewat foreground service walau app ditutup.
- **HLS & DASH downloader**: segmen diunduh paralel (beberapa sekaligus) lalu disusun sesuai urutan,
  dengan resume. HLS dukung AES-128 (bukan DRM). DASH memilih video/audio terbaik lalu di-mux jadi
  MP4. Hasil HLS digabung jadi `.ts`/`.mp4`. Kualitas (resolusi) bisa dipilih sebelum unduh,
  dan audio bisa diunduh sendiri sebagai M4A.
- **Folder simpan fleksibel**: default ke `Download/Down` via MediaStore (Android 10+) atau path
  langsung (Android 9); folder lain bisa dipilih dari Setelan lewat Storage Access Framework.

## Arsitektur

```
app/   Kotlin + Jetpack Compose (UI, WebView, service, storage)
rust/  Core Rust (libdown_core.so) via NDK + JNI
```

Rust yang pegang bagian berat: adblock matcher, HTTP download engine (pull-based
biar bisa pause/resume), dan HLS downloader. Kotlin ngatur UI, WebView,
notifikasi, dan penyimpanan file.

Detail produk ada di [PRODUCT.md](PRODUCT.md) dan [DESIGN.md](DESIGN.md).

## Build

Butuh:

- JDK 17+ (dites di 21)
- Android SDK: platform 35, build-tools 35.0.0
- NDK 27.0.12077973
- Rust (stable) + target Android:
  `rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`
- `cargo-ndk`

AAR `rustls-platform-verifier` (buat TLS di Android) sudah ada di `app/libs/`,
jadi nggak perlu ambil dari Maven eksternal.

```bash
export ANDROID_HOME=$HOME/android-sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.0.12077973
./gradlew :app:assembleDebug
```

APK ada di `app/build/outputs/apk/debug/app-debug.apk`.

Build release:

```bash
./gradlew :app:assembleRelease
```

Kalau `keystore.properties` ada, release ditandatangani pakai release key;
kalau tidak, jatuh ke debug key.

CI di GitHub: setiap push ke `main` membangun debug APK (artifact di tab Actions),
dan tag `v*` memicu workflow release yang membangun release APK lalu mengunggahnya
ke halaman Releases (`.github/workflows/release.yml`).
```bash
git tag v0.2.2 && git push origin v0.2.2
```

Untuk signing di CI, isi secret repo `KEYSTORE_BASE64` (keystore di-encode base64),
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, dan `KEY_PASSWORD` di
Settings > Secrets and variables > Actions.

## Batasan yang jujur

- **DRM (Widevine dkk.) tidak didukung dan tidak akan di-bypass.** Video dari Netflix,
  Disney+, Spotify, dll. tidak bisa diunduh lewat app ini. HLS AES-128 biasa bisa,
  karena kuncinya memang dikirim terbuka di playlist.
- Tangkapan `blob:`/MSE tergantung caranya situs memutar video. Untuk beberapa situs
  hasilnya lebih bagus daripada yang lain, dan hook JS baru terpasang setelah
  halaman selesai dimuat.
- DASH (`.mpd`) didukung untuk manifest SegmentTemplate/SegmentList/SegmentBase
  yang umum. DRM (Widevine dkk.) ditolak.
- Extractor YouTube bergantung pada apa yang dikirim YouTube ke client publik:
  format dengan URL terenkripsi atau butuh attestation dilewati, jadi tidak semua
  video/format muncul. Tidak ada bypass mekanisme tersebut.
- Incognito jalan di proses terpisah dengan data directory WebView sendiri, jadi
  cookie/cache/storage terpisah dari sesi normal. Yang belum: isolasi network stack
  atau profil per-tab di dalam proses incognito itu sendiri (semua tab incognito
  berbagi satu profil), dan datanya baru dibersihkan saat activity ditutup.
- Output HLS di-remux otomatis ke `.mp4` (MediaExtractor + MediaMuxer bawaan Android).
  Kalau remux gagal (codec aneh/HEVC di HP lama), file tetap disimpan sebagai `.ts`
  yang bisa diputar pakai VLC.
- Hanya untuk konten yang memang boleh kamu akses dan simpan.

## Lisensi

MIT - lihat file `LICENSE`.

## Signing

Release ditandatangani otomatis kalau `keystore.properties` ada di root project
(contoh isinya: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`).
Kalau tidak ada, build release jatuh ke debug key. File keystore dan properties-nya
sudah masuk `.gitignore` - simpan baik-baik, tanpa itu update APK tidak bisa ditimpa.

## Kalau Play Protect ngeblok

APK sideload dari developer yang belum dikenal Google memang bisa diblok. Tidak ada
perubahan kode yang menjamin lolos tanpa verifikasi developer ke Google. Untuk instal
di HP sendiri:

1. Aktifkan Developer options dan USB debugging, lalu sambungkan HP.
2. Instal lewat adb, yang biasanya nggak kena blokir instal:
   `adb install -r dist/down-release.apk`
3. Kalau dari file manager masih diblok: buka Play Store > foto profil > Play Protect >
   matikan "Scan apps with Play Protect" sementara, instal, lalu nyalakan lagi.
4. Di Android versi baru yang punya verifikasi developer, izinkan instal dari sumber
   tidak dikenal di Developer options dan ikuti opsi lanjutan yang muncul.

Pakai release key yang konsisten tiap update, karena ganti key bikin APK lama nggak
bisa ditimpa dan reputasinya mulai dari nol lagi.
