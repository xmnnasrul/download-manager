# Design System - Down

## Prinsip

- Ringan dan fungsional: informasi padat tapi tidak sesak.
- Satu tangan: tombol utama ada di bawah, address bar di atas.
- Bahasa Indonesia santai, tanpa emoji.
- Karakter Gen Z yang playful tapi tetap kalem: warna aksen berani, sudut membulat,
  gerak halus seperlunya - bukan animasi berlebihan.

## Warna

Palet "digital lavender": ungu elektrik sebagai warna utama, mint dan peach sebagai
aksen. Material 3, dengan pilihan tema **Sistem / Terang / Gelap** di Setelan
(disimpan di `SettingsStore`, key `theme_mode`).

| Token | Light | Dark |
|---|---|---|
| primary | #5B3DF5 | #C9BCFF |
| onPrimary | #FFFFFF | #2E1D8F |
| primaryContainer | #E6DFFF | #4330C9 |
| onPrimaryContainer | #190064 | #E6DFFF |
| secondary | #00897B | #6FE7C8 |
| secondaryContainer | #B9F2E4 | #005144 |
| tertiary | #E85D3D | #FFB4A0 |
| tertiaryContainer | #FFDAD1 | #7A2A10 |
| background / surface | #FBF8FF | #0E0C15 |
| onBackground / onSurface | #1B1726 | #E8E3F2 |
| surfaceVariant | #EDE7F6 | #262132 |
| onSurfaceVariant | #49445C | #C9C3DA |

Status bar dan navigation bar mengikuti tema (ikon terang di mode gelap), termasuk
saat pindah tema tanpa restart.

## Tipografi

Font sistem (Roboto). Skala Material 3 dengan penyesuaian:

- `titleLarge` - ExtraBold, letter spacing -0.5sp: judul halaman ("Unduhan", "Setelan")
- `titleMedium` - Bold: judul sheet/section
- `titleSmall` - SemiBold: judul item
- `bodyMedium` - isi utama, alamat URL, judul item
- `bodySmall` - metadata (ukuran file, kecepatan, status, host)
- `labelLarge` - SemiBold: tombol dan chip

## Spacing & Shape

- Padding halaman: 16dp; padding list item: 12-14dp.
- `Shapes`: extraSmall 6dp, small 10dp, medium 16dp, large 22dp, extraLarge 28dp.
- Address bar: pill `RoundedCornerShape(24dp)`, border 1.5dp yang berubah ke
  `primary` saat fokus.
- Card unduhan: `shapes.large`, warna `surfaceContainerLow`, jarak antar item 8dp.
- Kartu setelan: `shapes.large` dengan judul section berikon di dalam lingkaran tonal.

## Komponen kunci

- **Address bar**: pill berisi placeholder/input + tombol X; di luar pill ada
  reload/stop dan menu. Indikator progress tipis 3dp di bawahnya.
- **Floating media button**: ExtendedFAB "N media" di kanan bawah area WebView,
  muncul/hilang dengan animasi scale + fade.
- **Media sheet**: judul + jumlah temuan, tombol "Unduh semua", filter chip
  (Semua/Video/Streaming/Audio/Gambar/Stream), baris media dengan thumbnail/ikon
  tonal dan tombol unduh. Empty state berikon.
- **Tab sheet**: daftar tab berbentuk kartu, tab aktif di-highlight
  `primaryContainer`, plus tombol "Tab baru"/"Incognito".
- **Download card**: judul, pill status berwarna (termasuk "Nunggu Wi-Fi"),
  progress bar membulat + persen, aksi pause/resume/retry/buka/hapus.
- **Bottom navigation**: Browser, Unduhan, Setelan dengan indikator
  `primaryContainer` dan ikon rounded.
- **Empty state**: lingkaran tonal berikon + judul + satu kalimat penjelas.

## Motion

- Address bar: warna border dianimasikan saat fokus.
- FAB media: `AnimatedVisibility` scale + fade.
- Progress bar: animasi bawaan Material 3.
- Tidak ada transisi halaman kustom - WebView tidak boleh di-recreate.
