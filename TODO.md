# TODO

## Selesai & teruji

- [x] Address bar: tombol X + select-all saat disentuh (dites di emulator)
- [x] Preview media: gambar tampil, video/HLS diputar via ExoPlayer (dites di emulator)
- [x] Build debug + release, `dist/` diperbarui (release arm-only 12 MB, R8)
- [x] Uji runtime APK release (hasil R8) di emulator
- [x] Unit/integration test Rust: parser HLS, IV, atribut, multi-koneksi (integritas byte),
      HLS resume - 10 test lulus
- [x] Resume HLS beneran (progress disimpan per segmen)
- [x] Multi-koneksi per file (4 koneksi range paralel + resume)
- [x] Cosmetic filtering generik (`hidden_class_id_selectors`)
- [x] UI setelan user agent dan mesin pencari
- [x] Preview file blob hasil tangkapan (`.part`)
- [x] Batch download ("Unduh semua")
- [x] Unduh cuma via Wi-Fi (nunggu koneksi unmetered)
- [x] Impor/ekspor bookmark dan filter list
- [x] Inject hook JS document-start (`WebViewCompat.addDocumentStartJavaScript`)
- [x] Deteksi URL media tanpa ekstensi (`videoplayback`, `mime=video/audio`)
- [x] Signing key release (keystore lokal, gitignored, lihat README)

## Belum / sengaja ditunda

- [ ] Isolasi incognito penuh - butuh proses terpisah + `WebView.setDataDirectorySuffix`.
      Sekarang: tanpa riwayat, cache no-store, cookie sesi dibersihkan saat tab incognito terakhir ditutup.
- [ ] Extractor khusus YouTube - proyek besar tersendiri; sniffing generik sudah ditingkatkan.
- [ ] Dukungan DASH (`.mpd`) - parser + pemilihan representasi + muxing A/V.
- [ ] Uji runtime di device: Wi-Fi only, cosmetic generic, blob preview, batch download
      (kodenya ada dan compile, tapi belum dicoba di emulator/HP).
