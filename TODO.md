# TODO

## Selesai & teruji

### UI/UX

- [x] Mode tema Sistem / Terang / Gelap (tersimpan, status bar + nav bar ikut)
- [x] Poles UI: palet digital lavender, shape membulat, tipografi, address bar fokus,
      FAB media beranimasi, sheet tab/media dengan empty state, kartu setelan,
      kartu unduhan dengan pill status dan persen
- [x] Address bar: tombol X + select-all saat disentuh (dites di emulator)
- [x] Preview media: gambar tampil, video/HLS diputar via ExoPlayer (dites di emulator)
- [x] Preview file blob hasil tangkapan (`.part`) - capture per-track, video bisa diputar,
      unduhan blob di-mux jadi MP4 dengan track video + audio (dites di emulator)
- [x] Build debug + release, `dist/` diperbarui (release arm-only 12 MB, R8)
- [x] Uji runtime APK release (hasil R8) di emulator

### Fungsional

- [x] Unit/integration test Rust: parser HLS, IV, atribut, multi-koneksi (integritas byte),
      HLS resume - 10 test lulus
- [x] Unit test DASH parser (SegmentTemplate durasi, SegmentTimeline, SegmentList,
      SegmentBase, BaseURL bertingkat, DRM ditolak, filter teks) - 8 test lulus
- [x] Resume HLS beneran (progress disimpan per segmen)
- [x] Multi-koneksi per file (4 koneksi range paralel + resume)
- [x] Dukungan DASH (`.mpd`) - parse MPD, pilih video/audio terbaik, unduh per segmen
      dengan resume, mux ke MP4. Dites di emulator dengan manifest SegmentTemplate
      5 segmen: file hasil bisa diputar dan track-nya utuh.
- [x] Isolasi incognito penuh - tab incognito jalan di proses `:incognito` terpisah
      dengan `WebView.setDataDirectorySuffix("incognito")`, jadi cookie/cache/storage
      benar-benar terpisah. Unduhan dijembatani ke proses utama lewat DownloadService.
      Dites di emulator: dua proses jalan, cookie tab normal tidak terlihat di
      incognito, unduhan dari incognito masuk ke folder Download/Down.
- [x] Extractor YouTube minimal (InnerTube, client ANDROID lalu IOS). Dites di
      emulator: daftar media terisi dari halaman watch. Batasan: cuma format yang
      URL-nya dikirim langsung; URL bersignature/attestation dilewati (tidak ada bypass).
- [x] Cosmetic filtering generik (`hidden_class_id_selectors`) - dites di emulator:
      elemen ber-class iklan hilang, konten normal tetap
- [x] Batch download ("Unduh semua") - dites: 3 media, file identik dengan sumber (md5)
- [x] Unduh cuma via Wi-Fi - dites: nunggu saat cuma seluler, lanjut otomatis saat Wi-Fi
      nyala; status "Nunggu Wi-Fi"
- [x] UI setelan user agent dan mesin pencari
- [x] Impor/ekspor bookmark dan filter list
- [x] Inject hook JS document-start (`WebViewCompat.addDocumentStartJavaScript`)
- [x] Deteksi URL media tanpa ekstensi (`videoplayback`, `mime=video/audio`)
- [x] Signing key release (keystore lokal, gitignored, lihat README)

### Bug yang ketemu saat uji runtime (sudah diperbaiki)

- [x] Situs `http://` diblokir `ERR_CLEARTEXT_NOT_PERMITTED` karena network security
      config dari AAR rustls - sekarang pakai config sendiri yang mengizinkan cleartext
- [x] Blob MSE tidak bisa diputar karena track video+audio tercampur di satu file -
      sekarang capture per-track dan di-mux jadi MP4
- [x] Tombol "Unduh sekarang" di dialog preview ketutup navigation bar
- [x] Media cepat tertangkap lalu terhapus saat navigasi - sekarang ada grace 1.5 detik
- [x] Status antrean Wi-Fi tidak jelas - sekarang pill "Nunggu Wi-Fi" dan antrean
      dicek ulang saat setelan diubah
- [x] Intent link yang masuk tidak pindah ke layar Browser

## Batch saran fitur

### Sudah dikerjakan

- [x] Retry otomatis dengan backoff: segmen HLS, tiap bagian range di Rust, plus retry antrean di Kotlin
- [x] Segmen HLS diunduh paralel (4 sekaligus) lalu ditulis berurutan - test integritas urutan lulus
- [x] Segmen DASH diunduh paralel (4 sekaligus), hasil tetap disusun sesuai urutan
- [x] Pilih kualitas sebelum unduh: varian HLS dan representasi video DASH
- [x] Batas kecepatan unduh global (throttle di Rust, berlaku buat semua koneksi paralel)
- [x] Aksi notifikasi: jeda semua / lanjut semua
- [x] Pulihkan tab setelah app ditutup
- [x] Cari di halaman
- [x] Mode desktop per situs
- [x] Long-press link: buka tab baru, unduh tautan/gambar, salin tautan
- [x] Unduh dari clipboard
- [x] Statistik iklan diblok per halaman di menu
- [x] FLAG_SECURE di incognito (screenshot dan recent-apps preview dicegah)
- [x] Filter list dicek ulang tiap 24 jam

Verifikasi: build debug + release sukses; 11 test Rust lulus; 11 test Kotlin lulus
(8 DASH + 3 varian HLS). Uji runtime di emulator belum bisa dilakukan di environment
build ini karena KVM tidak tersedia.

### Belum dikerjakan

- [ ] Unduh subtitle (rendition SUBTITLES) jadi `.srt` atau disisipkan ke MP4
- [ ] Mode audio-only (M4A/MP3)
- [ ] Prioritas antrean (naik/turun posisi)
- [ ] Bookmark per folder
- [ ] Reader mode
- [ ] Jadwal unduhan
- [ ] Paksa mode gelap di halaman web
- [ ] Widget / shortcut cepat, scan QR
- [ ] Ekspor riwayat CSV, gesture ganti tab
