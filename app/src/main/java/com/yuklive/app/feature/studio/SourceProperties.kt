package com.yuklive.app.feature.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.ClockMode
import com.yuklive.app.overlay.LayerAnim
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.ColorSwatches
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.SectionHeader
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.CameraUiState
import com.yuklive.app.video.LensKind
import com.yuklive.app.video.UvcState
import com.yuklive.app.video.UvcStatus
import com.yuklive.app.video.WhiteBalance
import com.yuklive.app.video.network.NetworkInputState
import com.yuklive.app.video.network.NetworkStatus
import kotlin.math.roundToInt

/** Bottom sheet bersudut tajam untuk properti source / tambah source. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SharpShape,
        containerColor = YukColors.Surface,
        contentColor = YukColors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 4.dp).size(width = 32.dp, height = 2.dp).background(YukColors.BorderStrong))
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding)
                .padding(bottom = Dimens.S4),
        ) {
            Text(title, style = YukType.Title)
            Spacer(Modifier.height(Dimens.S2))
            content()
        }
    }
}

/** Menu "+" di dock Sources: ganti sumber video scene atau tambah layer overlay. */
@Composable
fun AddSourceSheet(
    usedVideo: (SourceKind) -> Boolean,
    onAddVideo: (SourceKind) -> Unit,
    onAddLayer: (LayerType) -> Unit,
    onAddTemplate: (com.yuklive.app.overlay.OverlayTemplate) -> Unit,
    onDismiss: () -> Unit,
    showVideo: Boolean = true,
) {
    StudioSheet(stringResource(R.string.dock_add_source), onDismiss) {
        YukLabel(stringResource(R.string.add_section_template))
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            com.yuklive.app.overlay.OverlayTemplate.entries.forEachIndexed { i, t ->
                if (i > 0) HairlineDivider()
                ListRow(
                    title = stringResource(templateName(t)),
                    icon = androidx.compose.material.icons.Icons.Outlined.AutoAwesome,
                    onClick = { onAddTemplate(t); onDismiss() },
                )
            }
        }
        Spacer(Modifier.height(Dimens.S2))
        if (showVideo) {
        YukLabel(stringResource(R.string.add_section_video))
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.add_video_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            SourceKind.entries.forEachIndexed { i, k ->
                if (i > 0) HairlineDivider()
                val used = usedVideo(k)
                ListRow(
                    title = stringResource(SceneEditorViewModel.sourceName(k)),
                    icon = videoIcon(k),
                    value = if (used) stringResource(R.string.add_in_use) else null,
                    onClick = if (used) null else ({ onAddVideo(k); onDismiss() }),
                )
            }
        }
        Spacer(Modifier.height(Dimens.S2))
        }
        YukLabel(stringResource(R.string.add_section_overlay))
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            LayerType.entries.filter { it != LayerType.Video && it != LayerType.Music }.forEachIndexed { i, t ->
                if (i > 0) HairlineDivider()
                ListRow(
                    title = stringResource(SceneEditorViewModel.layerTypeName(t)),
                    icon = layerIcon(t),
                    onClick = { onAddLayer(t); onDismiss() },
                )
            }
        }
        Spacer(Modifier.height(Dimens.S2))
        YukLabel(stringResource(R.string.add_section_audio))
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            ListRow(
                title = stringResource(R.string.layer_music),
                icon = layerIcon(LayerType.Music),
                onClick = { onAddLayer(LayerType.Music); onDismiss() },
            )
        }
    }
}

/** Properti sumber video: kontrol kamera, format capture card, atau status Wi-Fi. */
@Composable
fun VideoSourceProperties(
    kind: SourceKind,
    cam: CameraUiState,
    uvc: UvcState,
    net: NetworkInputState,
    isProgram: Boolean,
    onChangeSource: (SourceKind) -> Unit,
    viewModel: StudioViewModel,
    onOpenSources: () -> Unit,
    onPickUvcFormat: (com.yuklive.app.video.UvcFormat) -> Unit,
    onPickMedia: () -> Unit = {},
) {
    YukLabel(stringResource(R.string.add_section_video))
    Spacer(Modifier.height(6.dp))
    ScrollPills(SourceKind.entries.map { stringResource(SceneEditorViewModel.sourceName(it)) }, kind.ordinal, { onChangeSource(SourceKind.entries[it]) })
    Spacer(Modifier.height(Dimens.S2))
    if (!isProgram) {
        Text(stringResource(R.string.props_not_program), style = YukType.BodySmall, color = YukColors.TextSecondary)
        Spacer(Modifier.height(Dimens.S1))
    }
    when (kind) {
        SourceKind.Camera -> {
            val lensLabels = cam.lenses.map {
                stringResource(
                    when (it.kind) {
                        LensKind.Back -> R.string.lens_back
                        LensKind.UltraWide -> R.string.lens_ultrawide
                        LensKind.Tele -> R.string.lens_tele
                        LensKind.Front -> R.string.lens_front
                    },
                )
            }
            if (lensLabels.isNotEmpty()) {
                YukLabel(stringResource(R.string.quick_section_camera))
                Spacer(Modifier.height(6.dp))
                ScrollPills(lensLabels, cam.lenses.indexOf(cam.selected).coerceAtLeast(0), { viewModel.selectLens(cam.lenses[it]) })
            }
            if (cam.isOpen && cam.zoomRange.endInclusive > cam.zoomRange.start) {
                LabeledSlider(stringResource(R.string.quick_zoom), String.format(java.util.Locale.US, "%.1fx", cam.zoom),
                    cam.zoom, viewModel::setZoom, valueRange = cam.zoomRange)
            }
            if (cam.isOpen && cam.exposureRange.last > cam.exposureRange.first) {
                LabeledSlider(stringResource(R.string.quick_exposure), cam.exposure.toString(), cam.exposure.toFloat(),
                    { viewModel.setExposure(it.roundToInt()) },
                    valueRange = cam.exposureRange.first.toFloat()..cam.exposureRange.last.toFloat())
            }
            Spacer(Modifier.height(Dimens.S1))
            YukLabel(stringResource(R.string.quick_white_balance))
            Spacer(Modifier.height(6.dp))
            val wb = listOf(R.string.wb_auto, R.string.wb_daylight, R.string.wb_cloudy, R.string.wb_indoor, R.string.wb_fluorescent, R.string.wb_locked)
                .map { stringResource(it) }
            ScrollPills(wb, WhiteBalance.entries.indexOf(cam.whiteBalance), { viewModel.setWhiteBalance(WhiteBalance.entries[it]) })
            Spacer(Modifier.height(Dimens.S1))
            RowGroup {
                ToggleRow(stringResource(R.string.quick_torch), cam.torch, viewModel::setTorch, enabled = cam.torchAvailable)
                HairlineDivider()
                ToggleRow(stringResource(R.string.quick_focus_lock), cam.focusLocked, viewModel::setFocusLocked,
                    subtitle = stringResource(R.string.quick_focus_hint))
                HairlineDivider()
                ToggleRow(stringResource(R.string.quick_stabilization), cam.stabilization, viewModel::setStabilization)
            }
            Spacer(Modifier.height(Dimens.S2))
            CameraManualSection(cam, viewModel)
            Spacer(Modifier.height(Dimens.S2))
            CameraPresetSection(viewModel)
        }
        SourceKind.Usb -> {
            when (uvc.status) {
                UvcStatus.NoOtg -> StatusBanner(stringResource(R.string.usb_no_otg), YukColors.Live)
                UvcStatus.Idle -> StatusBanner(stringResource(R.string.usb_idle), YukColors.TextSecondary)
                UvcStatus.WaitingPermission -> StatusBanner(stringResource(R.string.usb_waiting_permission, uvc.deviceName.orEmpty()), YukColors.Warning)
                UvcStatus.Opening -> StatusBanner(stringResource(R.string.usb_opening), YukColors.Warning)
                UvcStatus.Ready -> StatusBanner(stringResource(R.string.usb_ready, uvc.deviceName.orEmpty()), YukColors.Success)
                UvcStatus.Error -> StatusBanner(stringResource(R.string.usb_error), YukColors.Live)
            }
            if (uvc.formats.isNotEmpty()) {
                Spacer(Modifier.height(Dimens.S1))
                RowGroup {
                    uvc.formats.take(12).forEachIndexed { i, f ->
                        if (i > 0) HairlineDivider()
                        ListRow(title = f.label, onClick = { onPickUvcFormat(f) },
                            trailing = { PillToggle(f == uvc.selected, { onPickUvcFormat(f) }) })
                    }
                }
            }
        }
        SourceKind.ColorBar -> {
            Text(stringResource(R.string.colorbar_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
        SourceKind.Screen -> {
            Text(stringResource(R.string.screen_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(Dimens.S1))
            PillButton(stringResource(R.string.screen_grant), onClick = viewModel::requestScreen, variant = PillVariant.Secondary,
                modifier = Modifier.fillMaxWidth())
        }
        SourceKind.SecondCamera -> {
            Text(
                stringResource(if (cam.dualSupported) R.string.second_camera_hint else R.string.second_camera_unsupported),
                style = YukType.BodySmall, color = if (cam.dualSupported) YukColors.TextSecondary else YukColors.Warning,
            )
        }
        SourceKind.Media -> {
            Text(stringResource(R.string.media_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(Dimens.S1))
            PillButton(stringResource(R.string.prop_pick_media), onClick = onPickMedia, variant = PillVariant.Secondary,
                modifier = Modifier.fillMaxWidth())
        }
        SourceKind.Wifi -> {
            val (label, color) = when (net.status) {
                NetworkStatus.Idle -> stringResource(R.string.net_status_idle) to YukColors.TextSecondary
                NetworkStatus.Connecting -> stringResource(R.string.net_status_connecting) to YukColors.Warning
                NetworkStatus.WaitingSender -> stringResource(R.string.net_status_waiting) to YukColors.Warning
                NetworkStatus.Playing -> stringResource(R.string.net_status_playing) to YukColors.Success
                NetworkStatus.Reconnecting -> stringResource(R.string.net_status_reconnecting, net.attempt) to YukColors.Warning
                NetworkStatus.Error -> stringResource(R.string.net_status_error) to YukColors.Live
            }
            StatusBanner(label, color)
            Spacer(Modifier.height(Dimens.S1))
            Text(
                stringResource(R.string.props_wifi_summary, net.config.type.name, net.bitrateKbps, net.bufferMs),
                style = YukType.BodySmall, color = YukColors.TextSecondary,
            )
        }
    }
    Spacer(Modifier.height(Dimens.S2))
    PillButton(stringResource(R.string.props_open_sources), onClick = onOpenSources, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth())
}

/** Properti subtitle (global, tampil di semua scene). */
@Composable
fun SubtitleSourceProperties(enabled: Boolean, onToggle: () -> Unit, onResetPosition: () -> Unit, onOpenSubtitle: () -> Unit) {
    RowGroup {
        ToggleRow(stringResource(R.string.subtitle_enable), enabled, { onToggle() })
    }
    Spacer(Modifier.height(Dimens.S1))
    Text(stringResource(R.string.props_subtitle_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(Dimens.S1))
    Text(stringResource(R.string.props_subtitle_move_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(Dimens.S2))
    PillButton(stringResource(R.string.props_subtitle_reset_pos), onClick = onResetPosition, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(Dimens.S1))
    PillButton(stringResource(R.string.props_open_subtitle), onClick = onOpenSubtitle, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth())
}

@Composable
fun LayerProperties(layer: OverlayLayer, viewModel: SceneEditorViewModel) {
    val fonts by viewModel.fontOptions.collectAsStateWithLifecycle()
    val id = layer.id
    fun upd(t: (OverlayLayer) -> OverlayLayer) = viewModel.update(id, t)

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { viewModel.importImage(id, it) }
    }


    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        YukTextField(layer.name, { v -> upd { it.copy(name = v) } }, label = stringResource(R.string.prop_name))

        when (layer.type) {
            LayerType.Video, LayerType.Music -> Unit
            LayerType.Chat -> {
                val chat by viewModel.chatState.collectAsStateWithLifecycle()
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
                YukLabel(stringResource(R.string.prop_chat_name_color))
                ColorSwatches(layer.strokeColor, { c -> upd { it.copy(strokeColor = c) } })
            }
            LayerType.Text, LayerType.Ticker ->
                YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_text),
                    singleLine = layer.type == LayerType.Ticker, minLines = if (layer.type == LayerType.Text) 2 else 1)
            LayerType.LowerThird -> {
                YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_lt_name))
                YukTextField(layer.subText, { v -> upd { it.copy(subText = v) } }, label = stringResource(R.string.prop_lt_title))
            }
            LayerType.LiveBadge ->
                YukTextField(layer.text, { v -> upd { it.copy(text = v) } }, label = stringResource(R.string.prop_badge_text), placeholder = "LIVE")
            LayerType.Image -> PillButton(
                stringResource(if (layer.imagePath == null) R.string.prop_pick_image else R.string.prop_change_image),
                onClick = { imagePicker.launch("image/*") }, variant = PillVariant.Secondary,
            )
            LayerType.Clock -> {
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
                        valueText = String.format(java.util.Locale.US, "%d:%02d", layer.countdownSeconds / 60, layer.countdownSeconds % 60),
                        value = layer.countdownSeconds / 60f,
                        onValueChange = { v -> upd { it.copy(countdownSeconds = ((v * 2).roundToInt().coerceAtLeast(1)) * 30) } },
                        valueRange = 0.5f..120f,
                    )
                    YukTextField(layer.timerEndText, { v -> upd { it.copy(timerEndText = v.take(40)) } },
                        label = stringResource(R.string.prop_timer_end_text), placeholder = stringResource(R.string.prop_timer_end_placeholder))
                }
                if (layer.clockMode == ClockMode.Countdown || layer.clockMode == ClockMode.Stopwatch) {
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
                            height = 36.dp,
                        )
                        PillButton(stringResource(R.string.timer_reset), onClick = {
                            upd { it.copy(timerAccumMs = 0L, timerStartedAt = System.currentTimeMillis(), timerPaused = true) }
                        }, variant = PillVariant.Secondary, height = 36.dp)
                    }
                }
                if (layer.clockMode != ClockMode.Clock) {
                    YukTextField(layer.text, { v -> upd { it.copy(text = v.take(60)) } },
                        label = stringResource(R.string.prop_timer_label), placeholder = stringResource(R.string.prop_timer_label_placeholder))
                }
                if (layer.clockMode == ClockMode.Timer) {
                    Text(stringResource(R.string.prop_timer_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                }
            }
        }

        if (layer.type != LayerType.Image && layer.type != LayerType.Video && layer.type != LayerType.Music) {
            YukLabel(stringResource(R.string.prop_font))
            ScrollPills(fonts.map { it.label }, fonts.indexOfFirst { it.key == layer.fontKey }.coerceAtLeast(0), { i ->
                upd { it.copy(fontKey = fonts[i].key) }
            })
            ScrollPills(listOf("400", "500", "600", "700", "800", "900"),
                listOf(400, 500, 600, 700, 800, 900).indexOf(layer.fontWeight).coerceAtLeast(0), { i ->
                    upd { it.copy(fontWeight = 400 + i * 100) }
                })
            LabeledSlider(
                stringResource(R.string.prop_size), "${(layer.textSize * 1000).roundToInt()}",
                layer.textSize, { v -> upd { it.copy(textSize = v) } }, valueRange = 0.02f..0.2f,
            )
            YukLabel(stringResource(R.string.prop_text_color))
            ColorSwatches(layer.textColor, { c -> upd { it.copy(textColor = c) } })
            if (layer.type != LayerType.Chat) LabeledSlider(
                stringResource(R.string.prop_stroke), "${(layer.strokeWidth * 100).roundToInt()}%",
                layer.strokeWidth, { v -> upd { it.copy(strokeWidth = v) } }, valueRange = 0f..0.3f,
            )
            if (layer.strokeWidth > 0f && layer.type != LayerType.Chat) {
                YukLabel(stringResource(R.string.prop_stroke_color))
                ColorSwatches(layer.strokeColor, { c -> upd { it.copy(strokeColor = c) } })
            }
            RowGroup {
                ToggleRow(stringResource(R.string.prop_background), layer.bgEnabled, { on -> upd { it.copy(bgEnabled = on) } })
            }
            if (layer.bgEnabled) {
                YukLabel(stringResource(R.string.prop_background_color))
                ColorSwatches(layer.bgColor or 0xFF000000.toInt(), { c ->
                    upd { it.copy(bgColor = (c and 0x00FFFFFF) or 0xCC000000.toInt()) }
                })
            }
        }
        if (layer.type == LayerType.Ticker) {
            LabeledSlider(stringResource(R.string.prop_ticker_speed), "${(layer.tickerSpeed * 100).roundToInt()}",
                layer.tickerSpeed, { v -> upd { it.copy(tickerSpeed = v) } }, valueRange = 0.03f..0.5f)
        }

        LabeledSlider(stringResource(R.string.prop_opacity), "${(layer.opacity * 100).roundToInt()}%",
            layer.opacity, { v -> upd { it.copy(opacity = v) } })
        if (layer.type != LayerType.Ticker) {
            LabeledSlider(stringResource(R.string.prop_scale), String.format(java.util.Locale.US, "%.2fx", layer.scale),
                layer.scale, { v -> upd { it.copy(scale = v) } }, valueRange = 0.1f..4f)
            if (layer.type != LayerType.Video) LabeledSlider(stringResource(R.string.prop_rotation), "${layer.rotation.roundToInt()}°",
                layer.rotation, { v -> upd { it.copy(rotation = v) } }, valueRange = -180f..180f)
        }

        val animLabels = listOf(R.string.anim_none, R.string.anim_fade, R.string.anim_slide, R.string.anim_pop).map { stringResource(it) }
        YukLabel(stringResource(R.string.prop_anim_in))
        ScrollPills(animLabels, layer.animIn.ordinal, { i -> upd { it.copy(animIn = LayerAnim.entries[i]) } })
        YukLabel(stringResource(R.string.prop_anim_out))
        ScrollPills(animLabels, layer.animOut.ordinal, { i -> upd { it.copy(animOut = LayerAnim.entries[i]) } })

        Spacer(Modifier.height(Dimens.S1))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            PillButton(stringResource(R.string.action_duplicate), onClick = { viewModel.duplicate(id) },
                variant = PillVariant.Secondary, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.action_delete), onClick = { viewModel.deleteLayer(id) },
                variant = PillVariant.Secondary, modifier = Modifier.weight(1f))
        }
    }
}


fun chatStatusText(status: com.yuklive.app.overlay.chat.ChatStatus): Int = when (status) {
    com.yuklive.app.overlay.chat.ChatStatus.Idle -> R.string.chat_idle
    com.yuklive.app.overlay.chat.ChatStatus.NoKey -> R.string.chat_no_key
    com.yuklive.app.overlay.chat.ChatStatus.Connecting -> R.string.chat_connecting
    com.yuklive.app.overlay.chat.ChatStatus.Connected -> R.string.chat_connected
    com.yuklive.app.overlay.chat.ChatStatus.NotLive -> R.string.chat_not_live
    com.yuklive.app.overlay.chat.ChatStatus.Error -> R.string.chat_error
}

/** Properti source Musik: playlist & kontrol. Musik berbunyi selama scene-nya tayang. */
@Composable
fun MusicProperties(
    music: com.yuklive.app.audio.MusicState,
    mixer: com.yuklive.app.audio.MixerState,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onDucking: (Boolean) -> Unit,
) {
    Text(stringResource(R.string.music_source_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(Dimens.S1))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                music.current?.title ?: stringResource(R.string.music_empty), style = YukType.Body, maxLines = 1,
                color = if (music.current != null) YukColors.TextPrimary else YukColors.TextSecondary,
            )
            if (music.playing) Text(
                stringResource(if (mixer.ducked) R.string.music_ducked else R.string.music_playing),
                style = YukType.BodySmall, color = if (mixer.ducked) YukColors.Warning else YukColors.Success,
            )
        }
        DockIcon(androidx.compose.material.icons.Icons.Outlined.SkipPrevious, stringResource(R.string.music_prev), enabled = music.tracks.isNotEmpty(), onClick = onPrev)
        DockIcon(
            if (music.playing) androidx.compose.material.icons.Icons.Outlined.Pause else androidx.compose.material.icons.Icons.Outlined.PlayArrow,
            stringResource(R.string.music_play), enabled = music.tracks.isNotEmpty(), onClick = onToggle,
        )
        DockIcon(androidx.compose.material.icons.Icons.Outlined.SkipNext, stringResource(R.string.music_next), enabled = music.tracks.isNotEmpty(), onClick = onNext)
    }
    Spacer(Modifier.height(Dimens.S1))
    RowGroup {
        music.tracks.forEachIndexed { i, t ->
            if (i > 0) HairlineDivider()
            Row(Modifier.fillMaxWidth().padding(start = Dimens.S2, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${i + 1}. ${t.title}", style = YukType.BodySmall, maxLines = 1,
                    color = if (i == music.index) YukColors.TextPrimary else YukColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                DockIcon(androidx.compose.material.icons.Icons.Outlined.Close, stringResource(R.string.action_delete)) { onRemove(i) }
            }
        }
        if (music.tracks.isNotEmpty()) HairlineDivider()
        ListRow(title = stringResource(R.string.music_add), icon = androidx.compose.material.icons.Icons.Outlined.Add, onClick = onAdd)
    }
    Spacer(Modifier.height(Dimens.S1))
    RowGroup {
        ToggleRow(stringResource(R.string.music_ducking), mixer.ducking, onDucking, subtitle = stringResource(R.string.music_ducking_hint))
    }
}

/** Crop & ukuran source video. */
@Composable
fun VideoTransformProperties(layer: OverlayLayer, viewModel: SceneEditorViewModel) {
    val id = layer.id
    YukLabel(stringResource(R.string.menu_transform))
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(stringResource(R.string.menu_fit), onClick = { viewModel.fitToScreen(id) }, variant = PillVariant.Secondary, height = 32.dp)
        PillButton(stringResource(R.string.menu_stretch), onClick = { viewModel.stretchToScreen(id) }, variant = PillVariant.Secondary, height = 32.dp)
        PillButton(stringResource(R.string.menu_rotate), onClick = { viewModel.rotate90(id) }, variant = PillVariant.Secondary, height = 32.dp)
    }
    Spacer(Modifier.height(Dimens.S1))
    YukLabel(stringResource(R.string.menu_crop))
    val labels = listOf(R.string.crop_left, R.string.crop_top, R.string.crop_right, R.string.crop_bottom)
    val values = listOf(layer.cropL, layer.cropT, layer.cropR, layer.cropB)
    labels.forEachIndexed { i, label ->
        LabeledSlider(
            stringResource(label), "${(values[i] * 100).roundToInt()}%", values[i],
            { v ->
                viewModel.update(id) { l ->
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
    LabeledSlider(stringResource(R.string.prop_opacity), "${(layer.opacity * 100).roundToInt()}%",
        layer.opacity, { v -> viewModel.update(id) { it.copy(opacity = v) } })

    // ---------------- LUT / warna
    Spacer(Modifier.height(Dimens.S2))
    YukLabel(stringResource(R.string.lut_title))
    Spacer(Modifier.height(6.dp))
    val files by viewModel.lutFiles.collectAsStateWithLifecycle()
    val lutPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { viewModel.importLut(id, it) } }
    val keys = listOf("") + com.yuklive.app.stream.gl.LutPreset.entries.map { "preset:${it.id}" } + files.map { "file:$it" }
    val lutLabels = listOf(stringResource(R.string.lut_none)) +
        com.yuklive.app.stream.gl.LutPreset.entries.map { stringResource(lutName(it)) } +
        files.map { it.removeSuffix(".cube").removeSuffix(".CUBE") }
    ScrollPills(lutLabels, keys.indexOf(layer.lut).coerceAtLeast(0), { i -> viewModel.update(id) { it.copy(lut = keys[i]) } })
    if (layer.lut.isNotBlank()) {
        LabeledSlider(stringResource(R.string.lut_strength), "${(layer.lutMix * 100).roundToInt()}%", layer.lutMix,
            { v -> viewModel.update(id) { it.copy(lutMix = v) } })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(stringResource(R.string.lut_import), onClick = { lutPicker.launch(arrayOf("*/*")) },
            variant = PillVariant.Secondary, height = 32.dp)
        if (layer.lut.startsWith("file:")) {
            PillButton(stringResource(R.string.lut_delete), onClick = { viewModel.deleteLut(layer.lut.removePrefix("file:")) },
                variant = PillVariant.Secondary, height = 32.dp)
        }
    }

    // ---------------- Filter
    Spacer(Modifier.height(Dimens.S2))
    YukLabel(stringResource(R.string.filter_title))
    RowGroup {
        ToggleRow(stringResource(R.string.filter_mirror), layer.mirror, { on -> viewModel.update(id) { it.copy(mirror = on) } })
        HairlineDivider()
        ToggleRow(stringResource(R.string.filter_chroma), layer.chromaKey, { on -> viewModel.update(id) { it.copy(chromaKey = on) } },
            subtitle = stringResource(R.string.filter_chroma_hint))
    }
    if (layer.chromaKey) {
        Spacer(Modifier.height(6.dp))
        ScrollPills(
            listOf(stringResource(R.string.filter_key_green), stringResource(R.string.filter_key_blue)),
            if (layer.keyColor == KEY_BLUE) 1 else 0,
            { i -> viewModel.update(id) { it.copy(keyColor = if (i == 1) KEY_BLUE else KEY_GREEN) } },
        )
        LabeledSlider(stringResource(R.string.filter_similarity), "${(layer.keySimilarity * 100).roundToInt()}",
            layer.keySimilarity, { v -> viewModel.update(id) { it.copy(keySimilarity = v) } }, valueRange = 0.05f..0.8f)
        LabeledSlider(stringResource(R.string.filter_smooth), "${(layer.keySmooth * 100).roundToInt()}",
            layer.keySmooth, { v -> viewModel.update(id) { it.copy(keySmooth = v) } }, valueRange = 0.01f..0.3f)
    }
    LabeledSlider(stringResource(R.string.filter_brightness), "${(layer.brightness * 100).roundToInt()}",
        layer.brightness, { v -> viewModel.update(id) { it.copy(brightness = v) } }, valueRange = -0.5f..0.5f)
    LabeledSlider(stringResource(R.string.filter_contrast), String.format(java.util.Locale.US, "%.2f", layer.contrast),
        layer.contrast, { v -> viewModel.update(id) { it.copy(contrast = v) } }, valueRange = 0.5f..1.8f)
    LabeledSlider(stringResource(R.string.filter_saturation), String.format(java.util.Locale.US, "%.2f", layer.saturation),
        layer.saturation, { v -> viewModel.update(id) { it.copy(saturation = v) } }, valueRange = 0f..2f)
    PillButton(stringResource(R.string.filter_reset), onClick = {
        viewModel.update(id) { it.copy(brightness = 0f, contrast = 1f, saturation = 1f, mirror = false, chromaKey = false) }
    }, variant = PillVariant.Secondary, height = 32.dp)
}

private const val KEY_GREEN = 0xFF00FF00.toInt()
private const val KEY_BLUE = 0xFF0000FF.toInt()

fun templateName(t: com.yuklive.app.overlay.OverlayTemplate): Int = when (t) {
    com.yuklive.app.overlay.OverlayTemplate.Title -> R.string.tpl_title
    com.yuklive.app.overlay.OverlayTemplate.NameTitle -> R.string.tpl_name
    com.yuklive.app.overlay.OverlayTemplate.Promo -> R.string.tpl_promo
    com.yuklive.app.overlay.OverlayTemplate.LiveClock -> R.string.tpl_live_clock
    com.yuklive.app.overlay.OverlayTemplate.StartingSoon -> R.string.tpl_starting
    com.yuklive.app.overlay.OverlayTemplate.BeRightBack -> R.string.tpl_brb
    com.yuklive.app.overlay.OverlayTemplate.ThankYou -> R.string.tpl_thanks
}

/** Kontrol manual: ISO, shutter, white balance (Kelvin), fokus. */
@Composable
private fun CameraManualSection(cam: com.yuklive.app.video.CameraUiState, viewModel: StudioViewModel) {
    val m = cam.manual
    YukLabel(stringResource(R.string.cam_manual))
    if (!cam.manualSupported) {
        Text(stringResource(R.string.cam_manual_unsupported), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
    RowGroup {
        ToggleRow(stringResource(R.string.cam_manual_exposure), m.exposureManual, { on ->
            viewModel.setManual { if (on) it.copy(iso = 400, shutterNs = 16_666_666L) else it.copy(iso = null, shutterNs = null) }
        }, enabled = cam.manualSupported, subtitle = stringResource(R.string.cam_manual_exposure_hint))
        HairlineDivider()
        ToggleRow(stringResource(R.string.cam_manual_wb), m.kelvin != null, { on ->
            viewModel.setManual { it.copy(kelvin = if (on) 5200 else null) }
        })
        HairlineDivider()
        ToggleRow(stringResource(R.string.cam_manual_focus), m.focus != null, { on ->
            viewModel.setManual { it.copy(focus = if (on) 0f else null) }
        }, enabled = cam.minFocusDiopter > 0f)
    }
    if (m.exposureManual) {
        val isoSteps = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400).filter { it in cam.isoRange }
        if (isoSteps.isNotEmpty()) {
            val idx = isoSteps.indexOfFirst { it >= (m.iso ?: 400) }.let { if (it < 0) isoSteps.lastIndex else it }
            LabeledSlider("ISO", "${isoSteps[idx]}", idx.toFloat(),
                { v -> viewModel.setManual { it.copy(iso = isoSteps[v.roundToInt().coerceIn(0, isoSteps.lastIndex)]) } },
                valueRange = 0f..isoSteps.lastIndex.coerceAtLeast(1).toFloat())
        }
        val shutters = listOf(30, 50, 60, 100, 125, 250, 500, 1000, 2000, 4000)
            .filter { 1_000_000_000L / it in cam.shutterRange }
        if (shutters.isNotEmpty()) {
            val cur = 1_000_000_000L / (m.shutterNs ?: 16_666_666L)
            val idx = shutters.indexOfFirst { it >= cur }.let { if (it < 0) shutters.lastIndex else it }
            LabeledSlider(stringResource(R.string.cam_shutter), "1/${shutters[idx]}", idx.toFloat(),
                { v -> viewModel.setManual { it.copy(shutterNs = 1_000_000_000L / shutters[v.roundToInt().coerceIn(0, shutters.lastIndex)]) } },
                valueRange = 0f..shutters.lastIndex.coerceAtLeast(1).toFloat())
        }
    }
    m.kelvin?.let { k ->
        LabeledSlider(stringResource(R.string.cam_kelvin), "${k} K", k.toFloat(),
            { v -> viewModel.setManual { it.copy(kelvin = (v / 100f).roundToInt() * 100) } }, valueRange = 2500f..8000f)
    }
    m.focus?.let { f ->
        LabeledSlider(stringResource(R.string.cam_focus_distance), if (f < 0.05f) "∞" else String.format(java.util.Locale.US, "%.1f", f), f,
            { v -> viewModel.setManual { it.copy(focus = v) } }, valueRange = 0f..cam.minFocusDiopter.coerceAtLeast(0.1f))
    }
    if (m != com.yuklive.app.video.ManualCamera()) {
        PillButton(stringResource(R.string.cam_manual_reset), onClick = viewModel::resetManual, variant = PillVariant.Secondary, height = 32.dp)
    }
}

/** Simpan & panggil preset kamera. */
@Composable
private fun CameraPresetSection(viewModel: StudioViewModel) {
    val presets by viewModel.cameraPresets.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    YukLabel(stringResource(R.string.cam_presets))
    Spacer(Modifier.height(6.dp))
    RowGroup {
        presets.forEachIndexed { i, p ->
            if (i > 0) HairlineDivider()
            ListRow(
                title = p.name,
                onClick = { viewModel.applyCameraPreset(p) },
                trailing = {
                    DockIcon(androidx.compose.material.icons.Icons.Outlined.Close, stringResource(R.string.action_delete)) {
                        viewModel.deleteCameraPreset(p.name)
                    }
                },
            )
        }
        if (presets.isNotEmpty()) HairlineDivider()
        if (naming) {
            Column(Modifier.padding(Dimens.S2)) {
                YukTextField(name, { name = it.take(24) }, placeholder = stringResource(R.string.cam_preset_name_hint))
                Spacer(Modifier.height(6.dp))
                PillButton(stringResource(R.string.action_save), onClick = {
                    if (name.isNotBlank()) viewModel.saveCameraPreset(name.trim())
                    naming = false
                    name = ""
                }, height = 32.dp)
            }
        } else {
            ListRow(title = stringResource(R.string.cam_preset_save), icon = androidx.compose.material.icons.Icons.Outlined.Add,
                onClick = { naming = true })
        }
    }
}

fun lutName(p: com.yuklive.app.stream.gl.LutPreset): Int = when (p) {
    com.yuklive.app.stream.gl.LutPreset.Warm -> R.string.lut_warm
    com.yuklive.app.stream.gl.LutPreset.Cool -> R.string.lut_cool
    com.yuklive.app.stream.gl.LutPreset.Mono -> R.string.lut_bw
    com.yuklive.app.stream.gl.LutPreset.Vintage -> R.string.lut_vintage
    com.yuklive.app.stream.gl.LutPreset.Cinematic -> R.string.lut_cinematic
    com.yuklive.app.stream.gl.LutPreset.Vivid -> R.string.lut_vivid
}
