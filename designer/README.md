# OPG Designer

Aplikasi Android terpisah (`com.wartamimi.opgdesigner`) untuk merancang grafis siaran dan menyimpannya sebagai `.opg`, yang dibuka di OPhoneLive lewat Studio > Tambah input > Template > Impor .opg. Formatnya: [docs/format-opg.md](../docs/format-opg.md).

- Build: workflow **OPG Designer**, hasilnya artifact `OPG-Designer-<nomor>`. Nomor build = `versionCode`. Kunci tanda tangannya sama dengan OPhoneLive.
- Tanpa izin Android apa pun dan tanpa internet. Gambar, font, dan file dipilih lewat pemilih file sistem.

## Susunan

| Bagian | Isi |
|---|---|
| `core/Renderer.kt`, `Images.kt`, `Templates.kt`, `FontRegistry.kt` | Disalin dari `app/.../overlay`. **Kalau penggambar di OPhoneLive berubah, ubah juga di sini**, supaya hasilnya tetap sama. |
| `core/Design.kt` | Satu rancangan: lapisan di koordinat frame, dan pengaturan grafis utuhnya. `packed()` menjadikannya satu grafis seperti di `.opg`. |
| `core/OpgJson.kt`, `OpgFile.kt` | Baca dan tulis `.opg`. |
| `core/DesignStore.kt` | Rancangan di `filesDir/designs`, gambar di `filesDir/images`. |
| `ui/Stage.kt` | Kanvas: geser, tarik, putar, cubit, garis bantu. |
| `ui/Panels.kt` | Tab Lapisan, Isi, Gaya, Posisi, 3D, Grafis. |
