package com.yuklive.app.overlay

import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.stream.gl.Cutout
import java.util.UUID

enum class LayerType {
    Text, Image, LowerThird, Clock, LiveBadge, Ticker, Video, Chat, Music,
    /** Subtitle live. Gayanya global (layar Subtitle); posisi & ukuran per layer. */
    Subtitle,
    Slideshow, QrCode, Scoreboard,
    /** Radio internet: hanya suara, berbunyi selama scene-nya tayang. */
    Radio,
}

/** Hanya terdengar, tidak ada gambarnya di panggung. */
val LayerType.isSound: Boolean get() = this == LayerType.Music || this == LayerType.Radio

/** Satu file di input Playlist. */
data class MediaTrack(val id: String = UUID.randomUUID().toString(), val uri: String, val name: String, val video: Boolean)

enum class ClockMode { Clock, Timer, Countdown, Stopwatch }

enum class LayerAnim { None, Fade, Slide, Pop }

/**
 * Satu layer overlay. Posisi (x, y) = titik tengah dalam koordinat 0..1 dari frame stream.
 * Ukuran teks = pecahan dari tinggi frame supaya hasilnya sama di 720p, 1080p, maupun 4K.
 */
data class OverlayLayer(
    val id: String = UUID.randomUUID().toString(),
    val type: LayerType,
    val name: String,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    // Teks
    val text: String = "",
    val subText: String = "",
    val fontKey: String = FontRegistry.KEY_HOST,
    val fontWeight: Int = 700,
    val textSize: Float = 0.06f,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val strokeColor: Int = 0xFF000000.toInt(),
    val strokeWidth: Float = 0f,
    val bgColor: Int = 0xCC000000.toInt(),
    val bgEnabled: Boolean = false,
    // Gambar
    val imagePath: String? = null,
    // Jam / timer / countdown
    val clockMode: ClockMode = ClockMode.Clock,
    val countdownSeconds: Int = 300,
    val timerStartedAt: Long = System.currentTimeMillis(),
    /** Timer dijeda: waktu berhenti di [timerAccumMs]. */
    val timerPaused: Boolean = false,
    /** Waktu yang sudah berjalan sebelum jeda terakhir (ms). */
    val timerAccumMs: Long = 0L,
    /** Teks saat hitung mundur habis (mis. "Mulai!"). */
    val timerEndText: String = "",
    // Running text
    val tickerSpeed: Float = 0.12f,
    // Animasi
    val animIn: LayerAnim = LayerAnim.Fade,
    val animOut: LayerAnim = LayerAnim.Fade,
    // Video (kamera, capture card, Wi-Fi, file, color bar): kotak bebas seperti OBS.
    val videoSource: SourceKind = SourceKind.Camera,
    /**
     * Alamat input: URI file, alamat web, nama source NDI, tanda pengenal HP kamera, atau tanda
     * pengenal pengirim Wi-Fi (pengaturannya disimpan terenkripsi, tidak di sini). Radio: alamat siarannya.
     */
    val mediaUri: String? = null,
    /** Bentuk asli foto atau videonya (lebar : tinggi). 0 = belum diketahui. */
    val mediaRatio: Float = 0f,
    /** Lebar & tinggi kotak video sebagai pecahan frame (1 = selebar/setinggi layar). */
    val w: Float = 1f,
    val h: Float = 1f,
    /** Suara input ini saja (0..2), sebelum volume kanalnya di mixer. */
    val volume: Float = 1f,
    val muted: Boolean = false,
    /** File video diputar berulang. */
    val loop: Boolean = true,
    /** File video dilanjutkan dari posisi terakhirnya saat scene-nya tayang lagi. */
    val resume: Boolean = false,
    /** NDI: minta versi gambar kecil dari pengirim. */
    val ndiLow: Boolean = false,
    /** Potongan tepi sumber video (pecahan 0..0,45). */
    val cropL: Float = 0f,
    val cropT: Float = 0f,
    val cropR: Float = 0f,
    val cropB: Float = 0f,
    // Filter video
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val mirror: Boolean = false,
    val chromaKey: Boolean = false,
    val keyColor: Int = 0xFF00FF00.toInt(),
    val keySimilarity: Float = 0.35f,
    val keySmooth: Float = 0.08f,
    /** Gambar: hanya hapus latar yang menyambung dari tepi, jadi warna yang sama di dalam objek tetap utuh. */
    val keyOutside: Boolean = false,
    /** LUT warna: "preset:<id>" / "file:<nama>" / kosong. */
    val lut: String = "",
    val lutMix: Float = 1f,
    /** AI: latar di belakang orang dihapus atau diburamkan. */
    val cutout: Cutout = Cutout.Off,
    /** AI: potongan gambar bergeser mengikuti wajah. */
    val followFace: Boolean = false,
    // Bingkai untuk layer berbentuk kotak (video, gambar, slideshow, QR)
    /** Tebal bingkai = pecahan tinggi frame; 0 = tanpa bingkai. */
    val borderWidth: Float = 0f,
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    /** Sudut membulat = pecahan sisi terpendek (0..0,5). */
    val corner: Float = 0f,
    /** Pola color bar: 0 = bar penuh (EBU), 1 = SMPTE HD. */
    val barStyle: Int = 0,
    /** Warna input "Warna polos". */
    val fillColor: Int = 0xFF0A84FF.toInt(),
    // Slideshow; [slideSeconds] juga dipakai foto di Playlist
    val slides: List<String> = emptyList(),
    val slideSeconds: Int = 5,
    // Playlist
    val tracks: List<MediaTrack> = emptyList(),
    val shuffle: Boolean = false,
    /** Penuhi kotak dengan memotong tepinya; false = seluruh gambar terlihat. */
    val fill: Boolean = false,
    // Papan skor
    val scoreA: Int = 0,
    val scoreB: Int = 0,
    // Chat YouTube
    val chatVideo: String = "",
    val chatLines: Int = 5,
)

data class Scene(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val source: SourceKind = SourceKind.ColorBar,
    val layers: List<OverlayLayer> = emptyList(),
    /** File gambar/video (content URI) untuk sumber [SourceKind.Media]. */
    val mediaUri: String? = null,
    /**
     * Tata letak vertikal (9:16) untuk mode output "Keduanya". Layer Video di sini = gambar
     * Program horizontal (bisa digeser, di-resize, di-crop); overlay lain khusus vertikal.
     */
    val verticalLayers: List<OverlayLayer> = defaultVerticalLayers(),
)

data class OverlayDocument(
    val scenes: List<Scene> = listOf(Scene(name = "Scene 1")),
    val activeSceneId: String? = null,
) {
    val activeScene: Scene get() = scenes.firstOrNull { it.id == activeSceneId } ?: scenes.first()

    companion object {
        const val MAX_SCENES = 8
    }
}

object LayerDefaults {
    fun create(type: LayerType, name: String): OverlayLayer = when (type) {
        LayerType.Text -> OverlayLayer(type = type, name = name, text = "OPhoneLive", y = 0.2f)
        LayerType.Image -> OverlayLayer(type = type, name = name, x = 0.88f, y = 0.14f, scale = 0.6f)
        LayerType.LowerThird -> OverlayLayer(
            type = type, name = name, text = "Nama Pembicara", subText = "Jabatan",
            x = 0.28f, y = 0.8f, textSize = 0.05f, bgEnabled = true,
            animIn = LayerAnim.Slide, animOut = LayerAnim.Slide,
        )
        LayerType.Clock -> OverlayLayer(type = type, name = name, x = 0.9f, y = 0.08f, textSize = 0.045f, bgEnabled = true)
        LayerType.LiveBadge -> OverlayLayer(type = type, name = name, x = 0.08f, y = 0.08f, textSize = 0.04f, animIn = LayerAnim.Pop).badgeLook()
        LayerType.Ticker -> OverlayLayer(
            type = type, name = name, text = "Selamat datang di siaran langsung kami",
            y = 0.95f, textSize = 0.04f, bgEnabled = true,
        )
        LayerType.Video -> OverlayLayer(
            type = type, name = name, animIn = LayerAnim.None, animOut = LayerAnim.None,
        )
        // Titik (0,5 ; 0,5) = posisi dasar dari pengaturan subtitle (atas / tengah / bawah).
        LayerType.Subtitle -> OverlayLayer(type = type, name = name, animIn = LayerAnim.None, animOut = LayerAnim.None)
        LayerType.Music, LayerType.Radio -> OverlayLayer(type = type, name = name, animIn = LayerAnim.None, animOut = LayerAnim.None)
        LayerType.Slideshow -> OverlayLayer(type = type, name = name, x = 0.8f, y = 0.24f, w = SLIDE_BOX, h = SLIDE_BOX)
        LayerType.QrCode -> OverlayLayer(
            type = type, name = name, x = 0.88f, y = 0.78f, scale = 0.6f,
            textColor = 0xFF000000.toInt(), bgColor = 0xFFFFFFFF.toInt(), corner = 0.06f,
        )
        LayerType.Scoreboard -> OverlayLayer(
            type = type, name = name, text = "TIM A", subText = "TIM B", y = 0.1f, textSize = 0.05f, bgEnabled = true,
            bgColor = 0xE614080E.toInt(),
        )
        LayerType.Chat -> OverlayLayer(
            type = type, name = name, x = 0.2f, y = 0.6f, textSize = 0.032f, bgEnabled = true,
            bgColor = 0x99000000.toInt(), textColor = 0xFFFFFFFF.toInt(), strokeColor = 0xFFFFCC00.toInt(), fontWeight = 400,
        )
    }

    /** Ukuran awal kotak slideshow. */
    const val SLIDE_BOX = 0.32f

    /** Tampilan bawaan badge LIVE: teks putih tebal di atas merah. */
    fun OverlayLayer.badgeLook() = copy(
        bgEnabled = true, bgColor = 0xFFFF3B30.toInt(), textColor = 0xFFFFFFFF.toInt(), fontWeight = 800, strokeWidth = 0f,
    )

    /** Source video layar penuh. */
    fun video(kind: SourceKind, mediaUri: String?, name: String): OverlayLayer =
        create(LayerType.Video, name).copy(videoSource = kind, mediaUri = mediaUri)
}

/** Video selalu di lapisan bawah, overlay (teks, gambar, chat, …) di atasnya. Urutan di dalam grup dipertahankan. */
fun List<OverlayLayer>.normalized(): List<OverlayLayer> {
    val videos = filter { it.type == LayerType.Video }
    return if (videos.isEmpty() || take(videos.size) == videos) this else videos + filter { it.type != LayerType.Video }
}

/** Kunci sumber video: layer dengan kunci yang sama memakai satu input bersama. */
val OverlayLayer.videoKey: String get() = when (videoSource) {
    SourceKind.Media, SourceKind.Ndi, SourceKind.Wifi, SourceKind.Phone, SourceKind.Deck, SourceKind.Call, SourceKind.Playlist -> "${videoSource.name}|$mediaUri"
    SourceKind.Usb -> if (usbSlot == 0) videoSource.name else "${videoSource.name}|$usbSlot"
    // Dibuat sendiri oleh aplikasi, jadi boleh dipakai berkali-kali.
    SourceKind.ColorBar, SourceKind.Color, SourceKind.Web, SourceKind.None -> "${videoSource.name}|$id"
    else -> videoSource.name
}

/** Slot capture card (0 = A). Layer dari versi lama tidak mencatatnya, dan selalu slot A. */
val OverlayLayer.usbSlot: Int get() = UsbSlots.indexOf(mediaUri).coerceAtLeast(0)

/** Alamat tiap slot capture card di [OverlayLayer.mediaUri]. */
val UsbSlots = listOf("usb_a", "usb_b", "usb_c", "usb_d")

/** Input video yang bisa dipilih pengguna (tanpa kotak kosong), yang paling umum di depan. */
val VideoInputs: List<SourceKind> = listOf(
    SourceKind.Camera, SourceKind.Media, SourceKind.Playlist, SourceKind.Deck, SourceKind.Screen, SourceKind.Web, SourceKind.Call,
    SourceKind.Phone, SourceKind.Usb, SourceKind.Ndi, SourceKind.Wifi, SourceKind.SecondCamera, SourceKind.Color, SourceKind.ColorBar,
)

/** Input yang belum bisa menyala sebelum alamat atau pengirimnya dipilih. */
val OverlayLayer.needsAddress: Boolean get() = mediaUri.isNullOrBlank() &&
    (videoSource == SourceKind.Web || videoSource == SourceKind.Phone || videoSource == SourceKind.Ndi || videoSource == SourceKind.Wifi ||
        videoSource == SourceKind.Deck || videoSource == SourceKind.Call)

/** Input dengan volume sendiri per input. */
val SourceKind.hasOwnVolume: Boolean get() =
    this == SourceKind.Wifi || this == SourceKind.Ndi || this == SourceKind.Media || this == SourceKind.Web || this == SourceKind.Call || this == SourceKind.Playlist

/** Diputar dari file: suaranya ikut tayang, jadi hanya dinyalakan di scene yang tayang. */
val SourceKind.isFile: Boolean get() = this == SourceKind.Media || this == SourceKind.Playlist

/** Bagian properti sebuah layer. */
enum class PropTab { Input, Position, Look, Audio }

/**
 * Bagian properti yang ada gunanya untuk layer ini.
 * @param verticalFeed layer Video di tata letak 9:16 = gambar Program, jadi inputnya tidak bisa diganti.
 * @param isVideoFile file yang dipilih adalah video (gambar tidak punya suara).
 */
fun OverlayLayer.propTabs(verticalFeed: Boolean = false, isVideoFile: Boolean = false): List<PropTab> = when {
    type.isSound -> listOf(PropTab.Input, PropTab.Audio)
    type != LayerType.Video -> listOf(PropTab.Input, PropTab.Position, PropTab.Look)
    verticalFeed -> listOf(PropTab.Position, PropTab.Look)
    videoSource == SourceKind.None -> listOf(PropTab.Input, PropTab.Position)
    else -> {
        val sound = when (videoSource) {
            SourceKind.Media -> isVideoFile
            SourceKind.Usb, SourceKind.Screen -> true
            else -> videoSource.hasOwnVolume
        }
        listOf(PropTab.Input, PropTab.Position, PropTab.Look) + if (sound) listOf(PropTab.Audio) else emptyList()
    }
}

/** Ganti warna latar tanpa mengubah kepekatannya. */
fun OverlayLayer.withBgColor(color: Int): OverlayLayer = copy(bgColor = (color and 0x00FFFFFF) or (bgColor and 0xFF000000.toInt()))

/**
 * Hasil edit [next] yang boleh diterapkan. Layer terkunci tidak bisa diubah; yang tetap boleh hanya
 * kuncinya, tampil / sembunyi, dan tombol timer yang dipakai selama siaran.
 */
fun OverlayLayer.guarded(next: OverlayLayer): OverlayLayer = if (!locked) next else copy(
    locked = next.locked, visible = next.visible, timerPaused = next.timerPaused, timerStartedAt = next.timerStartedAt, timerAccumMs = next.timerAccumMs,
)

/** Kepekatan latar (0..1). */
val OverlayLayer.bgAlpha: Float get() = (bgColor ushr 24) / 255f
fun OverlayLayer.withBgAlpha(a: Float): OverlayLayer =
    copy(bgColor = (bgColor and 0x00FFFFFF) or (Math.round(a.coerceIn(0f, 1f) * 255) shl 24))

/** Kembalikan filter gambar ke awal. Latar transparan halaman web bukan filter, jadi dibiarkan. */
fun OverlayLayer.withoutFilters(): OverlayLayer = copy(
    brightness = 0f, contrast = 1f, saturation = 1f, mirror = false,
    chromaKey = chromaKey && videoSource == SourceKind.Web, cutout = Cutout.Off,
)

/** Input yang biasanya berisi orang: boleh memakai AI hapus latar dan ikut wajah. */
val SourceKind.canSeePeople: Boolean get() = when (this) {
    SourceKind.Camera, SourceKind.SecondCamera, SourceKind.Usb, SourceKind.Wifi, SourceKind.Ndi, SourceKind.Phone, SourceKind.Media, SourceKind.Call -> true
    else -> false
}

/** Gambar buatan aplikasi yang tidak perlu dipotong, diperbesar, atau diberi filter warna. */
val SourceKind.isPattern: Boolean get() = this == SourceKind.ColorBar || this == SourceKind.Color || this == SourceKind.None

/** Kotak video yang belum diisi input ("NO INPUT"). */
val OverlayLayer.isEmptySlot: Boolean get() = type == LayerType.Video && videoSource == SourceKind.None

/** Ukuran layer ditentukan lebar & tinggi kotak (bukan skala). */
val OverlayLayer.isBox: Boolean get() = type == LayerType.Video || type == LayerType.Slideshow

/** Layer berbentuk kotak yang bisa diberi bingkai & sudut membulat. */
val OverlayLayer.canFrame: Boolean get() = isBox || type == LayerType.Image || type == LayerType.QrCode

/** Belum ada input sama sekali di scene ini. */
val Scene.isEmpty: Boolean get() = layers.none { !it.type.isSound }

/** Ada sesuatu yang benar-benar tampil di scene. */
val Scene.hasInput: Boolean get() = layers.any { it.visible && !it.isEmptySlot && !it.type.isSound }

/** Template overlay siap pakai (sekali tap → beberapa layer tersusun). */
enum class OverlayTemplate { Title, NameTitle, Promo, LiveClock, StartingSoon, BeRightBack, ThankYou }

object Templates {
    fun build(t: OverlayTemplate, names: (LayerType) -> String): List<OverlayLayer> = when (t) {
        OverlayTemplate.Title -> listOf(
            LayerDefaults.create(LayerType.Text, "Judul").copy(
                text = "Judul Acara", y = 0.12f, textSize = 0.08f, fontWeight = 900, bgEnabled = true,
            ),
        )
        OverlayTemplate.NameTitle -> listOf(LayerDefaults.create(LayerType.LowerThird, names(LayerType.LowerThird)))
        OverlayTemplate.Promo -> listOf(
            LayerDefaults.create(LayerType.Ticker, names(LayerType.Ticker)).copy(
                text = "PROMO HARI INI • Diskon spesial selama live • Klik link di deskripsi",
                bgColor = 0xE6FF3B30.toInt(),
            ),
        )
        OverlayTemplate.LiveClock -> listOf(
            LayerDefaults.create(LayerType.LiveBadge, names(LayerType.LiveBadge)),
            LayerDefaults.create(LayerType.Clock, names(LayerType.Clock)),
        )
        OverlayTemplate.StartingSoon -> listOf(
            LayerDefaults.create(LayerType.Text, "Mulai sebentar lagi").copy(
                text = "Mulai sebentar lagi", y = 0.42f, textSize = 0.09f, fontWeight = 900,
            ),
            LayerDefaults.create(LayerType.Clock, "Hitung mundur").copy(
                clockMode = ClockMode.Countdown, countdownSeconds = 300, x = 0.5f, y = 0.6f,
                textSize = 0.07f, bgEnabled = false, timerEndText = "Segera dimulai!",
            ),
        )
        OverlayTemplate.BeRightBack -> listOf(
            LayerDefaults.create(LayerType.Text, "Segera kembali").copy(
                text = "Segera kembali", y = 0.5f, textSize = 0.1f, fontWeight = 900, bgEnabled = true,
            ),
        )
        OverlayTemplate.ThankYou -> listOf(
            LayerDefaults.create(LayerType.Text, "Terima kasih").copy(
                text = "Terima kasih sudah menonton!", subText = "", y = 0.5f, textSize = 0.08f, fontWeight = 900,
            ),
        )
    }
}

/** Isi awal tata letak vertikal: gambar Program memenuhi tinggi (tengah terpotong). */
fun defaultVerticalLayers(): List<OverlayLayer> = listOf(
    LayerDefaults.create(LayerType.Video, "Program").copy(w = (16f / 9f) / (9f / 16f), h = 1f),
)
