package com.yuklive.app.stream

import com.yuklive.app.core.device.DeviceStatus
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamSettings

enum class NetworkQuality { Unknown, Good, Fair, Poor }

sealed interface StreamPhase {
    data object Idle : StreamPhase
    data object Connecting : StreamPhase
    data object Live : StreamPhase
    /** [waitingNetwork] = internet putus; sambung ulang langsung begitu internet kembali. */
    data class Reconnecting(val secondsLeft: Int, val attempt: Int, val waitingNetwork: Boolean = false) : StreamPhase
}

data class StreamStats(
    val bitrateKbps: Int = 0,
    val targetBitrateKbps: Int = 0,
    val fps: Int = 0,
    val droppedFrames: Long = 0,
    val quality: NetworkQuality = NetworkQuality.Unknown,
    /** Bitrate kirim per detik (maks 60 titik) untuk grafik kecil. */
    val history: List<Int> = emptyList(),
    /** Koneksi lemah beberapa detik berturut-turut. */
    val weak: Boolean = false,
)

/** Ringkasan satu sesi live. */
data class SessionSummary(
    val startedAt: Long,
    val durationMs: Long,
    val destination: String,
    val avgKbps: Int,
    val minKbps: Int,
    val reconnects: Int,
    val droppedFrames: Long,
    val recorded: Boolean,
    val hasTranscript: Boolean,
    /** Marker: "HH:MM:SS Marker n" (format chapter YouTube). */
    val markers: List<String> = emptyList(),
    /** File rekaman yang memuat live ini, dan posisi awal live di dalamnya. */
    val recordUri: String = "",
    val recordOffsetMs: Long = 0,
)

/** Letak kotak satu scene di permukaan multiview (pecahan 0..1, kiri atas = 0,0). */
data class MultiviewSlot(val sceneId: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

data class EngineState(
    /** Setelan tersimpan sudah dimuat (sebelumnya masih nilai bawaan). */
    val settingsReady: Boolean = false,
    val phase: StreamPhase = StreamPhase.Idle,
    val source: SourceKind = SourceKind.Camera,
    val previewing: Boolean = false,
    val recording: Boolean = false,
    val recordStartedAt: Long? = null,
    val settings: StreamSettings = StreamSettings(),
    val throttled: Boolean = false,
    val destinationName: String? = null,
    /** Tujuan utama saja; [destinationName] memuat semuanya. */
    val mainName: String = "",
    /** Platform tambahan saat live ke beberapa platform. */
    val relays: List<RelayState> = emptyList(),
    /** Nama tujuan utama yang gagal, padahal platform lain masih jalan. */
    val lostMain: String? = null,
    /** Kenapa siaran terputus atau belum tersambung; tampil selama menyambung ulang. */
    val problem: String? = null,
    /** YouTube menutup siaran padahal jaringannya baik; nilainya true kalau bentuk stream key-nya juga janggal. */
    val youtubeRefused: Boolean? = null,
    val online: Boolean = true,
    val device: DeviceStatus = DeviceStatus(),
    /** Perkiraan sisa baterai (menit) selama live/rekam; null = belum diketahui / dicas. */
    val batteryMinutesLeft: Int? = null,
    val cleanRecording: Boolean = false,
    /** Putar ulang sedang tayang. */
    val replaying: Boolean = false,
    /** Video layar penuh (stinger, putar ulang) menutupi scene, jadi overlay-nya disembunyikan. */
    val covered: Boolean = false,
) {
    val isActive: Boolean get() = phase != StreamPhase.Idle
}
