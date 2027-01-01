package com.yuklive.app.feature.studio

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.common.UiMessage
import com.yuklive.app.core.common.UiText
import com.yuklive.app.core.common.asString
import com.yuklive.app.core.device.TestNeed
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.license.proFeatureOf
import com.yuklive.app.core.settings.Warn
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.feature.ai.AiStudioContent
import com.yuklive.app.feature.ai.AiViewModel
import com.yuklive.app.feature.ai.SessionContent
import com.yuklive.app.feature.devicetest.DeviceTestSheet
import com.yuklive.app.feature.devicetest.DeviceTestViewModel
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.feature.project.rememberProjectFiles
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.Watermark
import com.yuklive.app.overlay.usbSlot
import com.yuklive.app.stream.SessionSummary
import com.yuklive.app.stream.RelayState
import com.yuklive.app.stream.RelayStatus
import com.yuklive.app.stream.StreamPhase
import com.yuklive.app.stream.gl.Cutout
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.CalmDisplay
import com.yuklive.app.ui.util.KeepScreenOn
import com.yuklive.app.ui.util.LockOrientation
import com.yuklive.app.ui.util.formatDuration
import com.yuklive.app.ui.util.isLocalAddress
import com.yuklive.app.ui.util.rememberLocalNetworkAccess
import com.yuklive.app.video.SecondStatus
import kotlinx.coroutines.delay

/**
 * Studio ala mini OBS.
 * Landscape: panggung (Preview/Program) di kiri, dock di kanan.
 * Portrait : panggung di atas, dock bertab di bawah yang bisa ditarik.
 * Footer selalu ada: REKAM dan GO LIVE dengan ukuran sama.
 */
@Composable
fun StudioScreen(
    onExit: () -> Unit,
    onOpenDestinations: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    PermissionGate {
        StudioContent(onExit, onOpenDestinations, onOpenSubtitle, onOpenSettings)
    }
}

private sealed interface Sheet {
    data object AddOverlay : Sheet
    data class Properties(val key: String) : Sheet
    /** Pindahkan atau salin layer ke scene lain. */
    data class SendToScene(val layerId: String, val move: Boolean) : Sheet
    /** Pilih input untuk kotak split yang masih kosong. */
    data class PickInput(val layerId: String) : Sheet
}

@Composable
private fun StudioContent(
    onExit: () -> Unit,
    onOpenDestinations: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm: StudioViewModel = hiltViewModel()
    val scenes: SceneEditorViewModel = hiltViewModel()
    val license = LocalLicense.current
    val appContext = LocalContext.current.applicationContext

    val engine by vm.engineState.collectAsStateWithLifecycle()
    // Level suara, statistik, dan zoom kamera berubah berkali-kali per detik: dibaca di bagian yang
    // menampilkannya saja, supaya seluruh Studio tidak ikut disusun ulang (penyebab geseran tersendat).
    val noiseAi by vm.noiseAi.collectAsStateWithLifecycle()
    val destinations by vm.destinationState.collectAsStateWithLifecycle()
    val subtitleOn by vm.subtitleEnabled.collectAsStateWithLifecycle()
    val camState = vm.cameraState.collectAsStateWithLifecycle()
    val lens by remember { derivedStateOf { camState.value.selected } }
    val second by vm.secondCamera.status.collectAsStateWithLifecycle()
    val usbReady by vm.uvc.ready.collectAsStateWithLifecycle()
    val senders by vm.networkSenders.collectAsStateWithLifecycle()
    val netStates by vm.networkStates.collectAsStateWithLifecycle()

    val doc by scenes.document.collectAsStateWithLifecycle()
    val studioMode by scenes.studioMode.collectAsStateWithLifecycle()
    val editingScene by scenes.editingScene.collectAsStateWithLifecycle()
    val selectedKey by scenes.selected.collectAsStateWithLifecycle()
    val liveStartedAt by scenes.liveStartedAt.collectAsStateWithLifecycle()

    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    var aiSession by remember { mutableStateOf<Long?>(null) }
    val ai: AiViewModel = hiltViewModel()
    val voice by vm.voice.collectAsStateWithLifecycle()
    // Tombol AI di atas menyala kalau ada fitur AI yang sedang bekerja.
    val aiOn = engine.settings.autoScene || voice.first || noiseAi ||
        editingScene.layers.any { it.visible && (it.cutout != Cutout.Off || it.followFace) }
    var openProps by remember { mutableStateOf<String?>(null) }
    var cameraPanelOn by rememberSaveable { mutableStateOf(false) }
    var deletingScene by remember { mutableStateOf<Scene?>(null) }
    var deletingLayer by remember { mutableStateOf<OverlayLayer?>(null) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var pickDestination by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Scene?>(null) }
    var message by remember { mutableStateOf<UiMessage?>(null) }

    val isLive = engine.isActive
    KeepScreenOn(enabled = isLive || engine.recording)
    LockOrientation(portrait = engine.settings.orientation == StreamOrientation.Portrait)
    CalmDisplay()

    DisposableEffect(Unit) {
        vm.startMonitoring()
        onDispose { vm.stopMonitoring() }
    }
    LaunchedEffect(Unit) { vm.messages.collect { message = it } }
    LaunchedEffect(message?.id) {
        if (message != null) {
            delay(4500)
            message = null
        }
    }

    val programScene by scenes.programScene.collectAsStateWithLifecycle()
    val music by vm.music.state.collectAsStateWithLifecycle()
    val sounds by vm.soundBoard.state.collectAsStateWithLifecycle()
    val markers by vm.markers.collectAsStateWithLifecycle()
    val verticalEdit by scenes.verticalEdit.collectAsStateWithLifecycle()
    val dual = engine.settings.dualOutput
    LaunchedEffect(dual) { if (!dual && verticalEdit) scenes.setVerticalEdit(false) }
    val remoteState by vm.remoteState.collectAsStateWithLifecycle()
    val projection by vm.screenProjection.collectAsStateWithLifecycle()
    val screenOn = projection != null
    val screenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r -> vm.onScreenPermission(r.resultCode, r.data) }
    LaunchedEffect(Unit) { vm.screenRequests.collect { screenLauncher.launch(vm.screenIntent()) } }
    val prompter by vm.prompter.collectAsStateWithLifecycle()
    var editingScript by remember { mutableStateOf(false) }
    val soundPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (uris.isNotEmpty()) vm.soundBoard.add(uris) }
    // null = tambah source baru; id = ganti file source itu.
    var mediaTarget by remember { mutableStateOf<String?>(null) }
    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val target = mediaTarget
        if (target == null) scenes.addVideoLayer(SourceKind.Media, uri) else scenes.setLayerMedia(target, uri)
    }
    // Playlist: null = input baru, id = isi kotak itu.
    var playlistTarget by remember { mutableStateOf<String?>(null) }
    val playlistPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> scenes.addTracks(playlistTarget, uris) }
    // Radio Online: lembar pencariannya berdiri sendiri. radioTarget = layer yang diganti stasiunnya, null = layer baru.
    var radioOpen by remember { mutableStateOf(false) }
    var radioTarget by remember { mutableStateOf<String?>(null) }
    val pickRadio: (String?) -> Unit = {
        radioTarget = it
        radioOpen = true
    }
    // Presentasi: null = kotak baru, id = ganti isi kotak itu.
    var deckTarget by remember { mutableStateOf<String?>(null) }
    val deckPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = deckTarget
        if (uri != null) vm.importDeck(uri, onDone = { scenes.setDeck(target, it) }) { reason -> message = UiMessage(UiText.res(reason), UiMessage.Level.Error) }
    }
    val pickDeck: (String?) -> Unit = {
        deckTarget = it
        deckPicker.launch(DECK_TYPES)
    }
    val deckImport by vm.deckImporting.collectAsStateWithLifecycle()
    deckImport?.let { DeckImportDialog(it, vm::cancelDeckImport) }
    var webControl by remember { mutableStateOf<String?>(null) }
    val projectFiles = rememberProjectFiles()
    LifecycleStartEffect(vm) {
        vm.setStudioVisible(true)
        onStopOrDispose { vm.setStudioVisible(false) }
    }
    val musicPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (uris.isNotEmpty()) vm.music.addTracks(uris) }
    val safeArea by rememberUpdatedState(engine.settings.safeArea)
    val outputSize = engine.settings.let { if (verticalEdit) minOf(it.outputWidth, it.outputHeight) to maxOf(it.outputWidth, it.outputHeight) else it.outputWidth to it.outputHeight }
    val currentOutput by rememberUpdatedState(outputSize)
    val portraitScene by scenes.portraitScene.collectAsStateWithLifecycle()
    val previewScene by scenes.previewScene.collectAsStateWithLifecycle()
    val stageEditor = remember(scenes) {
        StageEditor(
            onSelect = scenes::select, onMove = scenes::moveBy, onHandle = scenes::dragHandle,
            onDragEnd = scenes::endDrag, guides = { scenes.guides }, safeArea = { safeArea },
            measuring = { scenes.measuring }, output = { currentOutput },
            live = { scenes.dragging }, onToggleLock = scenes::toggleLock,
        )
    }
    // Output Keduanya: menyentuh salah satu panggung memilih tata letak yang diedit.
    val mainEditor = remember(stageEditor) { stageEditor.panel({ !scenes.verticalEdit.value }, { scenes.setVerticalEdit(false) }, { currentOutput }) }
    val portraitEditor = remember(stageEditor) { stageEditor.panel({ scenes.verticalEdit.value }, { scenes.setVerticalEdit(true) }, { currentOutput }) }
    val outputRatio = engine.settings.outputWidth.toFloat() / engine.settings.outputHeight
    val items = scenes.sourceItems(editingScene)
    // Penutup transisi dan putar ulang digambar di atas overlay milik layar, sama seperti di siaran.
    val lensLabel = lens?.let { stringResource(lensName(it.kind)) }
    val cropping by scenes.cropping.collectAsStateWithLifecycle()
    // Status singkat tiap source di daftar.
    val ndiLinks by vm.ndiLinks.collectAsStateWithLifecycle()
    val phoneLinks by vm.phoneLinks.collectAsStateWithLifecycle()
    val decks by vm.deckList.collectAsStateWithLifecycle()
    val deckPlaces by vm.deckPlaces.collectAsStateWithLifecycle()
    val callStates by vm.callStates.collectAsStateWithLifecycle()
    val radioStates by vm.radio.states.collectAsStateWithLifecycle()
    val undoState by scenes.undoState.collectAsStateWithLifecycle()
    val sourceStatus: @Composable (OverlayLayer) -> String? = { l ->
        // Di tata letak 9:16 satu-satunya video adalah gambar Program, apa pun isinya.
        if (verticalEdit && l.type == LayerType.Video) stringResource(R.string.feed_status)
        else when (l.type) {
            LayerType.Video -> when (l.videoSource) {
                SourceKind.Camera -> listOfNotNull(lensLabel, engine.settings.resolution.label, "${engine.settings.fps} fps").joinToString(" · ")
                SourceKind.Usb -> stringResource(if (l.usbSlot in usbReady) R.string.status_ready else R.string.status_not_ready)
                SourceKind.Wifi -> senders.firstOrNull { it.id == l.mediaUri }?.let { senderName(it.config) + " · " + networkStatusText(netStates[it.id]) }
                    ?: stringResource(R.string.net_sender_empty)
                SourceKind.ColorBar -> stringResource(R.string.colorbar_status)
                SourceKind.Media -> stringResource(R.string.sources_media)
                SourceKind.Playlist -> pluralStringResource(R.plurals.playlist_files, l.tracks.size, l.tracks.size)
                SourceKind.Screen -> stringResource(if (screenOn) R.string.status_ready else R.string.screen_need_permission)
                SourceKind.Color -> stringResource(R.string.sources_color)
                SourceKind.Web -> l.mediaUri?.substringAfter("://") ?: stringResource(R.string.web_pick)
                SourceKind.Deck -> decks[l.mediaUri]?.let { "${(deckPlaces[it.id]?.page ?: 0) + 1} / ${it.pages}" } ?: stringResource(R.string.deck_missing)
                SourceKind.Call -> if (!license.allows(ProFeature.Call)) stringResource(R.string.pro_needed) else callStatusText(callStates[l.mediaUri])
                SourceKind.Phone -> if (l.mediaUri == null) stringResource(R.string.phone_pick) else phoneStatusText(phoneLinks[l.mediaUri])
                SourceKind.None -> stringResource(R.string.no_input)
                SourceKind.Ndi -> if (!license.allows(ProFeature.Ndi)) stringResource(R.string.pro_needed) else l.mediaUri?.let { ndiStatusText(it, ndiLinks[it]) } ?: stringResource(R.string.ndi_pick)
                SourceKind.SecondCamera -> secondCameraText(second)
            }
            LayerType.Music -> music.current?.title?.let {
                if (music.playing) stringResource(R.string.music_now, it) else it
            } ?: stringResource(R.string.music_empty_short)
            LayerType.Radio -> radioStates[l.mediaUri].let { st -> st?.title?.ifBlank { null } ?: stringResource(radioStatusText(st?.status)) }
            LayerType.Subtitle -> stringResource(if (subtitleOn) R.string.dock_subtitle_on else R.string.dock_subtitle_off)
            else -> null
        }
    }
    var renamingLayer by remember { mutableStateOf<OverlayLayer?>(null) }
    val onSourceAction: (SourceItem, SourceAction) -> Unit = { item, action ->
        val id = (item as? SourceItem.Layer)?.layer?.id
        when (action) {
            SourceAction.Properties -> sheet = Sheet.Properties(item.key)
            SourceAction.ToggleVisible -> when (item) {
                is SourceItem.Layer -> scenes.toggleVisible(item.layer.id)
            }
            else -> if (id != null) when (action) {
                SourceAction.Rename -> renamingLayer = (item as SourceItem.Layer).layer
                SourceAction.Duplicate -> scenes.duplicate(id)
                SourceAction.Fit -> scenes.fitToScreen(id)
                SourceAction.Stretch -> scenes.stretchToScreen(id)
                SourceAction.Center -> scenes.centerLayer(id)
                SourceAction.Rotate -> scenes.rotate90(id)
                SourceAction.ResetTransform -> scenes.resetTransform(id)
                SourceAction.Crop -> scenes.setCropping(if (cropping == id) null else id)
                SourceAction.ResetCrop -> scenes.resetCrop(id)
                SourceAction.ToTop -> scenes.moveToEdge(id, top = true)
                SourceAction.ToBottom -> scenes.moveToEdge(id, top = false)
                SourceAction.Up -> scenes.moveLayer(id, true)
                SourceAction.Down -> scenes.moveLayer(id, false)
                SourceAction.ToggleLock -> scenes.toggleLock(id)
                SourceAction.MoveToScene -> sheet = Sheet.SendToScene(id, move = true)
                SourceAction.CopyToScene -> sheet = Sheet.SendToScene(id, move = false)
                SourceAction.Delete -> deletingLayer = (item as SourceItem.Layer).layer
                else -> Unit
            }
        }
    }

    var countdown by remember { mutableIntStateOf(0) }
    LaunchedEffect(countdown) {
        if (countdown <= 0) return@LaunchedEffect
        delay(1000)
        if (countdown == 1) {
            countdown = 0
            if (!vm.goLive()) pickDestination = true
        } else if (countdown > 1) {
            countdown--
        }
    }
    val withLocalNetwork = rememberLocalNetworkAccess {
        message = UiMessage(UiText.res(R.string.local_network_denied), UiMessage.Level.Warning)
    }
    val deviceTest: DeviceTestViewModel = hiltViewModel()
    var testing by remember { mutableStateOf<TestNeed?>(null) }
    val startNow: () -> Unit = {
        if (engine.settings.countdown) countdown = 3
        else if (!vm.goLive()) pickDestination = true
    }
    testing?.let { need ->
        DeviceTestSheet(need, deviceTest, forLive = true, onDismiss = { testing = null }) {
            testing = null
            startNow()
        }
    }
    // Kemampuan HP dan internet dites dulu kalau belum diketahui.
    val start: (Boolean) -> Unit = { local ->
        val need = deviceTest.due(local)
        if (need == TestNeed.None) startNow() else testing = need
    }
    val onGoLive: () -> Unit = {
        val target = destinations.selected
        val second = destinations.destinations.firstOrNull { dual && it.id == engine.settings.verticalDestinationId }
        when {
            isLive -> confirmEnd = true
            countdown > 0 -> countdown = 0
            target == null -> pickDestination = true
            (destinations.targets + listOfNotNull(second)).any { isLocalAddress(it.server) } ->
                withLocalNetwork { start((destinations.targets + listOfNotNull(second)).all { isLocalAddress(it.server) }) }
            else -> start(false)
        }
    }
    val stingerPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(vm::setStinger) }

    var tab by rememberSaveable { mutableStateOf(DockTab.Scenes) }
    var collapsed by rememberSaveable { mutableStateOf(false) }
    /** Panggung sebesar mungkin: panel tertutup, kontrol di bawah panggung disembunyikan. */
    var bigStage by rememberSaveable { mutableStateOf(false) }
    val setBigStage: (Boolean) -> Unit = { on ->
        bigStage = on
        collapsed = on
    }
    var multiviewOn by rememberSaveable { mutableStateOf(false) }
    // Multiview hanya untuk Program utama; panggung 9:16 kembali setelah ditutup.
    val multiview = multiviewOn
    val showMultiview: (Boolean) -> Unit = { on ->
        if (on) scenes.setVerticalEdit(false)
        if (on) scenes.select(null)
        multiviewOn = on
        collapsed = on // panel dikecilkan supaya kotaknya besar
        bigStage = false
    }
    val openAi: () -> Unit = { aiOpen = true }
    val setMultiview: (Boolean) -> Unit = showMultiview
    val noSignal by vm.noSignalScenes.collectAsStateWithLifecycle()
    val multiviewHost = remember(vm) {
        MultiviewHost(vm::setMultiview, vm::setMultiviewSlots, vm::attachMultiview, vm::detachMultiview)
    }
    fun usesCamera(s: Scene) = s.layers.any {
        it.type == LayerType.Video && it.visible && it.videoSource == SourceKind.Camera
    }
    // null = kamera HP tidak dipakai, tombolnya disembunyikan.
    val cameraPanel: Boolean? = if (usesCamera(programScene) || usesCamera(previewScene)) cameraPanelOn else null
    val setCameraPanel: (Boolean) -> Unit = {
        cameraPanelOn = it
        // Kontrolnya ada di tempat panel, jadi panelnya harus terbuka.
        if (it) {
            collapsed = false
            bigStage = false
        }
    }

    BackHandler(enabled = cameraPanel == true) { setCameraPanel(false) }

    // Tunggu layar selesai berputar dan setelan dimuat. Kalau tidak, pipeline video menyala lalu
    // dimulai ulang beberapa kali saat Studio baru dibuka (gambar berkedip).
    val wantLandscape = engine.settings.orientation != StreamOrientation.Portrait
    val rotated = (LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE) == wantLandscape
    var stageReady by remember { mutableStateOf(false) }
    LaunchedEffect(rotated, engine.settingsReady) {
        if (stageReady || !engine.settingsReady) return@LaunchedEffect
        // Tablet / layar terbagi bisa menolak rotasi: jangan menunggu selamanya.
        delay(if (rotated) 60 else 900)
        stageReady = true
    }
    LaunchedEffect(scenes) {
        scenes.notice.collect { (text, ok) -> message = UiMessage(UiText.res(text), if (ok) UiMessage.Level.Success else UiMessage.Level.Error) }
    }
    val transitionBar: @Composable (Modifier) -> Unit = { m ->
        val tbar by scenes.tbar.collectAsStateWithLifecycle()
        TransitionBar(
            stringResource(R.string.studio_transition_type, stringResource(transitionName(engine.settings.transition))),
            onTransition = scenes::transition, at = { tbar }, onPull = scenes::pullTbar, onRelease = scenes::releaseTbar, modifier = m,
        )
    }

    // Pilih input video: id = isi / ganti kotak itu, null = tambah kotak baru.
    val useVideo: (String?, SourceKind) -> Unit = { target, k ->
        if (k == SourceKind.Media) {
            mediaTarget = target
            mediaPicker.launch(arrayOf("image/*", "video/*"))
        } else if (k == SourceKind.Playlist) {
            playlistTarget = target
            playlistPicker.launch(MEDIA_TYPES)
        } else if (k == SourceKind.Deck) {
            pickDeck(target)
        } else {
            if (target == null) scenes.addVideoLayer(k) else scenes.setLayerSource(target, k)
            if (k == SourceKind.Screen && !screenOn) vm.requestScreen()
            // Dipasang lagi setelah pernah ditolak HP: dicoba dari awal.
            if (k == SourceKind.SecondCamera && second == SecondStatus.Refused) vm.secondCamera.retry()
            // Masih perlu diisi pengguna (pengirim NDI / Wi-Fi, alamat web): langsung buka propertinya.
            if (k == SourceKind.Ndi || k == SourceKind.Wifi || k == SourceKind.Web || k == SourceKind.Phone || k == SourceKind.Call) (target ?: scenes.selected.value)?.let { openProps = it }
        }
    }
    val pickVideo: (String?, SourceKind) -> Unit = { target, k ->
        proFeatureOf(k)?.let { license.need(it) { useVideo(target, k) } } ?: useVideo(target, k)
    }
    val onAddInput: (String?) -> Unit = { target -> sheet = if (target == null) Sheet.AddOverlay else Sheet.PickInput(target) }

    // ------------------------------------------------------------ Panel
    val plan by license.state.collectAsStateWithLifecycle()
    val watermark = remember(plan.marked, engine.settings.watermark) { if (plan.marked) Watermark(appContext, engine.settings.watermark) else null }
    val stage: @Composable (Modifier, Boolean) -> Unit = { m, landscape ->
        CompositionLocalProvider(LocalWatermark provides watermark) { Box(m) {
          if (!stageReady) {
            Box(Modifier.fillMaxSize().background(YukColors.Black))
          } else if (multiview) {
            MultiviewStage(
                studioMode = studioMode,
                outputRatio = outputRatio,
                scenes = doc.scenes,
                programScene = programScene,
                previewScene = previewScene,
                noSignal = noSignal,
                renderer = scenes.renderer,
                editor = stageEditor,
                liveStartedAt = liveStartedAt,
                isLive = isLive,
                feed = vm.programFeed,
                hideOverlay = engine.covered,
                host = multiviewHost,
                onSelectScene = scenes::selectScene,
                onAttach = vm::attachPreview,
                onDetach = vm::detachPreview,
                onAttachPvw = vm::attachPvw,
                onDetachPvw = vm::detachPvw,
                onFocus = { v, x, y -> vm.focusAt(v.view, x, y) },
                onZoom = vm::zoomBy,
                onTransition = scenes::transition,
                transitionBar = transitionBar,
                readMaster = vm::readMaster,
                modifier = Modifier.fillMaxSize(),
            )
          } else {
            val main: @Composable (Modifier) -> Unit = { m ->
                StudioStage(
                    studioMode = studioMode,
                    outputRatio = outputRatio,
                    programScene = programScene,
                    previewScene = if (verticalEdit) previewScene else editingScene,
                    selectedKey = selectedKey.takeIf { !verticalEdit },
                    croppingId = cropping.takeIf { !verticalEdit },
                    renderer = scenes.renderer,
                    editor = if (dual) mainEditor else stageEditor,
                    liveStartedAt = liveStartedAt,
                    isLive = isLive,
                    onAttach = vm::attachPreview,
                    onDetach = vm::detachPreview,
                    onAttachPvw = vm::attachPvw,
                    onDetachPvw = vm::detachPvw,
                    onFocus = { v, x, y -> vm.focusAt(v.view, x, y) },
                    onZoom = vm::zoomBy,
                    transitionBar = transitionBar,
                    modifier = m,
                    onAddInput = { target ->
                        scenes.setVerticalEdit(false)
                        onAddInput(target)
                    },
                    hideOverlay = engine.covered,
                    feed = vm.programFeed,
                    meter = { vertical, mm -> MasterMeter(vm::readMaster, vertical, mm) },
                    editing = if (dual) !verticalEdit else null,
                )
            }
            if (!dual) main(Modifier.fillMaxSize())
            else DualLayout(Modifier.fillMaxSize(), main) { m ->
                PreviewPanel(
                    9f / 16f, portraitScene, selectedKey.takeIf { verticalEdit }, cropping.takeIf { verticalEdit }, scenes.renderer, portraitEditor, liveStartedAt,
                    onAttachPvw = vm::attachPortrait, onDetachPvw = vm::detachPortrait, modifier = m, editing = verticalEdit,
                )
            }
          }
            Banners(vm, engine.settings, engine.relays, engine.mainName, engine.phase, engine.problem, engine.online, isLive, engine.throttled, message, { message = null },
                Modifier.align(Alignment.TopCenter).padding(Dimens.S1))
            if (prompter.visible) {
                TeleprompterPanel(
                    prompter, vm::updatePrompter, onEdit = { editingScript = true },
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.5f),
                )
            }
        } }
    }
    val scenesPanel: @Composable (Modifier) -> Unit = { m ->
        ScenesPanel(
            doc = doc, editingSceneId = editingScene.id, studioMode = studioMode, isLive = isLive,
            onSelect = scenes::selectScene, onAdd = scenes::addScene, onDuplicate = scenes::duplicateScene, onRename = { renaming = it },
            onDelete = { id -> deletingScene = doc.scenes.firstOrNull { it.id == id } }, onMove = scenes::moveScene, modifier = m,
        )
    }
    @Composable
    fun SourceList(m: Modifier, title: String, list: List<SourceItem>, onAdd: (() -> Unit)?) {
            SourcesPanel(
                title = title, items = list, selectedKey = selectedKey, status = sourceStatus, croppingId = cropping,
                onSelect = scenes::select,
                onAdd = onAdd,
                onAction = onSourceAction,
                onToggleVisible = { item -> onSourceAction(item, SourceAction.ToggleVisible) },
                onToggleLock = scenes::toggleLock,
                modifier = m,
            )
    }
    // Tab SCENE: daftar scene saja.
    val scenePanel: @Composable (Modifier) -> Unit = { m -> scenesPanel(m) }
    // Tab OVERLAY (= Sources di OBS): subtitle & layer di atas, sumber video paling bawah.
    val overlayPanel: @Composable (Modifier) -> Unit = { m ->
        SourceList(m, if (verticalEdit) stringResource(R.string.dock_overlay_portrait) else stringResource(R.string.dock_overlay, editingScene.name), items) { sheet = Sheet.AddOverlay }
    }
    val audioPanel: @Composable (Modifier) -> Unit = { m ->
        val mixer by vm.mixerState.collectAsStateWithLifecycle()
        AudioPanel(
            mixer, vm::level, vm::setMasterMuted, vm::setChannelMuted, vm::setGain,
            onSelectMic = vm::selectMic, onRefreshMics = vm::refreshMics,
            onNoiseMode = vm::setNoiseMode, noiseAiAvailable = vm.noiseAiAvailable, onLimiter = vm::setLimiter,
            sounds = sounds,
            onPlaySound = vm.soundBoard::play,
            onRemoveSound = vm.soundBoard::remove,
            onAddSound = { soundPicker.launch(arrayOf("audio/*")) },
            onPan = vm::setPan,
            onCompressor = vm::setCompressor,
            onCompThreshold = vm::setCompThreshold,
            onCompRatio = vm::setCompRatio,
            onDelay = vm::setDelay,
            onEq = vm::setEq,
            onReverb = vm::setReverb,
            onMonitor = { on -> if (!vm.setMonitor(on)) message = UiMessage(UiText.res(R.string.audio_monitor_no_headset), UiMessage.Level.Warning) },
            modifier = m,
        )
    }
    val controlsPanel: @Composable (Modifier) -> Unit = { m ->
        ControlsPanel(
            engine = engine, destinations = destinations, studioMode = studioMode,
            onStudioMode = scenes::setStudioMode,
            onSelectDestination = vm::pickDestination,
            onMulti = vm::setMulti,
            onManageDestinations = onOpenDestinations,
            onUpdateSettings = vm::updateSettings,
            onBitrate = vm::setLiveBitrate,
            onOpenSubtitle = onOpenSubtitle, onOpenSettings = onOpenSettings,
            onPickStinger = { stingerPicker.launch(arrayOf("video/*")) },
            prompterOn = prompter.visible,
            onPrompter = { on -> if (on && prompter.script.isBlank()) editingScript = true else vm.updatePrompter { it.copy(visible = on) } },
            onEditPrompter = { editingScript = true },
            remote = remoteState,
            onRemote = { on -> if (on) withLocalNetwork { vm.setRemote(true) } else vm.setRemote(false) },
            online = { RemoteOnlineSection(vm) },
            scenes = doc.scenes,
            // Papan dengan nama tim yang sama berubah bersamaan, jadi cukup ditampilkan sekali.
            scoreboards = (editingScene.layers + programScene.layers + doc.scenes.flatMap { it.layers })
                .filter { it.type == LayerType.Scoreboard }.distinctBy { it.id }
                .distinctBy { it.text to it.subText },
            onScore = scenes::changeScore,
            onSaveProject = projectFiles.save,
            onOpenProject = projectFiles.open,
            automation = { AutomationSection(vm, engine.settings, doc.scenes, onOpenAi = openAi) },
            modifier = m,
        )
    }
    val tabLabels = mapOf(
        DockTab.Scenes to stringResource(R.string.dock_tab_scenes),
        DockTab.Overlay to stringResource(R.string.dock_tab_overlay),
        DockTab.Audio to stringResource(R.string.dock_tab_audio),
        DockTab.Controls to stringResource(R.string.dock_tab_controls),
    )
    val dockContent: @Composable (Modifier) -> Unit = { m ->
        if (cameraPanel == true) CameraPanel(vm, onClose = { cameraPanelOn = false }, modifier = m)
        else when (tab) {
            DockTab.Scenes -> scenePanel(m)
            DockTab.Overlay -> overlayPanel(m)
            DockTab.Audio -> audioPanel(m)
            DockTab.Controls -> controlsPanel(m)
        }
    }
    val setCollapsed: (Boolean) -> Unit = {
        collapsed = it
        if (!it) bigStage = false
    }
    val pickTab: (DockTab) -> Unit = {
        tab = it
        cameraPanelOn = false
        collapsed = false
        bigStage = false
    }

    val statusBar: @Composable () -> Unit = {
        val stats by vm.stats.collectAsStateWithLifecycle()
        val elapsed by vm.elapsedMillis.collectAsStateWithLifecycle()
        val perf by vm.perf.collectAsStateWithLifecycle()
        StudioStatusBar(
            engine, stats, elapsed, onExit, markers.size, vm::addMarker, vm::saveReplay, multiview, setMultiview, cameraPanel, setCameraPanel,
            undoState, scenes::undo, scenes::redo, vm::playReplay, aiOn, openAi, perf, bigStage, setBigStage,
        )
    }
    val toolRail: @Composable () -> Unit = {
        val stats by vm.stats.collectAsStateWithLifecycle()
        val elapsed by vm.elapsedMillis.collectAsStateWithLifecycle()
        val perf by vm.perf.collectAsStateWithLifecycle()
        ToolRail(
            engine, stats, perf, elapsed, onExit, multiview, setMultiview, cameraPanel, setCameraPanel, aiOn, openAi,
            bigStage, setBigStage, undoState, scenes::undo, scenes::redo,
        )
    }
    var confirmRecordEnd by remember { mutableStateOf(false) }
    val onRecord = { if (engine.recording) confirmRecordEnd = true else vm.toggleRecording() }
    val footer: @Composable () -> Unit = {
        val recordElapsed by vm.recordElapsed.collectAsStateWithLifecycle()
        StudioFooter(engine, recordElapsed, onRecord, onGoLive)
    }
    val chips: @Composable (Modifier) -> Unit = { m ->
        SceneChips(
            scenes = doc.scenes, programId = programScene.id, editingId = editingScene.id,
            studioMode = studioMode, isLive = isLive, onSelect = scenes::selectScene, modifier = m,
        )
    }

    // ------------------------------------------------------------ Tata letak
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(YukColors.Black)
            // Bar sistem tetap terlihat; isi Studio tidak masuk ke bawahnya atau ke lubang kamera.
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
    ) {
        val landscape = maxWidth > maxHeight
        // Yang sedang tayang selalu ada di bar ini, juga di Studio Mode dan saat mengedit tata letak 9:16.
        val media = rememberMediaInputs(programScene.layers, if (multiview) emptyList() else editingScene.layers, vm)
        val mediaBar: @Composable (Modifier) -> Unit = { m ->
            MediaBar(
                media, selectedKey, vm, onAir = programScene.layers.map { it.id }.toSet(),
                onOpen = { if (editingScene.layers.any { l -> l.id == it.id }) sheet = Sheet.Properties(it.id) },
                onWebControl = { webControl = it.id }, onShareCall = { if (editingScene.layers.any { l -> l.id == it.id }) sheet = Sheet.Properties(it.id) },
                modifier = m,
            )
        }
        // Ganti scene sekali tap, tanpa membuka tab Scene.
        val showChips = !multiview && doc.scenes.size > 1
        val shownTab = if (cameraPanel == true || collapsed) null else tab
        if (landscape) {
            SideStudio(
                collapsed, setCollapsed,
                left = { m ->
                    Row(m) {
                      toolRail()
                      Column(Modifier.weight(1f).fillMaxHeight()) {
                        stage(Modifier.weight(1f).fillMaxWidth(), true)
                        // Panggung diperbesar: hanya kontrol media yang tetap ada, karena videonya bisa saja sedang tayang.
                        if (!bigStage || media.isNotEmpty()) StageBar(
                            chips = if (showChips && !bigStage) chips else null, media = media,
                            actions = if (bigStage || (!engine.isActive && !engine.recording)) null else LiveActions(
                                markers.size, vm::addMarker, engine.settings.replaySeconds, vm::saveReplay, engine.replaying, vm::playReplay,
                            ),
                            mediaBar = mediaBar,
                        )
                      }
                    }
                },
                rail = { m ->
                    DockRail(engine, tabLabels, onExpand = pickTab, onRecord = onRecord, onGoLive = onGoLive, modifier = m)
                },
                dock = { control, m ->
                    Column(m) {
                        DockTabs(
                            shownTab, pickTab, tabLabels, control,
                            growIcon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft, shrinkIcon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        )
                        dockContent(Modifier.weight(1f).fillMaxWidth())
                        footer()
                    }
                },
            )
        } else {
            StackedStudio(
                collapsed, setCollapsed,
                status = statusBar,
                stage = { m -> stage(m, false) },
                under = {
                    if (media.isNotEmpty()) mediaBar(Modifier.fillMaxWidth())
                    if (showChips && !bigStage) chips(Modifier.fillMaxWidth())
                },
                tabs = { control ->
                    Column {
                        DockTabs(shownTab, pickTab, tabLabels, control, growIcon = Icons.Outlined.KeyboardArrowUp, shrinkIcon = Icons.Outlined.KeyboardArrowDown)
                    }
                },
                content = dockContent,
                footer = footer,
            )
        }
        if (countdown > 0) {
            // Hitung mundur sebelum tayang; tap untuk batal.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(YukColors.Overlay)
                    .clickable { countdown = 0 },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$countdown", style = YukType.Display.copy(fontSize = 120.sp, lineHeight = 130.sp), color = YukColors.TextPrimary)
                    Text(stringResource(R.string.countdown_cancel), style = YukType.Body, color = YukColors.TextSecondary)
                }
            }
        }
    }

    // Dibuka setelah sheet "tambah" menutup, supaya tidak ikut tertutup.
    LaunchedEffect(openProps, sheet) {
        val id = openProps ?: return@LaunchedEffect
        if (sheet == null) {
            openProps = null
            sheet = Sheet.Properties(id)
        }
    }

    // ------------------------------------------------------------ Sheet & dialog
    when (val sh = sheet) {
        Sheet.AddOverlay -> AddSourceSheet(
            usedVideo = scenes::hasVideo,
            onAddVideo = { k -> pickVideo(null, k) },
            onAddLayer = { t ->
                scenes.addLayer(t)
                // Layer ini kosong sebelum diisi, jadi langsung buka propertinya.
                if (t in listOf(LayerType.Image, LayerType.Slideshow,
                        LayerType.QrCode, LayerType.Scoreboard, LayerType.Shape)
                ) scenes.selected.value?.let { openProps = it }
            },
            scenes = scenes,
            onDismiss = { sheet = null },
            showVideo = !verticalEdit,
            usedLayer = scenes::hasLayer,
            outputRatio = outputRatio,
            onSplit = scenes::applySplit,
            onAddRadio = { pickRadio(null) },
        )
        is Sheet.SendToScene -> {
            val layer = editingScene.layers.firstOrNull { it.id == sh.layerId }
            if (layer == null) LaunchedEffect(sh.layerId) { sheet = null }
            else SendToSceneSheet(layer, sh.move, scenes, onDismiss = { sheet = null }) { target ->
                val name = scenes.sendToScene(sh.layerId, target, sh.move)
                sheet = null
                if (name != null) {
                    message = UiMessage(UiText.res(if (sh.move) R.string.sent_moved else R.string.sent_copied, layer.name, name), UiMessage.Level.Success)
                }
            }
        }
        is Sheet.PickInput -> StudioSheet(stringResource(R.string.add_input), onDismiss = { sheet = null }) {
            VideoInputList(scenes::hasVideo) { k ->
                sheet = null
                pickVideo(sh.layerId, k)
            }
        }
        is Sheet.Properties -> {
            val item = items.firstOrNull { it.key == sh.key }
            if (item == null) {
                LaunchedEffect(sh.key) { sheet = null }
            } else {
                val title = when (item) {
                    is SourceItem.Layer -> stringResource(R.string.overlay_section_properties, item.layer.name)
                }
                val layer = (item as SourceItem.Layer).layer
                val preview: (@Composable (Modifier) -> Unit)? = if (!layer.type.hasPreview) null else { m ->
                    LayerPreview(layer, if (verticalEdit) 9f / 16f else outputRatio, scenes.renderer, m)
                }
                StudioSheet(title, onDismiss = { sheet = null }, preview = preview) {
                    LayerSheet(
                        layer = layer, verticalFeed = verticalEdit, scenes = scenes, vm = vm,
                        actions = LayerSheetActions(
                            onPickInput = { sheet = Sheet.PickInput(layer.id) },
                            onSendToScene = { move -> sheet = Sheet.SendToScene(layer.id, move) },
                            onPickMedia = {
                                mediaTarget = layer.id
                                mediaPicker.launch(arrayOf("image/*", "video/*"))
                            },
                            onPickDeck = { pickDeck(layer.id) },
                            onWebControl = {
                                sheet = null
                                webControl = layer.id
                            },
                            onPickMusic = { musicPicker.launch(arrayOf("audio/*")) },
                            onPickRadio = {
                                sheet = null
                                pickRadio(layer.id)
                            },
                            onOpenCameraPanel = {
                                sheet = null
                                setCameraPanel(true)
                            },
                            onOpenSubtitle = {
                                sheet = null
                                onOpenSubtitle()
                            },
                            onDelete = { deletingLayer = layer },
                        ),
                    )
                }
            }
        }
        null -> Unit
    }

    if (radioOpen) StudioSheet(stringResource(R.string.layer_radio), onDismiss = { radioOpen = false }) {
        RadioPicker(radioTarget?.let { id -> editingScene.layers.firstOrNull { it.id == id }?.mediaUri }) { station ->
            radioOpen = false
            scenes.setRadio(radioTarget, station)
        }
    }

    webControl?.let { id ->
        val layer = (editingScene.layers + programScene.layers).firstOrNull { it.id == id }
        if (layer == null) LaunchedEffect(id) { webControl = null } else WebControlDialog(layer, vm) { webControl = null }
    }

    engine.youtubeRefused?.let { odd ->
        val links = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = vm::dismissYoutubeRefused,
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.refused_title), style = YukType.Title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    Text(stringResource(R.string.refused_intro), style = YukType.Body, color = YukColors.TextPrimary)
                    if (odd) Text(stringResource(R.string.destinations_key_odd), style = YukType.Body, color = YukColors.Warning)
                    Text(stringResource(R.string.refused_key), style = YukType.Body, color = YukColors.TextSecondary)
                    Text(stringResource(R.string.refused_channel), style = YukType.Body, color = YukColors.TextSecondary)
                    PillButton(
                        stringResource(R.string.youtube_enable_live), onClick = { runCatching { links.openUri("https://www.youtube.com/features") } },
                        variant = PillVariant.Secondary, height = 40.dp,
                    )
                }
            },
            confirmButton = {
                PillButton(stringResource(R.string.refused_edit), onClick = {
                    vm.dismissYoutubeRefused()
                    onOpenDestinations()
                }, height = 40.dp)
            },
            dismissButton = { PillButton(stringResource(R.string.action_close), onClick = vm::dismissYoutubeRefused, variant = PillVariant.Secondary, height = 40.dp) },
        )
    }

    val session by vm.lastSession.collectAsStateWithLifecycle()
    session?.let { sum ->
        AlertDialog(
            onDismissRequest = vm::dismissSession,
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.session_title), style = YukType.Title) },
            text = { SessionSummaryView(sum) },
            confirmButton = {
                PillButton(stringResource(R.string.action_close), onClick = vm::dismissSession, height = 40.dp)
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (sum.markers.isNotEmpty()) {
                        val clipboard = LocalClipboardManager.current
                        PillButton(stringResource(R.string.marker_copy), onClick = {
                            clipboard.setText(AnnotatedString(sum.markers.joinToString("\n")))
                        }, variant = PillVariant.Secondary, height = 40.dp)
                    }
                    // Judul, klip, dan simpan transkrip ada di satu tempat; bisa dibuka lagi dari Pengaturan.
                    if (sum.hasTranscript) PillButton(stringResource(R.string.session_transcript), onClick = {
                        vm.dismissSession()
                        aiSession = sum.startedAt
                    }, variant = PillVariant.Secondary, height = 40.dp)
                }
            },
        )
    }

    if (aiOpen) {
        StudioSheet(stringResource(R.string.ai_title), onDismiss = { aiOpen = false }) {
            val mixer by vm.mixerState.collectAsStateWithLifecycle()
            AiStudioContent(
                ai, ratio = if (verticalEdit) 9f / 16f else outputRatio, sceneName = editingScene.name, current = editingScene.layers,
                onAdd = { layers ->
                    scenes.addLayers(layers)
                    aiOpen = false
                },
                mode = { AiModeSection(vm, scenes, engine.settings, doc.scenes, editingScene, mixer) },
            )
        }
    }
    aiSession?.let { startedAt ->
        StudioSheet(stringResource(R.string.ai_session_title), onDismiss = { aiSession = null }) {
            SessionContent(startedAt, ai)
        }
    }

    val recordMarkers by vm.recordMarkers.collectAsStateWithLifecycle()
    if (recordMarkers.isNotEmpty() && session == null) {
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = vm::dismissRecordMarkers,
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.record_markers_title), style = YukType.Title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    recordMarkers.take(12).forEach { Text(it, style = YukType.Mono, color = YukColors.TextPrimary) }
                    if (recordMarkers.size > 12) {
                        Text(stringResource(R.string.record_markers_more, recordMarkers.size - 12), style = YukType.BodySmall, color = YukColors.TextSecondary)
                    }
                }
            },
            confirmButton = {
                PillButton(stringResource(R.string.marker_copy), onClick = {
                    clipboard.setText(AnnotatedString(recordMarkers.joinToString("\n")))
                    vm.dismissRecordMarkers()
                }, height = 40.dp)
            },
            dismissButton = {
                PillButton(stringResource(R.string.action_close), onClick = vm::dismissRecordMarkers, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    }

    if (editingScript) {
        var script by remember { mutableStateOf(prompter.script) }
        StudioSheet(stringResource(R.string.prompter_edit), { editingScript = false }) {
            YukTextField(script, { script = it }, label = stringResource(R.string.prompter_script), singleLine = false, minLines = 8)
            Spacer(Modifier.height(Dimens.S1))
            LabeledSlider(stringResource(R.string.prompter_font), "${prompter.fontSp.toInt()} sp", prompter.fontSp,
                { v -> vm.updatePrompter { it.copy(fontSp = v) } }, valueRange = 16f..48f)
            Spacer(Modifier.height(Dimens.S1))
            PillButton(stringResource(R.string.action_save), onClick = {
                vm.updatePrompter { it.copy(script = script, visible = true) }
                editingScript = false
            }, modifier = Modifier.fillMaxWidth())
        }
    }

    renamingLayer?.let { layer ->
        var name by remember(layer.id) { mutableStateOf(layer.name) }
        AlertDialog(
            onDismissRequest = { renamingLayer = null },
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.action_rename), style = YukType.Title) },
            text = { YukTextField(name, { name = it.take(32) }) },
            confirmButton = {
                PillButton(stringResource(R.string.action_save), onClick = {
                    scenes.update(layer.id) { it.copy(name = name.ifBlank { it.name }) }
                    renamingLayer = null
                }, height = 40.dp)
            },
            dismissButton = {
                PillButton(stringResource(R.string.action_cancel), onClick = { renamingLayer = null }, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    }

    renaming?.let { scene ->
        var name by remember(scene.id) { mutableStateOf(scene.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.action_rename), style = YukType.Title) },
            text = { YukTextField(name, { name = it.take(24) }) },
            confirmButton = {
                PillButton(stringResource(R.string.action_save), onClick = {
                    scenes.renameScene(scene.id, name)
                    renaming = null
                }, height = 40.dp)
            },
            dismissButton = {
                PillButton(stringResource(R.string.action_cancel), onClick = { renaming = null }, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    }

    deletingLayer?.let { layer ->
        ConfirmDeleteDialog(
            stringResource(R.string.delete_input_title, layer.name), stringResource(R.string.delete_input_body),
            onConfirm = {
                if (cropping == layer.id) scenes.setCropping(null)
                scenes.deleteLayer(layer.id)
            },
            onDismiss = { deletingLayer = null },
        )
    }

    deletingScene?.let { scene ->
        val onAir = isLive && scene.id == programScene.id
        ConfirmDeleteDialog(
            stringResource(R.string.delete_scene_title, scene.name),
            stringResource(if (onAir) R.string.delete_scene_live_body else R.string.delete_scene_body),
            onConfirm = { scenes.deleteScene(scene.id) },
            onDismiss = { deletingScene = null },
        )
    }

    // Rekamannya sudah berhenti dari tempat lain (remote, suara): tidak ada lagi yang perlu ditanyakan.
    if (confirmRecordEnd && engine.recording) {
        val recorded by vm.recordElapsed.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { confirmRecordEnd = false },
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.end_record_title), style = YukType.Title) },
            text = { Text(stringResource(R.string.end_record_body, formatDuration(recorded)), style = YukType.Body, color = YukColors.TextSecondary) },
            confirmButton = {
                PillButton(stringResource(R.string.action_end_live), onClick = {
                    confirmRecordEnd = false
                    if (engine.recording) vm.toggleRecording()
                }, height = 40.dp)
            },
            dismissButton = {
                PillButton(stringResource(R.string.end_record_keep), onClick = { confirmRecordEnd = false }, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    } else if (confirmRecordEnd) LaunchedEffect(Unit) { confirmRecordEnd = false }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.end_live_title), style = YukType.Title) },
            text = { Text(stringResource(R.string.end_live_body), style = YukType.Body, color = YukColors.TextSecondary) },
            confirmButton = {
                PillButton(stringResource(R.string.action_end_live), onClick = {
                    confirmEnd = false
                    vm.endLive()
                }, height = 40.dp)
            },
            dismissButton = {
                PillButton(stringResource(R.string.action_cancel), onClick = { confirmEnd = false }, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    }

    if (pickDestination) {
        AlertDialog(
            onDismissRequest = { pickDestination = false },
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.studio_pick_destination), style = YukType.Title) },
            text = {
                Column {
                    if (destinations.destinations.isEmpty()) {
                        Text(stringResource(R.string.home_destinations_empty_body), style = YukType.Body, color = YukColors.TextSecondary)
                    }
                    destinations.destinations.forEachIndexed { i, d ->
                        if (i > 0) HairlineDivider()
                        ListRow(title = d.name, subtitle = d.platform.displayName, showChevron = true, onClick = {
                            pickDestination = false
                            if (isLocalAddress(d.server)) withLocalNetwork { vm.selectDestination(d.id) { start(true) } }
                            else vm.selectDestination(d.id) { start(false) }
                        })
                    }
                }
            },
            confirmButton = {
                PillButton(stringResource(R.string.home_destinations_add), onClick = {
                    pickDestination = false
                    onOpenDestinations()
                }, height = 40.dp)
            },
            dismissButton = {
                PillButton(stringResource(R.string.action_cancel), onClick = { pickDestination = false }, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    }
}

private val DECK_TYPES = arrayOf(
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
    "application/vnd.ms-powerpoint", "application/pdf",
)

@Composable
private fun Banners(
    vm: StudioViewModel,
    settings: StreamSettings,
    relays: List<RelayState>,
    mainName: String,
    phase: StreamPhase,
    problem: String?,
    online: Boolean,
    isLive: Boolean,
    throttled: Boolean,
    message: UiMessage?,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val weak = stats.weak
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        val lost = settings.shows(Warn.LostNet)
        if (lost && phase is StreamPhase.Reconnecting) {
            StatusBanner(
                if (phase.waitingNetwork) stringResource(R.string.studio_waiting_network)
                else if (relays.any { it.status == RelayStatus.Live }) stringResource(R.string.multi_retrying, mainName)
                else stringResource(R.string.studio_reconnecting, phase.secondsLeft, phase.attempt),
                YukColors.Warning,
            )
            if (!phase.waitingNetwork) problem?.let { StatusBanner(it, YukColors.Warning) }
        }
        if (online && settings.shows(Warn.Platform)) relays.filter { it.status == RelayStatus.Retrying }.forEach {
            StatusBanner(stringResource(R.string.multi_retrying, it.name), YukColors.Warning)
        }
        if (lost && !online && isLive) StatusBanner(stringResource(R.string.msg_network_lost), YukColors.Warning)
        if (weak && settings.shows(Warn.SlowNet) && isLive && phase is StreamPhase.Live && online) StatusBanner(stringResource(R.string.studio_weak_connection), YukColors.Warning)
        if (throttled && settings.shows(Warn.Heat)) StatusBanner(stringResource(R.string.studio_throttled), YukColors.Warning)
        AnimatedVisibility(message != null, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            message?.let { m ->
                StatusBanner(
                    text = m.text.asString(),
                    color = when (m.level) {
                        UiMessage.Level.Error -> YukColors.Live
                        UiMessage.Level.Warning -> YukColors.Warning
                        UiMessage.Level.Success -> YukColors.Success
                        UiMessage.Level.Info -> YukColors.TextSecondary
                    },
                    onClick = onDismissMessage,
                )
            }
        }
    }
}

@Composable
fun SessionSummaryView(sum: SessionSummary) {
    val rows = listOf(
        stringResource(R.string.session_duration) to formatDuration(sum.durationMs),
        stringResource(R.string.session_destination) to sum.destination,
        stringResource(R.string.session_avg) to stringResource(R.string.studio_bitrate_value, sum.avgKbps),
        stringResource(R.string.session_min) to stringResource(R.string.studio_bitrate_value, sum.minKbps),
        stringResource(R.string.session_reconnects) to "${sum.reconnects}",
        stringResource(R.string.session_dropped) to "${sum.droppedFrames}",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth()) {
                Text(k, style = YukType.Body, color = YukColors.TextSecondary, modifier = Modifier.weight(1f))
                Text(v, style = YukType.Body, color = YukColors.TextPrimary)
            }
        }
        if (sum.recorded) Text(stringResource(R.string.session_recording), style = YukType.BodySmall, color = YukColors.TextSecondary)
        if (sum.markers.isNotEmpty()) {
            Text(stringResource(R.string.marker_list), style = YukType.LabelSmall, color = YukColors.TextSecondary)
            sum.markers.take(12).forEach { Text(it, style = YukType.Mono, color = YukColors.TextPrimary) }
        }
    }
}
