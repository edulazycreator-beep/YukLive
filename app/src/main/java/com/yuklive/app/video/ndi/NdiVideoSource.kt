package com.yuklive.app.video.ndi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.AudioMixer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.walkerknapp.devolay.Devolay
import me.walkerknapp.devolay.DevolayAudioFrame
import me.walkerknapp.devolay.DevolayFinder
import me.walkerknapp.devolay.DevolayFrameType
import me.walkerknapp.devolay.DevolayReceiver
import me.walkerknapp.devolay.DevolayVideoFrame
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

enum class NdiStatus { Idle, Searching, Connecting, Playing, Lost, Unsupported }

data class NdiConfig(
    /** Nama source, mis. "LAPTOP (OBS)". */
    val source: String = "",
    /** Versi hemat (resolusi kecil) dari pengirim: jauh lebih ringan untuk Wi-Fi dan HP. */
    val lowBandwidth: Boolean = false,
    /** IP pengirim bila tidak ditemukan otomatis (beda subnet, router memblokir pencarian). */
    val manualIp: String = "",
)

data class NdiState(
    val config: NdiConfig = NdiConfig(),
    val status: NdiStatus = NdiStatus.Idle,
    val sources: List<String> = emptyList(),
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
)

/**
 * Input NDI (OBS, vMix, kamera NDI, HP lain) lewat jaringan lokal.
 *
 * Semua panggilan ke pustaka NDI dilakukan dari satu thread: pencarian source, sambungan, lalu
 * pengambilan frame. Thread hidup selama source dipakai ([start]) atau daftar source dibuka ([browse]).
 */
@Singleton
class NdiVideoSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mixer: AudioMixer,
) : VideoSource() {
    private val prefs = context.getSharedPreferences("ndi_input", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        NdiState(
            NdiConfig(
                source = prefs.getString("source", "").orEmpty(),
                lowBandwidth = prefs.getBoolean("low", false),
                manualIp = prefs.getString("ip", "").orEmpty(),
            ),
        ),
    )
    val state: StateFlow<NdiState> = _state.asStateFlow()

    /** false = hanya tampil di Preview / multiview; suaranya tidak boleh ikut tayang. */
    @Volatile var audible: Boolean = true

    private val lock = Any()
    @Volatile private var browsing = false
    @Volatile private var running = false
    private var worker: Thread? = null

    // Permukaan tujuan; hanya disentuh di bawah [surfaceLock].
    private val surfaceLock = Any()
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var bufferW = 0
    private var bufferH = 0

    fun setConfig(config: NdiConfig) {
        prefs.edit().putString("source", config.source).putBoolean("low", config.lowBandwidth)
            .putString("ip", config.manualIp).apply()
        _state.update { it.copy(config = config) }
    }

    /** Cari source selama daftar pilihan NDI terbuka. */
    fun browse(on: Boolean) {
        browsing = on
        if (on) ensureWorker()
    }

    // ---------------------------------------------------------------- VideoSource

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        synchronized(surfaceLock) {
            surface?.release()
            texture = surfaceTexture
            surface = Surface(surfaceTexture)
            bufferW = 0
            bufferH = 0
        }
        running = true
        ensureWorker()
    }

    override fun stop() {
        running = false
        synchronized(surfaceLock) {
            surface?.release()
            surface = null
            texture = null
        }
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    // ---------------------------------------------------------------- Thread NDI

    private fun ensureWorker() = synchronized(lock) {
        if (worker != null) return@synchronized
        worker = Thread({ work() }, "NDI").apply { start() }
    }

    private fun work() {
        while (true) {
            runCatching { session() }.onFailure {
                setStatus(NdiStatus.Lost)
                runCatching { Thread.sleep(1000) }
            }
            synchronized(lock) {
                val again = (running || browsing) && _state.value.status != NdiStatus.Unsupported
                if (!again) {
                    worker = null
                    return
                }
            }
        }
    }

    private fun session() {
        // runCatching: pustaka native yang gagal dimuat melempar Error, bukan Exception.
        if (!runCatching { Devolay.loadLibraries() == 0 && Devolay.isSupportedCpu() }.getOrDefault(false)) {
            setStatus(NdiStatus.Unsupported)
            return
        }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val multicast = wifi.createMulticastLock("OPhoneLive:ndi").apply { setReferenceCounted(false) }
        runCatching { multicast.acquire() }
        val discovery = NdiDiscovery(context)
        discovery.start()

        var finder: DevolayFinder? = null
        var finderIps = ""
        var receiver: DevolayReceiver? = null
        var connected = NdiConfig()
        val video = DevolayVideoFrame()
        val audio = DevolayAudioFrame()
        var input: AudioMixer.MediaInput? = null
        var lastFrame = 0L
        var lastList = 0L
        var frames = 0
        var fpsFrom = 0L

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
            while (running || browsing) {
                val cfg = _state.value.config
                val now = SystemClock.elapsedRealtime()

                // IP yang ditemukan Android + IP manual diberikan langsung ke NDI.
                val ips = (discovery.addresses() + cfg.manualIp.split(',', ' ')).map { it.trim() }
                    .filter { it.isNotEmpty() }.distinct().sorted().joinToString(",")
                if (finder == null || ips != finderIps) {
                    finder?.close()
                    finder = DevolayFinder(true, null, ips.ifEmpty { null })
                    finderIps = ips
                }

                if (receiver != null && (!running || connected != cfg)) disconnect()

                if (receiver == null || (browsing && now - lastList > LIST_MS)) {
                    lastList = now
                    val found = finder.getCurrentSources()
                    val names = found.map { it.sourceName }
                    _state.update { it.copy(sources = names.sorted()) }
                    if (running && receiver == null && cfg.source.isNotEmpty()) {
                        val match = found.firstOrNull { it.sourceName == cfg.source }
                        if (match != null) {
                            receiver = DevolayReceiver(
                                match, DevolayReceiver.ColorFormat.RGBX_RGBA,
                                if (cfg.lowBandwidth) DevolayReceiver.RECEIVE_BANDWIDTH_LOWEST else DevolayReceiver.RECEIVE_BANDWIDTH_HIGHEST,
                                false, "OPhoneLive",
                            )
                            input = mixer.openMediaInput(AudioChannel.Network)
                            connected = cfg
                            lastFrame = now
                            fpsFrom = now
                            frames = 0
                            setStatus(NdiStatus.Connecting)
                        }
                    }
                }

                val r = receiver
                if (r == null) {
                    setStatus(
                        when {
                            !running || cfg.source.isEmpty() -> if (browsing) NdiStatus.Searching else NdiStatus.Idle
                            _state.value.status == NdiStatus.Lost -> NdiStatus.Lost
                            else -> NdiStatus.Searching
                        },
                    )
                    finder.waitForSources(500)
                    continue
                }

                when (r.receiveCapture(video, audio, null, 200)) {
                    DevolayFrameType.VIDEO -> {
                        lastFrame = SystemClock.elapsedRealtime()
                        frames++
                        draw(video)
                        val span = lastFrame - fpsFrom
                        if (span >= 1000 || _state.value.status != NdiStatus.Playing) {
                            val fps = if (span >= 1000) Math.round(frames * 1000f / span) else _state.value.fps
                            _state.update {
                                it.copy(status = NdiStatus.Playing, width = video.xResolution, height = video.yResolution, fps = fps)
                            }
                            if (span >= 1000) {
                                fpsFrom = lastFrame
                                frames = 0
                            }
                        }
                    }
                    DevolayFrameType.AUDIO -> if (audible) input?.let { push(audio, it) }
                    else -> if (SystemClock.elapsedRealtime() - lastFrame > LOST_MS) {
                        // Pengirim mati atau IP-nya berubah: cari lagi dari awal.
                        disconnect()
                        setStatus(NdiStatus.Lost)
                    }
                }
            }
        } finally {
            disconnect()
            video.close()
            audio.close()
            finder?.close()
            discovery.stop()
            runCatching { multicast.release() }
            if (_state.value.status != NdiStatus.Unsupported) {
                _state.update { it.copy(status = NdiStatus.Idle, sources = emptyList(), width = 0, height = 0, fps = 0) }
            }
        }
    }

    private fun setStatus(s: NdiStatus) {
        if (_state.value.status != s) _state.update { it.copy(status = s) }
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
        const val LIST_MS = 2_000L
        const val LOST_MS = 5_000L
    }
}
