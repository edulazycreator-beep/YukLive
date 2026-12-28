package com.yuklive.app.video.ndi

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.AudioMixer

/**
 * Input dari satu source NDI (OBS, vMix, kamera NDI, HP lain) lewat jaringan lokal. Menyambung sendiri
 * begitu [name] terlihat, dan mencari lagi kalau pengirimnya hilang.
 */
class NdiVideoSource internal constructor(
    private val hub: NdiHub,
    private val mixer: AudioMixer,
    internal val name: String,
) : VideoSource() {

    /** false = hanya tampil di Preview / multiview; suaranya tidak boleh ikut tayang. */
    @Volatile var audible: Boolean = false

    /** Versi hemat (resolusi kecil) dari pengirim: jauh lebih ringan untuk Wi-Fi dan HP. */
    @Volatile var lowBandwidth: Boolean = false

    /** Volume input ini (0..2). */
    @Volatile var volume: Float = 1f

    @Volatile private var running = false
    @Volatile private var thread: Thread? = null

    // Permukaan tujuan; hanya disentuh di bawah [surfaceLock].
    private val surfaceLock = Any()
    private var surface: Surface? = null

    // ---------------------------------------------------------------- VideoSource (main thread)

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        synchronized(surfaceLock) {
            surface?.release()
            surface = Surface(surfaceTexture)
        }
        if (running) return
        running = true
        hub.acquire()
        hub.opened(this)
        val t = Thread({ work() }, "NDI")
        thread = t
        t.start()
    }

    override fun stop() {
        if (!running) return
        running = false
        thread = null
        synchronized(surfaceLock) {
            surface?.release()
            surface = null
        }
        hub.closed(this)
        hub.release()
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    // ---------------------------------------------------------------- Thread penerima

    /** Thread lama berhenti sendiri begitu input ini dihentikan atau dinyalakan ulang. */
    private fun alive() = thread === Thread.currentThread()

    private fun work() {
        while (alive()) {
            runCatching { session() }.onFailure {
                report(NdiLink(NdiStatus.Lost))
                runCatching { Thread.sleep(1_000) }
            }
        }
    }

    private fun report(link: NdiLink) {
        if (alive()) hub.report(this, link)
    }

    private fun session() {
        if (!hub.supported) {
            report(NdiLink(NdiStatus.Unsupported))
            while (alive()) Thread.sleep(500)
            return
        }
        var receiver = 0L
        var input: AudioMixer.MediaInput? = null
        var low = false
        var lost = false
        var lastFrame = 0L
        var frames = 0
        var fpsFrom = 0L
        var link = NdiLink()
        val info = IntArray(4)

        fun disconnect() {
            Ndi.closeReceiver(receiver)
            receiver = 0L
            input?.close()
            input = null
        }

        try {
            while (alive()) {
                if (receiver != 0L && low != lowBandwidth) disconnect()
                if (receiver == 0L) {
                    low = lowBandwidth
                    receiver = hub.connect(name, low)
                    if (receiver == 0L) {
                        report(NdiLink(if (lost) NdiStatus.Lost else NdiStatus.Searching))
                        Thread.sleep(400)
                        continue
                    }
                    input = mixer.openMediaInput(AudioChannel.Network)
                    lastFrame = SystemClock.elapsedRealtime()
                    fpsFrom = lastFrame
                    frames = 0
                    link = NdiLink(NdiStatus.Connecting)
                    report(link)
                    continue
                }
                when (Ndi.next(receiver, 200, info)) {
                    Ndi.VIDEO -> {
                        lastFrame = SystemClock.elapsedRealtime()
                        lost = false
                        frames++
                        // Dikunci selama menyalin: permukaannya bisa dilepas kapan saja dari main thread.
                        synchronized(surfaceLock) { if (alive()) surface?.let { runCatching { Ndi.draw(receiver, it) } } }
                        val span = lastFrame - fpsFrom
                        if (span >= 1000 || link.status != NdiStatus.Playing) {
                            val fps = if (span >= 1000) Math.round(frames * 1000f / span) else link.fps
                            link = NdiLink(NdiStatus.Playing, info[0], info[1], fps)
                            report(link)
                            if (span >= 1000) {
                                fpsFrom = lastFrame
                                frames = 0
                            }
                        }
                    }
                    Ndi.AUDIO -> input?.let {
                        it.gain = volume
                        if (audible) push(info, receiver, it)
                    }
                    else -> if (SystemClock.elapsedRealtime() - lastFrame > LOST_MS) {
                        // Pengirim mati atau IP-nya berubah: cari lagi dari awal.
                        disconnect()
                        lost = true
                        report(NdiLink(NdiStatus.Lost))
                    }
                }
            }
        } finally {
            disconnect()
        }
    }

    private var pcm = ShortArray(0)

    private fun push(info: IntArray, receiver: Long, out: AudioMixer.MediaInput) {
        val channels = info[1].coerceAtMost(2)
        val total = info[2] * channels
        if (total <= 0) return
        if (pcm.size < total) pcm = ShortArray(total)
        val n = Ndi.samples(receiver, pcm)
        if (n > 0) out.push(pcm, n, info[0], channels)
    }

    private companion object {
        const val LOST_MS = 5_000L
    }
}
