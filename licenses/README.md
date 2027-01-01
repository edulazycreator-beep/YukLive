# Lisensi pihak ketiga

| Bagian | Dipakai untuk | Lisensi | Sumber |
|---|---|---|---|
| VDO.Ninja SDK 1.6.2 | OPLCall (`assets/call/vdoninja-sdk.min.js`, tidak diubah) | MPL 2.0 (`MPL-2.0.txt`) | https://github.com/steveseguin/ninjasdk |
| pptx-renderer 1.4.0 | Slide PowerPoint menjadi gambar (`assets/deck/deck.js`) | Apache 2.0 (`pptx-renderer-Apache-2.0.txt`) | https://github.com/aiden0z/pptx-renderer |
| mtx-decompressor 1.9.0 | Font di dalam file PowerPoint | MPL 2.0 (`MPL-2.0.txt`) | https://github.com/ChristopherVR/mtx-decompressor |
| JSZip 3.10.2 | Membaca file PowerPoint | MIT (`JSZip-MIT.md`) | https://github.com/Stuk/jszip |
| Apache ECharts 6.1.0, ZRender 6.1.0 | Grafik di slide | Apache 2.0 (`ECharts-NOTICE.txt`), BSD 3-Clause (`ZRender-BSD-3-Clause.txt`) | https://github.com/apache/echarts |
| Carlito, Liberation Sans, Liberation Serif | Pengganti font Office di slide | OFL 1.1 (`Carlito-OFL.txt`, `Liberation-OFL.txt`) | https://github.com/googlefonts/carlito, https://github.com/liberationfonts/liberation-fonts |
| Host Grotesk, Poppins, Montserrat, Bebas Neue, Anton, Playfair Display, Cinzel, Great Vibes | Tampilan aplikasi dan overlay | OFL 1.1 | berkas `*-OFL.txt` |
| RNNoise 0.1.1 | Peredam bising | BSD 3-Clause (`RNNoise.txt`) | https://github.com/xiph/rnnoise |
| librtmp, LibRtmp-Client-for-Android | Input RTMP (`cpp/rtmp`, dibangun sendiri) | LGPL 2.1 dan Apache 2.0 (`librtmp-NOTICE.txt`, `LibRtmp-Client-Apache-2.0.txt`) | https://github.com/ant-media/LibRtmp-Client-for-Android |
| Pustaka NDI® (`libndi.so`, dibawa Devolay) | Input NDI | ketentuan Vizrt NDI AB | https://ndi.video |
| RootEncoder, UVCAndroid, Media3, srtdroid, Vosk, ZXing, OkHttp, AndroidX | Siaran, input, subtitle, jaringan | Apache 2.0 | lihat `gradle/libs.versions.toml` |

`tools/deck/deck.js` adalah kode sumber halaman pengubah slide. `assets/deck/deck.js` dibuat darinya bersama
pustaka di atas dengan `esbuild --bundle --minify`.
