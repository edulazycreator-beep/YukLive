# Format .opg (OPhoneLive Graphics)

Satu grafis siap pakai untuk siaran (judul, nama, layar pembuka, grafis 3D), seperti `.gtzip` di vMix. Isinya ZIP biasa:

```
judul.opg
├── manifest.json
├── graphic.json
├── assets/   gambar PNG, JPG, atau WebP (boleh tidak ada)
└── fonts/    font TTF atau OTF (boleh tidak ada)
```

Cara termudah membuatnya: aplikasi OPG Designer (folder `designer/`).

## manifest.json

```json
{ "format": "OPhoneLive Graphics", "version": 1, "name": "Judul acara" }
```

`format` dan `version` wajib. Nama maksimal 32 huruf.

## graphic.json

```json
{
  "box": [0.2, 0.05, 0.8, 0.2],
  "layers": [
    { "type": "Shape", "name": "Latar", "x": 0.5, "y": 0.125, "w": 0.6, "h": 0.15, "fill": "#14080E", "fill2": "#519D48" },
    { "type": "Text", "name": "Judul", "text": "Judul Acara", "x": 0.5, "y": 0.125, "textSize": 0.08, "textColor": "#FFFFFF", "w": 0.5 }
  ]
}
```

- `layers`: urut dari yang paling bawah, paling banyak 80.
- `box`: area yang ditempati grafisnya (kiri, atas, kanan, bawah). Tanpa `box` = selayar penuh.
- Semua posisi dan ukuran adalah pecahan frame 16:9. `x`, `y` = titik tengah layer. Ukuran teks dan tebal garis = pecahan tinggi frame.
- Warna: `"#RRGGBB"`, `"#AARRGGBB"`, atau angka ARGB 32-bit.

File yang diekspor aplikasi memakai `"graphic": { … }` (grafisnya utuh, dengan isi di `parts`) sebagai ganti `layers` dan `box`. Keduanya bisa dibuka.

### Jenis layer

| `type` | Isi |
|---|---|
| `Text` | `text`, `font`, `weight` (400-900), `textSize`, `textColor`, `strokeWidth`, `strokeColor`, `bgEnabled`, `bgColor`, `align` (-1 kiri, 0 tengah, 1 kanan). `w` = lebar terbesar; teks yang lebih panjang dikecilkan |
| `Shape` | `shape` (`Box`, `Oval`, `Slant`), `w`, `h`, `fill`, `fill2` (gradasi), `fillDown`, `corner` (0-0.5) |
| `Image` | `image` (mis. `assets/logo.png`); lebarnya `scale` x seperempat frame |
| `Clock` | `clockMode` (`Clock`, `Timer`, `Countdown`, `Stopwatch`), `countdown` (detik), `tEnd` (teks saat habis) |
| `Ticker` | `text`, `tickerSpeed`; selalu selebar grafisnya |
| `LiveBadge`, `LowerThird`, `QrCode` | `text`, `subText` |

Berlaku untuk semua jenis: `name`, `opacity`, `rotation`, `scale`, `bw` dan `bc` (bingkai).

`font`: `hostgrotesk`, `poppins`, `montserrat`, `bebasneue`, `anton`, atau `custom:NamaFile.ttf` yang ada di folder `fonts/`.

### 3D

- `tiltX`, `tiltY`: kemiringan dalam derajat (-80 sampai 80)
- `depth`: ketebalan, pecahan tinggi frame (0 sampai 0.2), dan `depthColor` warna sisinya
- `motion`: `None`, `Swing`, `Spin`, `Float`, atau `Pulse`

Ketiganya bisa dipasang di satu layer, atau di grafisnya (bentuk `graphic`).

Nama kolom yang tidak dikenal diabaikan. Batas: 60 MB per file, 20 MB per gambar atau font.
