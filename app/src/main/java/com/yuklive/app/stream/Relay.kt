package com.yuklive.app.stream

import android.media.MediaCodec
import android.os.SystemClock
import com.pedro.common.ConnectChecker
import com.pedro.common.VideoCodec
import com.pedro.rtmp.rtmp.RtmpClient
import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.RoutePlan
import java.nio.ByteBuffer

enum class RelayStatus { Connecting, Live, Retrying, Failed }

/** Keadaan satu platform tambahan selama live ke beberapa platform. */
data class RelayState(val name: String, val status: RelayStatus = RelayStatus.Connecting, val problem: String = "")

/**
 * Salinan siaran utama ke satu platform lain lewat RTMP. Gambar dan suaranya sudah dikompres sekali untuk siaran utama,
 * jadi yang bertambah hanya kebutuhan upload. Sambungannya berdiri sendiri: putus di sini tidak mengganggu yang lain.
 * Kabar dari pustaka datang di main thread, gambar dan suara dari thread encoder.
 */
class Relay(
    destination: Destination,
    h265: Boolean,
    private val online: () -> Boolean,
    private val needKey: () -> Unit,
    private val onBitrate: (Long) -> Unit,
    private val onChange: () -> Unit,
) : ConnectChecker {
    private val plan = RoutePlan(destination.routes())
    private val client = RtmpClient(this).apply {
        socketTimeout = 15_000
        setVideoCodec(if (h265) VideoCodec.H265 else VideoCodec.H264)
        setReTries(RETRIES)
    }

    var state = RelayState(destination.name)
        private set
    val alive: Boolean get() = state.status != RelayStatus.Failed

    @Volatile private var connected = false
    @Volatile private var closed = false
    /** Sambungan baru harus dimulai dari gambar utuh. */
    @Volatile private var waitingKey = true
    private var failures = 0
    private var everLive = false
    private var lastFailure = 0L
    /** Internet HP putus: menunggu tanpa menghabiskan jatah coba ulang. */
    private var waitingNetwork = false

    fun start(width: Int, height: Int, fps: Int) {
        client.setVideoResolution(width, height)
        client.setFps(fps)
        client.connect(plan.current)
    }

    fun stop() {
        if (closed) return
        closed = true
        connected = false
        runCatching { client.disconnect() }
    }

    fun audioInfo(rate: Int, stereo: Boolean) = client.setAudioInfo(rate, stereo)

    fun videoInfo(sps: ByteBuffer, pps: ByteBuffer?, vps: ByteBuffer?) = client.setVideoInfo(sps, pps, vps)

    fun video(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (!connected) return
        if (waitingKey) {
            if (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME == 0) return
            waitingKey = false
        }
        client.sendVideo(data, info)
    }

    fun audio(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (connected && !waitingKey) client.sendAudio(data, info)
    }

    val congested: Boolean get() = connected && runCatching { client.hasCongestion() }.getOrDefault(false)

    /** Internet kembali. */
    fun networkBack() {
        if (closed || !waitingNetwork) return
        waitingNetwork = false
        client.setReTries(RETRIES)
        client.reConnect(500, plan.current)
    }

    private fun become(status: RelayStatus, problem: String = "") {
        state = state.copy(status = status, problem = problem)
        onChange()
    }

    override fun onConnectionStarted(url: String) = Unit

    override fun onConnectionSuccess() {
        if (closed) return
        failures = 0
        everLive = true
        plan.connected()
        client.setReTries(RETRIES)
        waitingKey = true
        connected = true
        needKey()
        become(RelayStatus.Live)
    }

    override fun onConnectionFailed(reason: String) {
        // Pustaka kadang melaporkan satu kegagalan dua kali.
        val now = SystemClock.elapsedRealtime()
        if (closed || now - lastFailure < 400) return
        lastFailure = now
        connected = false
        if (!online()) {
            waitingNetwork = true
            become(RelayStatus.Retrying, reason)
            return
        }
        failures++
        plan.failed()
        // Yang belum pernah tersambung biasanya salah alamat atau key, jadi tidak dicoba terus-menerus.
        val limit = if (everLive) RETRIES else FIRST_TRIES
        if (failures < limit && client.shouldRetry(reason)) {
            become(RelayStatus.Retrying, reason)
            client.reConnect(RETRY_MS, plan.current)
        } else fail(reason)
    }

    private fun fail(reason: String) {
        stop()
        become(RelayStatus.Failed, reason)
    }

    override fun onNewBitrate(bitrate: Long) = onBitrate(bitrate)
    override fun onDisconnect() = Unit
    override fun onAuthError() = if (closed) Unit else fail("auth")
    override fun onAuthSuccess() = Unit

    private companion object {
        const val RETRIES = 30
        const val FIRST_TRIES = 6
        const val RETRY_MS = 5_000L
    }
}
