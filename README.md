# OPhoneLive

Sebelumnya bernama YukLive. Package `com.yuklive.app` sengaja dipertahankan supaya data dan pembaruan tidak terputus.

Aplikasi Android native untuk live streaming dan rekaman, seperti OBS dalam ukuran HP: scene, overlay, mixer audio, dan subtitle live.

**Versi 0.2.0 (build 117, 2 Januari 2027)** · Pengembang: wartamimi · [Halaman unduh](https://ai.wartamimi.web.id/unduh)

- Package: `com.yuklive.app` (build debug: `com.yuklive.app.debug`, supaya bisa terpasang berdampingan)
- minSdk 26 · targetSdk/compileSdk 37 · ABI: arm64-v8a, armeabi-v7a
- Kotlin 2.4 · AGP 9.5 (Kotlin bawaan) · Gradle 9.6 · Compose BOM 2026.09 · Hilt 2.60.1 · KSP 2.3.10

## Yang baru di build 117

- **Crash saat capture card dibuka** (hanya build 116) diperbaiki: dua pustaka kosong untuk menautkan `libuvc` ikut masuk ke APK dan menggantikan `libusb` dan `libjpeg-turbo` yang asli. Build sekarang gagal sendiri kalau pustakanya tidak lengkap.

## Yang baru di build 116

- **Tiga dan empat capture card**: kartu murah memesan jatah USB terbesar untuk resolusi apa pun, jadi kartu ketiga selalu ditolak. Sekarang jatahnya dibagi dan diturunkan sendiri (libuvc buatan sendiri di `cpp/uvc`, lihat `budget.c`).
- **PNG tembus pandang** di input Gambar / Video tidak lagi berlatar hitam.

## Yang baru di build 115

- **Audio Input dipisah**: mikrofon dan soundcard di satu kelompok, capture card di kelompok lain. Jenisnya dicocokkan dengan daftar perangkat USB, dan tombolnya turun ke baris berikutnya supaya tidak ada yang tersembunyi.
- **Soundcard yang baru dicolok** dicari sendiri tiap 1,5 detik selama mixer menyala. Kalau HP belum membuka suaranya, masukan lain dilepas sebentar (tidak saat live atau merekam), lalu ada penjelasannya.
- **Otomatis** dengan soundcard dan capture card sekaligus: soundcard menjadi mikrofon, capture card di kanalnya sendiri.

## Yang baru di build 114

- **Cadangan otomatis**: scene disimpan setiap ada perubahan, ditambah cadangan berkala (paling sering tiap 2 menit, 12 terakhir) yang bisa dikembalikan dari Beranda. File scene yang rusak diganti cadangan terbaru. Setelah crash atau macet, Beranda menawarkan melanjutkan.
- **Beranda**: kamera HP dan perangkat USB terpisah, dengan nama capture card dan audio USB yang tersambung. Buka, simpan, dan cadangan project (.opl) ada di sini. Izin kamera, mikrofon, notifikasi, dan USB diminta di sini.
- **Mixer audio**: Audio Input di atas kanal Mikrofon. Nama kanal mengikuti masukan yang dipakai, dan perangkat USB memakai nama aslinya. Pilihannya diingat.
- **Preview di properti overlay**: contoh hasilnya selalu terlihat selagi diatur.
- **Konfirmasi sebelum mengakhiri rekaman.**

## Yang baru di build 113

- **Audio Input** (dulu Perangkat mikrofon) memakai nama yang mudah dipahami: Microphone HP, Mic headset, Capture card, Audio USB, Bluetooth. Nama teknis dan mikrofon HP yang muncul dua kali tidak ditampilkan lagi.

## Yang baru di build 112

- **Meter suara di Multiview**: kiri dan kanan, di samping Program dan setinggi gambarnya, sama seperti di Studio.

## Yang baru di build 111

- **Jatah AI tiap paket** tampil di halaman Lisensi: kredit AI dan lama subtitle AI, diambil dari server (`quota` di `/v1/prices`). Memerlukan server versi terbaru.
- **Daftar paket disembunyikan** setelah membeli lisensi, dan muncul lagi 7 hari sebelum habis supaya bisa diperpanjang.
- **Tawaran PRO di layar mendatar** lebih lebar dan bisa digulir, jadi keterangannya tidak terpotong.

## Yang baru di build 110

- **Watermark kecil di paket Gratis**, di siaran dan rekaman. Sudutnya bisa dipilih di Pengaturan, dan menyentuhnya di Studio membuka tawaran PRO. Dengan PRO watermark-nya hilang, juga di tengah siaran (`overlay/Watermark.kt`).
- **Uji coba PRO 7 hari** untuk HP yang belum pernah memakai PRO, sekali untuk setiap HP. Hanya di edisi web, dan memerlukan server versi terbaru (`server/trial.go`): tanpa itu tombolnya tidak muncul. Lama, kredit AI, dan jumlah HP per hari diatur di /admin.

## Yang baru di build 109

- **Template dengan latar bergerak**, 12 buah dalam tiga kategori baru: **Pernikahan** (emas klasik, kelopak bunga, cincin, batik), **Pengajian** (kajian rutin, lentera malam, mihrab, kajian subuh), dan **Gereja** (selamat datang, salib di bukit, kaca patri, lilin). Latarnya video 10 detik yang menyambung tanpa putus (`assets/bumper`, digambar sendiri), dan teksnya grafis biasa yang bisa diubah.
- **Font baru** untuk semua teks: Playfair Display, Cinzel, dan Great Vibes.
- **T-Bar diperbaiki:** jari yang masih menahan di ujung tidak lagi membuat kedua scene bertukar terus-menerus. Satu tarikan sekarang selalu satu perpindahan.

## Yang baru di build 107

- **Template bergambar:** tab Template menampilkan gambar templatenya langsung. Jumlahnya bertambah menjadi sekitar 35, dalam kategori Judul, Nama, Info, Layar penuh, dan **3D** (bisa dimiringkan, diberi ketebalan, dan bergerak).
- **Grafis `.opg`:** impor dan ekspor grafis siap pakai. Teks, warna, gambar, dan hitung mundurnya bisa diganti setelah diimpor. Formatnya terbuka dan dijelaskan di `docs/format-opg.md`.
- **T-Bar** di samping tombol TRANSISI (Studio Mode dan Multiview). Ditahan di tengah, kedua gambar tetap bercampur; ditarik balik ke awal, perpindahannya batal.
- **Durasi transisi:** 0,3 sampai 3 detik, atau diketik sendiri dari 0,1 sampai 10 detik.
- **Peringatan di Studio** bisa dimatikan satu per satu: HP panas, internet lambat, internet terputus, satu platform terputus, baterai sedikit, dan input terputus. Yang dimatikan hanya pesannya; perlindungannya tetap jalan.
- **Jadikan HP ini kamera** kembali hanya mengirim ke HP studio lewat Wi-Fi. Kirim output ke RTMP dan NDI dihapus.

## Yang baru di build 105

- **PRO di Google Play:** edisi Play sekarang punya halaman paket (1 bulan, 3 bulan, 1 tahun, Selamanya) dengan Google Play Billing 9.2.1. Harganya dibaca dari Play Console, dalam mata uang pembeli. ID produknya: langganan `ophonelive_pro` dengan paket dasar `1-bulan`, `3-bulan`, `1-tahun`, dan produk sekali beli `ophonelive_pro_selamanya` (`core/license/Shop.kt`).
- Fitur PRO di edisi Play sama dengan edisi web, kecuali NDI (pustakanya belum mendukung halaman memori 16 KB) dan isi ulang kredit AI. Kode lisensi, tombol WhatsApp dan Telegram, serta cek pembaruan sendiri tetap hanya di edisi web.
- **Server** memeriksa pembelian Play langsung ke Google (`server/play.go`). Diperlukan supaya pembeli Play bisa memakai AI dan remote online.

## Yang baru di build 104

- **Edisi Google Play** (`com.wartamimi.ophonelive`), dibangun bersama edisi web dari kode yang sama. Tidak menjual apa pun: lisensi, fitur PRO, NDI, kredit AI, dan cek pembaruan sendiri tidak ada di sana. Hasilnya AAB yang bertanda tangan, dan isinya diperiksa otomatis di setiap build (halaman 16 KB, izin, sisa kode penjualan). Bedanya diatur di `core/Edition.kt` dan `app/src/play`.
- **Izin akses semua file** yang dibawa pustaka capture card dibuang dari kedua edisi. Aplikasi tidak pernah memakainya.
- **Kebijakan privasi** bisa dibuka dari Pengaturan > Tentang.
- Pilihan bahasa di Pengaturan menunjuk bahasa yang benar-benar tampil.

## Yang baru di build 103

- **Remote online** (PRO): kendalikan siaran dari browser mana saja lewat internet, juga saat HP memakai data seluler. Tautan acak dan PIN 6 angka dibuat baru setiap kali dinyalakan. Memerlukan server versi terbaru (`server/remote.go`); siarannya sendiri tidak lewat server. Remote Wi-Fi tetap gratis.

## Yang baru di build 102

- **Live ke beberapa platform sekaligus** (PRO): sampai 3 tujuan dengan sekali tekan LIVE. Videonya dikompres sekali, jadi yang bertambah hanya kebutuhan upload. Tiap platform punya sambungannya sendiri: kalau satu putus, yang lain tetap jalan.
- **Harga lisensi** tidak ditampilkan sebelum HP pernah tersambung ke internet, supaya tidak ada harga bawaan yang sudah lama.

## Yang baru di build 101

- **Video lanjut dari posisi terakhir:** tombol baru di bar media dan di properti video. Kalau menyala, pindah scene tidak mengulang video dari awal.
- **Soundcard USB** langsung muncul saat dicolok dan hilang saat dicabut, tanpa membuka ulang tab Audio. Soundcard yang tadi dipilih otomatis dipakai lagi saat dicolok kembali, dan suaranya tidak dobel di kanal Mikrofon.
- **Jadikan HP ini kamera** bisa mengirim langsung ke server RTMP/RTMPS dan sebagai source NDI (PRO), lengkap dengan suara mikrofon, selain ke HP studio.
- **Kontrol kamera lengkap** di mode itu: lensa, 24 sampai 60 fps, kualitas kiriman, kecerahan, ISO dan shutter, fokus (ketuk, kunci, manual), warna cahaya, stabilisasi, dan garis bantu.
- **Beranda** tidak lagi menampilkan Scene Terakhir, supaya scene tidak berganti karena tertekan.
- **Layar tetap menyala** selama live atau merekam, di halaman mana pun.

## Yang baru di build 100

- **Pindah ke scene kamera HP** tidak lagi gelap, terlalu terang, lalu beku sebentar. Kamera yang dipakai salah satu scene tetap menyala selama Studio terbuka, kecuali HP terlalu panas saat live.

## Yang baru di build 99

- **Kamera HP bersama capture card:** siaran tidak lagi ikut turun ke kecepatan kamera. Program punya iramanya sendiri, dan kamera hanya salah satu input.
- **Kamera HP saat siaran 60 fps:** kalau kameranya tidak punya 60 fps, dipakai 30 fps, bukan pilihan pertama di daftar HP yang bisa hanya beberapa fps.

## Yang baru di build 98

- **Capture card 50 dan 60 fps** tidak lagi tampil hanya belasan gambar per detik. Jam siarannya mengabaikan gambar yang datang terlalu cepat, padahal setelah itu Android tidak mengabarkan gambar berikutnya.
- **Multiview:** panel Program dan Preview tidak lagi menyisakan bagian hitam di bawah.
- **Garis safe area** lebih tipis dan tembus pandang.
- **Format gambar MJPEG atau YUY2** bisa dipilih untuk setiap resolusi capture card.

## Yang baru di build 97

- **Multiview:** baris bawah tidak lagi tertinggal hitam saat susunan kotaknya berganti.
- **Properti capture card** lebih ringkas: bagian Lanjutan dihapus. Jumlah gambar yang benar-benar datang tampil di bawah pilihan resolusi, dan tombol Sambungkan ulang muncul kalau kartunya bermasalah.

## Yang baru di build 96

- **Beberapa capture card sekaligus** lewat hub USB, di slot A sampai D. Tiap kartu punya sambungan, format, dan pemulihannya sendiri. Pindah scene tidak memutus kartu mana pun.
- **Pilihan sampai 4K 60 fps** per kartu: 480p sampai 4K DCI dengan 24, 25, 30, 50, atau 60 fps. Yang tidak ditawarkan kartunya tampil redup.
- **Lebih ringan:** encoder cadangan dan pengecekan USB dari pustaka dimatikan untuk tiap kartu, hanya kartu yang dipakai scene yang menyala, dan kartu yang tayang didahulukan.
- **Jalur USB yang penuh:** format otomatis turun ke 720p 30 fps saat ada lebih dari satu kartu, dan aplikasi memberi tahu kalau jalurnya penuh.

Berapa kartu yang sanggup berjalan bersamaan bergantung pada HP, hub, dan kartunya.

## Yang baru di build 95

- **Transisi:** Fade mencampur kedua scene, tidak lagi lewat layar hitam. Cut, Slide, Wipe, dan Move menunggu gambar scene tujuan siap dulu, jadi tidak ada layar hitam di antaranya.
- **Kamera:** siaran tidak lagi membeku saat kamera sedang dibuka.
- **Stinger** menutupi teks dan gambar overlay juga. Kalau file videonya hilang, scene tetap berganti dengan Fade.
- **Multiview:** nama scene punya baris sendiri dan tidak menutupi gambar.
- **Overlay setengah transparan** tidak lagi lebih gelap di siaran dan rekaman daripada di layar HP.
- **Mikrofon** tersambung sendiri lagi setelah dipakai aplikasi lain.
- **Memori:** gambar overlay dilepas saat tidak live atau merekam, dan putar ulang dibatasi sesuai memori HP.
- **Lepas dari font emoji Google:** aplikasi tidak lagi ikut ditutup Android saat Google Play Services memperbarui dirinya.
- **Hapus latar dan ikut wajah** jalan di versi rilis. Sebelumnya ML Kit terpotong saat APK rilis dirapikan, jadi keduanya hanya jalan di versi debug.
- **Tombol ganda dihapus**, misalnya Simpan project di Pengaturan, yang juga ada di panel Kontrol.

## Yang baru di 0.2.0

- **Kode promo** singkat, misalnya `2027_baru`: satu HP hanya bisa memakainya sekali. Dibuat di halaman `/admin` server.
- **Lisensi tanpa ID HP:** kode terkunci ke HP pertama yang menukarkannya, dan masa berlakunya mulai saat itu.
- **Isi ulang kredit AI** dengan jumlah bebas, harga dalam rupiah dan dolar AS, dan tombol **Cek pembaruan**.
- **Paket:** Multiview gratis, OPLCall memerlukan PRO. Pilihan penyedia AI dan API key AI sendiri dihapus.
- **Capture card:** izin USB diminta lagi kalau pertanyaannya hilang, dan format lain dicoba kalau gambarnya tidak datang.
- **YouTube:** alamat dan stream key yang salah tempel dirapikan, dan key yang ditolak dibedakan dari jaringan yang memblokir.
- **Kamera kedua** dicoba langsung, tidak lagi ditolak hanya karena daftar resmi HP kosong.

Build 95 sudah diuji di emulator Android 14, termasuk APK rilisnya. Capture card dan kamera kedua masih menunggu uji di HP yang dulu bermasalah.

## Isi aplikasi

- **Input:** kamera HP (dengan smooth zoom), kamera kedua, capture card USB (beberapa sekaligus), video dan foto, playlist media, PowerPoint dan PDF, layar HP, halaman web yang bisa dikontrol, OPLCall (tamu jarak jauh lewat tautan), HP lain sebagai kamera, NDI, dan kamera Wi-Fi (RTSP, SRT, RTMP, HTTP-FLV).
- **Studio:** scene dengan transisi, Studio Mode, multiview, output 16:9 dan 9:16 sekaligus (kedua panggung tampil bersamaan), meter audio master, chroma key untuk video dan gambar, putar ulang, remote control lewat browser, pindah scene otomatis, perintah suara, dan Asisten AI.
- **Suara:** mixer per kanal, musik, efek suara, dan Radio Online (direktori terbuka radio-browser.info).
- **Tes HP:** sebelum live, aplikasi mengukur encoder, kamera, dan kecepatan upload, lalu menyarankan dan menerapkan setelan yang sanggup dipakai.
- **Subtitle live:** mesin bawaan HP atau Vosk (offline), dan subtitle AI untuk pemilik lisensi PRO.
- **Project:** semua scene beserta medianya disimpan ke satu file `.opl` (ZIP). Stream key dan API key tidak pernah ikut.

## Gratis dan PRO

| Gratis | PRO |
|---|---|
| Watermark kecil di siaran dan rekaman | Tanpa watermark |
| Scene, overlay, mixer, rekaman, Studio Mode, Multiview | Output 16:9 dan 9:16 sekaligus |
| Semua input selain NDI dan OPLCall | NDI dan OPLCall |
| AI yang jalan di HP: hapus atau buramkan latar, ikut wajah, peredam bising | AI lewat internet dengan kredit: judul, saran klip, asisten chat, overlay otomatis |
| Subtitle mesin HP dan Vosk, pindah scene otomatis, perintah suara | Subtitle AI, 4K, putar ulang, rekaman bersih |

Paket PRO: 1 Bulan, 1 Tahun, dan Selamanya. Harga dan kuotanya diatur di server, tanpa memperbarui aplikasi.

## Arsitektur

```
Sumber video ─┐                       ┌─> Encoder H.264/H.265 ─> RTMP/RTMPS/SRT/RTSP
 Kamera HP     │   SurfaceTexture      │                        └> Rekam MP4 (opsional)
 Capture USB   ├─> (OpenGL ES) ─> Filter overlay ─┤
 Wi-Fi         │   RootEncoder         (bitmap overlay + subtitle)       
               ┘                       └─> Preview (SurfaceView)

Audio: Mic / USB / Wi-Fi ─> AudioMixer (gain, mute, VU) ─> AAC encoder
                                         └─> Speech-to-text (Android / Vosk)
```

| Paket | Isi |
|---|---|
| `stream/` | `StreamEngine` (inti: prepare, preview, live, reconnect, ABR, rekam, ganti sumber, throttle panas), `StreamCompositor` (overlay+subtitle ~30 fps), `StreamService` (foreground service + notifikasi "Akhiri") |
| `video/` | `CameraController` (lensa, smooth zoom, kontrol manual), `SecondCamera`, `UvcHub` dan `UvcVideoSource` (capture card), `PlaylistVideoSource`, `network/` (ExoPlayer, SRT), `ndi/` (jembatan C di `cpp/ndi_jni.c`), `deck/` (PowerPoint & PDF menjadi gambar), `call/` (OPLCall), `WebVideoSource` |
| `audio/` | `AudioMixer` (AudioSource RootEncoder + mixer + tap PCM), `MixerPlayer` (ExoPlayer yang suaranya masuk mixer), `radio/` (Radio Online), `PcmUtils` |
| `ai/` | Asisten AI dan sambungan ke server OPhoneLive |
| `overlay/` | Model layer & scene, `OverlayRepository` (JSON), `OverlayRenderer` (Canvas), `OverlayFilterRender` (GL), `FontRegistry` |
| `subtitle/` | `SubtitleEngine` (potongan kata, auto-clear, transkrip, ekspor), `SubtitleRenderer` (animasi kinetik), `engine/` (Android STT, Vosk, subtitle AI, unduh model) |
| `core/` | Pengaturan (DataStore), tujuan stream + enkripsi Keystore, `device/` (baterai/suhu/termal/internet, tes HP, saran setelan), `project/` (file `.opl`), `license/` (paket, kode lisensi, kode promo, harga) |
| `feature/` | Layar Compose: Beranda, Studio, Pengaturan, Subtitle, Tujuan Stream, Mode kamera, Tes HP, Asisten AI, Lisensi |
| `assets/` | `remote/` (halaman web controller), `call/` (sisi aplikasi OPLCall), `deck/` (pengubah slide; sumbernya di `tools/deck`) |
| `server/` (di akar repo) | Server lisensi, kode promo, harga, kuota AI, halaman unduh, dan hosting website, ditulis dengan Go |

## Library

| Kebutuhan | Library |
|---|---|
| Encoder + RTMP/RTMPS/SRT/RTSP + pipeline GL | RootEncoder 2.8.2 (pedroSG94, JitPack) |
| Capture card UVC | UVCAndroid 1.0.13, dengan libuvc yang diubah di `app/src/main/cpp/uvc` (BSD) |
| Input jaringan | Media3 ExoPlayer 1.11.0 (+ RTSP, RTMP) |
| Input SRT | srtdroid 1.10.1 |
| STT offline | Vosk 0.3.75 |
| QR code | ZXing core 3.5.3 |
| NDI | `libndi.so` dari Devolay 2.1.1 |
| Hapus latar dan ikut wajah | ML Kit (selfie segmentation, face detection) |
| Peredam bising | RNNoise |
| Subtitle AI | OkHttp 4.12.0 (WebSocket) |
| PowerPoint | pptx-renderer 1.4.0 di WebView |
| Panggilan jarak jauh | VDO.Ninja SDK 1.6.2 di WebView |

## Catatan penting

- **Subtitle dari audio stream** memakai `RecognizerIntent.EXTRA_AUDIO_SOURCE`, hanya tersedia di Android 13+. Di Android 12 ke bawah, mesin Android hanya mendengar mic; pakai Vosk untuk menerjemahkan audio stream.
- **Model Vosk Bahasa Indonesia** belum ada di daftar resmi Vosk. Aplikasi menyediakan model Inggris + kolom URL .zip untuk model lain.
- **Ukuran halaman 16 KB** sudah didukung semua pustaka native kecuali `libndi` (pustaka tertutup dari NDI, belum ada versi barunya). Android menampilkan peringatannya di APK debug; versi release tetap jalan dalam mode kompatibilitas.
- **Capture card dan webcam USB** memerlukan izin kamera sebelum izin USB. Di sebagian HP, OTG harus dinyalakan dulu di Pengaturan.
- **NDI.** Yang dipakai dari Devolay hanya `libndi.so`. Jembatan JNI bawaannya (`libdevolay-natives.so`) tidak membawa pustaka standar C++, jadi tidak pernah bisa dimuat di Android; gantinya ada di `cpp/ndi_jni.c`.
- **OPLCall** bergantung pada layanan gratis VDO.Ninja untuk mempertemukan kedua perangkat. Gambar dan suaranya dikirim langsung antar perangkat.
- **TikTok & Instagram** memberi server URL baru tiap sesi; salin dari Live Producer / Live Studio sebelum siaran.
- **Plugin VST 3 tidak bisa dipakai di Android.** SDK-nya tidak mendukung Android, dan plugin yang dijual hanya dikompilasi untuk Windows, macOS, dan Linux. Efek suara karena itu dibuat langsung di `audio/`.

## Build lewat GitHub Actions

Setiap push ke `main`, tag `v*`, pull request, atau tombol **Run workflow** menghasilkan artifact `OPhoneLive-debug-N` dan `OPhoneLive-release-N`. `N` adalah nomor build, sekaligus `versionCode`. Yang dibagikan ke pengguna adalah versi release.

### Signing release (GitHub Secrets)

1. Buat keystore sekali saja (jangan di-commit):
   ```bash
   keytool -genkeypair -v -keystore yuklive-release.jks -alias yuklive \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Ubah jadi base64:
   ```bash
   base64 -w 0 yuklive-release.jks > keystore.b64      # Linux
   base64 -i yuklive-release.jks -o keystore.b64       # macOS
   ```
3. GitHub → **Settings → Secrets and variables → Actions**, isi `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

Tanpa secret, APK release tetap dibangun tapi tidak ditandatangani. APK debug memakai kunci yang sama kalau secret-nya ada; kalau tidak, kuncinya bisa berbeda di setiap build.

### Login Google (stream key YouTube), sedang dinonaktifkan

Tombolnya disembunyikan dulu (`GOOGLE_LOGIN = false` di `YouTubeSection.kt`); stream key disalin dari YouTube Studio. Langkah di bawah berlaku kalau dinyalakan lagi.

Tombol **Masuk dengan Google** memakai layanan Google di HP (`AuthorizationClient`) dengan izin `https://www.googleapis.com/auth/youtube`. Tidak ada client ID atau rahasia di dalam aplikasi: Google mengenali aplikasi dari nama paket dan SHA-1 tanda tangannya. Jadi signing di atas harus diisi dulu, supaya SHA-1-nya tetap.

1. [Google Cloud Console](https://console.cloud.google.com): buat proyek, lalu aktifkan **YouTube Data API v3**.
2. **Google Auth Platform → Branding / Audience / Data Access**: isi nama aplikasi dan email, pilih **External**, tambahkan scope `.../auth/youtube`.
3. **Clients → Create client → Android**: nama paket `com.yuklive.app` dan SHA-1 dari `keytool -list -v -keystore yuklive-release.jks`. Untuk APK debug, buat satu client lagi dengan `com.yuklive.app.debug`.
4. Selama status **Testing**, tambahkan email penguji. Untuk umum, tekan **Publish app** dan ajukan verifikasi.

Kalau pendaftarannya belum cocok, dialognya menampilkan nama paket dan SHA-1 APK yang sedang terpasang.

### Lisensi PRO

Paket, harga bawaan, serta nomor WhatsApp dan nama Telegram penjual ada di satu berkas: `core/license/Plan.kt`. Kode lisensi (paket, nomor kode, dan lama berlaku) ditandatangani ECDSA P-256 dengan kunci rahasia milik pengembang di browsernya; aplikasi hanya membawa kunci publiknya.

- Kode ditukarkan sekali lewat server, lalu terkunci ke HP itu. Setelah aktif, lisensinya tetap berlaku tanpa internet. Aplikasi sesekali bertanya ke server untuk mengetahui kode yang dipindah atau dimatikan. Kode lama yang memuat ID HP tetap berlaku.
- Kode promo adalah nama singkat untuk sekumpulan kode lisensi yang sudah ditandatangani, satu untuk tiap HP, jadi server tidak pernah memerlukan kunci rahasianya.
- `LICENSE_PUBLIC_KEY` sudah berisi kunci publik penjual (SPKI, base64), jadi fitur PRO perlu lisensi. Jangan diganti setelah ada yang terjual: kode lama tidak akan dikenali.
- Harga yang tampil dibaca dari server AI (`/v1/prices`); yang ada di `Plan.kt` hanya bawaan. Server dan cara pasangnya: [`server/README.md`](server/README.md).
- **Kunci rahasianya tidak boleh masuk ke repo atau aplikasi.** Siapa pun yang memegangnya bisa membuat kode.
- ID HP dibuat dari `ANDROID_ID`, yang nilainya bergantung pada kunci tanda tangan APK. Jadi keystore tetap (di atas) harus sudah dipakai sebelum lisensi pertama dijual; kalau keystore diganti, semua ID HP ikut berubah.
- Selama repo ini publik, orang lain bisa membangun versi tanpa pemeriksaan lisensi.

## Build lokal

JDK 17 + Android SDK (platform 37): `./gradlew assembleDebug`.
Untuk release lokal, buat `keystore.properties` (sudah di `.gitignore`) berisi `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

## Lisensi pihak ketiga

Daftar lengkap ada di [`licenses/README.md`](licenses/README.md).

Tidak ada API key di dalam kode atau APK. AI yang memakai internet berjalan lewat server OPhoneLive, dan API key penyedianya hanya ada di server itu. API key YouTube untuk overlay chat diisi pengguna sendiri.

Pustaka NDI® milik Vizrt NDI AB punya ketentuan lisensinya sendiri. Periksa ketentuan untuk Android di https://ndi.video sebelum merilis aplikasi ke publik. NDI® adalah merek dagang terdaftar milik Vizrt NDI AB.
