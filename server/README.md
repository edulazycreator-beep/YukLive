# Server AI OPhoneLive

Perantara antara aplikasi dan provider AI, sekaligus server lisensi dan tempat unduh aplikasinya. API key hanya ada di server.

- `POST /v1/redeem` `{code, device, check}`: menukarkan kode tanpa ID HP. Kodenya terkunci ke HP pertama; `check` hanya memastikan kodenya masih milik HP itu. Penolakan: `used`, `blocked`, `ended`, `forever`, `new` (catatannya tidak ada), `license`.
- `POST /v1/promo` `{promo, device}`: menukarkan kode promo singkat, mis. `2027_baru`. Jawabannya memuat kode lisensi untuk HP itu. Satu HP hanya sekali per kode promo; dari HP yang sama hasilnya tetap sama selama lisensinya masih berlaku. Penolakan: `promo` (tidak dikenali), `promoOver`, `promoFull`, `promoUsed`, `wait` (terlalu banyak tebakan salah), dan yang sama dengan `/v1/redeem`.
- `GET /v1/quota`: sisa jatah untuk kode lisensi di `Authorization: Bearer OPL1-…` dan `X-OPL-Device`.
- **Pembelian Google Play** (`play.go`): edisi Play mengirim `Authorization: Bearer GP1.s.<token>` (langganan) atau `GP1.i.<token>` (Selamanya) di tempat kode lisensi. Server menanyakannya ke Google Play Developer API dengan service account yang diunggah di `/admin` > Pengaturan > Google Play, lalu mengingat jawabannya satu jam. Kuotanya mengikuti paket 1 Bulan, 1 Tahun (juga untuk 3 Bulan), dan Selamanya. Token tidak disimpan, hanya sidiknya. Tanpa kunci, jawabannya 503 `play`.
- `GET /v1/app`: versi terbaru, untuk tombol Cek pembaruan. `/unduh` halaman unduhnya, `/unduh/OPhoneLive.apk` filenya.
- `POST /v1/chat/completions`: bentuk OpenAI. Model, batas panjang, dan kredit ditentukan server; fiturnya dibaca dari `X-OPL-Task` (`titles`, `clips`, `chat`, `overlay`).
- `GET /v1/speech-to-text/realtime`: WebSocket berbentuk sama dengan ElevenLabs Scribe Realtime. Dihitung dari lama suara yang dikirim.
- `GET /v1/remote?room=…` (`remote.go`): WebSocket dari HP untuk remote online, memerlukan lisensi. `/r/{ruang}` halaman remotenya, `/r/{ruang}/api/…` perintah dari browser dengan PIN di header `X-Pin`. Server hanya meneruskan dan tidak menyimpan apa pun. PIN salah 5 kali dari satu alamat dikunci 5 menit. `remote.html` adalah salinan `app/src/main/assets/remote/index.html`; tesnya gagal kalau berbeda.
- `/` dan `/privasi`: beranda dan kebijakan privasi (Indonesia dan Inggris), dipakai juga untuk verifikasi Google.
- `GET /v1/prices`: harga lisensi yang tampil di aplikasi, terbuka untuk umum.
- **Website penjual** (`site.go`): domain kedua, mis. `ophonelive.web.id`, dilayani program yang sama karena port 80 dan 443 hanya bisa dipegang satu program. ZIP-nya diunggah di `/admin` > Rilis > Website, disimpan di `/var/lib/ophonelive/situs/`, sertifikat HTTPS-nya dibuat sendiri, dan `www` dialihkan. Hanya halaman statis. `/pratinjau/` menampilkannya sebelum DNS dipindah, terkurung (CSP sandbox) supaya skripnya tidak bisa menyentuh `/admin`.
- `GET /v1/live` (`live.go`): angka untuk website, bisa dibaca dari domain mana pun: harga, sisa kode promo yang dipilih penjual, unduhan APK yang selesai, jumlah HP yang pernah memakai PRO, dan versi APK. Tidak memuat kode lisensi, ID HP, atau kode promo lain.
- `/admin` (menu Ringkasan, Lisensi, Pembeli, Rilis, Pengaturan; di HP menunya di bawah): pembuat kode lisensi, satu atau banyak sekaligus (ditandatangani di browser penjual; kunci rahasianya tidak pernah dikirim ke server), kode promo (kode lisensinya disiapkan dan ditandatangani di browser, satu untuk tiap HP), unggahan APK, harga lisensi, kuota paket, kredit per fitur, isi ulang (pilihan tetap dan jumlah bebas), pembeli, provider, dan API key.

Aturan kuota: jatah paket 1 Bulan dan 1 Tahun diperbarui tiap 30 hari sejak lisensi ditukarkan, Selamanya hanya sekali. Kenaikan berlaku untuk semua kode; penurunan hanya untuk kode yang dibuat setelahnya. Isi ulang menempel ke ID HP dan tidak hangus. Permintaan yang gagal mengembalikan kreditnya.

Teks dan suara pengguna tidak disimpan dan tidak ditulis ke log. Data ada di satu berkas: `/var/lib/ophonelive/data.json` (berisi API key, jangan dibagikan); APK-nya di `/var/lib/ophonelive/apk/`.

Memeriksa nomor versi sebuah APK: `ophonelive-ai-amd64 apk file.apk`.

Uji: `go test ./...`. Build: `CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o ophonelive-ai-amd64 .` Pasang di VPS: `bash pasang.sh`.

Pustakanya disalin di `vendor/` (coder/websocket, golang.org/x/crypto, net, text), dari rilis resminya di GitHub.
