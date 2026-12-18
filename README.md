# Down

Browser + download manager buat Android, dengan adblock dan penangkap video streaming.

Buka situs kayak browser biasa, dan kalau ada video yang nggak punya tombol download, Down bisa ngambil sendiri.

## Fitur

- **Browser**: banyak tab, tab incognito, riwayat, bookmark.
- **Tampilan**: mode terang, gelap, atau ikut sistem - bisa diganti kapan aja dari Setelan.
- **Adblock**: filter EasyList + EasyPrivacy + ABPindo, bisa update sendiri, whitelist per situs, element hiding. Semua matching jalan di Rust (`adblock-rust`).
- **Sniffing media**: video langsung (mp4/webm), HLS (m3u8), gambar, audio, plus tangkapan `blob:`/MSE lewat hook JavaScript.
- **Download manager**: antrean, pause/resume, background service + notifikasi, progres per segmen.
- **HLS downloader di Rust**: segmen diunduh berurutan, dukung AES-128 (bukan DRM), hasil digabung jadi `.ts` atau `.mp4`.
- **Simpan ke folder Download/Down** via MediaStore (Android 10+) atau path langsung (Android 9).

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

## Batasan yang jujur

- **DRM (Widevine dkk.) tidak didukung dan tidak akan di-bypass.** Video dari Netflix,
  Disney+, Spotify, dll. tidak bisa diunduh lewat app ini. HLS AES-128 biasa bisa,
  karena kuncinya memang dikirim terbuka di playlist.
- Tangkapan `blob:`/MSE tergantung caranya situs memutar video. Untuk beberapa situs
  hasilnya lebih bagus daripada yang lain, dan hook JS baru terpasang setelah
  halaman selesai dimuat.
- DASH (`.mpd`) belum didukung, baru HLS.
- Incognito di WebView itu terbatas: tidak menyimpan riwayat, pakai cache no-store,
  dan cookie sesi dibersihkan saat tab incognito terakhir ditutup. Isolasinya
  tidak sekuat browser incognito beneran.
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
