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

/** Sumber video yang bisa dipilih di Studio. */
enum class SourceKind { Camera, Usb, Wifi, ColorBar, Media, Screen, SecondCamera, Ndi, Color, Web, Phone, None }

/** Pilihan cepat mutu gambar: bitrate siaran dan rekaman sekaligus. */
enum class QualityPreset { Saver, Balanced, Sharp }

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
    /** Ganti scene pakai tombol volume / remote Bluetooth saat di Studio. */
    val hotkeys: Boolean = false,
    /** API key YouTube Data v3 untuk overlay chat. */
    val youtubeApiKey: String = "",
    /** Hitung mundur 3-2-1 sebelum benar-benar tayang. */
    val countdown: Boolean = true,
    /** Tampilkan garis safe area di Studio. */
    val safeArea: Boolean = false,
    /** Video stinger (content URI) & titik ganti scene (ms). */
    val stingerUri: String = "",
    val stingerPointMs: Int = 600,
    /** Output "Keduanya": 16:9 (tujuan utama) + 9:16 (tujuan vertikal) sekaligus. */
    val dualOutput: Boolean = false,
    val verticalDestinationId: String = "",
    /** Batas bawah bitrate adaptif (kbps). */
    val minBitrateKbps: Int = 600,
    /** Replay buffer: simpan N detik terakhir (0 = mati). */
    val replaySeconds: Int = 30,
    /** Rekam juga versi bersih (tanpa overlay) saat merekam. */
    val cleanRecord: Boolean = false,
    /** Bitrate rekaman bersih (kbps). */
    val cleanBitrateKbps: Int = 12_000,
    /** Scene cadangan kalau input utama terputus saat live / rekam (id scene; kosong = mati). */
    val fallbackSceneId: String = "",
    /** Kecepatan (persen) & panjang (detik asli) putar ulang yang ditayangkan. */
    val replaySpeed: Int = 50,
    val replayPlaySeconds: Int = 8,
    /** Pindah scene otomatis dari suara mikrofon (id scene). */
    val autoScene: Boolean = false,
    val autoTalkScene: String = "",
    val autoQuietScene: String = "",
    val autoQuietSec: Int = 5,
    /** Studio memakai tampilan sederhana (Mode Mudah). */
    val easyMode: Boolean = false,
) {
    /** Bagian pengaturan yang mempengaruhi encoder (perubahan lain tidak perlu menyiapkan ulang). */
    val encoderKey: List<Any> get() = listOf(resolution, orientation, fps, videoBitrateKbps, audioBitrateKbps, sampleRate, stereo, keyframeSec, codec, recordBitrateKbps, dualOutput, cleanRecord)

    /** Beban encoder kalau rekaman dipisah dari siaran, dalam piksel per detik. */
    val splitRecordLoad: Long get() =
        (2L + (if (dualOutput) 1 else 0) + (if (cleanRecord) 1 else 0)) * resolution.width * resolution.height * fps

    /** Pilihan cepat yang cocok dengan bitrate sekarang; null = diatur sendiri. */
    val preset: QualityPreset? get() = QualityPreset.entries.firstOrNull {
        videoBitrateKbps == streamBitrate(resolution, fps, it) && recordBitrateKbps == recordBitrate(resolution, fps, it)
    }

    fun withPreset(p: QualityPreset) =
        copy(videoBitrateKbps = streamBitrate(resolution, fps, p), recordBitrateKbps = recordBitrate(resolution, fps, p))

    /** Ganti resolusi / fps: bitrate ikut menyesuaikan pilihan mutu yang sedang dipakai. */
    fun withFormat(r: Resolution, f: Int) = copy(resolution = r, fps = f).withPreset(preset ?: QualityPreset.Balanced)

    /** Ukuran frame keluaran (sudah memperhitungkan orientasi). */
    val outputWidth: Int get() = if (orientation == StreamOrientation.Portrait) resolution.height else resolution.width
    val outputHeight: Int get() = if (orientation == StreamOrientation.Portrait) resolution.width else resolution.height

    companion object {
        val FpsOptions = listOf(30, 60)
        val AudioBitrateOptions = listOf(96, 128, 160, 192)
        val SampleRateOptions = listOf(44_100, 48_000)
        val KeyframeOptions = listOf(1, 2, 3, 4)
        val ReplayOptions = listOf(0, 15, 30, 60)
        val ReplaySpeedOptions = listOf(25, 50, 100)
        val ReplayPlayOptions = listOf(5, 8, 15)
        val AutoQuietOptions = listOf(3, 5, 10, 20)
        val CleanBitrateOptions = listOf(8_000, 12_000, 20_000, 30_000)
        const val MinVideoBitrate = 800
        const val MaxVideoBitrate = 30_000
        val RecordBitrateOptions = listOf(8_000, 16_000, 24_000, 40_000)

        /** Bitrate yang disarankan per resolusi & fps. */
        fun recommendedBitrate(resolution: Resolution, fps: Int): Int = streamBitrate(resolution, fps, QualityPreset.Balanced)

        private fun pick(p: QualityPreset, saver: Int, balanced: Int, sharp: Int, fps: Int): Int {
            val base = when (p) {
                QualityPreset.Saver -> saver
                QualityPreset.Balanced -> balanced
                QualityPreset.Sharp -> sharp
            }
            return if (fps >= 60) base * 3 / 2 else base
        }

        fun streamBitrate(r: Resolution, fps: Int, p: QualityPreset): Int = when (r) {
            Resolution.HD720 -> pick(p, 2_500, 4_000, 6_000, fps)
            Resolution.FHD1080 -> pick(p, 4_500, 8_000, 12_000, fps)
            Resolution.UHD4K -> pick(p, 13_000, 20_000, 30_000, fps)
        }.coerceAtMost(MaxVideoBitrate)

        fun recordBitrate(r: Resolution, fps: Int, p: QualityPreset): Int = when (r) {
            Resolution.HD720 -> pick(p, 5_000, 8_000, 12_000, fps)
            Resolution.FHD1080 -> pick(p, 8_000, 16_000, 24_000, fps)
            Resolution.UHD4K -> pick(p, 24_000, 40_000, 60_000, fps)
        }

        /** Bitrate bawaan versi lama, sebelum dinaikkan. Yang masih memakainya dipindahkan ke yang baru. */
        fun oldDefaultBitrate(r: Resolution, fps: Int): Int = streamBitrate(r, fps, QualityPreset.Saver)
    }
}
