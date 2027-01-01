package com.yuklive.app.core.settings

enum class Resolution(val label: String, val width: Int, val height: Int) {
    HD720("720p", 1280, 720),
    FHD1080("1080p", 1920, 1080),
    UHD4K("4K", 3840, 2160),
}

enum class StreamOrientation { Landscape, Portrait }

enum class VideoCodecOption(val label: String) { H264("H.264"), H265("H.265") }

enum class TransitionType {
    Cut, Fade, Slide, Wipe, Stinger,
    /** Kotak video bergerak dari susunan lama ke susunan baru. */
    Move,
}

/** Peringatan yang boleh disembunyikan pengguna di Studio. Penjagaannya (mis. kualitas turun saat HP panas) tetap berjalan. */
enum class Warn { Heat, SlowNet, LostNet, Platform, Battery, Input }

/** Sumber video yang bisa dipilih di Studio. */
enum class SourceKind {
    Camera, Usb, Wifi, ColorBar, Media, Screen, SecondCamera, Ndi, Color, Web, Phone, None,
    /** Presentasi PowerPoint / PDF. */
    Deck,
    /** OPLCall: tamu jarak jauh lewat tautan. */
    Call,
    /** Beberapa video dan foto diputar bergantian. */
    Playlist,
}

/** Sudut gambar. */
enum class Corner(val right: Boolean, val bottom: Boolean) { TopLeft(false, false), TopRight(true, false), BottomLeft(false, true), BottomRight(true, true) }

data class StreamSettings(
    val resolution: Resolution = Resolution.FHD1080,
    val orientation: StreamOrientation = StreamOrientation.Landscape,
    val fps: Int = 30,
    val videoBitrateKbps: Int = 8000,
    /** Bitrate rekaman; tidak ikut turun saat koneksi live melemah. */
    val recordBitrateKbps: Int = 16_000,
    val adaptiveBitrate: Boolean = true,
    val audioBitrateKbps: Int = 128,
    val sampleRate: Int = 48_000,
    val stereo: Boolean = true,
    val keyframeSec: Int = 2,
    val codec: VideoCodecOption = VideoCodecOption.H264,
    val recordLocally: Boolean = false,
    val transition: TransitionType = TransitionType.Fade,
    /** Lama transisi (ms); tidak berlaku untuk Cut dan Stinger. */
    val transitionMs: Int = 500,
    /** Peringatan yang disembunyikan. */
    val hiddenWarnings: Set<Warn> = emptySet(),
    /** Ganti scene pakai tombol volume / remote Bluetooth saat di Studio. */
    val hotkeys: Boolean = false,
    /** API key YouTube Data v3 untuk overlay chat. */
    val youtubeApiKey: String = "",
    /** Hitung mundur 3-2-1 sebelum benar-benar tayang. */
    val countdown: Boolean = true,
    /** Tampilkan garis safe area di Studio. */
    val safeArea: Boolean = false,
    /** Sudut watermark di paket Gratis. */
    val watermark: Corner = Corner.TopRight,
    /** Video stinger (content URI) & titik ganti scene (ms). */
    val stingerUri: String = "",
    val stingerPointMs: Int = 600,
    /** Output "Keduanya": 16:9 (tujuan utama) + 9:16 (tujuan vertikal) sekaligus. */
    val dualOutput: Boolean = false,
    val verticalDestinationId: String = "",
    /** Batas bawah bitrate adaptif (kbps). */
    val minBitrateKbps: Int = 600,
    /** Replay buffer: simpan N detik terakhir (0 = mati). */
    val replaySeconds: Int = 15,
    /** Rekam juga versi bersih (tanpa overlay) saat merekam. */
    val cleanRecord: Boolean = false,
    /** Bitrate rekaman bersih (kbps). */
    val cleanBitrateKbps: Int = 12_000,
    /** Scene darurat kalau input utama terputus saat live / rekam (id scene; kosong = mati). */
    val fallbackSceneId: String = "",
    /** Kecepatan (persen) & panjang (detik asli) putar ulang yang ditayangkan. */
    val replaySpeed: Int = 50,
    val replayPlaySeconds: Int = 8,
    /** Pindah scene otomatis dari suara mikrofon (id scene). */
    val autoScene: Boolean = false,
    val autoTalkScene: String = "",
    val autoQuietScene: String = "",
    val autoQuietSec: Int = 5,
) {
    fun shows(w: Warn): Boolean = w !in hiddenWarnings

    /** Bagian pengaturan yang mempengaruhi encoder (perubahan lain tidak perlu menyiapkan ulang). */
    val encoderKey: List<Any> get() = listOf(resolution, orientation, fps, videoBitrateKbps, audioBitrateKbps, sampleRate, stereo, keyframeSec, codec, recordBitrateKbps, dualOutput, cleanRecord)

    /** Beban encoder kalau rekaman dipisah dari siaran, dalam piksel per detik. */
    val splitRecordLoad: Long get() =
        (2L + (if (dualOutput) 1 else 0) + (if (cleanRecord) 1 else 0)) * resolution.width * resolution.height * fps

    /** Ganti resolusi / fps. Bitrate yang masih memakai nilai saran ikut menyesuaikan; yang diisi sendiri tidak diubah. */
    fun withFormat(r: Resolution, f: Int): StreamSettings {
        val streamAuto = videoBitrateKbps == recommendedBitrate(resolution, fps)
        val recordAuto = recordBitrateKbps == recommendedRecordBitrate(resolution, fps)
        return copy(
            resolution = r, fps = f,
            videoBitrateKbps = if (streamAuto) recommendedBitrate(r, f) else videoBitrateKbps,
            recordBitrateKbps = if (recordAuto) recommendedRecordBitrate(r, f) else recordBitrateKbps,
        )
    }

    /** Ukuran frame keluaran (sudah memperhitungkan orientasi). */
    val outputWidth: Int get() = if (orientation == StreamOrientation.Portrait) resolution.height else resolution.width
    val outputHeight: Int get() = if (orientation == StreamOrientation.Portrait) resolution.width else resolution.height

    companion object {
        val TransitionOptions = listOf(300, 500, 1_000, 1_500, 2_000, 3_000)
        val TransitionRange = 100..10_000
        val FpsOptions = listOf(15, 20, 24, 25, 30, 48, 50, 60)
        val AudioBitrateOptions = listOf(96, 128, 160, 192)
        val SampleRateOptions = listOf(44_100, 48_000)
        val KeyframeOptions = listOf(1, 2, 3, 4)
        val ReplayOptions = listOf(0, 15, 30, 60)
        val ReplaySpeedOptions = listOf(25, 50, 100)
        val ReplayPlayOptions = listOf(5, 8, 15)
        val AutoQuietOptions = listOf(3, 5, 10, 20)
        val CleanBitrateOptions = listOf(8_000, 12_000, 20_000, 30_000)
        const val MinVideoBitrate = 300
        const val MaxVideoBitrate = 60_000
        const val MaxRecordBitrate = 100_000
        val BitrateOptions = listOf(2_500, 4_000, 6_000, 8_000, 12_000, 20_000)
        val RecordBitrateOptions = listOf(8_000, 16_000, 24_000, 40_000)

        /** Di atas 30 fps gambarnya lebih banyak, jadi bitrate naik bertahap: 60 fps = satu setengah kali. */
        private fun forFps(base: Int, fps: Int): Int =
            if (fps <= 30) base else Math.round(base * (1f + (fps - 30) / 60f) / 100f) * 100

        /** Bitrate siaran yang disarankan per resolusi & fps. */
        fun recommendedBitrate(resolution: Resolution, fps: Int): Int = forFps(
            when (resolution) {
                Resolution.HD720 -> 4_000
                Resolution.FHD1080 -> 8_000
                Resolution.UHD4K -> 20_000
            },
            fps,
        )

        /** Bitrate rekaman yang disarankan. */
        fun recommendedRecordBitrate(resolution: Resolution, fps: Int): Int = forFps(
            when (resolution) {
                Resolution.HD720 -> 8_000
                Resolution.FHD1080 -> 16_000
                Resolution.UHD4K -> 40_000
            },
            fps,
        )

        /** Bitrate bawaan versi lama, sebelum dinaikkan. Yang masih memakainya dipindahkan ke yang baru. */
        fun oldDefaultBitrate(resolution: Resolution, fps: Int): Int = forFps(
            when (resolution) {
                Resolution.HD720 -> 2_500
                Resolution.FHD1080 -> 4_500
                Resolution.UHD4K -> 13_000
            },
            fps,
        )
    }
}
