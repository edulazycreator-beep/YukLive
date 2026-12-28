package com.yuklive.app.stream

import com.yuklive.app.core.destination.RoutePlan
import android.content.Context
import android.view.SurfaceView
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.library.generic.GenericStream
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.VideoCodecOption
import com.pedro.common.VideoCodec
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.stream.gl.DrawItem
import com.yuklive.app.stream.gl.FrameMark
import com.yuklive.app.stream.gl.SceneFilter
import com.yuklive.app.stream.gl.VideoInput
import com.yuklive.app.stream.gl.VideoPlacement
import com.yuklive.app.stream.vision.VisionInput
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.SubtitleRenderer
import com.yuklive.app.video.ClockSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

enum class VerticalPhase { Idle, Connecting, Live, Failed }

data class VerticalState(val phase: VerticalPhase = VerticalPhase.Idle, val previewing: Boolean = false, val bitrateKbps: Int = 0)

/**
 * Output kedua 9:16 untuk mode "Keduanya". Pipeline GL kedua menerima gambar Program horizontal
 * (tanpa overlay) dari pipeline utama lewat permukaan tambahan, lalu menyusunnya dengan
 * tata letak vertikal scene + overlay vertikal sendiri. Audio = hasil mix yang sama.
 */
@Singleton
class VerticalOutput @Inject constructor(
    @ApplicationContext private val context: Context,
    private val overlayRepo: OverlayRepository,
    rendererProvider: Provider<OverlayRenderer>,
    subtitleEngine: SubtitleEngine,
    subtitleRendererProvider: Provider<SubtitleRenderer>,
    private val mixer: AudioMixer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(VerticalState())
    val state: StateFlow<VerticalState> = _state.asStateFlow()

    private val mark = FrameMark()
    val compositor = StreamCompositor(overlayRepo, rendererProvider.get(), subtitleEngine, subtitleRendererProvider.get())
        .apply { vertical = true }.also {
            // Sama seperti pipeline utama: overlay di layar HP digambar langsung oleh Studio.
            it.filter.renderMode = com.pedro.encoder.input.gl.render.RenderMode.OUTPUT
            it.filter.reuse = mark.Reuse()
        }

    /** Dihubungkan oleh StreamEngine: daftarkan/lepaskan permukaan umpan di pipeline utama. */
    var onFeedSurface: ((android.view.Surface?, Int, Int) -> Unit)? = null

    private var feedSurface: android.view.Surface? = null
    private val feed = VideoInput { tex ->
        tex.setDefaultBufferSize(FEED_W, FEED_H)
        feedSurface?.release()
        val s = android.view.Surface(tex)
        feedSurface = s
        onFeedSurface?.invoke(s, FEED_W, FEED_H)
    }
    private val scene = SceneFilter(mark).also { it.inputs = listOf(feed) }

    /** Mencari wajah di gambar Program, supaya potongan 9:16 bisa mengikutinya. */
    private var vision: VisionInput? = null

    /** Pipeline ini menggambar tiap kali gambar Program tiba. */
    private val clock = ClockSource().also { c -> feed.onFrame = c::frameArrived }

    private val audio = object : AudioSource() {
        private var cb: GetMicrophoneData? = null
        override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean) = true
        override fun start(getMicrophoneData: GetMicrophoneData) {
            cb = getMicrophoneData
            mixer.extraOutputs.add(getMicrophoneData)
            mixer.acquireMonitor()
        }
        override fun stop() {
            cb?.let { mixer.extraOutputs.remove(it) }
            if (cb != null) mixer.releaseMonitor()
            cb = null
        }
        override fun isRunning() = cb != null
        override fun release() = Unit
    }

    private var stream: GenericStream? = null
    private val gate = com.yuklive.app.stream.gl.PipelineGate { stream }
    private var prepared: StreamSettings? = null
    private var plan: RoutePlan? = null
    private var retries = 0
    private var previewView: SurfaceView? = null

    private val checker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) = Unit
        override fun onConnectionSuccess() {
            retries = 0
            plan?.connected()
            _state.update { it.copy(phase = VerticalPhase.Live) }
        }
        override fun onConnectionFailed(reason: String) {
            val s = stream ?: return
            val p = plan
            if (p != null && retries < 30) {
                retries++
                p.failed()
                _state.update { it.copy(phase = VerticalPhase.Connecting) }
                s.getStreamClient().reTry(5000, reason, p.current)
            } else {
                _state.update { it.copy(phase = VerticalPhase.Failed) }
            }
        }
        override fun onNewBitrate(bitrate: Long) {
            _state.update { it.copy(bitrateKbps = (bitrate / 1000).toInt()) }
        }
        override fun onDisconnect() = Unit
        override fun onAuthError() {
            _state.update { it.copy(phase = VerticalPhase.Failed) }
        }
        override fun onAuthSuccess() = Unit
    }

    init {
        // Tata letak vertikal scene Program berubah → posisikan ulang gambar Program.
        scope.launch { overlayRepo.document.collect { applyLayout() } }
    }

    private fun ensure(): GenericStream =
        stream ?: GenericStream(context, checker, clock, audio).also { stream = it }

    private fun prepare(st: StreamSettings): Boolean {
        val s = ensure()
        // Hanya pengaturan encoder yang penting. Saat sedang berjalan encoder tidak boleh disiapkan
        // ulang (pustaka melempar error), jadi dipakai apa adanya sampai live berakhir.
        if (prepared?.encoderKey == st.encoderKey) return true
        if (s.isStreaming || s.isOnPreview) return prepared != null
        prepared = null
        s.setVideoCodec(if (st.codec == VideoCodecOption.H265) VideoCodec.H265 else VideoCodec.H264)
        val ok = runCatching {
            val high = if (st.codec == VideoCodecOption.H264) com.yuklive.app.core.device.EncoderSupport.highProfile else -1
            listOf(high, -1).distinct().any { profile ->
                s.prepareVideo(
                    width = st.resolution.width, height = st.resolution.height,
                    bitrate = st.videoBitrateKbps * 1000, fps = st.fps, iFrameInterval = st.keyframeSec, rotation = 90, profile = profile,
                )
            } && s.prepareAudio(st.sampleRate, st.stereo, st.audioBitrateKbps * 1000)
        }.getOrDefault(false)
        compositor.setOutputSize(st.resolution.height, st.resolution.width)
        if (ok) prepared = st
        return ok
    }

    private fun installFilters(s: GenericStream) {
        gate.settle()
        val gl = s.getGlInterface()
        gl.clearFilters()
        gl.addFilter(mark)
        gl.addFilter(scene)
        scene.dropper = com.yuklive.app.stream.gl.FrameDropper(gl)
        gl.addFilter(compositor.filter)
        compositor.invalidate()
        applyLayout()
    }

    private var dragged: com.yuklive.app.overlay.OverlayLayer? = null

    /** Layer yang sedang digeser di tab 9:16; null = selesai. */
    fun drag(l: com.yuklive.app.overlay.OverlayLayer?) {
        val before = dragged
        dragged = l
        compositor.dragged = l
        if ((l ?: before)?.type == LayerType.Video) applyLayout()
    }

    /** Posisi gambar Program di frame 9:16 = layer Video pertama di tata letak vertikal. */
    fun applyLayout() {
        val doc = overlayRepo.document.value
        val program = compositor.programOverride ?: doc.activeScene
        val l = program.verticalLayers.firstOrNull { it.type == LayerType.Video && it.visible }?.let { l -> dragged?.takeIf { it.id == l.id } ?: l }
        val follow = l?.followFace == true
        if (follow && vision == null) vision = VisionInput(feed, portrait = false) {}.apply { needFaces = true }
        if (!follow) vision = null
        scene.visions = listOfNotNull(vision)
        scene.setItems(
            if (l == null) emptyList() else listOf(
                DrawItem(
                    "feed", feed,
                    VideoPlacement(
                        left = l.x - l.w / 2, top = l.y - l.h / 2, right = l.x + l.w / 2, bottom = l.y + l.h / 2,
                        cropL = l.cropL, cropT = l.cropT, cropR = l.cropR, cropB = l.cropB, alpha = l.opacity,
                        brightness = l.brightness, contrast = l.contrast, saturation = l.saturation, mirror = l.mirror,
                        borderWidth = l.borderWidth, borderColor = l.borderColor, corner = l.corner,
                    ),
                    vision = vision, follow = follow,
                ),
            ),
        )
    }

    fun attachPreview(view: SurfaceView, st: StreamSettings) {
        previewView = view
        val s = ensure()
        if (s.isOnPreview) runCatching { gate.closing { s.stopPreview(true) } }
        if (!prepare(st)) return
        runCatching {
            watchSurface(view)
            if (!s.isStreaming) installFilters(s)
            s.startPreview(view, true)
            compositor.start()
            _state.update { it.copy(previewing = true) }
        }
    }

    private val watched = java.util.WeakHashMap<SurfaceView, Boolean>()

    /** Permukaannya hilang selama aplikasi di belakang; preview dinyalakan lagi begitu permukaannya kembali. */
    private fun watchSurface(view: SurfaceView) {
        if (watched.put(view, true) != null) return
        view.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                view.post {
                    val s = stream ?: return@post
                    if (previewView !== view || s.isOnPreview || prepared == null) return@post
                    runCatching {
                        if (!s.isStreaming) installFilters(s)
                        s.startPreview(view, true)
                        compositor.invalidate()
                    }
                }
            }
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) = gate.note()
        })
    }

    fun detachPreview() {
        previewView = null
        val s = stream ?: return
        if (s.isOnPreview) gate.closing { s.stopPreview(true) }
        if (!s.isStreaming) {
            compositor.stop()
            releaseFeed()
        }
        _state.update { it.copy(previewing = false) }
    }

    fun startStream(routes: List<String>, st: StreamSettings, liveStartedAt: Long?) {
        val s = ensure()
        // Tab 9:16 sedang terbuka dan pengaturan encoder berubah: lepas preview sebentar,
        // siapkan encoder, lalu pasang lagi.
        val view = previewView?.takeIf { s.isOnPreview && prepared?.encoderKey != st.encoderKey }
        if (view != null) runCatching { gate.closing { s.stopPreview(true) } }
        if (!prepare(st)) {
            _state.update { it.copy(phase = VerticalPhase.Failed) }
            return
        }
        val p = RoutePlan(routes)
        plan = p
        retries = 0
        compositor.liveStartedAt = liveStartedAt
        compositor.start()
        _state.update { it.copy(phase = VerticalPhase.Connecting) }
        runCatching {
            if (!s.isOnPreview) installFilters(s)
            s.getStreamClient().setReTries(30)
            compositor.warmUp()
            s.startStream(p.current)
            if (view != null) s.startPreview(view, true)
        }.onFailure { _state.update { it.copy(phase = VerticalPhase.Failed) } }
    }

    fun stopStream() {
        plan = null
        val s = stream ?: return
        if (s.isStreaming) runCatching { gate.closing { s.stopStream() } }
        compositor.liveStartedAt = null
        if (!s.isOnPreview) {
            compositor.stop()
            releaseFeed()
        }
        _state.update { it.copy(phase = VerticalPhase.Idle, bitrateKbps = 0) }
    }

    private fun releaseFeed() {
        onFeedSurface?.invoke(null, 0, 0)
        feedSurface?.release()
        feedSurface = null
    }

    private companion object {
        const val FEED_W = 1280
        const val FEED_H = 720
    }
}
