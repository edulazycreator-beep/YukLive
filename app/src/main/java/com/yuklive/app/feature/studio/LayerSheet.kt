package com.yuklive.app.feature.studio

import com.yuklive.app.feature.license.proLabel
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.overlay.isSound
import com.yuklive.app.ui.components.rememberFitGroup
import com.yuklive.app.ui.components.FitGroup
import com.yuklive.app.overlay.OverlayImages
import androidx.compose.material.icons.outlined.LockOpen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.ClockMode
import com.yuklive.app.overlay.LayerAnim
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.PropTab
import com.yuklive.app.overlay.bgAlpha
import com.yuklive.app.overlay.canFrame
import com.yuklive.app.overlay.canSeePeople
import com.yuklive.app.overlay.isBox
import com.yuklive.app.overlay.isPattern
import com.yuklive.app.overlay.propTabs
import com.yuklive.app.overlay.withBgAlpha
import com.yuklive.app.overlay.withBgColor
import com.yuklive.app.overlay.withoutFilters
import com.yuklive.app.stream.gl.Cutout
import com.yuklive.app.stream.gl.LutPreset
import com.yuklive.app.ui.components.ColorSwatches
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.UvcStatus
import java.util.Locale
import kotlin.math.roundToInt

private typealias Edit = ((OverlayLayer) -> OverlayLayer) -> Unit

/** Aksi di properti yang butuh pemilih file, layar lain, atau dialog milik Studio. */
class LayerSheetActions(
    /** Isi kotak yang masih kosong. */
    val onPickInput: () -> Unit,
    /** Pindahkan (true) atau salin (false) ke scene lain. */
    val onSendToScene: (Boolean) -> Unit,
    val onPickMedia: () -> Unit,
    val onPickDeck: () -> Unit,
    val onWebControl: () -> Unit,
    val onPickMusic: () -> Unit,
    val onPickRadio: () -> Unit,
    val onOpenCameraPanel: () -> Unit,
    val onOpenSubtitle: () -> Unit,
    val onDelete: () -> Unit,
)

/**
 * Properti satu layer, dibagi menjadi Input, Posisi, Tampilan, dan Audio. Bagian yang tidak ada gunanya
 * untuk jenis layer itu tidak ditampilkan.
 * @param verticalFeed layer Video di tata letak 9:16 (gambar Program).
 */
@Composable
fun LayerSheet(layer: OverlayLayer, verticalFeed: Boolean, scenes: SceneEditorViewModel, vm: StudioViewModel, actions: LayerSheetActions) {
    val video = layer.type == LayerType.Video
    // Kalau pemutarnya sudah jalan, filenya pasti video walau jenisnya tidak bisa dibaca dari namanya.
    val videoFile = remember(layer.videoSource, layer.mediaUri) { video && layer.videoSource == SourceKind.Media && (vm.isVideoFile(layer.mediaUri) || vm.mediaStatus(layer.id) != null) }
    val tabs = layer.propTabs(verticalFeed && video, videoFile)
    var picked by rememberSaveable(layer.id) { mutableStateOf(PropTab.Input) }
    val tab = if (picked in tabs) picked else tabs.first()
    val upd: Edit = { t -> scenes.update(layer.id, t) }

    if (layer.locked) {
        LockedContent(layer, videoFile, upd, scenes, vm, actions)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        ScrollPills(tabs.map { stringResource(tabName(it)) }, tabs.indexOf(tab), { picked = tabs[it] })
        Spacer(Modifier.height(4.dp))
        when (tab) {
            PropTab.Input -> if (video) VideoInputTab(layer, videoFile, upd, scenes, vm, actions) else LayerInputTab(layer, upd, scenes, vm, actions)
            PropTab.Position -> PositionTab(layer, verticalFeed, upd, scenes, vm)
            PropTab.Look -> if (video) VideoLookTab(layer, verticalFeed, upd, scenes) else LayerLookTab(layer, upd, scenes)
            PropTab.Audio -> AudioTab(layer, vm)
        }
        Spacer(Modifier.height(Dimens.S1))
        val fit = rememberFitGroup()
        SceneButtons(actions, move = !(verticalFeed && video), fit)
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            // Subtitle & Musik cukup satu: isinya sama di semua layer.
            if (layer.type != LayerType.Subtitle && !layer.type.isSound) {
                PillButton(stringResource(R.string.action_duplicate), onClick = { scenes.duplicate(layer.id) },
                    variant = PillVariant.Secondary, modifier = Modifier.weight(1f), fit = fit)
            }
            PillButton(stringResource(R.string.action_delete), onClick = actions.onDelete,
                variant = PillVariant.Secondary, modifier = Modifier.weight(1f), fit = fit)
        }
    }
}

@Composable
private fun SceneButtons(actions: LayerSheetActions, move: Boolean, fit: FitGroup? = null) = Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
    if (move) PillButton(stringResource(R.string.move_to_scene), onClick = { actions.onSendToScene(true) },
        variant = PillVariant.Secondary, modifier = Modifier.weight(1f), fit = fit)
    PillButton(stringResource(R.string.copy_to_scene), onClick = { actions.onSendToScene(false) },
        variant = PillVariant.Secondary, modifier = Modifier.weight(1f), fit = fit)
}

/** Layer terkunci: hanya tombol yang dipakai selama siaran, tidak ada yang bisa mengubah tampilannya. */
@Composable
private fun LockedContent(
    layer: OverlayLayer, videoFile: Boolean, upd: Edit, scenes: SceneEditorViewModel, vm: StudioViewModel, actions: LayerSheetActions,
) = Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
    StatusBanner(stringResource(R.string.prop_locked), YukColors.AccentSoft)
    PillButton(stringResource(R.string.dock_unlock), onClick = { scenes.toggleLock(layer.id) }, icon = Icons.Outlined.LockOpen, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    when {
        layer.type == LayerType.Scoreboard -> RowGroup { QuickScore(layer) { teamB, d -> scenes.changeScore(layer.id, teamB, d) } }
        layer.type == LayerType.Clock -> TimerButtons(layer, upd)
        videoFile -> Column { MediaControls(layer, vm) }
        layer.videoSource == SourceKind.Playlist && layer.type == LayerType.Video -> PlaylistProperties(layer, scenes, vm)
        layer.type != LayerType.Video -> Unit
        layer.videoSource == SourceKind.Deck -> DeckControls(layer, vm)
        layer.videoSource == SourceKind.Call -> CallProperties(layer, vm)
        layer.videoSource == SourceKind.Web -> PillButton(stringResource(R.string.web_control), onClick = actions.onWebControl, modifier = Modifier.fillMaxWidth())
    }
    SceneButtons(actions, move = false)
}

private fun tabName(t: PropTab): Int = when (t) {
    PropTab.Input -> R.string.tab_input
    PropTab.Position -> R.string.tab_position
    PropTab.Look -> R.string.tab_look
    PropTab.Audio -> R.string.tab_audio
}

@Composable
private fun Hint(text: Int) = Text(stringResource(text), style = YukType.BodySmall, color = YukColors.TextSecondary)

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"

@Composable
private fun NameField(layer: OverlayLayer, upd: Edit) =
    YukTextField(layer.name, { v -> upd { it.copy(name = v.take(32)) } }, label = stringResource(R.string.prop_name))

// =============================================================== Input: video

@Composable
private fun VideoInputTab(
    layer: OverlayLayer, videoFile: Boolean, upd: Edit, scenes: SceneEditorViewModel, vm: StudioViewModel, actions: LayerSheetActions,
) {
    NameField(layer, upd)
    Column {
        when (layer.videoSource) {
            // Hanya kotak kosong yang boleh memilih jenis input, supaya input yang sudah jalan tidak terganti tanpa sengaja.
            SourceKind.None -> {
                Hint(R.string.no_input_hint)
                Spacer(Modifier.height(Dimens.S1))
                PillButton(stringResource(R.string.add_input), onClick = actions.onPickInput, modifier = Modifier.fillMaxWidth())
            }
            SourceKind.Camera -> CameraInput(vm, actions.onOpenCameraPanel)
            SourceKind.SecondCamera -> {
                val cam by vm.cameraState.collectAsStateWithLifecycle()
                if (cam.dualSupported) Hint(R.string.second_camera_hint)
                else StatusBanner(stringResource(R.string.second_camera_unsupported), YukColors.Warning)
            }
            SourceKind.Usb -> UsbInput(vm)
            SourceKind.Wifi -> WifiProperties(layer, scenes, vm)
            SourceKind.Ndi -> NdiProperties(layer, scenes, vm)
            SourceKind.Phone -> PhoneProperties(layer, vm) { phone, name -> scenes.setPhone(layer.id, phone, name) }
            SourceKind.Media -> {
                PillButton(stringResource(R.string.prop_change_media), onClick = actions.onPickMedia, variant = PillVariant.Secondary,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(Dimens.S1))
                if (videoFile) MediaControls(layer, vm) else Hint(R.string.media_image_hint)
            }
            SourceKind.Playlist -> PlaylistProperties(layer, scenes, vm)
            SourceKind.Screen -> ScreenInput(vm)
            SourceKind.ColorBar -> ColorBarProperties(layer, upd)
            SourceKind.Color -> ColorSwatches(layer.fillColor, { c -> upd { it.copy(fillColor = c) } })
            SourceKind.Web -> WebProperties(layer, onReload = { vm.webPage(layer.id)?.reload() }, onControl = actions.onWebControl, onUpdate = upd)
            SourceKind.Deck -> {
                DeckControls(layer, vm)
                Spacer(Modifier.height(Dimens.S1))
                PillButton(stringResource(R.string.deck_change), onClick = actions.onPickDeck, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth())
            }
            SourceKind.Call -> CallProperties(layer, vm)
        }
    }
}

@Composable
private fun CameraInput(vm: StudioViewModel, onOpenPanel: () -> Unit) {
    val cam by vm.cameraState.collectAsStateWithLifecycle()
    YukLabel(stringResource(R.string.cam_lens))
    Spacer(Modifier.height(6.dp))
    if (cam.lenses.isEmpty()) Hint(R.string.sources_no_camera)
    else ScrollPills(cam.lenses.map { stringResource(lensName(it.kind)) }, cam.lenses.indexOf(cam.selected).coerceAtLeast(0), { vm.selectLens(cam.lenses[it]) })
    Spacer(Modifier.height(Dimens.S2))
    // Zoom, fokus, terang, warna, dan preset ada di satu tempat: kontrol kamera.
    PillButton(stringResource(R.string.cam_panel_open), onClick = onOpenPanel, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun UsbInput(vm: StudioViewModel) {
    val uvc by vm.uvcState.collectAsStateWithLifecycle()
    val name = uvc.deviceName.orEmpty()
    when (uvc.status) {
        UvcStatus.NoOtg -> StatusBanner(stringResource(R.string.usb_no_otg), YukColors.Live)
        UvcStatus.Idle -> StatusBanner(stringResource(R.string.usb_idle), YukColors.TextSecondary)
        UvcStatus.WaitingPermission -> StatusBanner(stringResource(R.string.usb_waiting_permission, name), YukColors.Warning)
        UvcStatus.Opening -> StatusBanner(stringResource(R.string.usb_opening), YukColors.Warning)
        UvcStatus.Ready -> StatusBanner(stringResource(R.string.usb_ready, name), YukColors.Success)
        UvcStatus.Error -> StatusBanner(stringResource(R.string.usb_error), YukColors.Live)
    }
    if (uvc.formats.isEmpty()) return
    Spacer(Modifier.height(Dimens.S1))
    YukLabel(stringResource(R.string.usb_format))
    Spacer(Modifier.height(6.dp))
    RowGroup {
        ListRow(
            title = stringResource(R.string.usb_format_auto), subtitle = uvc.selected?.takeIf { uvc.auto }?.label,
            onClick = { vm.selectUvcFormat(null) }, trailing = { PillToggle(uvc.auto, { vm.selectUvcFormat(null) }) },
        )
        uvc.formats.take(14).forEach { f ->
            HairlineDivider()
            val on = !uvc.auto && f == uvc.selected
            ListRow(title = f.label, onClick = { vm.selectUvcFormat(f) }, trailing = { PillToggle(on, { vm.selectUvcFormat(f) }) })
        }
    }
    Spacer(Modifier.height(Dimens.S1))
    Hint(R.string.usb_format_hint)
}

@Composable
private fun ScreenInput(vm: StudioViewModel) {
    val projection by vm.screenProjection.collectAsStateWithLifecycle()
    val on = projection != null
    StatusBanner(stringResource(if (on) R.string.screen_active else R.string.screen_need_permission), if (on) YukColors.Success else YukColors.Warning)
    Spacer(Modifier.height(Dimens.S1))
    if (on) PillButton(stringResource(R.string.screen_stop), onClick = vm::stopScreen, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth())
    else PillButton(stringResource(R.string.screen_grant), onClick = vm::requestScreen, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(Dimens.S1))
    Hint(R.string.screen_hint)
}

/** Putar / jeda, posisi, dan ulangi untuk file video. */
@Composable
private fun MediaControls(layer: OverlayLayer, vm: StudioViewModel) {
    val st = rememberMediaStatus(layer, vm)
    val (target, drag) = rememberSeek(layer.id to layer.mediaUri) { vm.seekMedia(layer.id, it) }
    val ready = st != null
    val total = st?.durationMs ?: 0L
    val length = total.coerceAtLeast(1L).toFloat()
    val at = (target ?: (st?.positionMs ?: 0L).toFloat()).coerceIn(0f, length)
    val playing = st?.playing == true
    LabeledSlider(
        stringResource(R.string.media_position), if (ready) "${clock(at.toLong())} / ${clock(total)}" else stringResource(R.string.media_not_on_air_short),
        at, drag, valueRange = 0f..length, enabled = ready,
    )
    // Tombolnya selalu ada; diredupkan selama videonya belum tayang.
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(
            stringResource(if (playing) R.string.media_pause else R.string.media_play), onClick = { vm.toggleMedia(layer.id) }, enabled = ready,
            icon = if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, height = 40.dp, modifier = Modifier.weight(1f),
        )
        PillButton(
            stringResource(R.string.media_restart), onClick = { vm.seekMedia(layer.id, 0L) }, enabled = ready, variant = PillVariant.Secondary,
            icon = Icons.Outlined.SkipPrevious, height = 40.dp, modifier = Modifier.weight(1f),
        )
    }
    if (!ready) {
        Spacer(Modifier.height(Dimens.S1))
        Hint(R.string.media_not_on_air)
    }
    Spacer(Modifier.height(Dimens.S1))
    RowGroup {
        ToggleRow(stringResource(R.string.media_loop), layer.loop, { on -> vm.editInput(layer.id) { it.copy(loop = on) } },
            subtitle = stringResource(R.string.media_loop_hint))
    }
}

// =============================================================== Input: overlay lain

@Composable
private fun LayerInputTab(layer: OverlayLayer, upd: Edit, scenes: SceneEditorViewModel, vm: StudioViewModel, actions: LayerSheetActions) {
    val id = layer.id
    NameField(layer, upd)
    when (layer.type) {
        LayerType.Video -> Unit
        LayerType.Music -> Column {
            val music by vm.music.state.collectAsStateWithLifecycle()
            val mixer by vm.mixerState.collectAsStateWithLifecycle()
            MusicProperties(
                music = music, mixer = mixer, onToggle = vm.music::toggle, onNext = vm.music::next, onPrev = vm.music::previous,
                onAdd = actions.onPickMusic, onRemove = vm.music::removeTrack,
            )
        }
        LayerType.Radio -> RadioProperties(layer, vm, actions.onPickRadio)
        LayerType.Subtitle -> {
            val on by vm.subtitleEnabled.collectAsStateWithLifecycle()
            RowGroup {
                ToggleRow(stringResource(R.string.subtitle_recognizer), on, { vm.toggleSubtitle() }, subtitle = stringResource(R.string.props_subtitle_hint))
            }
            PillButton(stringResource(R.string.props_open_subtitle), onClick = actions.onOpenSubtitle, variant = PillVariant.Secondary,
                modifier = Modifier.fillMaxWidth())
        }
        LayerType.Chat -> {
            val chat by scenes.chatState.collectAsStateWithLifecycle()
            YukTextField(layer.chatVideo, { v -> upd { it.copy(chatVideo = v.trim()) } },
                label = stringResource(R.string.prop_chat_video), placeholder = "https://youtube.com/live/...")
            Text(
                stringResource(chatStatusText(chat.status)), style = YukType.BodySmall,
                color = when (chat.status) {
                    com.yuklive.app.overlay.chat.ChatStatus.Connected -> YukColors.Success
                    com.yuklive.app.overlay.chat.ChatStatus.Error, com.yuklive.app.overlay.chat.ChatStatus.NoKey,
                    com.yuklive.app.overlay.chat.ChatStatus.NotLive -> YukColors.Warning
                    else -> YukColors.TextSecondary
                },
            )
            LabeledSlider(stringResource(R.string.prop_chat_lines), "${layer.chatLines}", layer.chatLines.toFloat(),
                { v -> upd { it.copy(chatLines = v.roundToInt().coerceIn(1, 10)) } }, valueRange = 1f..10f)
        }
        LayerType.Text -> YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_text), singleLine = false, minLines = 2)
        LayerType.Ticker -> {
            YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_text))
            LabeledSlider(stringResource(R.string.prop_ticker_speed), percent(layer.tickerSpeed).removeSuffix("%"),
                layer.tickerSpeed, { v -> upd { it.copy(tickerSpeed = v) } }, valueRange = 0.03f..0.5f)
        }
        LayerType.LowerThird -> {
            YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_lt_name))
            YukTextField(layer.subText, { v -> upd { it.copy(subText = v) } }, label = stringResource(R.string.prop_lt_title))
        }
        LayerType.LiveBadge ->
            YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_badge_text), placeholder = "LIVE")
        LayerType.Slideshow -> SlideshowProperties(layer, scenes)
        LayerType.Scoreboard -> ScoreboardProperties(layer, { teamB, d -> scenes.changeScore(id, teamB, d) }, { scenes.resetScore(id) }, upd)
        LayerType.QrCode -> {
            YukTextField(layer.text, { v -> upd { it.copy(text = v.take(500)) } }, label = stringResource(R.string.qr_content),
                placeholder = "https://", singleLine = false)
            Hint(R.string.qr_hint)
        }
        LayerType.Image -> {
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { scenes.importImage(id, it) } }
            PillButton(
                stringResource(if (layer.imagePath == null) R.string.prop_pick_image else R.string.prop_change_image),
                onClick = { picker.launch("image/*") }, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
            )
        }
        LayerType.Clock -> ClockInput(layer, upd)
    }
}

@Composable
private fun ClockInput(layer: OverlayLayer, upd: Edit) {
    ScrollPills(
        listOf(
            stringResource(R.string.clock_clock), stringResource(R.string.clock_timer),
            stringResource(R.string.clock_countdown), stringResource(R.string.clock_stopwatch),
        ),
        layer.clockMode.ordinal,
        { i ->
            upd {
                it.copy(clockMode = ClockMode.entries[i], timerStartedAt = System.currentTimeMillis(),
                    timerAccumMs = 0L, timerPaused = ClockMode.entries[i] == ClockMode.Stopwatch)
            }
        },
    )
    if (layer.clockMode == ClockMode.Countdown) {
        LabeledSlider(
            label = stringResource(R.string.prop_countdown),
            valueText = String.format(Locale.US, "%d:%02d", layer.countdownSeconds / 60, layer.countdownSeconds % 60),
            value = layer.countdownSeconds / 60f,
            onValueChange = { v -> upd { it.copy(countdownSeconds = ((v * 2).roundToInt().coerceAtLeast(1)) * 30) } },
            valueRange = 0.5f..120f,
        )
        YukTextField(layer.timerEndText, { v -> upd { it.copy(timerEndText = v.take(40)) } },
            label = stringResource(R.string.prop_timer_end_text), placeholder = stringResource(R.string.prop_timer_end_placeholder))
    }
    TimerButtons(layer, upd)
    if (layer.clockMode != ClockMode.Clock) {
        YukTextField(layer.text, { v -> upd { it.copy(text = v.take(60)) } },
            label = stringResource(R.string.prop_timer_label), placeholder = stringResource(R.string.prop_timer_label_placeholder))
    }
    if (layer.clockMode == ClockMode.Timer) Hint(R.string.prop_timer_hint)
}

/** Mulai / jeda dan ulang untuk hitung mundur dan stopwatch. */
@Composable
private fun TimerButtons(layer: OverlayLayer, upd: Edit) {
    if (layer.clockMode != ClockMode.Countdown && layer.clockMode != ClockMode.Stopwatch) return
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(
            stringResource(if (layer.timerPaused) R.string.timer_start else R.string.timer_pause),
            onClick = {
                upd {
                    val nowMs = System.currentTimeMillis()
                    if (it.timerPaused) it.copy(timerPaused = false, timerStartedAt = nowMs)
                    else it.copy(timerPaused = true, timerAccumMs = it.timerAccumMs + (nowMs - it.timerStartedAt))
                }
            },
            height = 40.dp,
        )
        PillButton(stringResource(R.string.timer_reset), onClick = {
            upd { it.copy(timerAccumMs = 0L, timerStartedAt = System.currentTimeMillis(), timerPaused = true) }
        }, variant = PillVariant.Secondary, height = 40.dp)
    }
}

// =============================================================== Posisi

@Composable
private fun PositionTab(layer: OverlayLayer, verticalFeed: Boolean, upd: Edit, scenes: SceneEditorViewModel, vm: StudioViewModel) {
    val id = layer.id
    val license = LocalLicense.current
    val video = layer.type == LayerType.Video
    val pattern = video && !verticalFeed && layer.videoSource.isPattern
    val ticker = layer.type == LayerType.Ticker
    val subtitle = layer.type == LayerType.Subtitle

    if (!ticker) Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Dimens.S1),
    ) {
        @Composable
        fun action(label: Int, onClick: () -> Unit) = PillButton(stringResource(label), onClick = onClick, variant = PillVariant.Secondary, height = 32.dp)
        if (video) action(R.string.menu_fit) { scenes.fitToScreen(id) }
        if (layer.isBox) action(R.string.menu_stretch) { scenes.stretchToScreen(id) }
        if (video && !pattern) action(R.string.menu_fill_box) { scenes.fillBox(id) }
        if (!subtitle) {
            action(R.string.menu_center) { scenes.centerLayer(id) }
            action(R.string.menu_rotate) { scenes.rotate90(id) }
            action(R.string.menu_reset_transform) { scenes.resetTransform(id) }
        } else action(R.string.props_subtitle_reset_pos) {
            vm.resetSubtitlePosition()
            upd { it.copy(x = 0.5f, y = 0.5f, scale = 1f) }
        }
    }
    if (!ticker) LabeledSlider(stringResource(R.string.prop_x), percent(layer.x), layer.x.coerceIn(0f, 1f), { v -> upd { it.copy(x = v) } })
    LabeledSlider(stringResource(R.string.prop_y), percent(layer.y), layer.y.coerceIn(0f, 1f), { v -> upd { it.copy(y = v) } })
    if (layer.isBox) {
        LabeledSlider(stringResource(R.string.prop_width), percent(layer.w), layer.w.coerceIn(0.05f, 2f), { v -> upd { it.copy(w = v) } }, valueRange = 0.05f..2f)
        LabeledSlider(stringResource(R.string.prop_height), percent(layer.h), layer.h.coerceIn(0.05f, 2f), { v -> upd { it.copy(h = v) } }, valueRange = 0.05f..2f)
    } else if (!ticker) {
        val range = if (subtitle) 0.4f..2.5f else 0.1f..4f
        LabeledSlider(stringResource(R.string.prop_scale), String.format(Locale.US, "%.2fx", layer.scale),
            layer.scale.coerceIn(range), { v -> upd { it.copy(scale = v) } }, valueRange = range)
    }
    if (!video && !ticker && !subtitle) {
        // Tombol Putar 90° menghasilkan 0..359; slider memakai -180..180.
        val angle = (layer.rotation % 360f).let { if (it > 180f) it - 360f else if (it < -180f) it + 360f else it }
        LabeledSlider(stringResource(R.string.prop_rotation), "${angle.roundToInt()}°", angle, { v -> upd { it.copy(rotation = v) } }, valueRange = -180f..180f)
    }
    if (subtitle) Hint(R.string.props_subtitle_move_hint)
    if (!video || pattern) return

    if (verticalFeed || layer.videoSource.canSeePeople) RowGroup {
        ToggleRow(proLabel(stringResource(R.string.follow_title)), layer.followFace,
            { on -> if (on) license.need(ProFeature.AiCamera) { scenes.setFollowFace(id, true, verticalFeed) } else scenes.setFollowFace(id, false, verticalFeed) },
            subtitle = stringResource(if (verticalFeed) R.string.follow_vertical_hint else R.string.follow_hint))
    }
    ZoomProperties(layer, scenes)
    if (layer.followFace) return
    YukLabel(stringResource(R.string.menu_crop))
    val labels = listOf(R.string.crop_left, R.string.crop_top, R.string.crop_right, R.string.crop_bottom)
    val values = listOf(layer.cropL, layer.cropT, layer.cropR, layer.cropB)
    labels.forEachIndexed { i, label ->
        LabeledSlider(
            stringResource(label), percent(values[i]), values[i],
            { v ->
                upd { l ->
                    when (i) {
                        0 -> l.copy(cropL = v.coerceAtMost(0.9f - l.cropR))
                        1 -> l.copy(cropT = v.coerceAtMost(0.9f - l.cropB))
                        2 -> l.copy(cropR = v.coerceAtMost(0.9f - l.cropL))
                        else -> l.copy(cropB = v.coerceAtMost(0.9f - l.cropT))
                    }
                }
            },
            valueRange = 0f..0.45f,
        )
    }
}

// =============================================================== Tampilan

@Composable
private fun OpacitySlider(layer: OverlayLayer, upd: Edit) =
    LabeledSlider(stringResource(R.string.prop_opacity), percent(layer.opacity), layer.opacity, { v -> upd { it.copy(opacity = v) } })

@Composable
private fun VideoLookTab(layer: OverlayLayer, verticalFeed: Boolean, upd: Edit, scenes: SceneEditorViewModel) {
    val id = layer.id
    val license = LocalLicense.current
    // ---------------- AI: latar di belakang orang
    if (!verticalFeed && layer.videoSource.canSeePeople) {
        YukLabel(proLabel(stringResource(R.string.cutout_title)))
        ScrollPills(
            listOf(stringResource(R.string.cutout_off), stringResource(R.string.cutout_remove), stringResource(R.string.cutout_blur)),
            layer.cutout.ordinal,
            { i ->
                val use = { upd { it.copy(cutout = Cutout.entries[i]) } }
                if (i == 0) use() else license.need(ProFeature.AiCamera, use)
            },
        )
        Hint(if (layer.cutout == Cutout.Remove) R.string.cutout_remove_hint else R.string.cutout_hint)
    }
    Column { FrameProperties(layer, upd) }
    OpacitySlider(layer, upd)
    // Warnanya sudah ditentukan sendiri, jadi LUT dan filter tidak ada gunanya.
    if (layer.videoSource.isPattern) return

    // ---------------- LUT / warna
    YukLabel(stringResource(R.string.lut_title))
    val files by scenes.lutFiles.collectAsStateWithLifecycle()
    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { scenes.importLut(id, it) } }
    val keys = listOf("") + LutPreset.entries.map { "preset:${it.id}" } + files.map { "file:$it" }
    val lutLabels = listOf(stringResource(R.string.lut_none)) + LutPreset.entries.map { stringResource(lutName(it)) } +
        files.map { it.removeSuffix(".cube").removeSuffix(".CUBE") }
    ScrollPills(lutLabels, keys.indexOf(layer.lut).coerceAtLeast(0), { i -> upd { it.copy(lut = keys[i]) } })
    if (layer.lut.isNotBlank()) {
        LabeledSlider(stringResource(R.string.lut_strength), percent(layer.lutMix), layer.lutMix, { v -> upd { it.copy(lutMix = v) } })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(stringResource(R.string.lut_import), onClick = { lutPicker.launch(arrayOf("*/*")) }, variant = PillVariant.Secondary, height = 32.dp)
        if (layer.lut.startsWith("file:")) {
            PillButton(stringResource(R.string.lut_delete), onClick = { scenes.deleteLut(layer.lut.removePrefix("file:")) },
                variant = PillVariant.Secondary, height = 32.dp)
        }
    }

    // ---------------- Filter
    YukLabel(stringResource(R.string.filter_title))
    val web = layer.videoSource == SourceKind.Web // latar transparannya diatur di bagian Input
    RowGroup {
        ToggleRow(stringResource(R.string.filter_mirror), layer.mirror, { on -> upd { it.copy(mirror = on) } })
        if (!web) {
            HairlineDivider()
            ToggleRow(stringResource(R.string.filter_chroma), layer.chromaKey, { on -> upd { it.copy(chromaKey = on) } },
                subtitle = stringResource(R.string.filter_chroma_hint))
        }
    }
    if (layer.chromaKey && !web) KeyControls(layer, upd, image = null)
    LabeledSlider(stringResource(R.string.filter_brightness), "${(layer.brightness * 100).roundToInt()}",
        layer.brightness, { v -> upd { it.copy(brightness = v) } }, valueRange = -0.5f..0.5f)
    LabeledSlider(stringResource(R.string.filter_contrast), String.format(Locale.US, "%.2f", layer.contrast),
        layer.contrast, { v -> upd { it.copy(contrast = v) } }, valueRange = 0.5f..1.8f)
    LabeledSlider(stringResource(R.string.filter_saturation), String.format(Locale.US, "%.2f", layer.saturation),
        layer.saturation, { v -> upd { it.copy(saturation = v) } }, valueRange = 0f..2f)
    PillButton(stringResource(R.string.filter_reset), onClick = { upd { it.withoutFilters() } }, variant = PillVariant.Secondary, height = 32.dp)
}

private const val KEY_GREEN = 0xFF00FF00.toInt()
private const val KEY_BLUE = 0xFF0000FF.toInt()
private const val KEY_WHITE = 0xFFFFFFFF.toInt()
private const val KEY_BLACK = 0xFF000000.toInt()

/** Warna latar yang dihapus dan ketelitiannya. [image] = gambar yang warnanya bisa diambil dari pojoknya. */
@Composable
private fun KeyControls(layer: OverlayLayer, upd: Edit, image: String?) {
    val fixed = listOf(KEY_GREEN, KEY_BLUE, KEY_WHITE, KEY_BLACK)
    val names = listOf(R.string.filter_key_green, R.string.filter_key_blue, R.string.filter_key_white, R.string.filter_key_black)
        .map { stringResource(it) } + if (image != null) listOf(stringResource(R.string.filter_key_from_image)) else emptyList()
    ScrollPills(names, fixed.indexOf(layer.keyColor).let { if (it < 0 && image != null) fixed.size else it }, { i ->
        val color = fixed.getOrNull(i) ?: image?.let(OverlayImages::cornerColor) ?: return@ScrollPills
        // Putih dan hitam sering juga ada di dalam gambarnya, jadi bawaannya hanya latar luar.
        val tone = OverlayImages.isColored(color)
        upd { it.copy(keyColor = color, keyOutside = image != null && !tone, keySimilarity = if (tone) 0.35f else 0.22f, keySmooth = if (tone) 0.08f else 0.12f) }
    })
    LabeledSlider(stringResource(R.string.filter_similarity), "${(layer.keySimilarity * 100).roundToInt()}",
        layer.keySimilarity, { v -> upd { it.copy(keySimilarity = v) } }, valueRange = 0.02f..0.8f)
    LabeledSlider(stringResource(R.string.filter_smooth), "${(layer.keySmooth * 100).roundToInt()}",
        layer.keySmooth, { v -> upd { it.copy(keySmooth = v) } }, valueRange = 0.01f..0.3f)
    if (image != null) RowGroup {
        ToggleRow(stringResource(R.string.filter_key_outside), layer.keyOutside, { on -> upd { it.copy(keyOutside = on) } },
            subtitle = stringResource(R.string.filter_key_outside_hint))
    }
}

@Composable
private fun LayerLookTab(layer: OverlayLayer, upd: Edit, scenes: SceneEditorViewModel) {
    if (layer.type == LayerType.Subtitle) {
        OpacitySlider(layer, upd)
        Hint(R.string.props_subtitle_look_hint)
        return
    }
    if (layer.type == LayerType.QrCode) {
        YukLabel(stringResource(R.string.qr_color))
        ColorSwatches(layer.textColor, { c -> upd { it.copy(textColor = c) } })
        YukLabel(stringResource(R.string.prop_background_color))
        ColorSwatches(layer.bgColor, { c -> upd { it.copy(bgColor = c) } })
    }
    if (layer.type == LayerType.Image || layer.type == LayerType.Slideshow) {
        val image = layer.imagePath ?: layer.slides.firstOrNull()
        RowGroup {
            ToggleRow(stringResource(R.string.filter_chroma), layer.chromaKey, { on ->
                // Langsung memakai warna pojok gambarnya, supaya biasanya tidak perlu mengatur apa-apa.
                val color = if (on && layer.keyColor == KEY_GREEN) image?.let(OverlayImages::cornerColor) else null
                val tone = color?.let(OverlayImages::isColored) ?: true
                upd {
                    if (color == null) it.copy(chromaKey = on)
                    else it.copy(chromaKey = on, keyColor = color, keyOutside = !tone, keySimilarity = if (tone) 0.35f else 0.22f, keySmooth = if (tone) 0.08f else 0.12f)
                }
            }, subtitle = stringResource(R.string.filter_chroma_image_hint))
        }
        if (layer.chromaKey && image != null) KeyControls(layer, upd, image)
    }
    if (layer.canFrame) Column { FrameProperties(layer, upd) } else TextLook(layer, upd, scenes)
    OpacitySlider(layer, upd)

    val animLabels = listOf(R.string.anim_none, R.string.anim_fade, R.string.anim_slide, R.string.anim_pop).map { stringResource(it) }
    YukLabel(stringResource(R.string.prop_anim_in))
    ScrollPills(animLabels, layer.animIn.ordinal, { i -> upd { it.copy(animIn = LayerAnim.entries[i]) } })
    YukLabel(stringResource(R.string.prop_anim_out))
    ScrollPills(animLabels, layer.animOut.ordinal, { i -> upd { it.copy(animOut = LayerAnim.entries[i]) } })
}

@Composable
private fun TextLook(layer: OverlayLayer, upd: Edit, scenes: SceneEditorViewModel) {
    val fonts by scenes.fontOptions.collectAsStateWithLifecycle()
    val chat = layer.type == LayerType.Chat
    val weights = listOf(400, 500, 600, 700, 800, 900)
    YukLabel(stringResource(R.string.prop_font))
    ScrollPills(fonts.map { it.label }, fonts.indexOfFirst { it.key == layer.fontKey }.coerceAtLeast(0), { i -> upd { it.copy(fontKey = fonts[i].key) } })
    ScrollPills(weights.map { "$it" }, weights.indexOf(layer.fontWeight), { i -> upd { it.copy(fontWeight = weights[i]) } })
    LabeledSlider(stringResource(R.string.prop_size), "${(layer.textSize * 1000).roundToInt()}",
        layer.textSize, { v -> upd { it.copy(textSize = v) } }, valueRange = 0.02f..0.2f)
    YukLabel(stringResource(R.string.prop_text_color))
    ColorSwatches(layer.textColor, { c -> upd { it.copy(textColor = c) } })
    if (chat) {
        // Warna stroke dipakai sebagai warna nama pengirim.
        YukLabel(stringResource(R.string.prop_chat_name_color))
        ColorSwatches(layer.strokeColor, { c -> upd { it.copy(strokeColor = c) } })
    } else {
        LabeledSlider(stringResource(R.string.prop_stroke), percent(layer.strokeWidth),
            layer.strokeWidth, { v -> upd { it.copy(strokeWidth = v) } }, valueRange = 0f..0.3f)
        if (layer.strokeWidth > 0f) {
            YukLabel(stringResource(R.string.prop_stroke_color))
            ColorSwatches(layer.strokeColor, { c -> upd { it.copy(strokeColor = c) } })
        }
    }
    RowGroup { ToggleRow(stringResource(R.string.prop_background), layer.bgEnabled, { on -> upd { it.copy(bgEnabled = on) } }) }
    if (layer.bgEnabled) {
        YukLabel(stringResource(R.string.prop_background_color))
        ColorSwatches(layer.bgColor, { c -> upd { it.withBgColor(c) } })
        LabeledSlider(stringResource(R.string.prop_background_alpha), percent(layer.bgAlpha), layer.bgAlpha, { v -> upd { it.withBgAlpha(v) } })
    }
}

// =============================================================== Audio

@Composable
private fun VolumeSlider(value: Float, onChange: (Float) -> Unit) =
    // Menempel di 100% supaya mudah dikembalikan.
    LabeledSlider(stringResource(R.string.prop_volume), percent(value), value, { v -> onChange(if (kotlin.math.abs(v - 1f) < 0.03f) 1f else v) }, valueRange = 0f..2f)

@Composable
private fun AudioTab(layer: OverlayLayer, vm: StudioViewModel) {
    val mixer by vm.mixerState.collectAsStateWithLifecycle()

    // Capture card dan suara layar HP punya kanal mixer sendiri: sama dengan yang ada di tab Audio.
    @Composable
    fun channel(ch: AudioChannel, hint: Int) {
        val cs = mixer.channels.getValue(ch)
        RowGroup { ToggleRow(stringResource(R.string.prop_sound_on), !cs.muted, { on -> vm.setChannelMuted(ch, !on) }) }
        ChannelMeter({ if (mixer.masterMuted) 0f else vm.level(ch) })
        VolumeSlider(cs.gain) { vm.setGain(ch, it) }
        Hint(hint)
    }
    when {
        layer.type == LayerType.Music -> {
            val music by vm.music.state.collectAsStateWithLifecycle()
            VolumeSlider(music.volume, vm.music::setVolume)
            RowGroup { ToggleRow(stringResource(R.string.music_ducking), mixer.ducking, vm::setDucking, subtitle = stringResource(R.string.music_ducking_hint)) }
        }
        layer.type == LayerType.Radio -> {
            RowGroup { ToggleRow(stringResource(R.string.prop_sound_on), !layer.muted, { on -> vm.editLayer(layer.id) { it.copy(muted = !on) } }) }
            VolumeSlider(layer.volume) { v -> vm.editLayer(layer.id) { it.copy(volume = v) } }
            RowGroup { ToggleRow(stringResource(R.string.music_ducking), mixer.ducking, vm::setDucking, subtitle = stringResource(R.string.music_ducking_hint)) }
        }
        layer.videoSource == SourceKind.Usb -> {
            RowGroup {
                ToggleRow(stringResource(R.string.usb_audio), mixer.usbAudioEnabled, vm::setUsbAudio, subtitle = stringResource(R.string.usb_audio_hint))
            }
            if (mixer.usbAudioEnabled) channel(AudioChannel.Usb, R.string.prop_sound_channel_hint)
        }
        layer.videoSource == SourceKind.Screen -> channel(AudioChannel.Screen, R.string.prop_sound_channel_hint)
        else -> {
            RowGroup {
                ToggleRow(stringResource(R.string.prop_sound_on), !layer.muted, { on -> vm.editInput(layer.id) { it.copy(muted = !on) } })
            }
            VolumeSlider(layer.volume) { v -> vm.editInput(layer.id) { it.copy(volume = v) } }
            Hint(if (layer.videoSource == SourceKind.Wifi || layer.videoSource == SourceKind.Ndi) R.string.prop_sound_network_hint else R.string.prop_sound_media_hint)
        }
    }
}
