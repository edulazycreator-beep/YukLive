package com.yuklive.app.core.destination

import java.net.URLEncoder
import java.util.UUID

/** Preset platform. Server default bisa diubah pengguna. */
enum class Platform(
    val displayName: String,
    val defaultServer: String,
    val protocolLabel: String,
) {
    YouTube("YouTube", Ingest.YOUTUBE_SECURE, "RTMPS"),
    Facebook("Facebook", "rtmps://live-api-s.facebook.com:443/rtmp", "RTMPS"),
    TikTok("TikTok", "", "RTMP"),
    Twitch("Twitch", "rtmp://live.twitch.tv/app", "RTMP"),
    Instagram("Instagram", "", "RTMPS"),
    CustomRtmp("Custom RTMP", "rtmp://", "RTMP"),
    CustomSrt("Custom SRT", "srt://", "SRT"),
}

data class Destination(
    val id: String = UUID.randomUUID().toString(),
    val platform: Platform,
    val name: String,
    val server: String,
    val streamKey: String,
    /** SRT: latency (ms, 0 = bawaan) dan passphrase enkripsi (kosong = tanpa enkripsi). */
    val srtLatencyMs: Int = 0,
    val srtPassphrase: String = "",
) {
    /** URL lengkap yang dikirim ke encoder. */
    fun endpoint(): String {
        val base = server.trim().trimEnd('/')
        if (base.startsWith("srt://", ignoreCase = true)) {
            val key = streamKey.trim()
            val params = buildList {
                if (key.isNotEmpty()) add("streamid=$key")
                if (srtLatencyMs > 0) add("latency=$srtLatencyMs")
                if (srtPassphrase.isNotBlank()) add("passphrase=" + URLEncoder.encode(srtPassphrase.trim(), "UTF-8"))
            }
            if (params.isEmpty()) return base
            val sep = if (base.contains('?')) "&" else "?"
            return base + sep + params.joinToString("&")
        }
        return Ingest.routes(server, streamKey).first()
    }

    /** [endpoint] ditambah jalur lain ke tujuan yang sama, dipakai kalau yang pertama gagal. */
    fun routes(): List<String> =
        if (server.trim().startsWith("srt://", ignoreCase = true)) listOf(endpoint()) else Ingest.routes(server, streamKey)

    val isRtmp: Boolean get() = server.trim().let { it.startsWith("rtmp://", true) || it.startsWith("rtmps://", true) }

    fun validate(): DestinationError? {
        val s = server.trim()
        return when {
            name.isBlank() -> DestinationError.EmptyName
            s.isBlank() -> DestinationError.EmptyServer
            !SupportedSchemes.any { s.startsWith(it, ignoreCase = true) } -> DestinationError.BadScheme
            s.substringAfter("://").isBlank() -> DestinationError.EmptyServer
            platform != Platform.CustomSrt && platform != Platform.CustomRtmp && streamKey.isBlank() -> DestinationError.EmptyKey
            srtPassphrase.isNotBlank() && srtPassphrase.trim().length !in 10..79 -> DestinationError.BadPassphrase
            else -> null
        }
    }

    companion object {
        val SupportedSchemes = listOf("rtmp://", "rtmps://", "srt://", "rtsp://")
    }
}

enum class DestinationError { EmptyName, EmptyServer, BadScheme, EmptyKey, BadPassphrase }
