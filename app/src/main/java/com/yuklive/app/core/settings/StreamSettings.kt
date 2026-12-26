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

data class StreamSettings(
    val resolution: Resolution = Resolution.FHD1080,
    val orientation: StreamOrientation = StreamOrientation.Landscape,
    val fps: Int = 30,
    val videoBitrateKbps: Int = 4500,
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
) {
    /** Bagian pengaturan yang mempengaruhi encoder (perubahan lain tidak perlu menyiapkan ulang). */
    val encoderKey: List<Any> get() = listOf(resolution, orientation, fps, videoBitrateKbps, audioBitrateKbps, sampleRate, stereo, keyframeSec, codec)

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
        const val MaxVideoBitrate = 20_000

        /** Bitrate yang disarankan per resolusi & fps. */
        fun recommendedBitrate(resolution: Resolution, fps: Int): Int {
            val base = when (resolution) {
                Resolution.HD720 -> 2500
                Resolution.FHD1080 -> 4500
                Resolution.UHD4K -> 13000
            }
            return if (fps >= 60) (base * 1.5f).toInt() else base
        }
    }
}
