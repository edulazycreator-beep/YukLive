package com.yuklive.app.feature.studio

import kotlinx.coroutines.flow.first
import android.os.SystemClock
import android.view.SurfaceView
import android.view.View
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.MixerState
import com.yuklive.app.core.common.UiMessage
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.destination.DestinationState
import com.yuklive.app.core.live.LiveSessionRepository
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.overlay.OverlayDocument
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.stream.EngineState
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.stream.StreamStats
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.SubtitleRepository
import com.yuklive.app.video.CameraController
import com.yuklive.app.video.CameraLens
import com.yuklive.app.video.CameraUiState
import com.yuklive.app.video.UvcFormat
import com.yuklive.app.video.UvcState
import com.yuklive.app.video.UvcVideoSource
import com.yuklive.app.video.WhiteBalance
import com.yuklive.app.video.network.NetworkInputConfig
import com.yuklive.app.video.network.NetworkInputHub
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StudioViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val engine: StreamEngine,
    private val camera: CameraController,
    private val mixer: AudioMixer,
    private val destinations: DestinationRepository,
    private val overlayRepo: OverlayRepository,
    private val subtitleRepo: SubtitleRepository,
    private val settingsRepo: SettingsRepository,
    private val uvc: UvcVideoSource,
    private val network: NetworkInputHub,
    liveSession: LiveSessionRepository,
    private val subtitleEngine: SubtitleEngine,
    val music: com.yuklive.app.audio.MusicPlayer,
    val soundBoard: com.yuklive.app.audio.SoundBoard,
    private val screen: com.yuklive.app.video.ScreenCapture,
    private val remote: com.yuklive.app.stream.RemoteControl,
    private val hotkeys: com.yuklive.app.stream.HotkeyController,
    private val ndi: com.yuklive.app.video.ndi.NdiHub,
    private val phones: com.yuklive.app.video.phone.PhoneCameraHub,
    private val decks: com.yuklive.app.video.deck.DeckStore,
    private val calls: com.yuklive.app.video.call.CallHub,
    val radio: com.yuklive.app.audio.radio.RadioHub,
) : ViewModel() {

    val engineState: StateFlow<EngineState> = engine.state
    val stats: StateFlow<StreamStats> = engine.stats
    val messages: SharedFlow<UiMessage> = engine.messages
    val cameraState: StateFlow<CameraUiState> = camera.state
    val mixerState: StateFlow<MixerState> = mixer.state
    /** Level kanal saat ini (0..1). */
    fun level(ch: AudioChannel): Float = mixer.level(ch)
    /** Peredam bising AI menyala; dipisah supaya geseran volume tidak menyusun ulang seluruh Studio. */
    val noiseAi: StateFlow<Boolean> = mixer.state.map { it.noiseAi }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), mixer.state.value.noiseAi)
    val overlay: StateFlow<OverlayDocument> = overlayRepo.document
    val recognizer = subtitleEngine.recognizer
    val uvcState: StateFlow<UvcState> = uvc.state

    // Pengirim Wi-Fi
    val networkSenders = network.senders
    val networkStates = network.states
    val localIp: String? get() = com.yuklive.app.core.device.NetworkUtils.localIpv4()
    fun saveSender(id: String, config: NetworkInputConfig) = network.save(id, config)
    fun restartSender(id: String) = network.restart(id)
    fun createSender(): String = network.create()
    fun removeSender(id: String) = network.remove(id)
    fun portTaken(id: String, port: Int) = network.portTaken(id, port)

    val destinationState: StateFlow<DestinationState> = destinations.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DestinationState())

    val subtitleEnabled: StateFlow<Boolean> = subtitleRepo.config.map { it.enabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val elapsedMillis: StateFlow<Long> = liveSession.state.flatMapLatest { session ->
        val started = session.startedAtElapsed
        if (session.isLive && started != null) {
            flow {
                while (true) {
                    emit(SystemClock.elapsedRealtime() - started)
                    delay(500)
                }
            }
        } else {
            flowOf(0L)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private val _overlayOn = MutableStateFlow(true)
    val overlayOn: StateFlow<Boolean> = _overlayOn.asStateFlow()

    // ---------------------------------------------------------------- Preview

    fun attachPreview(view: SurfaceView) = engine.attachPreview(view)
    fun detachPreview(view: SurfaceView) = engine.detachPreview(view)
    /** Yang terjadi di siaran dan ikut digambar di panel Program. */
    val programFeed = ProgramFeed({ engine.sceneMix }, { engine.state.value.replaying }, engine::drawReplayLabel)

    fun focusAt(view: View, x: Float, y: Float) {
        if (engine.state.value.source == SourceKind.Camera) camera.focusAt(view, x, y)
    }

    fun zoomBy(factor: Float) {
        if (engine.state.value.source == SourceKind.Camera) camera.zoomBy(factor)
    }

    /** Durasi rekaman (REC) yang berjalan. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val recordElapsed: StateFlow<Long> = engine.state.map { it.recordStartedAt }.distinctUntilChanged().flatMapLatest { started ->
        if (started != null) {
            flow {
                while (true) {
                    emit(SystemClock.elapsedRealtime() - started)
                    delay(500)
                }
            }
        } else {
            flowOf(0L)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    fun startMonitoring() = mixer.acquireMonitor()
    fun stopMonitoring() = mixer.releaseMonitor()

    // ---------------------------------------------------------------- Live

    /** @return false kalau belum ada tujuan stream (UI menampilkan pemilih). */
    fun goLive(): Boolean {
        val dest = destinationState.value.selected ?: return false
        engine.goLive(dest)
        return true
    }

    fun endLive() = engine.endLive()

    /** Teleprompter: hanya di layar HP. */
    private val prompterStore = PrompterStore(context)
    val prompter = prompterStore.state
    fun updatePrompter(f: (PrompterState) -> PrompterState) = prompterStore.update(f)

    val lastSession = engine.lastSession
    fun dismissYoutubeRefused() = engine.dismissYoutubeRefused()
    val markers = engine.markers
    fun addMarker() = engine.addMarker()
    val recordMarkers = engine.recordMarkers
    fun dismissRecordMarkers() = engine.dismissRecordMarkers()
    fun saveReplay() = engine.saveReplay()
    fun playReplay() = engine.playReplay()

    // HP lain jadi kamera
    val phonePeers = phones.peers
    val phoneLinks = phones.links
    fun browsePhones(on: Boolean) = if (on) phones.acquire() else phones.release()
    fun dismissSession() = engine.dismissSession()

    fun setStinger(uri: android.net.Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        updateSettings { it.copy(stingerUri = uri.toString()) }
    }

    /** @param then dijalankan setelah tujuannya benar-benar terpilih. */
    fun selectDestination(id: String, then: (() -> Unit)? = null) {
        viewModelScope.launch {
            destinations.select(id)
            if (then == null) return@launch
            destinationState.first { it.selected?.id == id }
            then()
        }
    }

    // ---------------------------------------------------------------- Kontrol

    fun setStudioVisible(visible: Boolean) {
        hotkeys.studioVisible = visible
        engine.setStudioShown(visible)
    }

    fun setNoiseMode(native: Boolean, ai: Boolean) = mixer.setNoiseMode(native, ai)
    val perf = engine.perf
    val noiseAiAvailable: Boolean by lazy { mixer.noiseAiAvailable }
    fun setLimiter(on: Boolean) = mixer.setLimiter(on)
    fun setMonitor(on: Boolean): Boolean = mixer.setMonitor(on)

    // Panggung 9:16 (output "Keduanya")
    fun attachPortrait(surface: android.view.Surface, width: Int, height: Int) = engine.attachPortrait(surface, width, height)
    fun detachPortrait(surface: android.view.Surface) = engine.detachPortrait(surface)

    /** Puncak suara keluar (kiri, kanan) sejak terakhir dibaca. */
    fun readMaster(into: FloatArray) = mixer.readMaster(into)

    // Remote control lewat Wi-Fi
    val remoteState = remote.state
    fun setRemote(on: Boolean) = if (on) remote.start() else remote.stop()

    // Layar HP
    val screenProjection = screen.projection
    private val _screenRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val screenRequests: kotlinx.coroutines.flow.SharedFlow<Unit> = _screenRequests
    fun requestScreen() {
        _screenRequests.tryEmit(Unit)
    }
    fun onScreenPermission(resultCode: Int, data: android.content.Intent?) {
        if (resultCode == android.app.Activity.RESULT_OK && data != null) engine.startScreenCapture(resultCode, data)
    }
    fun screenIntent() = screen.permissionIntent()
    fun stopScreen() = screen.stop()

    // Kamera manual & preset
    fun setManual(f: (com.yuklive.app.video.ManualCamera) -> com.yuklive.app.video.ManualCamera) = camera.setManual(f)
    fun resetManual() = camera.resetManual()
    val cameraPresets = camera.presets
    fun saveCameraPreset(name: String) = camera.savePreset(name)
    fun deleteCameraPreset(name: String) = camera.deletePreset(name)
    fun applyCameraPreset(p: com.yuklive.app.video.CameraPreset) = camera.applyPreset(p)
    fun setPan(ch: com.yuklive.app.audio.AudioChannel, pan: Float) = mixer.setPan(ch, pan)
    fun setCompressor(on: Boolean) = mixer.setCompressor(on)
    fun setCompThreshold(db: Float) = mixer.setCompThreshold(db)
    fun setCompRatio(r: Float) = mixer.setCompRatio(r)
    fun setDelay(ch: com.yuklive.app.audio.AudioChannel, ms: Int) = mixer.setDelay(ch, ms)
    fun setEq(ch: com.yuklive.app.audio.AudioChannel, low: Float, mid: Float, high: Float) = mixer.setEq(ch, low, mid, high)
    fun setReverb(v: Float) = mixer.setMicReverb(v)
    fun setDucking(on: Boolean) = mixer.setDucking(on)

    fun resetSubtitlePosition() = subtitleEngine.resetOffset()

    // NDI
    val ndiState = ndi.state
    val ndiLinks = ndi.links
    fun browseNdi(on: Boolean) = if (on) ndi.acquire() else ndi.release()
    fun setNdiIp(ip: String) = ndi.setManualIp(ip)

    // Setelan per input: berlaku langsung, juga untuk scene yang sedang tayang
    fun editInput(id: String, change: (com.yuklive.app.overlay.OverlayLayer) -> com.yuklive.app.overlay.OverlayLayer) =
        engine.editInput(id, change)
    fun mediaStatus(id: String) = engine.mediaStatus(id)
    fun toggleMedia(id: String) = engine.toggleMedia(id)
    fun seekMedia(id: String, ms: Long) = engine.seekMedia(id, ms)
    /** Setelan layer suara (radio): berlaku juga untuk scene yang sedang tayang di Studio Mode. */
    fun editLayer(id: String, change: (com.yuklive.app.overlay.OverlayLayer) -> com.yuklive.app.overlay.OverlayLayer) = engine.editLayer(id, change)
    fun toggleRadio(l: com.yuklive.app.overlay.OverlayLayer) {
        l.mediaUri?.let { radio.toggle(it, if (l.muted) 0f else l.volume) }
    }
    fun stepMedia(id: String, by: Int) = engine.stepMedia(id, by)
    fun jumpMedia(id: String, index: Int) = engine.jumpMedia(id, index)
    fun isVideoFile(uri: String?) = uri != null && com.yuklive.app.video.MediaVideoSource.isVideo(context, uri)

    /** Seperti [isVideoFile], tapi null kalau filenya belum bisa dibaca. Jangan dari main thread. */
    fun mediaKind(uri: String): Boolean? = com.yuklive.app.video.MediaVideoSource.kindOf(context, uri)

    // Presentasi (PowerPoint / PDF)
    val deckList = decks.decks
    val deckPlaces = decks.places
    val deckImporting = decks.importing
    private var deckJob: kotlinx.coroutines.Job? = null

    /** Siapkan slide dari file; [onDone] dipanggil setelah semua slide jadi. */
    fun importDeck(uri: android.net.Uri, onDone: (com.yuklive.app.video.deck.Deck) -> Unit, onError: (Int) -> Unit) {
        deckJob?.cancel()
        deckJob = viewModelScope.launch {
            try {
                onDone(decks.import(uri))
            } catch (e: com.yuklive.app.video.deck.DeckException) {
                onError(e.reason)
            }
        }
    }

    fun cancelDeckImport() {
        deckJob?.cancel()
    }

    fun deckThumb(id: String, page: Int) = decks.thumb(id, page)
    fun goToSlide(id: String, page: Int) = decks.go(id, page)
    fun stepSlide(id: String, by: Int) = decks.step(id, by)
    fun setDeckAuto(id: String, seconds: Int) = decks.setAuto(id, seconds)

    // OPLCall
    val callStates = calls.states
    fun callLink(id: String): String = calls.link(id)

    // Kontrol halaman web
    fun webPage(id: String) = engine.webPage(id)
    fun attachSolo(id: String, surface: android.view.Surface, width: Int, height: Int) = engine.attachSolo(id, surface, width, height)
    fun detachSolo(surface: android.view.Surface) = engine.detachSolo(surface)

    fun attachPvw(surface: android.view.Surface, width: Int, height: Int) = engine.attachPvw(surface, width, height)
    fun detachPvw(surface: android.view.Surface) = engine.detachPvw(surface)

    // Multiview
    val noSignalScenes = engine.noSignalScenes
    fun setMultiview(on: Boolean) = engine.setMultiview(on)
    fun setMultiviewSlots(slots: List<com.yuklive.app.stream.MultiviewSlot>) = engine.setMultiviewSlots(slots)
    fun attachMultiview(surface: android.view.Surface, width: Int, height: Int) = engine.attachMultiview(surface, width, height)
    fun detachMultiview(surface: android.view.Surface) = engine.detachMultiview(surface)

    // Perintah suara (memakai pengenal suara yang sama dengan subtitle)
    val voice: StateFlow<Pair<Boolean, String>> = subtitleRepo.config.map { it.voiceCommands to it.voiceWake }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false to "studio")
    fun setVoiceCommands(on: Boolean) {
        viewModelScope.launch { subtitleRepo.update { it.copy(voiceCommands = on) } }
    }
    fun setVoiceWake(word: String) {
        viewModelScope.launch { subtitleRepo.update { it.copy(voiceWake = word.trim().ifEmpty { "studio" }) } }
    }

    fun toggleSubtitle() {
        viewModelScope.launch { subtitleRepo.update { it.copy(enabled = !it.enabled) } }
    }

    fun toggleMute() = engine.setMuted(!mixer.state.value.masterMuted)
    fun setMasterMuted(muted: Boolean) = engine.setMuted(muted)
    fun selectUvcFormat(format: UvcFormat?) = uvc.selectFormat(format)
    val uvcFrameRate: StateFlow<Int> = uvc.frameRate
    fun setUvcOptions(options: com.yuklive.app.video.UvcOptions) = uvc.setOptions(options)
    fun useUvcDevice(id: Int) = uvc.useDevice(id)
    fun retryUvc() = uvc.retry()
    fun askUvc() = uvc.askAgain()
    fun uvcReport(): String = uvc.report()

    fun toggleOverlay() {
        val next = !_overlayOn.value
        _overlayOn.value = next
        engine.setOverlayEnabled(next)
    }

    fun updateSettings(transform: (StreamSettings) -> StreamSettings) {
        viewModelScope.launch { settingsRepo.update(transform) }
    }

    fun setLiveBitrate(kbps: Int) = engine.setLiveBitrate(kbps)
    fun setRecordWithLive(on: Boolean) = engine.setRecordWithLive(on)
    fun toggleRecording() = engine.toggleRecording()

    // Kamera
    fun selectLens(lens: CameraLens) = camera.selectLens(lens)
    val secondCamera get() = camera.second
    fun setZoom(z: Float) = camera.setZoom(z)
    fun zoomTo(z: Float) = camera.zoomTo(z)
    fun zoomHold(direction: Int) = camera.zoomHold(direction)
    fun setZoomSpeed(s: com.yuklive.app.video.ZoomSpeed) = camera.setZoomSpeed(s)
    fun setExposure(e: Int) = camera.setExposure(e)
    fun setTorch(on: Boolean) = camera.setTorch(on)
    fun setFocusLocked(on: Boolean) = camera.setFocusLocked(on)
    fun setWhiteBalance(wb: WhiteBalance) = camera.setWhiteBalance(wb)
    fun setStabilization(on: Boolean) = camera.setStabilization(on)

    // Audio
    fun setGain(ch: AudioChannel, g: Float) = mixer.setGain(ch, g)
    fun setChannelMuted(ch: AudioChannel, m: Boolean) = mixer.setMuted(ch, m)
    fun setUsbAudio(on: Boolean) = mixer.setUsbAudioEnabled(on)
    fun selectMic(id: Int) = mixer.selectMicDevice(id)
    fun refreshMics() = mixer.refreshDevices()
}
