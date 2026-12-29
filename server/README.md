# Server AI OPhoneLive

Perantara antara aplikasi dan provider AI, supaya pembeli lisensi PRO tidak perlu API key sendiri. API key hanya ada di server.

- `GET /v1/quota`: sisa jatah untuk kode lisensi di `Authorization: Bearer OPL1-…`.
- `POST /v1/chat/completions`: bentuk OpenAI. Model, batas panjang, dan kredit ditentukan server; fiturnya dibaca dari `X-OPL-Task` (`titles`, `clips`, `chat`, `overlay`).
- `GET /v1/speech-to-text/realtime`: WebSocket berbentuk sama dengan ElevenLabs Scribe Realtime. Dihitung dari lama suara yang dikirim.
- `/` dan `/privasi`: beranda dan kebijakan privasi (Indonesia dan Inggris), dipakai juga untuk verifikasi Google.
- `GET /v1/prices`: harga lisensi yang tampil di aplikasi, terbuka untuk umum.
- `/admin`: pembuat kode lisensi (ditandatangani di browser penjual; kunci rahasianya tidak pernah dikirim ke server), pengaturan harga lisensi, kuota paket, kredit per fitur, isi ulang, pembeli, provider, dan API key.

Aturan kuota: jatah paket 1 Bulan dan 1 Tahun diperbarui tiap 30 hari sejak lisensi dibuat, Selamanya hanya sekali. Kenaikan berlaku untuk semua kode; penurunan hanya untuk kode yang dibuat setelahnya. Isi ulang menempel ke ID HP dan tidak hangus. Permintaan yang gagal mengembalikan kreditnya.

Teks dan suara pengguna tidak disimpan dan tidak ditulis ke log. Data ada di satu berkas: `/var/lib/ophonelive/data.json` (berisi API key, jangan dibagikan).

Uji: `go test ./...`. Build: `CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o ophonelive-ai-amd64 .` Pasang di VPS: `bash pasang.sh`.

Pustakanya disalin di `vendor/` (coder/websocket, golang.org/x/crypto, net, text), dari rilis resminya di GitHub.
