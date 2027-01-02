package com.yuklive.app.stream

import android.graphics.SurfaceTexture
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.view.Surface
import androidx.core.content.ContextCompat
import com.pedro.common.ConnectChecker
import com.pedro.common.VideoCodec
import com.pedro.encoder.input.gl.render.RenderMode
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.utils.gl.AspectRatioMode
import com.pedro.library.base.recording.RecordController
import com.pedro.library.util.BitrateAdapter
import com.pedro.library.view.RenderErrorCallback
import com.pedro.library.view.preview.MultiPreviewConfig
import com.yuklive.app.R
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.MusicPlayer
import com.yuklive.app.audio.radio.RadioHub
import com.yuklive.app.core.common.UiMessage
import com.yuklive.app.core.common.UiText
import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.destination.Ingest
import com.yuklive.app.core.destination.RoutePlan
import com.yuklive.app.core.destination.YoutubeVerdict
import com.yuklive.app.core.destination.judgeYoutube
import com.yuklive.app.core.device.DeviceStatus
import com.yuklive.app.core.device.DeviceStatusMonitor
import com.yuklive.app.core.device.EncoderSupport
import com.yuklive.app.core.diagnostics.ConnectionTest
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.license.proFeatureOf
import com.yuklive.app.core.live.LiveSessionRepository
import com.yuklive.app.core.settings.Resolution
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.core.settings.Warn
import com.yuklive.app.core.settings.VideoCodecOption
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.Watermark
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.canSeePeople
import com.yuklive.app.overlay.holding
import com.yuklive.app.overlay.isFile
import com.yuklive.app.overlay.isPattern
import com.yuklive.app.overlay.needsAddress
import com.yuklive.app.overlay.usbSlot
import com.yuklive.app.overlay.videoKey
import com.yuklive.app.stream.gl.CameraTexture
import com.yuklive.app.stream.gl.Cutout
import com.yuklive.app.stream.gl.DrawItem
import com.yuklive.app.stream.gl.FrameDropper
import com.yuklive.app.stream.gl.FrameMark
import com.yuklive.app.stream.gl.LutLibrary
import com.yuklive.app.stream.gl.MultiviewTile
import com.yuklive.app.stream.gl.PipelineGate
import com.yuklive.app.stream.gl.PreviewComposer
import com.yuklive.app.stream.gl.PreviewPerf
import com.yuklive.app.stream.gl.SceneFilter
import com.yuklive.app.stream.gl.Hand
import com.yuklive.app.stream.gl.PullGate
import com.yuklive.app.stream.gl.SceneMix
import com.yuklive.app.stream.gl.SourceTexture
import com.yuklive.app.stream.gl.StillFrame
import com.yuklive.app.stream.gl.VideoInput
import com.yuklive.app.stream.gl.VideoPlacement
import com.yuklive.app.stream.vision.VisionInput
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.VoiceCommand
import com.yuklive.app.video.CameraController
import com.yuklive.app.video.CameraEvent
import com.yuklive.app.video.ClockSource
import com.yuklive.app.video.FramePacer
import com.yuklive.app.video.ColorBarSource
import com.yuklive.app.video.MediaControl
import com.yuklive.app.video.MediaStatus
import com.yuklive.app.video.MediaVideoSource
import com.yuklive.app.video.PageVideoSource
import com.yuklive.app.video.PlaylistVideoSource
import com.yuklive.app.video.ScreenCapture
import com.yuklive.app.video.ScreenMirrorSource
import com.yuklive.app.video.SecondCamera
import com.yuklive.app.video.SecondStatus
import com.yuklive.app.video.UvcEvent
import com.yuklive.app.video.UvcProblem
import com.yuklive.app.video.UvcHub
import com.yuklive.app.video.WebVideoSource
import com.yuklive.app.video.call.CallHub
import com.yuklive.app.video.call.CallVideoSource
import com.yuklive.app.video.deck.DeckStore
import com.yuklive.app.video.deck.DeckVideoSource
import com.yuklive.app.video.ndi.NdiHub
import com.yuklive.app.video.ndi.NdiVideoSource
import com.yuklive.app.video.network.NetworkInputHub
import com.yuklive.app.video.network.NetworkVideoSource
import com.yuklive.app.video.phone.PhoneCameraHub
import com.yuklive.app.video.phone.Tally
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Inti streaming YukLive. Satu pipeline OpenGL (RootEncoder, [LiveStream]):
 * sumber video (kamera / USB / Wi-Fi) → texture → filter overlay+subtitle → encoder + preview.
 *
 * Tugas: siapkan encoder sesuai pengaturan, preview, GO LIVE (RTMP/RTMPS/SRT/RTSP),
 * auto-reconnect dengan hitungan mundur, adaptive bitrate, rekam lokal MP4,
 * ganti sumber tanpa memutus stream (cut / fade), dan penurunan kualitas saat HP panas.
 * Semua fungsi publik dipanggil dari main thread.
 */
@Singleton
class StreamEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val mixer: AudioMixer,
    private val camera: CameraController,
    private val uvc: UvcHub,
    private val network: NetworkInputHub,
    private val ndi: NdiHub,
    private val compositor: StreamCompositor,
    private val overlayRepo: OverlayRepository,
    private val subtitles: SubtitleEngine,
    private val liveSession: LiveSessionRepository,
    private val music: MusicPlayer,
    private val sessionHistory: SessionHistory,
    private val luts: LutLibrary,
    private val screen: ScreenCapture,
    private val phones: PhoneCameraHub,
    private val decks: DeckStore,
    private val calls: CallHub,
    val vertical: VerticalOutput,
    private val clean: CleanRecorder,
    private val destinationRepo: DestinationRepository,
    private val radio: RadioHub,
    private val recordings: RecordingStore,
    private val license: LicenseManager,
    private val connectionTest: ConnectionTest,
    deviceMonitor: DeviceStatusMonitor,
) : ConnectChecker {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Latar hitam + detak gambar: sumber utama pipeline kalau scene tidak memakai kamera HP. */
    private val blank = ClockSource()

    /**
     * Irama siaran selagi kamera HP menyala bersama input lain. Tanpa ini siaran hanya bergambar saat kamera mengirim
     * gambar: capture card 60 fps ikut turun ke kecepatan kamera, walau kameranya cuma ada di Preview.
     */
    private val pacer = FramePacer(::paceFrame)
    @Volatile private var pacedTexture: SurfaceTexture? = null
    @Volatile private var cameraLeads = false
    /** Kamera HP sedang dipakai bersama input bergerak lain. */
    private var mixed = false

    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(StreamStats())
    val stats: StateFlow<StreamStats> = _stats.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private var stream: LiveStream? = null

    /** Kelancaran preview, diperbarui tiap detik. */
    private val _perf = MutableStateFlow(PreviewPerf())
    val perf: StateFlow<PreviewPerf> = _perf.asStateFlow()
    private var preparedWith: StreamSettings? = null
    private var previewView: ProgramView? = null

    private var plan = RoutePlan(listOf(""))
    private var liveTo: List<Destination> = emptyList()
    /** Tujuan utama sudah pernah tersambung di siaran ini. */
    private var mainWasLive = false
    private val relays = mutableListOf<Relay>()
    private var connectedAt = 0L
    private var shortLives = 0
    /** Berapa kali YouTube menutup sambungan karena key atau kanalnya. */
    private var refusals = 0
    private var lastFailure = 0L
    private var userEnding = false
    private var reconnectAttempt = 0
    private var countdownJob: Job? = null
    private var statsJob: Job? = null
    private var recordFile: File? = null
    /** Rekaman yang ditulis langsung ke tempat akhirnya; [recordFile] hanya dipakai kalau itu tidak bisa. */
    private var recordTarget: RecordingStore.Target? = null
    private var batteryWarned = false

    private val bitrateAdapter = BitrateAdapter { adapted ->
        // Jangan turun di bawah batas minimum (gambar jadi terlalu hancur).
        val floor = _state.value.settings.minBitrateKbps * 1000
        val bitrate = maxOf(adapted, minOf(floor, _state.value.settings.videoBitrateKbps * 1000))
        stream?.setVideoBitrateOnFly(bitrate)
        _stats.update { it.copy(targetBitrateKbps = bitrate / 1000) }
    }

    /** Replay buffer: menyimpan beberapa detik terakhir hasil encoder. */
    private val recorder = DirectRecordController()
    private val replay = ReplayRecordController(recorder)

    private val _studioMode = MutableStateFlow(false)
    val studioMode: StateFlow<Boolean> = _studioMode.asStateFlow()
    private val programSnapshot = MutableStateFlow<Scene?>(null)

    // Dideklarasikan sebelum init: dipakai collector yang langsung berjalan saat konstruksi.
    private var previewSceneId: String? = null
    private val studioShown = MutableStateFlow(false)
    private val gate = PipelineGate { stream }
    private var multiviewOn = false
    private var multiviewSlots: List<MultiviewSlot> = emptyList()
    private var guardedScene: String? = null
    /** Scene tujuan yang inputnya sedang dinyalakan di belakang layar. */
    private var stagedScene: String? = null
    /** Scene yang sedang ditinggalkan: inputnya tetap menyala sampai perpindahannya selesai. */
    private var leavingScene: Scene? = null
    private var moving = false
    private var overItem: DrawItem? = null
    private var overInput: VideoInput? = null
    private val _noSignal = MutableStateFlow<Set<String>>(emptySet())

    /** Scene yang punya source video tetapi tidak satu pun siap (untuk label di multiview). */
    val noSignalScenes: StateFlow<Set<String>> = _noSignal.asStateFlow()

    /**
     * Scene yang sedang tayang. Mode biasa: scene aktif (perubahan langsung tayang).
     * Studio Mode: salinan scene saat transisi terakhir, jadi edit di Preview tidak
     * ikut tayang sebelum tombol TRANSISI ditekan.
     */
    val programScene: StateFlow<Scene> = combine(overlayRepo.document, programSnapshot) { doc, snap ->
        snap?.takeIf { s -> doc.scenes.any { it.id == s.id } } ?: doc.activeScene
    }.stateIn(scope, SharingStarted.Eagerly, overlayRepo.document.value.activeScene)

    init {
        vertical.onFeedSurface = { surf, w, h -> setFeed("vertical", surf, w, h) }
        clean.onFeedSurface = { surf, w, h -> setFeed("clean", surf, w, h) }
        // Setelan yang boleh dipakai paket lisensi sekarang.
        val allowed = combine(settingsRepo.settings, license.state) { s, _ -> license.limit(s) }
        scope.launch { state.map { it.isActive || it.recording }.distinctUntilChanged().collect { license.busy = it } }
        // Lisensi baru aktif atau habis: input yang dikunci ikut muncul atau hilang.
        scope.launch { license.state.map { it.pro || it.open }.distinctUntilChanged().drop(1).collect { applyVideoLayout() } }
        // Output 9:16 dan rekaman bersih hanya ada di PRO, jadi watermark cukup di jalur utama.
        scope.launch {
            combine(settingsRepo.settings, license.state) { s, l -> s.watermark.takeIf { l.marked } }.distinctUntilChanged()
                .collect { c -> compositor.filter.watermark = c?.let { Watermark(context, it) } }
        }
        scope.launch {
            var last: Boolean? = null
            allowed.collect { st ->
                if (st.dualOutput != last) {
                    last = st.dualOutput
                    _state.update { it.copy(settings = it.settings.copy(dualOutput = st.dualOutput)) }
                }
            }
        }
        scope.launch {
            allowed.collect { s ->
                if (!_state.value.settingsReady) overlayRepo.keepPortraitLook(s.orientation == StreamOrientation.Portrait)
                _state.update { it.copy(settings = s, settingsReady = true) }
                replay.seconds = s.replaySeconds
                if (!isBusy()) useSettings(s)
            }
        }
        scope.launch { deviceMonitor.status.collect { onDeviceStatus(it) } }
        scope.launch {
            deviceMonitor.online.drop(1).collect { online ->
                _state.update { it.copy(online = online) }
                if (_state.value.isActive && _state.value.settings.shows(Warn.LostNet)) {
                    message(if (online) R.string.msg_network_back else R.string.msg_network_lost,
                        if (online) UiMessage.Level.Success else UiMessage.Level.Warning)
                }
                // Internet kembali saat menunggu: sambung ulang sekarang juga.
                val ph = _state.value.phase
                if (online) relays.forEach { it.networkBack() }
                if (online && ph is StreamPhase.Reconnecting && ph.waitingNetwork) retryNow(ph.attempt)
            }
        }
        camera.second.host = object : SecondCamera.Host {
            override fun mainWanted() = _state.value.source == SourceKind.Camera && preparedWith != null && (_state.value.previewing || _state.value.isActive || _state.value.recording)
            override fun mainOpen() = camera.state.value.isOpen
            override fun mainStamp() = runCatching { stream?.getGlInterface()?.surfaceTexture?.timestamp }.getOrNull() ?: 0L
            override fun stopMain() {
                runCatching { camera.source.stop() }
                camera.onClosed()
            }
            override fun startMain() {
                if (camera.state.value.isOpen) return
                lastReopen = 0L
                reopenCamera()
                // Lensa pilihan pengguna dipasang lagi setelah kameranya terbuka.
                scope.launch {
                    delay(600)
                    camera.applySelectedLens()
                }
            }
        }
        // Kamera kedua ditolak HP, atau dicoba lagi: kotaknya dilepas atau dipasang lagi.
        scope.launch {
            camera.second.status.map { it == SecondStatus.Refused }.distinctUntilChanged().drop(1).collect { refused ->
                if (refused) warn(Warn.Input, R.string.second_camera_refused)
                applyVideoLayout()
            }
        }
        scope.launch {
            camera.events.collect { e ->
                // Sedang mencoba dua kamera sekaligus: kegagalannya diurus dan dilaporkan di sana.
                if (camera.second.status.value == SecondStatus.Opening) return@collect
                when (e) {
                    CameraEvent.InUseByOtherApp -> message(R.string.msg_camera_in_use, UiMessage.Level.Error)
                    is CameraEvent.Error -> message(R.string.msg_camera_error, UiMessage.Level.Error)
                }
            }
        }
        scope.launch {
            uvc.events.collect { e ->
                when (e) {
                    is UvcEvent.Detached -> {
                        applyVideoLayout()
                        warn(Warn.Input, R.string.msg_usb_unplugged)
                    }
                    is UvcEvent.Attached -> {
                        if (e.alone) message(R.string.msg_usb_attached, UiMessage.Level.Info)
                        else message(UiText.res(R.string.msg_usb_attached_slot, e.name, UvcHub.usbLetter(e.slot)), UiMessage.Level.Info)
                        applyVideoLayout()
                    }
                    is UvcEvent.Failed -> message(
                        when (e.problem) {
                            UvcProblem.Denied -> R.string.msg_usb_permission
                            UvcProblem.NoPicture -> R.string.usb_no_picture
                            UvcProblem.Crowded -> R.string.usb_crowded
                            else -> R.string.usb_error
                        },
                        UiMessage.Level.Error,
                    )
                }
            }
        }
        // Izin layar HP berubah → susun ulang source & audio internal.
        scope.launch {
            var had = false
            screen.projection.collect { p ->
                // Nilai awal (null) saat aplikasi dibuka: belum ada yang perlu dilepas.
                if (p == null && !had) return@collect
                had = p != null
                if (p != null) mixer.startPlaybackCapture(p) else mixer.stopPlaybackCapture()
                applyVideoLayout()
                updateService()
            }
        }

        // Capture card siap / dilepas → susun ulang source video.
        scope.launch { uvc.ready.collect { applyVideoLayout() } }
        // Hanya capture card yang dipakai di salah satu scene yang dibuka. Pindah scene tidak mengubahnya.
        scope.launch {
            combine(overlayRepo.document, programScene) { doc, program -> usbSlots(doc.scenes.flatMap { it.layers } + program.layers) }
                .distinctUntilChanged().collect(uvc::want)
        }
        scope.launch {
            state.map { it.previewing || it.isActive || it.recording }.distinctUntilChanged().collect {
                if (it) uvc.wake() else uvc.rest()
                updatePace()
            }
        }
        // Scene Program menentukan sumber video & overlay yang tayang.
        scope.launch {
            programScene.collect { scene ->
                compositor.programOverride = if (studioMode.value) scene else null
                vertical.compositor.programOverride = scene
                vertical.compositor.invalidate()
                vertical.applyLayout()
                compositor.invalidate()
                applyVideoLayout()
                applyMusic()
            }
        }
        // Tally & scene darurat mengikuti status live.
        scope.launch {
            var active: Boolean? = null
            state.collect { st ->
                if (st.isActive != active) {
                    active = st.isActive
                    updateTally()
                }
            }
        }
        // Bukan Main.immediate: yang dipakai di dalamnya baru siap setelah konstruksi selesai.
        scope.launch(Dispatchers.Main) { watchSignal() }
        scope.launch(Dispatchers.Main) { direct() }
        scope.launch {
            while (true) {
                if (!_state.value.previewing) {
                    _perf.value = PreviewPerf()
                    _state.first { it.previewing }
                }
                delay(1_000)
                _perf.value = sceneFilter.perf.latest
            }
        }
        scope.launch {
            combine(state, studioShown) { st, shown -> st.previewing && shown || st.isActive || st.recording }
                .collect { subtitles.setStudioOn(it) }
        }
        subtitles.voiceScenes = { overlayRepo.document.value.scenes.map { it.name } }
        scope.launch { subtitles.voiceCommands.collect { onVoiceCommand(it) } }
        // Studio Mode: scene Preview diedit → susun ulang panel PREVIEW (video langsung).
        scope.launch {
            overlayRepo.document.collect { if (_studioMode.value || multiviewOn) applyVideoLayout() }
        }
    }

    // ---------------------------------------------------------------- Preview

    // ---------------------------------------------------------------- Studio Mode

    /** Studio sedang terlihat di layar HP (bukan di belakang aplikasi lain). */
    fun setStudioShown(on: Boolean) {
        studioShown.value = on
    }

    fun setStudioMode(on: Boolean) {
        finishTbar()
        _studioMode.value = on
        programSnapshot.value = if (on) overlayRepo.document.value.activeScene else null
        applyVideoLayout()
        compositor.programOverride = programSnapshot.value
        compositor.invalidate()
        if (!on) {
            composer.setTarget(null, 0, 0)
            composer.items = emptyList()
        }
    }

    /** Semua scene baru saja diganti (project dibuka): tayangkan scene aktifnya. */
    fun showActiveScene() {
        if (_studioMode.value) {
            programSnapshot.value = overlayRepo.document.value.activeScene
            compositor.programOverride = programSnapshot.value
        }
        applyVideoLayout()
        compositor.invalidate()
    }

    /** Scene yang dipilih di PREVIEW (Studio Mode). */
    fun setPreviewScene(id: String?) {
        if (id == previewSceneId) return
        previewSceneId = id
        if (_studioMode.value) applyVideoLayout()
    }

    /**
     * Multiview: source video semua scene dinyalakan sekaligus (tersembunyi di Program) supaya
     * tiap kotak menampilkan gambar langsung.
     */
    fun setMultiview(on: Boolean) {
        if (multiviewOn == on) return
        multiviewOn = on
        if (!on) {
            multiviewSlots = emptyList()
            composer.setMultiviewTarget(null, 0, 0)
            _noSignal.value = emptySet()
        }
        updateComposer()
        // Membuka kamera menahan layar sesaat, jadi susunan layarnya dibiarkan tampil dulu.
        multiviewInputs?.cancel()
        multiviewInputs = scope.launch {
            delay(LAYOUT_MS)
            applyVideoLayout()
        }
    }

    private var multiviewInputs: Job? = null

    fun setMultiviewSlots(slots: List<MultiviewSlot>) {
        if (slots == multiviewSlots) return
        multiviewSlots = slots
        updateComposer()
    }

    fun attachMultiview(surface: Surface, width: Int, height: Int) {
        composer.setMultiviewTarget(surface, width, height)
    }

    fun detachMultiview(surface: Surface) {
        composer.clearMultiviewTarget(surface)
    }

    private val stills = MediaStills(context, scope) { updateComposer() }

    private fun videosOf(scene: Scene): List<OverlayLayer> {
        return scene.layers.filter {
            it.type == LayerType.Video && it.visible && it.videoSource != SourceKind.None && !it.needsAddress &&
                proFeatureOf(it.videoSource)?.let(license::allows) != false
        }
    }

    private fun previewScene(): Scene? {
        if (!_studioMode.value) return null
        val doc = overlayRepo.document.value
        return doc.scenes.firstOrNull { it.id == previewSceneId } ?: doc.activeScene
    }

    /** Susun ulang panel PREVIEW dan kotak multiview dari source yang sedang menyala. */
    private fun updateComposer() {
        fun items(scene: Scene) = videosOf(scene).mapNotNull { l ->
            val item = videoItems[l.videoKey]
            val still = when {
                l.videoSource == SourceKind.Media -> l.mediaUri?.let(stills::get)
                l.videoSource == SourceKind.Playlist -> l.tracks.firstOrNull()?.uri?.let(stills::get)
                else -> null
            }
            if (item == null && still == null) null else drawItem(l, item, still)
        }
        composer.items = previewScene()?.let(::withDrag)?.let(::items).orEmpty()
        composer.solo = soloLayer?.let(::findLayer)?.let { l ->
            videoItems[l.videoKey]?.let { DrawItem(l.videoKey, it.texture, VideoPlacement(0f, 0f, 1f, 1f)) }
        }
        composer.portrait = portraitItem()
        if (!multiviewOn) {
            composer.tiles = emptyList()
            return
        }
        val scenes = overlayRepo.document.value.scenes
        val dark = mutableSetOf<String>()
        composer.tiles = multiviewSlots.mapNotNull { slot ->
            val scene = scenes.firstOrNull { it.id == slot.sceneId } ?: return@mapNotNull null
            val list = items(scene)
            if (list.isEmpty() && videosOf(scene).isNotEmpty()) dark += scene.id
            MultiviewTile(slot.left, slot.top, slot.right, slot.bottom, list)
        }
        _noSignal.value = dark
    }

    // ---------------------------------------------------------------- Panggung 9:16

    /** Kotak gambar Program di tata letak 9:16, untuk panggung kedua di layar. */
    private fun portraitItem(): DrawItem? {
        if (!_state.value.settings.dualOutput) return null
        val l = overlayRepo.document.value.activeScene.verticalLayers.firstOrNull { it.type == LayerType.Video && it.visible } ?: return null
        val now = portraitDrag?.takeIf { it.id == l.id } ?: l
        return DrawItem("portrait", sceneFilter.program, placementOf(now), vision = if (now.followFace) feedVision else null, follow = now.followFace)
    }

    private var portraitDrag: OverlayLayer? = null

    /** Pencari wajah di gambar Program, dipakai bersama oleh panggung 9:16 dan siaran 9:16. */
    private var feedVision: VisionInput? = null

    private fun updateFeedVision() {
        val wanted = _state.value.settings.dualOutput && (_state.value.previewing || _state.value.isActive) &&
            (listOf(programScene.value, overlayRepo.document.value.activeScene)).any { s -> s.verticalLayers.any { it.type == LayerType.Video && it.visible && it.followFace } }
        if (!wanted) feedVision = null
        else if (feedVision == null) feedVision = VisionInput(sceneFilter.program, portrait = false) {}.apply { needFaces = true }
        vertical.follow = feedVision
    }

    fun attachPortrait(surface: Surface, width: Int, height: Int) = composer.setPortraitTarget(surface, width, height)
    fun detachPortrait(surface: Surface) = composer.clearPortraitTarget(surface)

    private fun drawItem(l: OverlayLayer, item: VideoItem?, still: StillFrame? = null) =
        DrawItem(
            l.videoKey, item?.texture, placementOf(shown(l, item)), still, luts.get(l.lut), l.lutMix,
            vision = if (item != null && (l.cutout != Cutout.Off || l.followFace)) visions[l.videoKey] else null,
            cutout = l.cutout, follow = l.followFace,
            sheer = { l.videoSource == SourceKind.Media && l.mediaUri?.let(MediaVideoSource::isPhoto) == true },
        )

    /** Nyalakan AI hanya untuk input yang memakainya, dan hanya bagian yang diperlukan. */
    private fun updateVisions(layers: List<OverlayLayer>) {
        val wanted = layers.filter { it.videoSource.canSeePeople && it.videoKey in videoItems && (it.cutout != Cutout.Off || it.followFace) }
            .groupBy { it.videoKey }
        visions.keys.retainAll(wanted.keys)
        wanted.forEach { (key, list) ->
            val source = videoItems.getValue(key).texture
            val portrait = key == SourceKind.Camera.name &&
                (preparedSettings ?: _state.value.settings).orientation == StreamOrientation.Portrait
            var v = visions[key]
            if (v == null || visionShape[key] != (source to portrait)) {
                v = VisionInput(source, portrait) { message(R.string.msg_vision_failed, UiMessage.Level.Warning) }
                visions[key] = v
                visionShape[key] = source to portrait
            }
            v.needMask = list.any { it.cutout != Cutout.Off }
            v.needBlur = list.any { it.cutout == Cutout.Blur }
            v.needFaces = list.any { it.followFace }
        }
        visionShape.keys.retainAll(wanted.keys)
        updateFeedVision()
        sceneFilter.visions = visions.values + listOfNotNull(feedVision)
    }

    /** Panel PREVIEW Studio Mode: disusun sendiri dari tekstur semua source (video langsung). */
    private val composer = PreviewComposer().apply {
        renderMode = RenderMode.PREVIEW
    }

    fun attachPvw(surface: Surface, width: Int, height: Int) {
        composer.setTarget(surface, width, height)
    }

    fun detachPvw(surface: Surface) {
        composer.clearTarget(surface)
    }

    // ---------------------------------------------------------------- Geser langsung

    /** Layer yang sedang digeser di Studio, belum disimpan. */
    private var dragged: OverlayLayer? = null

    /**
     * Tampilkan [l] di posisi barunya, juga di siaran, tanpa menyimpan dulu. null = selesai. Menyimpan
     * setiap gerakan jari memaksa seluruh Studio disusun ulang, dan itu yang membuat geseran tersendat.
     * @param portrait yang digeser ada di tata letak 9:16.
     */
    fun dragLayer(l: OverlayLayer?, portrait: Boolean) {
        if (portrait) {
            val video = (l ?: portraitDrag)?.type == LayerType.Video
            portraitDrag = l
            vertical.drag(l)
            if (video) updateComposer()
            return
        }
        val before = dragged
        dragged = l
        val video = (l ?: before)?.type == LayerType.Video
        if (_studioMode.value) {
            if (video) updateComposer()
        } else {
            compositor.dragged = l
            if (video) showItems()
        }
    }

    private fun withDrag(scene: Scene): Scene {
        val d = dragged ?: return scene
        return if (scene.layers.none { it.id == d.id }) scene else scene.copy(layers = scene.layers.map { if (it.id == d.id) d else it })
    }

    /** Label putar ulang di atas panel Program. */
    fun drawCoverLabel(canvas: Canvas, w: Float, h: Float) = compositor.drawCoverLabel(canvas, w, h)

    // Umpan gambar Program bersih (tanpa overlay) ke output vertikal & rekaman bersih.
    private val feeds = LinkedHashMap<String, Triple<Surface, Int, Int>>()

    private fun setFeed(key: String, surface: Surface?, w: Int, h: Int) {
        val old = feeds[key]?.first
        // Dilepas di thread gambar: permukaannya bisa sedang digambari.
        if (old != null && old !== surface) stream?.getGlInterface()?.let { gl -> gate.onWorker { gl.removeMultiPreviewSurface(old) } }
        if (surface == null) feeds.remove(key) else feeds[key] = Triple(surface, w, h)
        composer.keepProgramSize = feeds.isNotEmpty()
        addPvw()
    }

    /** Pasang ulang permukaan umpan setelah pipeline GL (re)start. */
    private fun addPvw() {
        val s = stream ?: return
        val gl = s.getGlInterface()
        if (!gl.isRunning) return
        feeds.values.forEach { (surf, w, h) ->
            if (!surf.isValid || runCatching { gl.hasMultiPreviewSurface(surf) }.getOrDefault(false)) return@forEach
            runCatching {
                gl.addMultiPreviewSurface(
                    surf,
                    MultiPreviewConfig(
                        width = w, height = h, aspectRatioMode = AspectRatioMode.Adjust,
                        isPortrait = preparedSettings?.orientation == StreamOrientation.Portrait,
                    ),
                )
            }
        }
    }

    fun attachPreview(view: ProgramView) {
        callLinger?.cancel()
        val old = previewView
        previewView = view
        uvc.startMonitoring()
        val s = ensureStream()
        if (preparedWith == null && !prepare(_state.value.settings)) return
        runCatching {
            watchSurface(view)
            // Permukaannya belum ada kalau panggung baru dibuat; [watchSurface] yang menyambungnya nanti.
            if (view.isValid) showPreview(s, view)
            composer.programSize = view.width to view.height
            compositor.start()
            _state.update { it.copy(previewing = true) }
            applyMusic()
        }.onFailure { message(R.string.msg_preview_failed, UiMessage.Level.Error) }
    }

    /**
     * Tampilkan gambar di permukaan ini. Kalau pipeline masih jalan (panel digeser, layar diputar, atau tata letak
     * berganti), cukup permukaannya yang ditukar: kamera, video, dan input lain tidak dimulai ulang.
     */
    private fun showPreview(s: LiveStream, view: ProgramView) {
        previewEnd?.cancel()
        val surface = view.surface ?: return
        val gl = s.getGlInterface()
        drawnSize = view.width to view.height
        if (s.isOnPreview && gl.isRunning) {
            gate.onWorker { gl.attachPreview(surface) }
            gl.setPreviewResolution(view.width, view.height)
            compositor.invalidate()
        } else {
            applyVideoLayout()
            ensureOverlayFilter(s)
            camera.aim()
            s.startPreview(surface, view.width, view.height)
            applyOrientation(s, _state.value.source)
            compositor.invalidate()
            if (_state.value.source == SourceKind.Camera) scope.launch {
                delay(600)
                camera.applySelectedLens()
            }
        }
        addPvw()
    }

    /** Permukaan panggung diurus sendiri: pustaka selalu mematikan semua input begitu permukaannya hilang. */
    private fun watchSurface(view: ProgramView) {
        if (view.listener != null) return
        view.listener = object : ProgramView.Listener {
            override fun onCreated() {
                val s = stream ?: return
                if (previewView !== view || preparedWith == null) return
                runCatching { showPreview(s, view) }
            }
            override fun onChanged(width: Int, height: Int) {
                if (previewView !== view) return
                composer.programSize = width to height
                runCatching { stream?.getGlInterface()?.setPreviewResolution(width, height) }
                refit(view, width, height)
            }
            override fun onDestroyed() {
                if (previewView === view) hidePreview()
            }
        }
    }

    private var drawnSize = 0 to 0
    private var refit: Job? = null

    /**
     * Panggungnya berganti ukuran tanpa permukaan baru. Di sebagian HP gambarnya tertinggal di ukuran lama dan hanya
     * mengisi satu sudut, jadi permukaannya disambung lagi setelah ukurannya tenang.
     */
    private fun refit(view: ProgramView, width: Int, height: Int) {
        refit?.cancel()
        if (drawnSize == width to height) return
        refit = scope.launch {
            delay(REFIT_MS)
            val s = stream ?: return@launch
            val gl = s.getGlInterface()
            val surface = view.surface
            if (previewView !== view || surface == null || !surface.isValid || !s.isOnPreview || !gl.isRunning) return@launch
            drawnSize = width to height
            runCatching {
                gate.onWorker { gl.attachPreview(surface) }
                gl.setPreviewResolution(width, height)
                compositor.invalidate()
            }
        }
    }

    private var previewEnd: Job? = null

    /**
     * Permukaannya hilang. Gambarnya dilepas saat itu juga, tapi input baru dihentikan kalau dalam
     * [PREVIEW_LINGER_MS] tidak ada permukaan pengganti.
     */
    private fun hidePreview() {
        val s = stream ?: return
        gate.onWorker { s.getGlInterface().deAttachPreview() }
        previewEnd?.cancel()
        previewEnd = scope.launch {
            // Studio masih terlihat berarti panggungnya hanya sedang tertutup, bukan ditinggalkan.
            do delay(PREVIEW_LINGER_MS) while (previewView != null && studioShown.value)
            endPreview(s)
        }
    }

    /**
     * Matikan gambar di layar. Pustaka melepas permukaannya dari thread pemanggil, padahal thread gambar bisa sedang
     * menggambarinya dan aplikasinya berhenti sendiri; jadi dilepas di thread gambar dulu.
     */
    private fun stopPicture(s: LiveStream) {
        if (!s.isOnPreview) return
        // Tanpa siaran atau rekaman, semua teksturnya ikut dibuang. Pemutar yang masih menulis ke sana akan galat.
        if (!isBusy()) videoItems.values.forEach { item ->
            if (item.source is MediaControl || item.source is NetworkVideoSource) runCatching { item.source.stop() }
        }
        gate.onWorker { s.getGlInterface().deAttachPreview() }
        runCatching { gate.closing { s.stopPreview() } }
    }

    private fun endPreview(s: LiveStream) {
        previewEnd = null
        stopPicture(s)
        // Aplikasi hanya pindah ke belakang: halaman web dan panggilan dibiarkan, Studio-nya masih ada.
        if (previewView != null) return
        if (!isBusy()) {
            // Input lain ikut istirahat; menyala lagi saat pipeline memberi permukaan baru.
            stopInputs()
            compositor.stop()
            camera.onClosed()
        }
        _state.update { it.copy(previewing = false) }
        applyMusic()
    }

    fun detachPreview(view: ProgramView) {
        if (previewView !== view) return
        previewView = null
        hidePreview()
    }

    // ---------------------------------------------------------------- Live

    /** @param destinations yang pertama menjadi siaran utama; sisanya menerima salinannya. */
    fun goLive(destinations: List<Destination>) {
        val destination = destinations.firstOrNull() ?: return
        if (_state.value.isActive) return
        val s = ensureStream()
        val settings = _state.value.settings
        settleNow()
        if (preparedWith == null && !prepare(settings)) return
        plan = RoutePlan(destination.routes())
        liveTo = destinations
        mainWasLive = false
        connectedAt = 0L
        shortLives = 0
        refusals = 0
        silentSeconds = 0
        userEnding = false
        reconnectAttempt = 0
        batteryWarned = false
        subtitles.resetTranscript()
        _state.update { it.copy(phase = StreamPhase.Connecting, destinationName = destinations.joinToString { d -> d.name }, mainName = destination.name, relays = emptyList(), lostMain = null, problem = null, youtubeRefused = null) }
        _stats.value = StreamStats(targetBitrateKbps = settings.videoBitrateKbps)
        weakCount = 0
        if (_state.value.recording) earlierRecordMarkers = earlierRecordMarkers + _markers.value
        _markers.value = emptyList()
        session.apply {
            startedAt = System.currentTimeMillis()
            startedElapsed = SystemClock.elapsedRealtime()
            samples = 0; sumKbps = 0; minKbps = Int.MAX_VALUE; reconnects = 0; dropped = 0
            this.destination = destinations.joinToString { it.name }
            active = true
        }
        bitrateAdapter.setMaxBitrate(settings.videoBitrateKbps * 1000)
        bitrateAdapter.reset()

        updateService()
        compositor.start()
        runCatching {
            s.getStreamClient().setReTries(MAX_RETRIES)
            // Bawaan pustaka 5 detik, dibagi ke semua alamat server: terlalu singkat untuk sinyal lemah.
            s.getStreamClient().setSocketTimeout(SOCKET_TIMEOUT_MS)
            ensureOverlayFilter(s)
            compositor.warmUp()
            s.startStream(plan.current)
            startRelays(s, destinations.drop(1), settings)
            // Tanpa encoder rekaman sendiri, rekaman yang sudah jalan mengikuti bitrate siaran.
            if (!s.splitRecord) s.setVideoBitrateOnFly(settings.videoBitrateKbps * 1000)
            if (settings.recordLocally && !s.isRecording) startRecording(s)
            routeEncoders()
            // Output "Keduanya": kirim juga versi 9:16 ke tujuan vertikal.
            if (settings.dualOutput) scope.launch {
                val dest = destinationRepo.current().destinations.firstOrNull { it.id == settings.verticalDestinationId }
                if (!_state.value.isActive) return@launch // siaran utama keburu berakhir
                // Satu stream key hanya bisa menerima satu siaran.
                if (dest == null || destinations.any { it.id == dest.id }) message(R.string.msg_vertical_no_dest, UiMessage.Level.Warning)
                else vertical.startStream(dest.routes(), settings, compositor.liveStartedAt ?: SystemClock.elapsedRealtime())
            }
        }.onFailure {
            if (saferEncoder(s)) return@onFailure
            message(UiText.res(R.string.msg_start_failed, it.message.orEmpty()), UiMessage.Level.Error)
            cleanupAfterEnd()
        }
    }

    /**
     * Mode encoder. Sebagian HP menerima setelan terbaik tapi encoder-nya tidak pernah mengirim gambar, jadi
     * servernya tersambung tanpa isi. 0 = setelan terbaik, 1 = satu encoder dengan profil dasar, 2 = ditambah 720p 30 fps.
     */
    private var encoderSafety = 0
    private var silentSeconds = 0
    private var sentFrames = 0L

    /** Ulangi siaran dengan encoder yang lebih sederhana. @return false kalau sudah yang paling sederhana. */
    private fun saferEncoder(s: LiveStream): Boolean {
        val to = liveTo.ifEmpty { return false }
        if (encoderSafety >= 2) return false
        encoderSafety++
        message(if (encoderSafety == 1) R.string.msg_encoder_basic else R.string.msg_encoder_720, UiMessage.Level.Warning)
        userEnding = true
        session.active = false
        stopMainStream(s)
        if (s.isRecording) toggleRecording()
        preparedWith = null
        cleanupAfterEnd() // sekalian menyiapkan ulang encoder
        goLive(to)
        return true
    }

    /** Siaran tersambung dan jaringan lancar, tapi beberapa detik tidak ada gambar yang terkirim. */
    private fun watchEncoder(s: LiveStream, congested: Boolean) {
        if (_state.value.lostMain != null) return
        val sent = runCatching { s.getStreamClient().getSentVideoFrames() }.getOrDefault(0L)
        val stuck = sent == sentFrames && !congested && _state.value.phase is StreamPhase.Live && _state.value.online
        sentFrames = sent
        silentSeconds = if (stuck) silentSeconds + 1 else 0
        if (silentSeconds < SILENT_LIMIT_S) return
        silentSeconds = 0
        scope.launch { if (_state.value.isActive) saferEncoder(s) }
    }

    fun endLive() {
        val s = stream ?: return
        if (!_state.value.isActive) return
        userEnding = true
        countdownJob?.cancel()
        stopMainStream(s)
        cleanupAfterEnd()
        message(R.string.msg_live_ended, UiMessage.Level.Info)
    }

    /**
     * Hentikan stream utama. Batas fps dan bitrate yang sempat diturunkan (HP panas, koneksi lemah)
     * dikembalikan dulu, karena encoder memakai lagi nilai terakhirnya di sesi berikutnya.
     */
    private fun stopMainStream(s: LiveStream) {
        stopRelays()
        val st = _state.value.settings
        runCatching { s.setVideoBitrateOnFly(st.videoBitrateKbps * 1000) }
        limitFps(s, (preparedSettings ?: st).fps)
        runCatching { if (s.isStreaming) gate.closing { s.stopStream() } }
        routeEncoders()
    }

    // ---------------------------------------------------------------- Beberapa platform sekaligus

    private fun startRelays(s: LiveStream, more: List<Destination>, st: StreamSettings) {
        val format = preparedSettings ?: st
        more.forEach { d ->
            val r = Relay(
                d, h265 = format.codec == VideoCodecOption.H265, online = { _state.value.online },
                needKey = { runCatching { s.requestKeyframe() } },
                onBitrate = { b -> if (_state.value.lostMain != null) onBitrate(b) },
                onChange = { scope.launch { relaysChanged() } },
            )
            relays += r
            s.attach(r)
            r.start(format.outputWidth, format.outputHeight, format.fps)
        }
        _state.update { it.copy(relays = relays.map { r -> r.state }) }
    }

    private fun stopRelays() {
        stream?.detachRelays()
        relays.forEach { it.stop() }
        relays.clear()
        _state.update { it.copy(relays = emptyList(), lostMain = null) }
    }

    private fun relaysChanged() {
        if (userEnding || !_state.value.isActive || relays.isEmpty()) return
        val before = _state.value.relays
        val now = relays.map { it.state }
        _state.update { it.copy(relays = now) }
        now.forEachIndexed { i, r ->
            if (r.status == before.getOrNull(i)?.status) return@forEachIndexed
            when (r.status) {
                RelayStatus.Live -> message(UiText.res(R.string.msg_relay_live, r.name), UiMessage.Level.Success)
                RelayStatus.Failed -> message(UiText.res(R.string.msg_relay_failed, r.name, friendlyReason(r.problem, "")), UiMessage.Level.Error)
                else -> Unit
            }
        }
        if (now.any { it.status == RelayStatus.Live }) {
            beginSession()
            // Tujuan utama sudah menyerah: siarannya sekarang diwakili platform lain.
            if (_state.value.lostMain != null) _state.update { it.copy(phase = StreamPhase.Live) }
        }
        if (_state.value.lostMain != null && now.none { it.status != RelayStatus.Failed }) {
            val s = stream ?: return
            userEnding = true
            stopMainStream(s)
            cleanupAfterEnd()
            message(UiText.res(R.string.msg_connection_failed, friendlyReason(now.last().problem, "")), UiMessage.Level.Error)
        }
    }

    /** Awal tayang: durasi, statistik, dan timer overlay. Sekali per siaran, dari platform mana pun yang tersambung dulu. */
    private fun beginSession() {
        if (liveSession.state.value.isLive) return
        liveSession.start()
        compositor.liveStartedAt = liveSession.state.value.startedAtElapsed ?: SystemClock.elapsedRealtime()
        startStatsLoop()
        message(R.string.msg_live_started, UiMessage.Level.Success)
    }

    /**
     * Tujuan utama tidak bisa dilanjutkan. Kalau masih ada platform lain, siarannya diteruskan ke sana.
     * @return false kalau tidak ada yang tersisa, jadi siarannya harus diakhiri.
     */
    private fun loseMain(s: LiveStream, problem: String): Boolean {
        if (relays.none { it.alive }) return false
        countdownJob?.cancel()
        val name = liveTo.firstOrNull()?.name.orEmpty()
        runCatching { s.dropMain() }
        _state.update {
            it.copy(lostMain = name, problem = null, phase = if (liveSession.state.value.isLive) StreamPhase.Live else StreamPhase.Connecting)
        }
        message(UiText.res(R.string.msg_relay_failed, name, problem), UiMessage.Level.Error)
        return true
    }

    /** Beri gambar hanya ke encoder yang sedang diperlukan. */
    private fun routeEncoders() {
        val s = stream ?: return
        runCatching { s.route() }
        replay.fromLive = s.splitRecord && s.isStreaming
        // Satu encoder dan hanya merekam: tidak ada kuota yang perlu dihemat, jadi pakai mutu rekaman.
        val st = preparedSettings ?: return
        if (!s.splitRecord && s.isRecording && !s.isStreaming) {
            runCatching { s.setVideoBitrateOnFly(maxOf(st.recordBitrateKbps, st.videoBitrateKbps) * 1000) }
        }
    }

    private fun cleanupAfterEnd() {
        severeThrottle = false
        VisionInput.slow = false
        // Output 9:16 selalu ikut berhenti, termasuk saat siaran utama gagal.
        vertical.stopStream()
        stopRelays()
        finishSession()
        // Marker live sudah masuk ringkasan. Kalau rekaman masih jalan, marker berikutnya dihitung baru.
        _markers.value = emptyList()
        statsJob?.cancel()
        countdownJob?.cancel()
        liveSession.stop()
        compositor.liveStartedAt = null
        val stillRecording = stream?.isRecording == true
        _state.update {
            it.copy(
                phase = StreamPhase.Idle,
                recording = stillRecording,
                recordStartedAt = if (stillRecording) it.recordStartedAt else null,
                throttled = false,
            )
        }
        _stats.value = StreamStats()
        if (!stillRecording) {
            publishMainRecording()
            stopCleanRecording()
        }
        afterSessionChange()
    }

    /** Dipanggil setiap live/rekam berhenti: matikan service & compositor bila sudah tidak dipakai. */
    private fun afterSessionChange() {
        updateService()
        if (!isBusy()) {
            if (previewView == null) {
                stopInputs()
                compositor.stop()
                camera.onClosed()
            }
            // Pengaturan yang diubah selama live/rekam diterapkan sekarang.
            reprepareIfNeeded(_state.value.settings)
        }
    }

    private fun stopInputs() {
        videoItems.values.forEach { item ->
            if (item.source !== camera.source) runCatching { if (item.source.isRunning()) item.source.stop() }
        }
        closePages(calls = false)
        // Keluar sebentar dari Studio (mis. ke Pengaturan) tidak boleh memutus tamu.
        callLinger?.cancel()
        callLinger = scope.launch {
            delay(CALL_LINGER_MS)
            closePages(calls = true)
        }
    }

    // ---------------------------------------------------------------- Halaman web & panggilan yang tetap hidup

    private var callLinger: Job? = null

    /**
     * Halaman web dan OPLCall yang scene-nya sedang tidak tampil. Dibiarkan hidup supaya pindah scene tidak
     * memuat ulang halaman (dan mengeluarkan akun yang sudah masuk) atau memutus tamu.
     */
    private val resting = LinkedHashMap<String, PageVideoSource>()

    private fun retire(item: VideoItem) {
        if (item.source === camera.source) return
        (item.source as? PlaylistVideoSource)?.let { list -> list.currentPlace()?.let { playlistPlaces[item.key] = it } }
        (item.source as? MediaVideoSource)?.let { if (it.resume) mediaPlaces[item.key] = it.place else mediaPlaces.remove(item.key) }
        runCatching { if (item.source.isRunning()) item.source.stop() }
        (item.source as? PageVideoSource)?.let { resting[item.key] = it }
    }

    /** Tutup halaman yang layernya sudah dihapus, dan yang paling lama kalau terlalu banyak. */
    private fun prunePages(scenes: List<Scene>) {
        if (resting.isEmpty()) return
        val used = (scenes + programScene.value).flatMap { it.layers }.filter { it.type == LayerType.Video }.map { it.videoKey }.toSet()
        val webs = resting.filterValues { it is WebVideoSource }.keys.toList()
        val drop = resting.keys.filter { it !in used } + webs.dropLast(MAX_RESTING_PAGES)
        drop.toSet().forEach { key -> resting.remove(key)?.let { runCatching { it.close() } } }
    }

    private fun closePages(calls: Boolean) {
        fun ends(s: VideoSource) = s is WebVideoSource || (calls && s is CallVideoSource)
        resting.filterValues { ends(it) }.forEach { (key, page) ->
            resting.remove(key)
            runCatching { page.close() }
        }
        videoItems.values.forEach { if (ends(it.source) && !it.source.isRunning()) runCatching { it.source.release() } }
    }

    private var serviceRunning = false

    /** Hasil dialog izin rekam layar → service membuat MediaProjection. */
    fun startScreenCapture(resultCode: Int, data: Intent) {
        val i = Intent(context, StreamService::class.java)
            .setAction(StreamService.ACTION_PROJECTION)
            .putExtra(StreamService.EXTRA_CODE, resultCode)
            .putExtra(StreamService.EXTRA_DATA, data)
        ContextCompat.startForegroundService(context, i)
        serviceRunning = true
    }

    fun onScreenCaptureFailed() {
        message(R.string.screen_failed, UiMessage.Level.Error)
        serviceRunning = true // dinyalakan untuk permintaan izin; dimatikan lagi kalau tidak dibutuhkan
        updateService()
    }

    private fun updateService() {
        val needed = _state.value.isActive || stream?.isRecording == true || screen.projection.value != null
        if (needed && !serviceRunning) {
            ContextCompat.startForegroundService(context, Intent(context, StreamService::class.java))
            serviceRunning = true
        } else if (!needed && serviceRunning) {
            context.stopService(Intent(context, StreamService::class.java))
            serviceRunning = false
        }
    }

    /** Ubah bitrate saat live (slider di Studio). */
    fun setLiveBitrate(kbps: Int) {
        val k = kbps.coerceIn(StreamSettings.MinVideoBitrate, StreamSettings.MaxVideoBitrate)
        scope.launch { settingsRepo.update { it.copy(videoBitrateKbps = k) } }
        if (_state.value.isActive) {
            stream?.setVideoBitrateOnFly(k * 1000)
            bitrateAdapter.setMaxBitrate(k * 1000)
            _stats.update { it.copy(targetBitrateKbps = k) }
        }
    }

    /** Dari notifikasi: akhiri live dan rekaman sekaligus. */
    fun stopAll() {
        endLive()
        if (stream?.isRecording == true) toggleRecording()
    }

    /** Tombol REC: mulai/berhenti merekam, terlepas dari live (seperti OBS). */
    fun toggleRecording() {
        val s = ensureStream()
        if (s.isRecording) {
            // Encoder memakai lagi nilai terakhirnya di sesi berikutnya, jadi kembalikan dulu.
            if (!s.isStreaming) runCatching { s.setVideoBitrateOnFly((preparedSettings ?: _state.value.settings).videoBitrateKbps * 1000) }
            runCatching { gate.closing { s.stopRecord() } }
            routeEncoders()
            stopCleanRecording()
            finishRecordMarkers()
            if (session.active) noteRecordedSession()
            _state.update { it.copy(recording = false, recordStartedAt = null) }
            publishMainRecording()
            afterSessionChange()
            return
        }
        settleNow()
        if (preparedWith == null && !prepare(_state.value.settings)) return
        ensureOverlayFilter(s)
        compositor.start()
        if (!_state.value.isActive) _markers.value = emptyList()
        earlierRecordMarkers = emptyList()
        startRecording(s)
        updateService()
    }

    // ---------------------------------------------------------------- Sumber & scene

    /**
     * Ganti sumber utama pipeline: kamera HP, atau detak hitam kalau scene-nya tidak memakai kamera HP. Yang sedang
     * tayang tidak ikut hilang; kamera baru ikut digambar setelah gambar pertamanya tiba.
     */
    private fun switchMain(kind: SourceKind) {
        val s = stream
        if (s == null || preparedWith == null) {
            _state.update { it.copy(source = kind) }
            stream?.let { st -> runCatching { st.changeVideoSource(sourceFor(kind)); applyOrientation(st, kind) } }
            return
        }
        val ok = runCatching {
            if (_state.value.source == SourceKind.Camera) camera.onClosed()
            cameraTexture.lost()
            if (kind == SourceKind.Camera) keepDrawing(s)
            s.changeVideoSource(sourceFor(kind))
            applyOrientation(s, kind)
        }.isSuccess
        if (!ok) {
            message(R.string.msg_switch_failed, UiMessage.Level.Error)
            return
        }
        _state.update { it.copy(source = kind) }
        limitFps(s, rate)
        if (kind == SourceKind.Camera) {
            camera.applySelectedLens()
            cameraTexture.expect()
        }
        addPvw()
    }

    private var rate = 30

    /**
     * Kecepatan siaran sekarang. Pembatas milik pustaka hanya untuk kamera. Tanpa kamera, iramanya sudah diatur
     * [ClockSource]; dua pembatas berurutan saling membuang gambar, dan input yang gambarnya tidak terpakai berhenti
     * memberi kabar.
     */
    private fun limitFps(s: LiveStream, fps: Int) {
        rate = fps
        blank.setRate(fps)
        pacer.setRate(fps)
        val cameraOnly = _state.value.source == SourceKind.Camera && !pacer.isRunning
        runCatching { s.getGlInterface().forceFpsLimit(if (cameraOnly) fps else fps * 2) }
    }

    /** Pilih siapa yang menentukan irama siaran: kamera HP sendirian, atau [pacer]. */
    private fun updatePace() {
        val st = _state.value
        val on = mixed && st.source == SourceKind.Camera && (st.previewing || st.isActive || st.recording)
        if (on == pacer.isRunning) return
        val s = stream
        if (on) pacer.start(rate) else {
            pacer.stop()
            val texture = pacedTexture
            pacedTexture = null
            val gl = s?.getGlInterface()
            if (gl != null && gl.isRunning) runCatching {
                if (gl.surfaceTexture === texture) texture.setOnFrameAvailableListener(gl, VideoInput.frames)
                // Gambar yang terlanjur menunggu harus diambil, kalau tidak yang berikutnya datang tanpa kabar.
                gl.onFrameAvailable(null)
            }
        }
        if (s != null) limitFps(s, rate)
    }

    /** Satu gambar siaran atas permintaan [pacer]. Pustaka membuat tekstur kamera baru tiap kali pipeline dinyalakan. */
    private fun paceFrame() {
        val gl = stream?.getGlInterface()?.takeIf { it.isRunning } ?: return
        runCatching {
            val texture = gl.surfaceTexture
            if (texture !== pacedTexture) {
                pacedTexture = texture
                texture.setOnFrameAvailableListener({
                    if (pacedTexture === it) {
                        sceneFilter.dropper?.arrived?.incrementAndGet()
                        if (cameraLeads) pacer.frameArrived()
                    }
                }, VideoInput.frames)
            }
        }
        runCatching { gl.onFrameAvailable(null) }
    }

    private var drawing: Job? = null

    /**
     * Pustaka siaran hanya menggambar saat sumber utamanya mengirim gambar, sedangkan kamera yang sedang dibuka belum
     * mengirim apa pun. Selama itu digerakkan dari sini, supaya scene yang tayang tidak membeku.
     */
    private fun keepDrawing(s: LiveStream) {
        drawing?.cancel()
        val gl = s.getGlInterface()
        drawing = scope.launch(Dispatchers.Default) {
            val limit = SystemClock.elapsedRealtime() + CAMERA_WAIT_MS
            while (isActive && !cameraTexture.ready() && SystemClock.elapsedRealtime() < limit) {
                runCatching { gl.onFrameAvailable(null) }
                delay(33)
            }
        }
    }

    // ---------------------------------------------------------------- Pindah scene

    /** Perpindahan scene yang sedang tampil, supaya panggung di layar HP ikut bergerak bersama siarannya. */
    @Volatile var sceneMix: SceneMix? = null
        private set

    /** Perpindahan yang menunggu scene tujuannya benar-benar menjadi Program. */
    private var newMix: SceneMix? = null
    private var transition: Job? = null

    /** Scene yang diminta selama perpindahan sebelumnya masih bergerak. */
    private var nextScene: String? = null

    /** Studio Mode: scene yang sama hanya ditransisi kalau Preview-nya sudah diedit. */
    private fun isOnAir(target: Scene): Boolean =
        if (_studioMode.value) programSnapshot.value?.let { it.id == target.id && it.layers == target.layers && it.verticalLayers == target.verticalLayers } == true
        else overlayRepo.document.value.activeScene.id == target.id

    /**
     * Pindahkan scene ke PROGRAM (yang tayang), seperti tombol Transition di OBS. Scene lama tetap tampil sampai semua
     * input scene tujuan punya gambar, lalu keduanya dicampur; siarannya tidak pernah hitam di antaranya.
     */
    fun transitionToScene(sceneId: String) {
        val target = overlayRepo.document.value.scenes.firstOrNull { it.id == sceneId } ?: return
        if (moving) {
            // T-Bar masih di tengah: perpindahannya dituntaskan dulu.
            if (pull?.target != sceneId) nextScene = sceneId
            finishTbar()
            return
        }
        if (stagedScene == sceneId && transition?.isActive == true) return finishTbar()
        // Yang masih disiapkan belum terlihat, jadi boleh langsung diganti tujuan baru.
        transition?.cancel()
        transition = null
        if (isOnAir(target)) {
            if (stagedScene != null) {
                stagedScene = null
                applyVideoLayout()
            }
            return
        }
        val st = _state.value
        if (!st.previewing && !st.isActive && !st.recording) {
            stagedScene = null
            setProgram(target)
            return
        }
        stagedScene = sceneId
        applyVideoLayout()
        transition = scope.launch {
            val style = st.settings.transition
            if (style == TransitionType.Stinger && st.settings.stingerUri.isNotBlank()) playStinger(target, st.settings)
            else {
                awaitInputs(target)
                val shown = if (style == TransitionType.Stinger) TransitionType.Fade else style
                during { mixTo(sceneId, shown) }
            }
        }
    }

    /** Tunggu sampai semua input [scene] punya gambar. Yang memang tidak bisa menyala tidak punya tempat di [videoItems] dan tidak ditunggu. */
    private suspend fun awaitInputs(scene: Scene) {
        val keys = videosOf(scene).map { it.videoKey }.distinct()
        val start = SystemClock.elapsedRealtime()
        val cameraOpening = SourceKind.Camera.name in keys && !cameraTexture.ready()
        // File pasti punya gambar kalau tidak rusak, jadi di HP yang lambat ditunggu lebih lama.
        fun waiting(item: VideoItem): Boolean {
            val file = item.source as? MediaControl
            val limit = if (file != null) FILE_WAIT_MS else STAGE_TIMEOUT_MS
            return !item.texture.ready() && file?.failed != true && SystemClock.elapsedRealtime() - start < limit
        }
        while (keys.any { key -> videoItems[key]?.let(::waiting) == true }) delay(16)
        // Kamera yang baru dibuka masih menyesuaikan terangnya; scene lama tetap tampil selama itu.
        if (cameraOpening && cameraTexture.ready()) delay(CAMERA_SETTLE_MS)
    }

    /** Selama [move] berjalan, permintaan pindah scene lain menunggu. Sesudahnya input scene lama dimatikan. */
    private suspend fun during(move: suspend () -> Unit) {
        moving = true
        try {
            move()
        } finally {
            moving = false
            leavingScene = null
            stagedScene = null
            newMix = null
            sceneMix = null
            applyVideoLayout()
        }
        nextScene?.let {
            nextScene = null
            transitionToScene(it)
        }
    }

    // ---------------------------------------------------------------- T-Bar

    /** Satu tarikan T-Bar. [go] = jari menentukan posisinya; true = tuntaskan, false = kembalikan. */
    private class Pull(val target: String, val onTaken: (String) -> Unit) {
        val hand = Hand()
        var go: Boolean? = null
    }

    private var pull: Pull? = null
    private val pullGate = PullGate()
    private val _tbar = MutableStateFlow(0f)
    /** Posisi T-Bar: 0 = scene yang tayang, 1 = scene Preview sudah tayang. */
    val tbar: StateFlow<Float> = _tbar.asStateFlow()

    /**
     * Campur Program dengan [sceneId] sejauh [at]. Berhenti di tengah = kedua scene tetap bercampur; sampai ujung =
     * scene-nya berpindah dan [onTaken] dipanggil dengan id scene yang digantikan.
     */
    fun pullTbar(sceneId: String, at: Float, onTaken: (String) -> Unit) {
        val x = at.coerceIn(0f, 1f)
        pull?.let { p ->
            if (p.go != null) return
            pullGate.spend()
            p.hand.at = x
            _tbar.value = x
            if (x >= 0.985f) p.go = true
            return
        }
        val target = overlayRepo.document.value.scenes.firstOrNull { it.id == sceneId } ?: return
        val st = _state.value
        if (!pullGate.opens(x) || moving || transition?.isActive == true || isOnAir(target) || !(st.previewing || st.isActive || st.recording)) return
        val p = Pull(sceneId, onTaken)
        pull = p
        pullGate.spend()
        p.hand.at = x
        _tbar.value = x
        stagedScene = sceneId
        applyVideoLayout()
        transition = scope.launch {
            try {
                awaitInputs(target)
                during { follow(p) }
            } finally {
                if (pull === p) pull = null
                _tbar.value = 0f
            }
        }
    }

    /** Jari diangkat dekat ujung: dituntaskan. Dekat awal: dibatalkan. Di antaranya tetap bercampur. */
    fun releaseTbar() {
        pullGate.lifted()
        pull?.let {
            if (it.go == null && it.hand.at <= 0.08f) it.go = false
            if (it.go == null && it.hand.at >= 0.9f) it.go = true
        }
    }

    /** Tuntaskan T-Bar yang masih di tengah ke scene barunya. */
    fun finishTbar() {
        pull?.let { if (it.go == null) it.go = true }
    }

    private suspend fun follow(p: Pull) {
        val target = overlayRepo.document.value.scenes.firstOrNull { it.id == p.target } ?: return
        val set = _state.value.settings
        // Cut dan Stinger tidak punya posisi tengah.
        val style = if (set.transition == TransitionType.Cut || set.transition == TransitionType.Stinger) TransitionType.Fade else set.transition
        val from = programScene.value
        val hand = p.hand
        val mix = SceneMix(style, set.transitionMs.toLong(), from, target, waitOverlay = compositor.filter.busy, hand = hand)
        leavingScene = from
        newMix = mix
        sceneMix = mix
        compositor.move(mix)
        vertical.move(mix)
        setProgram(target)
        while (p.go == null) {
            val st = _state.value
            if (!(st.previewing || st.isActive || st.recording)) p.go = true
            delay(16)
        }
        val to = if (p.go == true) 1f else 0f
        // Sisanya ditempuh dengan kecepatan transisi biasa.
        val step = 16f / set.transitionMs.coerceIn(200, 1_500)
        while (abs(hand.at - to) > step) {
            hand.at += if (to > hand.at) step else -step
            _tbar.value = hand.at
            delay(16)
        }
        hand.at = to
        _tbar.value = to
        if (to == 0f) {
            // Gambarnya sudah scene lama sepenuhnya; isinya dikembalikan di baliknya, baru campurannya dilepas.
            val back = SceneMix(TransitionType.Cut, 0L, target, from).also { it.begin(SystemClock.elapsedRealtime()) }
            compositor.move(back)
            vertical.move(back)
            setProgram(from)
            delay(TBAR_BACK_MS)
        }
        hand.done = true
        delay(MIX_TAIL_MS)
        if (to == 1f) p.onTaken(from.id)
    }

    private suspend fun mixTo(sceneId: String, style: TransitionType) {
        val target = overlayRepo.document.value.scenes.firstOrNull { it.id == sceneId } ?: return
        val ms = when (style) {
            TransitionType.Cut -> 0L
            else -> _state.value.settings.transitionMs.toLong()
        }
        val from = programScene.value
        val mix = SceneMix(style, ms, from, target, waitOverlay = compositor.filter.busy)
        leavingScene = from
        newMix = mix
        sceneMix = mix
        compositor.move(mix)
        vertical.move(mix)
        setProgram(target)
        while (!mix.done(SystemClock.elapsedRealtime())) delay(16)
        // Gambar terakhir yang memakai input lama sudah lewat.
        delay(MIX_TAIL_MS)
    }

    private fun setProgram(target: Scene) {
        if (_studioMode.value) programSnapshot.value = target
        overlayRepo.setActiveScene(target.id)
        applyVideoLayout()
    }

    /** Stinger: video transisi diputar layar penuh di atas semuanya; scene berganti di titik stinger (ms). */
    private suspend fun playStinger(target: Scene, st: StreamSettings) = during {
        val uri = Uri.parse(st.stingerUri)
        val duration = withContext(Dispatchers.IO) { videoLength(uri) }.takeIf { it > 0L } ?: 1_500L
        val media = MediaVideoSource(context, mixer, loop = false).also {
            it.held = true
            it.setUri(st.stingerUri)
        }
        val input = showOver(media)
        try {
            withTimeoutOrNull(FILE_WAIT_MS) { while (!input.ready() && !media.failed) delay(16) }
            if (!input.ready()) {
                // File-nya rusak atau sudah dihapus: scene tetap berganti.
                awaitInputs(target)
                return@during mixTo(target.id, TransitionType.Fade)
            }
            if (overInput === input) {
                overItem = DrawItem("over", input, VideoPlacement())
                showItems()
                cover("")
            }
            media.held = false
            val point = st.stingerPointMs.toLong().coerceIn(0L, duration)
            delay(point)
            awaitInputs(target)
            mixTo(target.id, TransitionType.Cut)
            delay((duration - point - MIX_TAIL_MS).coerceAtLeast(100L))
        } finally {
            runCatching { media.stop() }
            hideOver(input)
        }
    }

    /** Siapkan satu video layar penuh di atas semua kotak (stinger, putar ulang). Baru tampil setelah [overItem] diisi. */
    private fun showOver(source: MediaVideoSource): VideoInput {
        lateinit var input: VideoInput
        input = VideoInput(keep = 1) { tex ->
            if (overInput !== input) return@VideoInput
            runCatching {
                if (source.isRunning()) source.stop()
                if (source.init(1280, 720, 30, 0)) source.start(tex)
            }
        }
        overInput = input
        applyVideoLayout()
        return input
    }

    /** Ganti isi lapisan atas dengan pudar halus. */
    private fun fadeOver(item: DrawItem?) {
        overItem = item
        val scene = programScene.value
        showItems(SceneMix(TransitionType.Move, REPLAY_FADE_MS, scene, scene))
    }

    /** Sembunyikan overlay di bawah video layar penuh. [label] = tulisan kecil di atas videonya, null = overlay kembali. */
    private fun cover(label: String?) {
        compositor.cover = label
        _state.update { it.copy(covered = label != null) }
    }

    private fun hideOver(input: VideoInput) {
        if (overInput !== input) return
        overInput = null
        overItem = null
        cover(null)
        applyVideoLayout()
    }

    // ---------------------------------------------------------------- Putar ulang di siaran

    private var replayJob: Job? = null

    /** Tayangkan beberapa detik terakhir dengan gerak lambat, lalu kembali ke scene. Tekan lagi = berhenti. */
    fun playReplay() {
        if (_state.value.replaying) {
            replayJob?.cancel()
            return
        }
        license.need(ProFeature.Replay, ::startReplay)
    }

    private fun startReplay() {
        val st = _state.value
        if (st.settings.replaySeconds <= 0) {
            message(R.string.msg_replay_off, UiMessage.Level.Info)
            return
        }
        if (!(st.isActive || st.recording) || !replay.hasData || overInput != null) {
            message(R.string.msg_replay_unavailable, UiMessage.Level.Info)
            return
        }
        _state.update { it.copy(replaying = true) }
        replayJob = scope.launch {
            val file = File(context.cacheDir, "replay_play_${SystemClock.elapsedRealtime()}.mp4")
            var media: MediaVideoSource? = null
            var input: VideoInput? = null
            try {
                val length = withContext(Dispatchers.IO) { if (replay.save(file)) videoLength(Uri.fromFile(file)) else 0L }
                if (length <= 0L) {
                    message(R.string.msg_replay_failed, UiMessage.Level.Error)
                    return@launch
                }
                val play = minOf(length, st.settings.replayPlaySeconds * 1000L)
                val speed = st.settings.replaySpeed.coerceIn(10, 100) / 100f
                val ended = CompletableDeferred<Unit>()
                val m = MediaVideoSource(
                    context, mixer, loop = false, speed = speed, startMs = length - play, silent = true, onEnded = { ended.complete(Unit) },
                ).also { it.setUri(Uri.fromFile(file).toString()) }
                media = m
                val i = showOver(m)
                input = i
                withTimeoutOrNull(FILE_WAIT_MS) { while (!i.ready() && !m.failed) delay(30) }
                if (overInput !== i) return@launch // stinger keburu diputar
                if (!i.ready()) return@launch message(R.string.msg_replay_failed, UiMessage.Level.Error)
                fadeOver(DrawItem("over", i, VideoPlacement()))
                cover(context.getString(R.string.replay_badge))
                withTimeoutOrNull((play / speed).toLong() + 3_000) { ended.await() }
            } finally {
                input?.let { i ->
                    if (overInput === i && overItem != null) {
                        cover(null)
                        fadeOver(null)
                        withContext(NonCancellable) { delay(REPLAY_FADE_MS + 60) }
                    }
                    runCatching { media?.stop() }
                    hideOver(i)
                }
                _state.update { it.copy(replaying = false) }
                scope.launch(Dispatchers.IO) {
                    delay(1_000) // pemutar masih melepas berkasnya
                    file.delete()
                }
            }
        }
    }

    private fun videoLength(uri: Uri): Long = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
        } finally {
            r.release()
        }
    }.getOrNull() ?: 0L

    // ---------------------------------------------------------------- Scene darurat & tally

    private val failover = Failover()
    private var returnAnnounced = false

    /** Keadaan input: true = ada gambar, false = terputus, null = jenis ini tidak bisa putus. */
    private fun healthy(l: OverlayLayer): Boolean? = when (l.videoSource) {
        SourceKind.Camera -> camera.state.value.isOpen
        SourceKind.Usb -> l.usbSlot in uvc.ready.value
        SourceKind.Wifi -> l.mediaUri?.let { network.isPlaying(it) } ?: false
        SourceKind.Ndi -> l.mediaUri?.let { ndi.isPlaying(it) } ?: false
        SourceKind.Screen -> screen.projection.value != null
        SourceKind.Phone -> l.mediaUri?.let { phones.isPlaying(it) } ?: false
        SourceKind.Call -> l.mediaUri?.let { calls.isLive(it) } ?: false
        else -> null
    }

    private fun usbSlots(layers: List<OverlayLayer>): Set<Int> =
        layers.filter { it.type == LayerType.Video && it.videoSource == SourceKind.Usb }.map { it.usbSlot }.toSet()

    /** Input utama = kotak video terbesar di scene itu. */
    private fun mainInputHealthy(sceneId: String): Boolean? {
        val scene = if (sceneId == programScene.value.id) programScene.value
        else overlayRepo.document.value.scenes.firstOrNull { it.id == sceneId } ?: return null
        return videosOf(scene)
            .maxByOrNull { it.w * it.h }?.let(::healthy)
    }

    /** Saat live / rekam: input utama terputus → scene darurat; pulih → kembali. */
    private suspend fun watchSignal() {
        fun wanted(st: EngineState) = (st.isActive || st.recording) && st.settings.fallbackSceneId.isNotBlank()
        while (true) {
            if (!wanted(_state.value)) {
                stopGuarding()
                _state.first(::wanted)
            }
            delay(500)
            val st = _state.value
            val backup = st.settings.fallbackSceneId
            if (!wanted(st) || moving || st.replaying || overlayRepo.document.value.scenes.none { it.id == backup }) continue
            val before = failover.from
            if (before == null) returnAnnounced = false
            // Kamera yang direbut aplikasi lain tidak membuka sendiri: dicoba lagi selama menunggu.
            if (failover.from != null && st.source == SourceKind.Camera && !camera.state.value.isOpen) reopenCamera()
            val action = failover.tick(SystemClock.elapsedRealtime(), programScene.value.id, backup, ::mainInputHealthy)
            if (guardedScene != failover.from) {
                guardedScene = failover.from
                applyVideoLayout()
            }
            if (action != null) {
                if (action.returning) {
                    if (!returnAnnounced) message(R.string.msg_fallback_back, UiMessage.Level.Success)
                    returnAnnounced = true
                } else if (before == null) message(R.string.msg_fallback_on, UiMessage.Level.Warning)
                transitionToScene(action.sceneId)
            }
        }
    }

    /** Pindah scene otomatis: ada yang bicara → scene orang, diam lama → scene lain. */
    private suspend fun direct() {
        val director = AutoDirector()
        var asked = 0L
        while (true) {
            if (!_state.value.settings.autoScene) {
                mixer.watchVoice = false
                director.reset()
                _state.first { it.settings.autoScene }
            }
            delay(100)
            val st = _state.value
            val c = st.settings
            val ids = overlayRepo.document.value.scenes.map { it.id }
            val ready = c.autoScene && c.autoTalkScene in ids && c.autoQuietScene in ids && (st.previewing || st.isActive || st.recording)
            mixer.watchVoice = ready
            // Selama pindah scene, putar ulang, atau scene darurat tayang, biarkan dulu.
            if (!ready || moving || st.replaying || failover.from != null) {
                if (!ready) director.reset()
                continue
            }
            val now = SystemClock.elapsedRealtime()
            val to = director.tick(
                now, programScene.value.id, mixer.speaking,
                AutoDirector.Config(c.autoTalkScene, c.autoQuietScene, c.autoQuietSec * 1000L),
            )
            if (to != null && now - asked > 1_500) {
                asked = now
                transitionToScene(to)
            }
        }
    }

    private fun onVoiceCommand(c: VoiceCommand) {
        val st = _state.value
        // Tidak ada yang tayang atau dibuka: jangan bertindak dari ucapan yang kebetulan terdengar.
        if (!st.previewing && !st.isActive && !st.recording) return
        val scenes = overlayRepo.document.value.scenes
        val at = scenes.indexOfFirst { it.id == programScene.value.id }.coerceAtLeast(0)
        fun go(i: Int) {
            val s = scenes.getOrNull(i) ?: return
            message(UiText.res(R.string.voice_done_scene, s.name), UiMessage.Level.Info)
            transitionToScene(s.id)
        }
        fun done(what: Int) = message(UiText.res(R.string.voice_done, context.getString(what)), UiMessage.Level.Info)
        when (c) {
            is VoiceCommand.Scene -> go(c.index)
            VoiceCommand.NextScene -> go((at + 1) % scenes.size)
            VoiceCommand.PreviousScene -> go((at - 1 + scenes.size) % scenes.size)
            VoiceCommand.StartRecording -> if (!st.recording) {
                toggleRecording()
                done(R.string.voice_record_on)
            }
            VoiceCommand.StopRecording -> if (st.recording) {
                toggleRecording()
                done(R.string.voice_record_off)
            }
            VoiceCommand.Replay -> playReplay()
            VoiceCommand.Marker -> addMarker()
            VoiceCommand.Mute -> {
                setMuted(true)
                done(R.string.voice_muted)
            }
            VoiceCommand.Unmute -> {
                setMuted(false)
                done(R.string.voice_unmuted)
            }
            VoiceCommand.Take -> previewScene()?.let { p -> go(scenes.indexOfFirst { it.id == p.id }) }
        }
    }

    private var lastReopen = 0L

    private fun reopenCamera() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastReopen < 5_000) return
        lastReopen = now
        val s = stream ?: return
        runCatching {
            cameraTexture.lost()
            s.changeVideoSource(blank)
            camera.aim()
            keepDrawing(s)
            s.changeVideoSource(camera.output)
            // Kamera yang sudah mati tidak dihitung "berjalan", jadi pustaka tidak menyalakannya lagi.
            if (!camera.source.isRunning()) camera.output.start(s.getGlInterface().surfaceTexture)
            cameraTexture.expect()
            applyOrientation(s, SourceKind.Camera)
        }
    }

    private fun stopGuarding() {
        failover.reset()
        if (guardedScene != null) {
            guardedScene = null
            applyVideoLayout()
        }
    }

    /** Beri tahu HP kamera apakah gambarnya sedang tayang. */
    private fun updateTally() {
        fun ids(scene: Scene?) = scene?.let(::videosOf).orEmpty().filter { it.videoSource == SourceKind.Phone }.mapNotNull { it.mediaUri }
        val program = ids(programScene.value).toSet()
        val onAir = if (_state.value.isActive) Tally.Live else Tally.Program
        phones.setTally(
            ids(previewScene()).associateWith { Tally.Preview } + program.associateWith { onAir },
        )
    }

    // ---------------------------------------------------------------- Skor

    /**
     * Ubah skor papan [id]. Papan lain dengan nama tim yang sama ikut berubah, termasuk di scene yang
     * sedang tayang, jadi skornya selalu cocok di semua scene.
     */
    fun changeScore(id: String, teamB: Boolean, delta: Int) = editScores(id) {
        if (teamB) it.copy(scoreB = (it.scoreB + delta).coerceIn(0, 999)) else it.copy(scoreA = (it.scoreA + delta).coerceIn(0, 999))
    }

    fun resetScore(id: String) = editScores(id) { it.copy(scoreA = 0, scoreB = 0) }

    /** Tampilkan atau sembunyikan satu layer di siaran (dari remote), termasuk saat Studio Mode. */
    fun setLayerVisible(id: String, on: Boolean) = editLayer(id) { it.copy(visible = on) }

    private fun editScores(id: String, change: (OverlayLayer) -> OverlayLayer) {
        val board = (overlayRepo.document.value.scenes + programScene.value).flatMap { it.layers + it.verticalLayers }
            .firstOrNull { it.id == id } ?: return
        val next = change(board)
        fun fix(l: OverlayLayer) = if (l.type == LayerType.Scoreboard && (l.id == id || (l.text == board.text && l.subText == board.subText))) {
            l.copy(scoreA = next.scoreA, scoreB = next.scoreB)
        } else l
        fun fix(s: Scene) = s.copy(layers = s.layers.map(::fix), verticalLayers = s.verticalLayers.map(::fix))
        programSnapshot.update { it?.let(::fix) }
        overlayRepo.update(track = false) { doc -> doc.copy(scenes = doc.scenes.map(::fix)) }
    }

    fun setMuted(muted: Boolean) = mixer.setMasterMuted(muted)

    private fun sourceFor(kind: SourceKind): VideoSource = if (kind == SourceKind.Camera) camera.output.also { camera.aim() } else blank

    // ---------------------------------------------------------------- Persiapan encoder

    private fun isBusy(): Boolean = stream?.let { it.isStreaming || it.isRecording } == true

    private fun ensureStream(): LiveStream {
        stream?.let { return it }
        val s = LiveStream(context, this, sourceFor(_state.value.source), mixer)
        s.getGlInterface().setAspectRatioMode(AspectRatioMode.Adjust)
        s.setFpsListener { fps -> _stats.update { it.copy(fps = fps) } }
        s.setRecordController(replay)
        s.onStreamVideo = replay::keepLive
        s.onStreamVideoInfo = { sps, pps, vps ->
            val st = preparedSettings ?: _state.value.settings
            replay.setLiveFormat(if (vps != null) "video/hevc" else "video/avc", st.outputWidth, st.outputHeight, sps, pps, vps)
        }
        // Sisipan filter yang belum sempat dijalankan saat pipeline berhenti bisa menunjuk posisi yang
        // sudah tidak ada. Aman diabaikan: saat menyala lagi semua filter dipasang ulang dari awal.
        s.getGlInterface().setRenderErrorCallback(object : RenderErrorCallback {
            override fun onRenderError(error: RuntimeException) {
                if (error !is IndexOutOfBoundsException) throw error
            }
        })
        stream = s
        return s
    }

    /**
     * RootEncoder menghapus semua filter saat pipeline GL berhenti (stopPreview tanpa live/rekam).
     * Jadi filter overlay dipasang ulang setiap kali GL akan dinyalakan lagi.
     */
    private fun ensureOverlayFilter(s: LiveStream) {
        val gl = s.getGlInterface()
        if (gl.isRunning()) return
        gate.settle()
        if (_state.value.source == SourceKind.Camera) cameraTexture.fromStart() else cameraTexture.lost()
        installFilters(s)
    }

    /** Pasang ulang filter: semua video sekali jalan, overlay & subtitle di atasnya, lalu panel PREVIEW. */
    private fun installFilters(s: LiveStream) {
        val gl = s.getGlInterface()
        gl.clearFilters()
        gl.addFilter(mark)
        gl.addFilter(sceneFilter)
        gl.addFilter(compositor.filter)
        gl.addFilter(composer)
        sceneFilter.dropper = FrameDropper(gl)
        composer.onDone = { sceneFilter.perf.end(System.nanoTime()) }
        compositor.invalidate()
    }

    // ---------------------------------------------------------------- Source video (OBS-style)

    /** Satu input yang menyala. Kamera HP memakai tekstur sumber utama pipeline, input lain punya sendiri. */
    private class VideoItem(val key: String, val source: VideoSource, val texture: SourceTexture)

    private val videoItems = LinkedHashMap<String, VideoItem>()
    private val visions = HashMap<String, VisionInput>()
    private val visionShape = HashMap<String, Pair<SourceTexture, Boolean>>()
    private val cameraTexture = CameraTexture()
    private val mark = FrameMark()
    private val sceneFilter = SceneFilter(mark, cameraTexture)

    init {
        // Overlay hanya ditempel ke gambar untuk encoder. Di layar HP, overlay digambar langsung di atas
        // video: lebih ringan, dan geseran jari tidak menunggu pipeline.
        compositor.filter.renderMode = RenderMode.OUTPUT
        compositor.filter.reuse = mark.Reuse()
    }

    /**
     * Terapkan susunan video scene Program ke pipeline:
     * - Tiap input menyala sekali, walau tampil di beberapa kotak.
     * - Kamera HP = sumber utama RootEncoder. Tanpa kamera, sumber utama = latar hitam.
     * - Semua kotak digambar [SceneFilter] sesuai urutan layer.
     */
    private fun applyVideoLayout() {
        val scene = programScene.value
        val scenes = overlayRepo.document.value.scenes
        val programVideos = videosOf(scene)
        // Scene lama selama perpindahan: input dan filenya dibiarkan menyala sampai selesai.
        val leaving = leavingScene?.let(::videosOf).orEmpty()
        val onAir = (programVideos + leaving).map { it.videoKey }.toSet()
        // Yang menyala tanpa tampil di Program:
        // - Studio Mode: scene Preview, dan Multiview: semua scene, supaya videonya langsung. File dikecualikan,
        //   di sana cukup gambar diamnya.
        // - Scene yang ditinggalkan karena sinyalnya putus, supaya ketahuan kapan pulih.
        // - Scene tujuan perpindahan. Filenya disiapkan di gambar pertama dan baru diputar saat tayang.
        val shown = listOfNotNull(previewScene()) + scenes.filter { multiviewOn || it.id == guardedScene }
        val staged = scenes.firstOrNull { it.id == stagedScene }?.let(::videosOf).orEmpty()
        val programKeys = programVideos.map { it.videoKey }.toSet()
        val hidden = (shown.flatMap(::videosOf).filter { !it.videoSource.isFile } + staged).filter { it.videoKey !in programKeys }
        val videos = programVideos + leaving + hidden
        // Kamera HP yang dipakai scene lain tetap menyala: membukanya lagi setiap scene-nya dipilih membuat gambarnya
        // gelap lalu terlalu terang dulu. Kecuali HP-nya sudah terlalu panas.
        val warm = if (_state.value.throttled || videos.any { it.videoSource == SourceKind.Camera }) null
        else scenes.firstNotNullOfOrNull { s -> videosOf(s).firstOrNull { it.videoSource == SourceKind.Camera } }
        val hasCam = warm != null || videos.any { it.videoSource == SourceKind.Camera }
        val wantMain = if (hasCam) SourceKind.Camera else SourceKind.ColorBar
        val s = stream
        if (s == null || preparedWith == null) {
            if (stream == null) _state.update { it.copy(source = wantMain) }
            return
        }
        if (wantMain != _state.value.source) switchMain(wantMain)
        val active = (videos + listOfNotNull(warm)).distinctBy { it.videoKey }.filter {
            (it.videoSource != SourceKind.Usb || it.usbSlot in uvc.ready.value) &&
                (it.videoSource != SourceKind.Screen || screen.projection.value != null) &&
                (it.videoSource != SourceKind.SecondCamera || camera.second.status.value != SecondStatus.Refused) &&
                (it.videoSource != SourceKind.Media || it.mediaUri != null) && (it.videoSource != SourceKind.Playlist || it.tracks.isNotEmpty())
        }
        val keys = active.map { it.videoKey }.toSet()
        videoItems.keys.filter { it !in keys }.forEach { key ->
            videoItems.remove(key)?.let(::retire)
        }
        prunePages(scenes)
        active.forEach { layer ->
            val item = videoItems.getOrPut(layer.videoKey) { createVideoItem(layer) }
            configure(item.source, layer)
            (item.source as? MediaControl)?.held = item.key !in onAir
        }
        uvc.onAir(usbSlots(programVideos + leaving))
        // Source yang hanya tampil di Preview / multiview tidak boleh terdengar di siaran.
        videoItems.values.forEach { item ->
            val on = item.key in programKeys
            when (val src = item.source) {
                is NetworkVideoSource -> src.audible = on
                is NdiVideoSource -> src.audible = on
                is WebVideoSource -> src.audible = on
                is CallVideoSource -> src.audible = on
                else -> Unit
            }
        }

        sceneFilter.inputs = videoItems.values.mapNotNull { it.texture as? VideoInput } + listOfNotNull(overInput)
        updateVisions(videos)
        // Siaran mengikuti irama input bergerak yang paling besar di Program.
        val lead = programVideos.filter { !it.videoSource.isPattern }.maxByOrNull { it.w * it.h }?.let { videoItems[it.videoKey]?.texture }
        mixed = hasCam && active.any { it.videoSource != SourceKind.Camera && !it.videoSource.isPattern }
        cameraLeads = lead === cameraTexture
        updatePace()
        val beat = if (pacer.isRunning) pacer::frameArrived else blank::frameArrived
        videoItems.values.forEach { (it.texture as? VideoInput)?.apply { onFrame = if (this === lead) beat else null } }
        // Campurannya dimulai begitu scene tujuan benar-benar menjadi Program.
        val mix = newMix?.takeIf { it.arrivedAt(scene) }
        if (mix != null) newMix = null
        showItems(mix)
        updateTally()
        updateComposer()
    }

    /** Pasang susunan kotak video Program dari input yang sudah menyala. */
    private fun showItems(mix: SceneMix? = null) {
        val scene = if (_studioMode.value) programScene.value else withDrag(programScene.value)
        sceneFilter.setItems(videosOf(scene).mapNotNull { l -> videoItems[l.videoKey]?.let { drawItem(l, it) } } + listOfNotNull(overItem), mix)
    }

    private var musicOn = false

    /** Musik dan Radio Online: berbunyi selama scene-nya tayang (dan Studio, live, atau rekaman aktif). */
    private fun applyMusic() {
        val st = _state.value
        val on = st.previewing || st.isActive || st.recording
        val stations = if (on) programScene.value.layers.filter { it.type == LayerType.Radio && it.visible && !it.mediaUri.isNullOrBlank() } else emptyList()
        if (stations.isNotEmpty() || !radio.isEmpty) radio.sync(stations.associate { it.mediaUri!! to if (it.muted) 0f else it.volume })
        val want = on && programScene.value.layers.any { it.type == LayerType.Music && it.visible }
        if (want == musicOn) return
        musicOn = want
        if (want) music.play() else music.pause()
    }

    private fun placementOf(l: OverlayLayer) = VideoPlacement(
        left = l.x - l.w / 2, top = l.y - l.h / 2, right = l.x + l.w / 2, bottom = l.y + l.h / 2,
        cropL = l.cropL, cropT = l.cropT, cropR = l.cropR, cropB = l.cropB,
        rotation = ((Math.round(l.rotation / 90f) * 90) % 360 + 360) % 360,
        alpha = l.opacity,
        brightness = l.brightness, contrast = l.contrast, saturation = l.saturation, mirror = l.mirror,
        chromaKey = l.chromaKey,
        keyR = Color.red(l.keyColor) / 255f,
        keyG = Color.green(l.keyColor) / 255f,
        keyB = Color.blue(l.keyColor) / 255f,
        keySimilarity = l.keySimilarity, keySmooth = l.keySmooth,
        borderWidth = l.borderWidth, borderColor = l.borderColor, corner = l.corner,
    )

    /** Kotak seperti yang terlihat: isi playlist berganti bentuk, jadi letaknya mengikuti file yang sedang tampil. */
    private fun shown(l: OverlayLayer, item: VideoItem?): OverlayLayer {
        val list = item?.source as? PlaylistVideoSource ?: return l
        return l.holding(list.ratio, _state.value.settings.let { it.outputWidth / it.outputHeight.toFloat() })
    }

    /** Bentuk gambar utuh yang pas di kotak [l] tanpa gepeng, sebelum dipotong. */
    private fun shapeOf(l: OverlayLayer): Float {
        val frame = _state.value.settings.let { it.outputWidth / it.outputHeight.toFloat() }
        val box = l.w * frame / l.h.coerceAtLeast(0.01f)
        val quarter = Math.round(l.rotation / 90f) % 2 != 0
        return (if (quarter) 1 / box else box) * (1 - l.cropT - l.cropB) / (1 - l.cropL - l.cropR).coerceAtLeast(0.05f)
    }

    /** Setelan input (isi color bar, volume, ulangi, mode hemat, …) mengikuti layer-nya. */
    private fun configure(source: VideoSource, l: OverlayLayer) {
        val volume = if (l.muted) 0f else l.volume
        when (source) {
            is NetworkVideoSource -> source.volume = volume
            is NdiVideoSource -> {
                source.volume = volume
                source.lowBandwidth = l.ndiLow
            }
            is MediaVideoSource -> {
                source.volume = volume
                source.loop = l.loop
                source.resume = l.resume
                source.shape = shapeOf(l)
            }
            is PlaylistVideoSource -> {
                source.volume = volume
                source.loop = l.loop
                source.shuffle = l.shuffle
                source.setItems(l.tracks, l.slideSeconds)
            }
            is ColorBarSource -> {
                source.style = l.barStyle
                source.color = if (l.videoSource == SourceKind.Color) l.fillColor else null
            }
            is WebVideoSource -> {
                source.background = if (l.chromaKey) l.keyColor else Color.WHITE
                source.volume = volume
                source.url = l.mediaUri.orEmpty()
            }
            is CallVideoSource -> source.volume = volume
            else -> Unit
        }
    }

    private fun findLayer(id: String): OverlayLayer? =
        (overlayRepo.document.value.scenes + programScene.value).firstNotNullOfOrNull { s -> s.layers.firstOrNull { it.id == id } }

    /**
     * Ubah setelan input milik layer [id] (volume, bisu, ulangi, mode hemat). Semua kotak yang memakai
     * input yang sama ikut berubah, dan langsung berlaku di siaran walau sedang di Studio Mode.
     */
    fun editInput(id: String, change: (OverlayLayer) -> OverlayLayer) {
        val key = findLayer(id)?.videoKey ?: return
        fun fix(s: Scene) = s.copy(layers = s.layers.map { if (it.type == LayerType.Video && it.videoKey == key) change(it) else it })
        programSnapshot.update { it?.let(::fix) }
        overlayRepo.update(track = false) { doc -> doc.copy(scenes = doc.scenes.map(::fix)) }
    }

    /** Ubah satu layer di scene mana pun, termasuk salinan yang sedang tayang di Studio Mode. */
    fun editLayer(id: String, change: (OverlayLayer) -> OverlayLayer) {
        fun fix(s: Scene) = s.copy(layers = s.layers.map { if (it.id == id) change(it) else it })
        programSnapshot.update { it?.let(::fix) }
        overlayRepo.update(track = false) { doc -> doc.copy(scenes = doc.scenes.map(::fix)) }
    }

    private fun mediaOf(id: String) =
        findLayer(id)?.let { videoItems[it.videoKey]?.source } as? MediaControl

    /** Pemutar file video layer [id]; null = bukan video atau belum tayang. */
    fun mediaStatus(id: String): MediaStatus? = mediaOf(id)?.status()
    fun toggleMedia(id: String) = mediaOf(id)?.togglePlay() ?: Unit
    fun seekMedia(id: String, ms: Long) = mediaOf(id)?.seekTo(ms) ?: Unit
    fun stepMedia(id: String, by: Int) = mediaOf(id)?.step(by) ?: Unit
    fun jumpMedia(id: String, index: Int) = mediaOf(id)?.jump(index) ?: Unit

    /** Tempat terakhir tiap playlist, supaya berlanjut saat scene-nya dibuka lagi. */
    private val playlistPlaces = HashMap<String, Pair<String, Long>>()

    /** Posisi terakhir file video yang disetel melanjutkan. */
    private val mediaPlaces = HashMap<String, Long>()

    /** Halaman web layer [id]; null = belum menyala. */
    fun webPage(id: String): WebVideoSource? {
        val key = "${SourceKind.Web.name}|$id"
        return (videoItems[key]?.source ?: resting[key]) as? WebVideoSource
    }

    /** Tampilkan satu input saja, penuh tanpa potongan, di permukaan layar kontrol. */
    fun attachSolo(id: String, surface: Surface, width: Int, height: Int) {
        soloLayer = id
        composer.setSoloTarget(surface, width, height)
        updateComposer()
    }

    fun detachSolo(surface: Surface) {
        composer.clearSoloTarget(surface)
        soloLayer = null
        updateComposer()
    }

    private var soloLayer: String? = null

    private fun createVideoItem(layer: OverlayLayer): VideoItem {
        if (layer.videoSource == SourceKind.Camera) {
            // Kamera HP = sumber utama pipeline.
            return VideoItem(layer.videoKey, camera.source, cameraTexture)
        }
        val source: VideoSource = when (layer.videoSource) {
            SourceKind.Usb -> uvc.slots[layer.usbSlot]
            SourceKind.Wifi -> network.source(layer.mediaUri.orEmpty())
            SourceKind.Media -> MediaVideoSource(context, mixer, startMs = if (layer.resume) mediaPlaces[layer.videoKey] ?: 0L else 0L).also { it.setUri(layer.mediaUri) }
            SourceKind.Playlist -> PlaylistVideoSource(context, mixer) {
                showItems()
                updateComposer()
            }.also { it.place = playlistPlaces[layer.videoKey] }
            SourceKind.Screen -> ScreenMirrorSource(
                screen, portrait = { (preparedSettings ?: _state.value.settings).orientation == StreamOrientation.Portrait },
            )
            SourceKind.Ndi -> ndi.source(layer.mediaUri.orEmpty())
            SourceKind.SecondCamera -> camera.second
            SourceKind.Web -> resting.remove(layer.videoKey) ?: WebVideoSource(context, mixer)
            SourceKind.Call -> resting.remove(layer.videoKey) ?: calls.source(layer.mediaUri.orEmpty())
            SourceKind.Deck -> DeckVideoSource(decks, layer.mediaUri.orEmpty())
            SourceKind.Phone -> phones.source(layer.mediaUri.orEmpty())
            else -> ColorBarSource()
        }
        configure(source, layer)
        val key = layer.videoKey
        lateinit var input: VideoInput
        input = VideoInput(keep = if (layer.videoSource.isFile) 1 else 0) { tex ->
            // Pipeline GL membuat SurfaceTexture baru → (ulang) mulai sumbernya ke sana.
            if (videoItems[key]?.texture !== input) return@VideoInput
            runCatching { if (source.isRunning()) source.stop() }
            runCatching { if (source.init(1280, 720, 30, 0)) source.start(tex) }
                .onFailure { message(R.string.msg_pip_failed, UiMessage.Level.Warning) }
        }
        return VideoItem(key, source, input)
    }

    /** Bitrate baru yang belum dipasang ke encoder. */
    private var settling: Job? = null

    /**
     * Pakai setelan baru. Memasangnya memulai ulang kamera dan encoder, sedangkan bitrate biasanya berubah beruntun
     * (tombol +/− ditahan, angkanya diketik); jadi untuk bitrate ditunggu sampai berhenti berubah.
     */
    private fun useSettings(s: StreamSettings) {
        settling?.cancel()
        settling = null
        val old = preparedWith
        val sameFormat = old?.copy(videoBitrateKbps = s.videoBitrateKbps, audioBitrateKbps = s.audioBitrateKbps, recordBitrateKbps = s.recordBitrateKbps)?.encoderKey == s.encoderKey
        if (!sameFormat || old?.encoderKey == s.encoderKey) {
            reprepareIfNeeded(s)
            return
        }
        settling = scope.launch {
            delay(SETTLE_MS)
            settling = null
            reprepareIfNeeded(_state.value.settings)
        }
    }

    /** Live atau rekaman dimulai sebelum bitrate terakhir sempat dipasang. */
    private fun settleNow() {
        val waiting = settling ?: return
        settling = null
        waiting.cancel()
        reprepareIfNeeded(_state.value.settings)
    }

    private fun reprepareIfNeeded(settings: StreamSettings) {
        val s = stream ?: return
        if (preparedWith?.encoderKey == settings.encoderKey || isBusy()) return
        // Pengguna memilih setelan lain: beri kesempatan lagi pada encoder terbaik.
        if (preparedWith != null) encoderSafety = 0
        val view = previewView
        stopPicture(s)
        // Panggung yang sedang dibuat ulang (layar berputar) menyambung sendiri lewat [watchSurface].
        if (prepare(settings) && view != null && view.isValid) runCatching { showPreview(s, view) }
    }

    private fun prepare(requested: StreamSettings): Boolean {
        uvc.prefer(requested.resolution.height, requested.fps)
        val s = ensureStream()
        var settings = if (encoderSafety < 2) requested else requested.copy(
            resolution = Resolution.HD720, fps = minOf(requested.fps, 30),
        )
        val ok = runCatching { prepareWith(s, settings) }.getOrElse { false }
        if (ok) limitFps(s, settings.fps)
        if (!ok && settings.resolution != Resolution.HD720) {
            // Fallback: resolusi/fps tidak didukung sumber / encoder.
            settings = settings.copy(
                resolution = if (settings.resolution == Resolution.UHD4K)
                    Resolution.FHD1080
                else Resolution.HD720,
                fps = 30,
            )
            val ok2 = runCatching { prepareWith(s, settings) }.getOrElse { false }
            if (ok2) {
                limitFps(s, settings.fps)
                message(UiText.res(R.string.msg_resolution_fallback, settings.resolution.label), UiMessage.Level.Warning)
                preparedWith = requested
                return true
            }
            message(R.string.msg_prepare_failed, UiMessage.Level.Error)
            preparedWith = null
            return false
        }
        if (!ok) {
            message(R.string.msg_prepare_failed, UiMessage.Level.Error)
            preparedWith = null
            return false
        }
        preparedWith = requested
        return true
    }

    private var preparedSettings: StreamSettings? = null

    private fun prepareWith(s: LiveStream, st: StreamSettings): Boolean {
        preparedSettings = st
        camera.targetFps = st.fps
        camera.targetSize = st.resolution.width to st.resolution.height
        s.setVideoCodec(if (st.codec == VideoCodecOption.H265) VideoCodec.H265 else VideoCodec.H264)
        val rotation = if (st.orientation == StreamOrientation.Portrait) 90 else 0
        // Rekaman dipisah kalau mutunya memang lebih tinggi dan encoder HP masih sanggup.
        val split = st.recordBitrateKbps > st.videoBitrateKbps && st.splitRecordLoad <= EncoderSupport.pixelBudget
        val high = if (st.codec == VideoCodecOption.H264) EncoderSupport.highProfile else -1
        // Dari yang terbaik; HP yang menolak salah satunya tetap mendapat yang paling dasar.
        val video = (if (encoderSafety > 0) listOf(false to -1) else listOf(split to high, false to high, false to -1)).distinct().any { (separate, profile) ->
            s.getGlInterface().setEncoderRecordSize(0, 0)
            s.splitRecord = separate
            runCatching {
                s.prepareVideo(
                    width = st.resolution.width,
                    height = st.resolution.height,
                    bitrate = st.videoBitrateKbps * 1000,
                    fps = st.fps,
                    iFrameInterval = st.keyframeSec,
                    rotation = rotation,
                    profile = profile,
                    recordWidth = if (separate) st.resolution.width else 0,
                    recordHeight = if (separate) st.resolution.height else 0,
                    recordBitrate = st.recordBitrateKbps * 1000,
                )
            }.getOrDefault(false)
        }
        val audio = s.prepareAudio(st.sampleRate, st.stereo, st.audioBitrateKbps * 1000)
        compositor.setOutputSize(st.outputWidth, st.outputHeight)
        if (video) applyOrientation(s, _state.value.source, st)
        return video && audio
    }

    /**
     * RootEncoder menebak orientasi kamera dari rotasi layar SAAT prepare / ganti sumber.
     * Kalau layar belum selesai berputar (Studio baru dibuka), hasilnya miring atau gepeng.
     * Jadi orientasi dikunci eksplisit sesuai orientasi stream, bukan sesuai layar.
     *  - Kamera HP: buffer kamera sudah dikoreksi sensor → 270 (landscape) / 0 (portrait).
     * Tanpa kamera HP, sumber utamanya hanya detak hitam yang tidak perlu diputar ([ClockSource]).
     */
    private fun applyOrientation(
        s: LiveStream,
        kind: SourceKind,
        st: StreamSettings = preparedSettings ?: _state.value.settings,
    ) {
        if (kind != SourceKind.Camera) return
        val portrait = st.orientation == StreamOrientation.Portrait
        val cameraOrientation = if (portrait) 0 else 270
        runCatching {
            s.getGlInterface().setOrientationConfig(
                OrientationConfig(cameraOrientation = cameraOrientation, isPortrait = portrait),
            )
        }
    }

    // ---------------------------------------------------------------- Rekam lokal

    private fun startRecording(s: LiveStream) {
        val dir = appRecordings()
        val name = "OPhoneLive_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val target = recordings.open("$name.mp4")
        val file = File(dir, "$name.mp4")
        runCatching {
            compositor.warmUp()
            recorder.target = target?.file?.fileDescriptor
            s.startRecord(file.absolutePath) { status ->
                if (status == RecordController.Status.STARTED || status == RecordController.Status.RECORDING) {
                    _state.update { it.copy(recording = true) }
                }
            }
            recordTarget = target
            recordFile = if (target == null) file else null
            routeEncoders()
            _state.update { it.copy(recording = true, recordStartedAt = SystemClock.elapsedRealtime()) }
            if (_state.value.settings.cleanRecord) startCleanRecording(name + "_bersih.mp4", dir)
        }.onFailure {
            recorder.target = null
            target?.let(recordings::cancel)
            message(R.string.msg_record_failed, UiMessage.Level.Error)
        }
    }

    private fun appRecordings() = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "OPhoneLive").apply { mkdirs() }

    private fun startCleanRecording(name: String, dir: File) {
        val ok = clean.start(File(dir, name), recordings.open(name), _state.value.settings)
        _state.update { it.copy(cleanRecording = ok) }
        if (!ok) message(R.string.msg_clean_failed, UiMessage.Level.Warning)
    }

    private fun stopCleanRecording() {
        if (!clean.isRecording) return
        val (target, file) = clean.stop()
        _state.update { it.copy(cleanRecording = false) }
        scope.launch { publishRecording(target, file) }
    }

    /** Sesi live yang ada di rekaman yang sedang berjalan: waktu mulai → posisinya di rekaman. */
    private val recordedSessions = LinkedHashMap<Long, Long>()

    private fun noteRecordedSession() {
        val since = _state.value.recordStartedAt ?: return
        recordedSessions[session.startedAt] = session.startedElapsed - since
    }

    private fun publishMainRecording() {
        val target = recordTarget
        val file = recordFile
        if (target == null && file == null) return
        recordTarget = null
        recordFile = null
        val sessions = recordedSessions.toMap()
        recordedSessions.clear()
        scope.launch {
            val uri = publishRecording(target, file) ?: return@launch
            sessions.forEach { (startedAt, offset) -> sessionHistory.attachRecording(startedAt, uri, offset) }
        }
    }

    /**
     * Rekaman selesai: [target] sudah di tempat akhirnya dan tinggal ditampilkan di galeri, [file] masih di folder
     * aplikasi dan perlu dipindahkan. @return alamat file akhirnya.
     */
    private suspend fun publishRecording(target: RecordingStore.Target?, file: File?): String? = withContext(Dispatchers.IO) {
        delay(800) // tunggu penulis file selesai
        if (target != null) {
            val uri = recordings.finish(target)
            if (uri != null) message(UiText.res(R.string.msg_record_saved, recordings.label()), UiMessage.Level.Success)
            return@withContext uri
        }
        if (file == null || !file.exists() || file.length() == 0L) return@withContext null
        val moved = recordings.add(file)
        if (moved != null) message(UiText.res(R.string.msg_record_saved, recordings.label()), UiMessage.Level.Success)
        else message(R.string.msg_record_saved_app, UiMessage.Level.Success)
        moved ?: Uri.fromFile(file).toString()
    }

    // ---------------------------------------------------------------- Kesehatan HP

    private var warmWarned = false
    private var severeThrottle = false
    private var batteryCriticalHandled = false
    private var battFirst: Pair<Long, Int>? = null

    private fun onDeviceStatus(d: DeviceStatus) {
        _state.update { it.copy(device = d) }
        val st = _state.value
        val working = st.isActive || st.recording
        updateBatteryEstimate(d, working)
        if (!working) {
            warmWarned = false
            batteryCriticalHandled = false
            return
        }
        // Peringatan dini: HP mulai hangat (belum diturunkan kualitasnya).
        if (d.isHot && !d.isCritical && !warmWarned && !st.throttled) {
            warmWarned = true
            warn(Warn.Heat, R.string.msg_device_warm)
        }
        // Baterai kritis tanpa charger: hentikan rekaman dengan aman supaya file tidak rusak.
        if (!d.isCharging && (d.batteryPercent ?: 100) <= 4 && !batteryCriticalHandled) {
            batteryCriticalHandled = true
            if (st.recording) toggleRecording()
            message(R.string.msg_battery_critical, UiMessage.Level.Error)
        }
        if (!st.isActive) return
        val s = stream ?: return
        if (d.isCritical && !st.throttled) {
            val reduced = (st.settings.videoBitrateKbps * 0.6f).toInt()
            s.setVideoBitrateOnFly(reduced * 1000)
            bitrateAdapter.setMaxBitrate(reduced * 1000)
            limitFps(s, min(st.settings.fps, 24))
            _state.update { it.copy(throttled = true) }
            VisionInput.slow = true
            _stats.update { it.copy(targetBitrateKbps = reduced) }
            warn(Warn.Heat, R.string.msg_device_hot)
        } else if (st.throttled && !severeThrottle && d.thermalStatus >= 4) {
            // Tahap 2 (termal kritis): turunkan lagi sebelum sistem mematikan aplikasi.
            severeThrottle = true
            val reduced = (st.settings.videoBitrateKbps * 0.4f).toInt()
            s.setVideoBitrateOnFly(reduced * 1000)
            bitrateAdapter.setMaxBitrate(reduced * 1000)
            limitFps(s, min(st.settings.fps, 20))
            _stats.update { it.copy(targetBitrateKbps = reduced) }
            warn(Warn.Heat, R.string.msg_device_critical, UiMessage.Level.Error)
        } else if (st.throttled && d.isCool) {
            severeThrottle = false
            s.setVideoBitrateOnFly(st.settings.videoBitrateKbps * 1000)
            bitrateAdapter.setMaxBitrate(st.settings.videoBitrateKbps * 1000)
            limitFps(s, st.settings.fps)
            _state.update { it.copy(throttled = false) }
            VisionInput.slow = false
            _stats.update { it.copy(targetBitrateKbps = st.settings.videoBitrateKbps) }
            warn(Warn.Heat, R.string.msg_device_cooled, UiMessage.Level.Success)
        }
        if (d.isBatteryLow && !batteryWarned) {
            batteryWarned = true
            warn(Warn.Battery, R.string.msg_battery_low)
        }
    }

    /** Perkiraan sisa menit baterai dari laju turunnya persen selama live/rekam. */
    private fun updateBatteryEstimate(d: DeviceStatus, working: Boolean) {
        val pct = d.batteryPercent
        if (!working || d.isCharging || pct == null) {
            battFirst = null
            if (_state.value.batteryMinutesLeft != null) _state.update { it.copy(batteryMinutesLeft = null) }
            return
        }
        val now = SystemClock.elapsedRealtime()
        val first = battFirst ?: (now to pct).also { battFirst = it }
        val dropped = first.second - pct
        if (dropped < 2) return
        val minutes = (now - first.first) / 60_000f
        if (minutes <= 0f) return
        val perMinute = dropped / minutes
        _state.update { it.copy(batteryMinutesLeft = (pct / perMinute).toInt().coerceIn(0, 999)) }
    }

    // ---------------------------------------------------------------- Replay

    /** Simpan N detik terakhir (live / rekam) ke galeri. */
    fun saveReplay() {
        val st = _state.value
        if (st.settings.replaySeconds <= 0) {
            message(R.string.msg_replay_off, UiMessage.Level.Info)
            return
        }
        if (!(st.isActive || st.recording) || !replay.hasData) {
            message(R.string.msg_replay_unavailable, UiMessage.Level.Info)
            return
        }
        scope.launch {
            val file = File(appRecordings(), "OPhoneLive_Replay_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4")
            val ok = withContext(Dispatchers.IO) { replay.save(file) }
            if (ok) {
                message(R.string.msg_replay_saving, UiMessage.Level.Info)
                publishRecording(null, file)
            } else {
                file.delete()
                message(R.string.msg_replay_failed, UiMessage.Level.Error)
            }
        }
    }

    // ---------------------------------------------------------------- ConnectChecker

    override fun onConnectionStarted(url: String) {}

    override fun onConnectionSuccess() {
        scope.launch {
            countdownJob?.cancel()
            // "Sambung ulang" hanya kalau sudah pernah tayang. Gagal di percobaan pertama lalu berhasil
            // tetap dihitung sebagai awal live (durasi, statistik, timer overlay).
            if (userEnding || _state.value.lostMain != null) return@launch
            val wasReconnect = mainWasLive
            mainWasLive = true
            reconnectAttempt = 0
            plan.connected()
            connectedAt = SystemClock.elapsedRealtime()
            silentSeconds = 0
            _state.update { it.copy(phase = StreamPhase.Live) }
            beginSession()
            if (wasReconnect) message(R.string.msg_reconnected, UiMessage.Level.Success)
        }
    }

    override fun onConnectionFailed(reason: String) {
        scope.launch {
            if (userEnding || !_state.value.isActive || _state.value.lostMain != null) return@launch
            val s = stream ?: return@launch
            // Pustaka kadang melaporkan satu kegagalan dua kali.
            val now = SystemClock.elapsedRealtime()
            if (now - lastFailure < 400) return@launch
            lastFailure = now
            reconnectAttempt++
            session.reconnects++
            // Internet putus: tunggu tanpa menghabiskan jatah coba ulang; sambung begitu kembali.
            if (!_state.value.online) {
                countdownJob?.cancel()
                _state.update { it.copy(phase = StreamPhase.Reconnecting(0, reconnectAttempt, waitingNetwork = true)) }
                return@launch
            }
            if (connectedAt > 0 && SystemClock.elapsedRealtime() - connectedAt < SHORT_LIVE_MS) shortLives++
            connectedAt = 0L
            var problem = friendlyReason(reason)
            var changed = false
            // Belum pernah tayang di YouTube: cari tahu dulu apakah jaringannya, jalurnya, atau key-nya.
            if (plan.routes.size > 1 && !mainWasLive) {
                val p = plan
                val seen = connectionTest.run(p.routes.map { it.substringBeforeLast('/') }).map { it.ms != null }
                if (plan !== p || stream !== s || userEnding || !_state.value.isActive) return@launch
                when (judgeYoutube(reason, seen, p.index)) {
                    YoutubeVerdict.KeyRefused -> {
                        problem = context.getString(R.string.reason_youtube_key)
                        if (++refusals >= MAX_REFUSALS) {
                            val odd = liveTo.firstOrNull()?.let { !Ingest.looksLikeYoutubeKey(it.streamKey) } ?: false
                            if (!loseMain(s, problem)) {
                                session.active = false
                                userEnding = true
                                stopMainStream(s)
                                cleanupAfterEnd()
                            }
                            _state.update { it.copy(youtubeRefused = odd) }
                            return@launch
                        }
                    }
                    YoutubeVerdict.Blocked -> problem = context.getString(R.string.reason_youtube_blocked)
                    YoutubeVerdict.OtherRoute -> {
                        p.use(seen.indexOf(true))
                        changed = true
                    }
                    YoutubeVerdict.Unknown -> Unit
                }
            }
            _state.update { it.copy(problem = problem) }
            if (changed || plan.failed()) message(R.string.msg_route_changed, UiMessage.Level.Info)
            val canRetry = runCatching { s.getStreamClient().reTry(RETRY_DELAY_MS, reason, plan.current) }.getOrDefault(false)
            if (canRetry) {
                startCountdown(reconnectAttempt)
            } else if (!loseMain(s, problem)) {
                stopMainStream(s)
                cleanupAfterEnd()
                message(UiText.res(R.string.msg_connection_failed, problem), UiMessage.Level.Error)
            }
        }
    }

    fun dismissYoutubeRefused() = _state.update { it.copy(youtubeRefused = null) }

    override fun onDisconnect() {}

    override fun onAuthError() {
        scope.launch {
            val s = stream ?: return@launch
            if (_state.value.lostMain != null || loseMain(s, context.getString(R.string.msg_auth_error))) return@launch
            userEnding = true
            stopMainStream(s)
            cleanupAfterEnd()
            message(R.string.msg_auth_error, UiMessage.Level.Error)
        }
    }

    override fun onAuthSuccess() {}

    override fun onNewBitrate(bitrate: Long) {
        if (_state.value.lostMain == null) onBitrate(bitrate)
    }

    private fun onBitrate(bitrate: Long) {
        val s = stream ?: return
        _stats.update { it.copy(bitrateKbps = (bitrate / 1000).toInt()) }
        val st = _state.value
        if (st.settings.adaptiveBitrate && !st.throttled && st.phase == StreamPhase.Live) {
            val congested = crowded(s)
            bitrateAdapter.adaptBitrate(bitrate, congested)
        }
    }

    /** Antrean kirim menumpuk di salah satu platform. Semuanya berbagi upload yang sama. */
    private fun crowded(s: LiveStream): Boolean =
        (_state.value.lostMain == null && runCatching { s.getStreamClient().hasCongestion() }.getOrDefault(false)) || relays.any { it.congested }

    private fun retryNow(attempt: Int) {
        val s = stream ?: return
        if (userEnding || !_state.value.isActive) return
        val ok = runCatching { s.getStreamClient().reTry(500, "network back", plan.current) }.getOrDefault(false)
        if (ok) startCountdown(attempt) else if (!loseMain(s, context.getString(R.string.reason_closed))) {
            stopMainStream(s)
            cleanupAfterEnd()
            message(UiText.res(R.string.msg_connection_failed, context.getString(R.string.reason_closed)), UiMessage.Level.Error)
        }
    }

    private fun startCountdown(attempt: Int) {
        countdownJob?.cancel()
        countdownJob = scope.launch {
            var left = (RETRY_DELAY_MS / 1000).toInt()
            while (left >= 0 && isActive) {
                _state.update { it.copy(phase = StreamPhase.Reconnecting(left, attempt)) }
                delay(1000)
                left--
            }
        }
    }

    private var weakCount = 0

    private class SessionAcc {
        var startedAt = 0L
        var startedElapsed = 0L
        var samples = 0
        var sumKbps = 0L
        var minKbps = Int.MAX_VALUE
        var reconnects = 0
        var dropped = 0L
        var destination = ""
        var active = false
    }

    private val session = SessionAcc()
    private val _lastSession = MutableStateFlow<SessionSummary?>(null)
    /** Ringkasan live terakhir (untuk dialog setelah live). */
    val lastSession: StateFlow<SessionSummary?> = _lastSession.asStateFlow()

    private val _markers = MutableStateFlow<List<String>>(emptyList())
    val markers: StateFlow<List<String>> = _markers.asStateFlow()

    /** Marker rekaman yang dibuat sebelum live dimulai di tengah rekaman. */
    private var earlierRecordMarkers: List<String> = emptyList()
    private val _recordMarkers = MutableStateFlow<List<String>>(emptyList())

    /** Marker rekaman (tanpa live) yang baru selesai, untuk ditampilkan & disalin. */
    val recordMarkers: StateFlow<List<String>> = _recordMarkers.asStateFlow()

    fun dismissRecordMarkers() {
        _recordMarkers.value = emptyList()
    }

    private fun finishRecordMarkers() {
        val live = _state.value.isActive // marker saat live masuk ringkasan live
        _recordMarkers.value = earlierRecordMarkers + if (live) emptyList() else _markers.value
        earlierRecordMarkers = emptyList()
        if (!live) _markers.value = emptyList()
    }

    /** Tandai momen sekarang (waktu live, atau waktu rekaman kalau hanya merekam). */
    fun addMarker() {
        val st = _state.value
        val start = when {
            st.isActive -> session.startedElapsed
            st.recordStartedAt != null -> st.recordStartedAt
            else -> return
        }
        val t = (SystemClock.elapsedRealtime() - start) / 1000
        val stamp = String.format(Locale.US, "%02d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
        _markers.update { it + "$stamp Marker ${it.size + 1}" }
        message(UiText.res(R.string.marker_added, stamp), UiMessage.Level.Info)
    }

    fun dismissSession() {
        _lastSession.value = null
    }

    private fun finishSession() {
        if (!session.active) return
        session.active = false
        if (_state.value.recording) noteRecordedSession()
        val words = subtitles.transcriptSnapshot()
        val summary = SessionSummary(
            startedAt = session.startedAt,
            durationMs = SystemClock.elapsedRealtime() - session.startedElapsed,
            destination = session.destination,
            avgKbps = if (session.samples > 0) (session.sumKbps / session.samples).toInt() else 0,
            minKbps = if (session.minKbps == Int.MAX_VALUE) 0 else session.minKbps,
            reconnects = session.reconnects,
            droppedFrames = session.dropped,
            recorded = _state.value.settings.recordLocally || _state.value.recording,
            hasTranscript = words.isNotEmpty(),
            markers = _markers.value,
        )
        _lastSession.value = summary
        sessionHistory.add(summary, words)
    }

    private fun startStatsLoop() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive) {
                val s = stream ?: break
                val dropped = runCatching { s.getStreamClient().getDroppedVideoFrames() }.getOrDefault(0L)
                val congested = crowded(s)
                watchEncoder(s, congested)
                _stats.update { st ->
                    val target = max(1, st.targetBitrateKbps)
                    val live = _state.value.phase is StreamPhase.Live
                    val quality = when {
                        !live -> NetworkQuality.Unknown
                        congested -> NetworkQuality.Poor
                        st.bitrateKbps < target * 0.6f -> NetworkQuality.Fair
                        else -> NetworkQuality.Good
                    }
                    weakCount = if (quality == NetworkQuality.Poor || quality == NetworkQuality.Fair) weakCount + 1 else 0
                    if (live) {
                        session.samples++
                        session.sumKbps += st.bitrateKbps
                        if (session.samples > 3) session.minKbps = minOf(session.minKbps, st.bitrateKbps)
                        session.dropped = dropped
                    }
                    st.copy(
                        droppedFrames = dropped, quality = quality,
                        history = if (live) (st.history + st.bitrateKbps).takeLast(60) else st.history,
                        weak = weakCount >= 4,
                    )
                }
                delay(1000)
            }
        }
    }

    private fun friendlyReason(reason: String, route: String = plan.current): String {
        val r = reason.lowercase()
        val refusedKey = "badname" in r || "rejected" in r || "publish.failed" in r
        return when {
            // YouTube menerima sambungan apa saja, lalu memutusnya kalau key-nya salah atau kanalnya belum boleh live.
            Ingest.isYoutube(route) && (refusedKey || shortLives >= 2) -> context.getString(R.string.reason_youtube_key)
            refusedKey -> context.getString(R.string.reason_key)
            "timeout" in r || "timed out" in r -> context.getString(R.string.reason_timeout)
            "refused" in r -> context.getString(R.string.reason_refused)
            "unknownhost" in r || "unable to resolve" in r || "no address" in r -> context.getString(R.string.reason_host)
            "ssl" in r || "tls" in r || "certificate" in r -> context.getString(R.string.reason_tls)
            "broken pipe" in r || "reset" in r || "closed" in r || "handshake" in r || "eof" in r || "end of stream" in r -> context.getString(R.string.reason_closed)
            else -> reason
        }
    }

    /** Peringatan yang boleh dimatikan pengguna di Pengaturan. */
    private fun warn(kind: Warn, id: Int, level: UiMessage.Level = UiMessage.Level.Warning) {
        if (_state.value.settings.shows(kind)) message(id, level)
    }

    private fun message(id: Int, level: UiMessage.Level) = message(UiText.res(id), level)

    private fun message(text: UiText, level: UiMessage.Level) {
        _messages.tryEmit(UiMessage(text, level))
    }

    private companion object {
        const val MAX_RETRIES = 30
        const val RETRY_DELAY_MS = 5000L
        const val SOCKET_TIMEOUT_MS = 12_000L
        /** YouTube menolak sebanyak ini sebelum pernah tayang: mengulang lagi percuma. */
        const val MAX_REFUSALS = 3
        /** Siaran yang putus secepat ini berarti ditolak server, bukan gangguan sinyal. */
        const val SHORT_LIVE_MS = 20_000L
        const val SILENT_LIMIT_S = 8
        /** Jeda sebelum input dimatikan setelah panggung hilang; cukup untuk layar yang berputar. */
        const val PREVIEW_LINGER_MS = 4_000L
        const val REFIT_MS = 150L
        /** Cukup untuk layar menyusun panel yang baru dibuka. */
        const val LAYOUT_MS = 100L
        /** Bitrate dianggap selesai diubah setelah diam selama ini. */
        const val SETTLE_MS = 600L
        /** Lama transisi pudar, geser, dan sapu. */
        /** Waktu supaya overlay scene lama selesai digambar lagi sebelum T-Bar yang dibatalkan dilepas. */
        const val TBAR_BACK_MS = 180L
        const val MIX_TAIL_MS = 60L
        /** Batas menunggu input scene tujuan menyala sebelum scene-nya berganti. */
        const val STAGE_TIMEOUT_MS = 1_500L
        const val CAMERA_SETTLE_MS = 600L
        const val FILE_WAIT_MS = 4_000L
        const val CAMERA_WAIT_MS = 5_000L
        const val REPLAY_FADE_MS = 250L
        /** Tamu OPLCall ditunggu selama ini setelah Studio ditutup. */
        const val CALL_LINGER_MS = 120_000L
        /** Halaman web yang tetap dibuka walau scene-nya tidak tampil. */
        const val MAX_RESTING_PAGES = 3
    }
}
