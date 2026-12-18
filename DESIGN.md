# Design System - Down

## Prinsip

- Ringan dan fungsional: informasi padat tapi tidak sesak.
- Satu tangan: tombol utama ada di bawah, address bar di atas.
- Bahasa Indonesia santai, tanpa emoji.

## Warna

Material 3, mengikuti system dark/light.

| Token | Light | Dark |
|---|---|---|
| primary | #0B57D0 | #AEC6FF |
| onPrimary | #FFFFFF | #002E6A |
| primaryContainer | #D7E3FF | #084095 |
| onPrimaryContainer | #001945 | #D7E3FF |
| secondary | #00696E | #4FD8DF |
| tertiary | #7C5800 | #F6BD48 |

## Tipografi

Font sistem (Roboto). Skala Material 3:

- `titleLarge` - judul halaman ("Unduhan", "Setelan")
- `titleMedium` - judul sheet/section
- `bodyMedium` - isi utama, alamat URL, judul item
- `bodySmall` - metadata (ukuran file, kecepatan, status, host)

## Spacing & Shape

- Padding halaman: 16dp; padding list item: 12dp.
- Address bar: pill `RoundedCornerShape(22.dp)` dengan surfaceVariant.
- Card unduhan: default M3, jarak antar item 8dp.

## Komponen kunci

- **Address bar**: pill berisi input + ikon search, reload/stop, menu.
- **Floating media button**: ExtendedFAB "N media" di kanan bawah area WebView.
- **Media sheet**: filter chip (Semua/Video/Streaming/Audio/Gambar/Stream) + list.
- **Tab sheet**: list tab dengan tombol tutup, aksi "Tab baru"/"Incognito".
- **Download card**: judul, status, progress bar, aksi pause/resume/retry/open/delete.
- **Bottom navigation**: Browser, Unduhan, Setelan.

## Motion

Default Material 3. Tidak ada animasi kustom di v1.
