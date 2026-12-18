# Down

## What it is

Aplikasi Android ringan yang menggabungkan browser, adblock yang kuat, dan download
manager dalam satu app. Fokus utamanya: menyimpan video dari situs yang tidak
menyediakan tombol download.

## Who it's for

Pengguna Android yang sering menonton video di situs web dan ingin menyimpannya
untuk ditonton offline, tanpa browser yang berat dan penuh iklan.

## Platform

android

## Jobs to be done

1. Browsing santai dengan banyak tab dan mode incognito.
2. Menemukan media (video/gambar/audio) di halaman mana pun dan mengunduhnya.
3. Menyimpan video streaming HLS yang diputar lewat halaman web.
4. Mengunduh di background sambil tetap browsing.
5. Mengatur iklan: blokir default, kecualikan situs tertentu kalau rusak.

## Constraints

- Android 9 (API 28) ke atas, harus nyaman di HP kentang.
- Distribusi lewat repo (APK), bukan Play Store.
- Bahasa UI: Indonesia santai, bukan baku.
- Tidak ada bypass DRM.
- Core berat (adblock, download, HLS) ditulis di Rust; UI Kotlin + Compose.

## Voice

Santai, jelas, langsung. Contoh: "Video ketemu, nih", "Lagi ngunduh 3 file",
"Iklan diblok: 128". Tanpa emoji.
