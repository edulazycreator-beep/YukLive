package com.yuklive.app.video.ndi

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.AudioMixer
import me.walkerknapp.devolay.DevolayAudioFrame
import me.walkerknapp.devolay.DevolayFrameType
import me.walkerknapp.devolay.DevolayReceiver
import me.walkerknapp.devolay.DevolayVideoFrame
import java.nio.ByteOrder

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
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var bufferW = 0
    private var bufferH = 0

    // ---------------------------------------------------------------- VideoSource (main thread)

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        synchronized(surfaceLock) {
            surface?.release()
            texture = surfaceTexture
            surface = Surface(surfaceTexture)
            bufferW = 0
            bufferH = 0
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
            texture = null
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
        val video = DevolayVideoFrame()
        val audio = DevolayAudioFrame()
        var receiver: DevolayReceiver? = null
        var input: AudioMixer.MediaInput? = null
        var low = false
        var lost = false
        var lastFrame = 0L
        var frames = 0
        var fpsFrom = 0L
        var link = NdiLink()

        fun disconnect() {
            // Frame dimiliki receiver: dilepas dulu sebelum receiver ditutup.
            video.freeBuffer()
            audio.freeBuffer()
            receiver?.close()
            receiver = null
            input?.close()
            input = null
        }

        try {
            while (alive()) {
                if (receiver != null && low != lowBandwidth) disconnect()
                val r = receiver
                if (r == null) {
                    low = lowBandwidth
                    val next = hub.connect(name, low)
                    if (next == null) {
                        report(NdiLink(if (lost) NdiStatus.Lost else NdiStatus.Searching))
                        Thread.sleep(400)
                        continue
                    }
                    receiver = next
                    input = mixer.openMediaInput(AudioChannel.Network)
                    lastFrame = SystemClock.elapsedRealtime()
                    fpsFrom = lastFrame
                    frames = 0
                    link = NdiLink(NdiStatus.Connecting)
                    report(link)
                    continue
                }
                when (r.receiveCapture(video, audio, null, 200)) {
                    DevolayFrameType.VIDEO -> {
                        lastFrame = SystemClock.elapsedRealtime()
                        lost = false
                        frames++
                        draw(video)
                        val span = lastFrame - fpsFrom
                        if (span >= 1000 || link.status != NdiStatus.Playing) {
                            val fps = if (span >= 1000) Math.round(frames * 1000f / span) else link.fps
                            link = NdiLink(NdiStatus.Playing, video.xResolution, video.yResolution, fps)
                            report(link)
                            if (span >= 1000) {
                                fpsFrom = lastFrame
                                frames = 0
                            }
                        }
                    }
                    DevolayFrameType.AUDIO -> input?.let {
                        it.gain = volume
                        if (audible) push(audio, it)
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
            video.close()
            audio.close()
        }
    }

    // ---------------------------------------------------------------- Frame

    private var bitmap: Bitmap? = null

    private fun draw(f: DevolayVideoFrame) {
        val w = f.xResolution
        val h = f.yResolution
        val stride = f.lineStride
        val data = f.data ?: return
        if (w <= 0 || h <= 0 || stride < w * 4) return
        val rowPixels = stride / 4
        // Urutan byte RGBX sama dengan ARGB_8888 di Android; alpha diabaikan.
        val bmp = bitmap?.takeIf { it.width == rowPixels && it.height == h }
            ?: Bitmap.createBitmap(rowPixels, h, Bitmap.Config.ARGB_8888).also {
                it.setHasAlpha(false)
                bitmap = it
            }
        data.rewind()
        if (data.remaining() < bmp.byteCount) return
        bmp.copyPixelsFromBuffer(data)
        synchronized(surfaceLock) {
            if (!alive()) return
            val s = surface ?: return
            if (bufferW != w || bufferH != h) {
                texture?.setDefaultBufferSize(w, h)
                bufferW = w
                bufferH = h
            }
            runCatching {
                val c = s.lockCanvas(null)
                try {
                    c.drawBitmap(bmp, Rect(0, 0, w, h), Rect(0, 0, c.width, c.height), null)
                } finally {
                    s.unlockCanvasAndPost(c)
                }
            }
        }
    }

    private var pcm = ShortArray(0)

    /** Suara NDI: float per kanal berurutan (planar) → PCM 16-bit selang-seling. */
    private fun push(f: DevolayAudioFrame, out: AudioMixer.MediaInput) {
        val samples = f.samples
        val channels = f.channels.coerceAtMost(2)
        val data = f.data?.order(ByteOrder.nativeOrder())?.asFloatBuffer() ?: return
        if (samples <= 0 || channels <= 0) return
        val stride = f.channelStride / 4
        if (data.limit() < stride * (channels - 1) + samples) return
        val total = samples * channels
        if (pcm.size < total) pcm = ShortArray(total)
        for (ch in 0 until channels) {
            for (i in 0 until samples) {
                pcm[i * channels + ch] = (data.get(ch * stride + i).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
        }
        out.push(pcm, total, f.sampleRate, channels)
    }

    private companion object {
        const val LOST_MS = 5_000L
    }
}
