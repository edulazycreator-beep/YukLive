package com.yuklive.app.feature.studio

import com.yuklive.app.audio.original
import com.yuklive.app.audio.usbInUse
import com.yuklive.app.audio.micInUse
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CoPresent
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Scoreboard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VideoCall
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.ViewWeek
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.InputDevice
import com.yuklive.app.audio.InputKind
import com.yuklive.app.audio.numberOf
import com.yuklive.app.audio.MixerState
import com.yuklive.app.audio.SoundBoardState
import com.yuklive.app.core.destination.DestinationState
import com.yuklive.app.feature.destinations.MultiLive
import kotlin.math.ceil
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayDocument
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.isSound
import com.yuklive.app.stream.EngineState
import com.yuklive.app.stream.NetworkQuality
import com.yuklive.app.stream.RemoteState
import com.yuklive.app.stream.StreamPhase
import com.yuklive.app.stream.StreamStats
import com.yuklive.app.stream.gl.PreviewPerf
import com.yuklive.app.ui.components.BitrateField
import com.yuklive.app.ui.components.BlinkingDot
import com.yuklive.app.ui.components.FitText
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RecordLiveButtons
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.SectionHeader
import com.yuklive.app.ui.components.StatusBadge
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukSlider
import com.yuklive.app.ui.components.bitrateLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.formatDuration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

enum class DockTab { Scenes, Overlay, Audio, Controls }

fun dockIcon(tab: DockTab): ImageVector = when (tab) {
    DockTab.Scenes -> Icons.Outlined.Movie
    DockTab.Overlay -> Icons.Outlined.Layers
    DockTab.Audio -> Icons.Outlined.GraphicEq
    DockTab.Controls -> Icons.Outlined.Tune
}

fun channelLabel(ch: AudioChannel): Int = when (ch) {
    AudioChannel.Mic -> R.string.mixer_mic
    AudioChannel.Usb -> R.string.mixer_usb
    AudioChannel.Network -> R.string.mixer_network
    AudioChannel.Music -> R.string.mixer_music
    AudioChannel.Sfx -> R.string.mixer_sfx
    AudioChannel.Screen -> R.string.mixer_screen
    AudioChannel.Call -> R.string.mixer_call
}

// =============================================================== Status bar

/** Tombol di status bar: ikon dengan nama kecil di bawahnya. [on] null = bukan tombol nyala/mati. */
@Composable
private fun BarTool(icon: ImageVector, name: String, on: Boolean?, onClick: () -> Unit) {
    val tint = if (on == true) YukColors.AccentSoft else YukColors.TextPrimary
    Column(
        Modifier
            .height(BAR_HEIGHT)
            .widthIn(min = 52.dp)
            .then(
                if (on == null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.toggleable(on, role = Role.Switch, onValueChange = { onClick() }),
            )
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(name, style = YukType.LabelSmall.copy(letterSpacing = TextUnit.Unspecified), color = tint, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Box(Modifier.width(20.dp).height(2.dp).background(if (on == true) YukColors.Accent else YukColors.Black))
    }
}

private val BAR_HEIGHT = 48.dp

/** Memudar di tepi kanan selama masih ada isi yang bisa digeser, supaya tidak terlihat terpotong. */
private fun Modifier.fadingEnd(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        // Sisa yang hanya berupa jarak tepi tidak perlu dipudarkan.
        if (scroll.maxValue - scroll.value > 14.dp.toPx()) {
            val w = 28.dp.toPx()
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f), size = Size(w, size.height), blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
fun StudioStatusBar(
    engine: EngineState,
    stats: StreamStats,
    elapsedMs: Long,
    onExit: () -> Unit,
    markerCount: Int = 0,
    onMarker: (() -> Unit)? = null,
    onReplay: (() -> Unit)? = null,
    multiview: Boolean = false,
    onMultiview: ((Boolean) -> Unit)? = null,
    /** Panel kontrol kamera; null = scene ini tidak memakai kamera HP. */
    cameraPanel: Boolean? = null,
    onCameraPanel: (Boolean) -> Unit = {},
    /** (bisa undo, bisa redo); null = tombolnya tidak ditampilkan. */
    undo: Pair<Boolean, Boolean>? = null,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onPlayReplay: (() -> Unit)? = null,
    /** Mode AI: [aiOn] = ada fitur AI yang sedang menyala. */
    aiOn: Boolean = false,
    onAi: (() -> Unit)? = null,
    perf: PreviewPerf = PreviewPerf(),
    /** Panggung besar: panel dan kontrol di bawah panggung ditutup. */
    big: Boolean = false,
    onBig: (Boolean) -> Unit = {},
) {
    val scroll = rememberScrollState()
    val info: @Composable (Modifier) -> Unit = { m ->
        Row(
            m.fadingEnd(scroll).horizontalScroll(scroll).padding(start = 4.dp, end = Dimens.S2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val (badge, color, active) = when (engine.phase) {
                StreamPhase.Live -> Triple(stringResource(R.string.status_on_air), YukColors.Live, true)
                StreamPhase.Connecting -> Triple(stringResource(R.string.status_connecting), YukColors.Warning, true)
                is StreamPhase.Reconnecting -> Triple(stringResource(R.string.status_reconnecting), YukColors.Warning, true)
                StreamPhase.Idle -> Triple(stringResource(R.string.status_offline), YukColors.Live, false)
            }
            StatusBadge(badge, active = active, activeColor = color)
            if (onMarker != null && (engine.isActive || engine.recording)) {
                // Marker: tandai momen penting untuk dipotong jadi klip / chapter.
                Row(
                    Modifier.border(1.dp, YukColors.BorderStrong, PillShape).clip(PillShape).clickable(onClick = onMarker)
                        .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.BookmarkAdd, stringResource(R.string.marker_add), tint = YukColors.TextPrimary, modifier = Modifier.size(16.dp))
                    if (markerCount > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text("$markerCount", style = YukType.Mono, color = YukColors.TextPrimary)
                    }
                }
            }
            if (onReplay != null && engine.settings.replaySeconds > 0 && (engine.isActive || engine.recording)) {
                // Replay buffer: simpan beberapa detik terakhir jadi klip.
                Row(
                    Modifier.border(1.dp, YukColors.BorderStrong, PillShape).clip(PillShape).clickable(onClick = onReplay)
                        .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Replay, stringResource(R.string.replay_save), tint = YukColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.replay_short, engine.settings.replaySeconds), style = YukType.Mono, color = YukColors.TextPrimary)
                }
            }
            if (onPlayReplay != null && engine.settings.replaySeconds > 0 && (engine.isActive || engine.recording)) {
                // Tayangkan putar ulang gerak lambat; merah = sedang tayang, tekan lagi untuk berhenti.
                val on = engine.replaying
                Row(
                    Modifier.border(1.dp, if (on) YukColors.Live else YukColors.BorderStrong, PillShape).clip(PillShape)
                        .background(if (on) YukColors.Live else YukColors.Black).clickable(onClick = onPlayReplay)
                        .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.SlowMotionVideo, stringResource(if (on) R.string.replay_stop else R.string.replay_play),
                        tint = if (on) YukColors.OnLive else YukColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${engine.settings.replaySpeed}%", style = YukType.Mono, color = if (on) YukColors.OnLive else YukColors.TextPrimary)
                }
            }
            if (engine.isActive) {
                Text(formatDuration(elapsedMs), style = YukType.Mono, color = YukColors.TextPrimary)
                Stat(stringResource(R.string.studio_bitrate_value, stats.bitrateKbps))
                BitrateSparkline(stats)
                if (engine.settings.adaptiveBitrate && stats.targetBitrateKbps in 1 until engine.settings.videoBitrateKbps) {
                    // Bitrate adaptif sedang menurunkan kualitas karena koneksi.
                    Stat(stringResource(R.string.studio_abr_value, stats.targetBitrateKbps), YukColors.Warning)
                }
                Stat(stringResource(R.string.studio_fps_value, stats.fps))
                Stat(stringResource(R.string.studio_dropped_value, stats.droppedFrames), if (stats.droppedFrames > 0) YukColors.Warning else YukColors.TextSecondary)
                val (q, qc) = when (stats.quality) {
                    NetworkQuality.Good -> stringResource(R.string.quality_good) to YukColors.Success
                    NetworkQuality.Fair -> stringResource(R.string.quality_fair) to YukColors.Warning
                    NetworkQuality.Poor -> stringResource(R.string.quality_poor) to YukColors.Live
                    NetworkQuality.Unknown -> "—" to YukColors.TextSecondary
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(qc, PillShape))
                    Spacer(Modifier.width(6.dp))
                    Stat(q, qc)
                }
            }
            val perfTarget = engine.settings.fps
            val perfSlow = perf.fps < perfTarget * 0.85f || perf.frameMs > 1000 / perfTarget
            // Saat lancar cukup angka fps; lengkapnya hanya kalau preview kewalahan.
            if (perf.fps > 0 && !perfSlow && !engine.isActive) Stat(stringResource(R.string.studio_perf_ok, perf.fps))
            if (perf.fps > 0 && perfSlow) {
                // Kelancaran preview: kuning kalau di bawah target atau waktu gambarnya habis.
                Stat(stringResource(R.string.studio_perf, perf.fps, perf.frameMs), YukColors.Warning)
                if (perf.dropped > 0) Stat(stringResource(R.string.studio_perf_dropped, perf.dropped), YukColors.Warning)
            }
            val d = engine.device
            d.temperatureC?.let { t ->
                val c = if (d.isHot) YukColors.Warning else YukColors.TextSecondary
                IconStat(Icons.Outlined.Thermostat, stringResource(R.string.studio_temp_value, t.roundToInt()), c)
            }
            d.batteryPercent?.let { p ->
                val c = if (d.isBatteryLow) YukColors.Warning else YukColors.TextSecondary
                IconStat(Icons.Outlined.BatteryStd, stringResource(R.string.studio_battery_value, p), c)
                engine.batteryMinutesLeft?.let { left ->
                    Stat(stringResource(R.string.studio_battery_left, left / 60, left % 60), if (left < 30) YukColors.Warning else YukColors.TextSecondary)
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(YukColors.Black)) {
        Row(Modifier.fillMaxWidth().height(BAR_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            DockIcon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), size = 44.dp, onClick = onExit)
            if (onMultiview != null) BarTool(Icons.Outlined.GridView, stringResource(R.string.multiview_title), multiview) { onMultiview(!multiview) }
            if (cameraPanel != null) BarTool(Icons.Outlined.Videocam, stringResource(R.string.bar_camera), cameraPanel) { onCameraPanel(!cameraPanel) }
            if (onAi != null) BarTool(Icons.Outlined.AutoAwesome, "AI", if (aiOn) true else null, onAi)
            BarTool(if (big) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, stringResource(if (big) R.string.stage_normal else R.string.stage_big), big) { onBig(!big) }
            Spacer(Modifier.weight(1f))
            if (undo != null) {
                DockIcon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.action_undo), enabled = undo.first, size = 40.dp, onClick = onUndo)
                DockIcon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.action_redo), enabled = undo.second, size = 40.dp, onClick = onRedo)
            }
        }
        info(Modifier.fillMaxWidth().height(if (engine.isActive || engine.recording) 40.dp else 28.dp).padding(start = Dimens.S1))
    }
}

@Composable
private fun Stat(text: String, color: Color = YukColors.TextSecondary) {
    Text(text, style = YukType.Mono, color = color)
}

@Composable
private fun IconStat(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
        Text(text, style = YukType.Mono, color = color)
    }
}

// =============================================================== Dock

/** Tab panel. [control] = tombol besarkan / kecilkan di ujung kanan; [icons] = arah panahnya (besar, kecil). */
@Composable
internal fun DockTabs(
    selected: DockTab?,
    onSelect: (DockTab) -> Unit,
    labels: Map<DockTab, String>,
    control: PanelControl,
    growIcon: ImageVector,
    shrinkIcon: ImageVector,
) {
    BoxWithConstraints(Modifier.background(YukColors.Black)) {
      val small = maxWidth < 380.dp
      Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        DockTab.entries.forEach { t ->
            val sel = t == selected
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                FitText(
                    labels.getValue(t).uppercase(), if (small) YukType.LabelSmall else YukType.Label,
                    if (sel) YukColors.TextPrimary else YukColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(0.6f).height(2.dp).background(if (sel) YukColors.Accent else YukColors.Black))
            }
        }
        Box(Modifier.width(1.dp).height(24.dp).background(YukColors.Border))
        val width = if (small) 40.dp else 44.dp
        DockIcon(growIcon, stringResource(R.string.dock_expand), enabled = control.canGrow, size = width, onClick = control.onGrow)
        DockIcon(shrinkIcon, stringResource(R.string.dock_minimize), enabled = control.canShrink, size = width, onClick = control.onShrink)
      }
    }
    HairlineDivider()
}

/** Header panel dock dengan tombol ikon kecil di kanan (seperti toolbar dock OBS). */
@Composable
fun DockHeader(title: String, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(start = Dimens.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YukLabel(title, modifier = Modifier.weight(1f))
        actions()
    }
    HairlineDivider()
}

@Composable
fun DockIcon(icon: ImageVector, label: String, enabled: Boolean = true, size: Dp = 48.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (enabled) YukColors.TextPrimary else YukColors.TextDisabled, modifier = Modifier.size(20.dp))
    }
}

// =============================================================== Scenes

@Composable
fun ScenesPanel(
    doc: OverlayDocument,
    editingSceneId: String,
    studioMode: Boolean,
    isLive: Boolean,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: (Scene) -> Unit,
    onDelete: (String) -> Unit,
    onMove: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val editing = doc.scenes.firstOrNull { it.id == editingSceneId }
    Column(modifier) {
        DockHeader(stringResource(R.string.dock_scenes, doc.scenes.size, OverlayDocument.MAX_SCENES)) {
            // Hapus, ganti nama, dan urutan ada di menu, supaya tidak tertekan saat mau menambah scene.
            if (editing != null) Box {
                var menu by remember { mutableStateOf(false) }
                DockIcon(Icons.Outlined.MoreVert, stringResource(R.string.scene_menu)) { menu = true }
                val full = doc.scenes.size >= OverlayDocument.MAX_SCENES
                StudioMenu(menu, { menu = false }) {
                    StudioMenuItem(stringResource(R.string.action_rename)) { menu = false; onRename(editing) }
                    if (!full) StudioMenuItem(stringResource(R.string.scene_duplicate)) { menu = false; onDuplicate() }
                    if (doc.scenes.size > 1) {
                        StudioMenuItem(stringResource(R.string.action_move_up)) { menu = false; onMove(editing.id, true) }
                        StudioMenuItem(stringResource(R.string.action_move_down)) { menu = false; onMove(editing.id, false) }
                        HorizontalDivider(color = YukColors.Border)
                        StudioMenuItem(stringResource(R.string.action_delete), danger = true) { menu = false; onDelete(editing.id) }
                    }
                }
            }
            DockIcon(Icons.Outlined.Add, stringResource(R.string.overlay_add_scene), enabled = doc.scenes.size < OverlayDocument.MAX_SCENES, onClick = onAdd)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(doc.scenes, key = { it.id }) { s ->
                val isProgram = s.id == doc.activeScene.id
                val isEditing = s.id == editingSceneId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isEditing) YukColors.Border else YukColors.Black)
                        .clickable { onSelect(s.id) }
                        .heightIn(min = 52.dp).padding(horizontal = Dimens.S2, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.name, style = YukType.Body, modifier = Modifier.weight(1f),
                        color = if (isEditing || isProgram) YukColors.TextPrimary else YukColors.TextSecondary)
                    if (studioMode && isEditing && !isProgram) SceneTag(stringResource(R.string.tag_preview), YukColors.TextSecondary)
                    if (isProgram) SceneTag(stringResource(R.string.tag_program), if (isLive) YukColors.Live else YukColors.TextPrimary)
                }
            }
        }
    }
}

/** Menu kecil bersudut tajam di Studio. */
@Composable
internal fun StudioMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = YukColors.Surface,
        shape = SharpShape,
        border = BorderStroke(1.dp, YukColors.BorderStrong),
        content = content,
    )
}

@Composable
internal fun StudioMenuItem(text: String, danger: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, style = YukType.Body, color = if (danger) YukColors.Live else YukColors.TextPrimary) },
        onClick = onClick,
    )
}

@Composable
private fun SceneTag(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
        Box(Modifier.size(6.dp).background(color, PillShape))
        Spacer(Modifier.width(4.dp))
        YukLabel(text, color = color)
    }
}

// =============================================================== Sources

/** Aksi menu tekan-lama source (seperti klik kanan di OBS). */
enum class SourceAction {
    Properties, Rename, Duplicate, Fit, Stretch, Center, ResetTransform, Crop, ResetCrop, Rotate,
    ToTop, Up, Down, ToBottom, ToggleVisible, ToggleLock, MoveToScene, CopyToScene, Delete,
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SourcesPanel(
    title: String,
    items: List<SourceItem>,
    selectedKey: String?,
    status: @Composable (OverlayLayer) -> String?,
    croppingId: String?,
    onSelect: (String?) -> Unit,
    onAdd: (() -> Unit)?,
    onAction: (SourceItem, SourceAction) -> Unit,
    onToggleVisible: (SourceItem) -> Unit,
    onToggleLock: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = items.firstOrNull { it.key == selectedKey } as? SourceItem.Layer
    var menuFor by remember { mutableStateOf<String?>(null) }
    var headerMenu by remember { mutableStateOf(false) }
    Column(modifier) {
        DockHeader(title) {
            // Aksi cepat untuk source terpilih; aksi lengkap lewat tekan lama.
            if (selected != null) {
                if (!selected.layer.locked) DockIcon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.action_move_up)) { onAction(selected, SourceAction.Up) }
                if (!selected.layer.locked) DockIcon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.action_move_down)) { onAction(selected, SourceAction.Down) }
                Box {
                    DockIcon(Icons.Outlined.MoreVert, stringResource(R.string.source_menu)) { headerMenu = true }
                    SourceMenu(
                        expanded = headerMenu, item = selected, cropping = croppingId == selected.key,
                        onDismiss = { headerMenu = false },
                        onAction = { a ->
                            headerMenu = false
                            onAction(selected, a)
                        },
                    )
                }
            }
            if (onAdd != null) DockIcon(Icons.Outlined.Add, stringResource(R.string.dock_add_source), onClick = onAdd)
        }
        if (croppingId != null) {
            Row(
                Modifier.fillMaxWidth().background(YukColors.Warning).padding(horizontal = Dimens.S2, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.crop_mode_banner), style = YukType.BodySmall, color = YukColors.Black, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.action_done).uppercase(), style = YukType.LabelSmall, color = YukColors.Black,
                    modifier = Modifier.clickable {
                        items.firstOrNull { it.key == croppingId }?.let { onAction(it, SourceAction.Crop) }
                    }.padding(6.dp),
                )
            }
        }
        if (items.isEmpty() && onAdd != null) {
            Column(Modifier.fillMaxWidth().padding(Dimens.S2), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.dock_empty), style = YukType.BodySmall, color = YukColors.TextSecondary)
                Spacer(Modifier.height(Dimens.S1))
                PillButton(stringResource(R.string.add_input), onClick = onAdd, icon = Icons.Outlined.Add, height = 40.dp)
            }
        }
        // Menekan bagian kosong di bawah daftar melepas pilihan; tekanan di barisnya sudah ditangani baris itu sendiri.
        val clear by rememberUpdatedState(onSelect)
        LazyColumn(Modifier.fillMaxWidth().weight(1f).pointerInput(Unit) { detectTapGestures { clear(null) } }) {
            items(items, key = { it.key }) { item ->
                val sel = item.key == selectedKey
                val layer = (item as? SourceItem.Layer)?.layer
                val icon = when (item) {
                    is SourceItem.Layer -> if (item.layer.type == LayerType.Video) videoIcon(item.layer.videoSource) else layerIcon(item.layer.type)
                }
                val title = when (item) {
                    is SourceItem.Layer -> item.layer.name
                }
                val subtitle = when (item) {
                    is SourceItem.Layer -> status(item.layer) ?: stringResource(SceneEditorViewModel.layerTypeName(item.layer.type))
                }
                val visible = when (item) {
                    is SourceItem.Layer -> item.layer.visible
                }
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (sel) YukColors.Border else YukColors.Black)
                            .combinedClickable(
                                onClick = { onSelect(if (sel) null else item.key) },
                                onLongClick = {
                                    onSelect(item.key)
                                    menuFor = item.key
                                },
                            )
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DockIcon(
                            if (visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            stringResource(R.string.dock_toggle_visible),
                        ) { onToggleVisible(item) }
                        Icon(icon, null, tint = if (visible) YukColors.TextPrimary else YukColors.TextDisabled, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, style = YukType.Body, color = if (visible) YukColors.TextPrimary else YukColors.TextDisabled,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(subtitle, style = YukType.BodySmall, color = YukColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // Gembok kecil: sekali tekan, overlay ini tidak bisa digeser, diubah, atau dihapus.
                        if (layer != null && !layer.type.isSound) Box(
                            Modifier.size(width = 40.dp, height = 48.dp).toggleable(layer.locked, role = Role.Switch) { onToggleLock(layer.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (layer.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                stringResource(if (layer.locked) R.string.dock_unlock else R.string.dock_toggle_lock),
                                tint = if (layer.locked) YukColors.AccentSoft else YukColors.TextDisabled, modifier = Modifier.size(16.dp),
                            )
                        }
                        DockIcon(Icons.Outlined.Settings, stringResource(R.string.dock_properties)) { onAction(item, SourceAction.Properties) }
                    }
                    SourceMenu(
                        expanded = menuFor == item.key,
                        item = item,
                        cropping = croppingId == item.key,
                        onDismiss = { menuFor = null },
                        onAction = { a ->
                            menuFor = null
                            onAction(item, a)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceMenu(
    expanded: Boolean,
    item: SourceItem,
    cropping: Boolean,
    onDismiss: () -> Unit,
    onAction: (SourceAction) -> Unit,
) {
    val layer = (item as? SourceItem.Layer)?.layer
    val isVideo = layer?.type == LayerType.Video
    val locked = layer?.locked == true
    val visual = layer != null && !layer.type.isSound && !locked
    StudioMenu(expanded, onDismiss) {
        @Composable
        fun entry(label: Int, action: SourceAction, danger: Boolean = false) = StudioMenuItem(stringResource(label), danger) { onAction(action) }
        @Composable
        fun header(label: Int) {
            Text(
                stringResource(label).uppercase(), style = YukType.LabelSmall, color = YukColors.TextSecondary,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
            )
        }
        entry(R.string.dock_properties, SourceAction.Properties)
        if (locked) entry(R.string.dock_unlock, SourceAction.ToggleLock)
        if (layer != null) {
            if (!locked) entry(R.string.action_rename, SourceAction.Rename)
            entry(R.string.action_duplicate, SourceAction.Duplicate)
            header(R.string.menu_scene)
            if (!locked) entry(R.string.menu_move_to_scene, SourceAction.MoveToScene)
            entry(R.string.menu_copy_to_scene, SourceAction.CopyToScene)
        }
        if (visual) {
            header(R.string.menu_transform)
            if (isVideo) {
                entry(R.string.menu_fit, SourceAction.Fit)
                entry(R.string.menu_stretch, SourceAction.Stretch)
            }
            entry(R.string.menu_center, SourceAction.Center)
            entry(R.string.menu_rotate, SourceAction.Rotate)
            entry(R.string.menu_reset_transform, SourceAction.ResetTransform)
            if (isVideo) {
                entry(if (cropping) R.string.menu_crop_done else R.string.menu_crop, SourceAction.Crop)
                entry(R.string.menu_reset_crop, SourceAction.ResetCrop)
            }
        }
        if (layer != null && !locked) {
            header(R.string.menu_order)
            entry(R.string.menu_to_top, SourceAction.ToTop)
            entry(R.string.action_move_up, SourceAction.Up)
            entry(R.string.action_move_down, SourceAction.Down)
            entry(R.string.menu_to_bottom, SourceAction.ToBottom)
        }
        HorizontalDivider(color = YukColors.Border)
        entry(R.string.dock_toggle_visible, SourceAction.ToggleVisible)
        if (visual) entry(R.string.dock_toggle_lock, SourceAction.ToggleLock)
        if (layer != null && !locked) entry(R.string.action_delete, SourceAction.Delete, danger = true)
    }
}

fun layerIcon(type: LayerType): ImageVector = when (type) {
    LayerType.Text -> Icons.Outlined.TextFields
    LayerType.Image -> Icons.Outlined.Image
    LayerType.LowerThird -> Icons.Outlined.ViewDay
    LayerType.Clock -> Icons.Outlined.Schedule
    LayerType.LiveBadge -> Icons.Outlined.FiberManualRecord
    LayerType.Ticker -> Icons.AutoMirrored.Outlined.ShortText
    LayerType.Video -> Icons.Outlined.PictureInPicture
    LayerType.Chat -> Icons.Outlined.Forum
    LayerType.Music -> Icons.Outlined.MusicNote
    LayerType.Radio -> Icons.Outlined.Radio
    LayerType.Subtitle -> Icons.Outlined.Subtitles
    LayerType.Slideshow -> Icons.Outlined.Slideshow
    LayerType.QrCode -> Icons.Outlined.QrCode2
    LayerType.Scoreboard -> Icons.Outlined.Scoreboard
    LayerType.Shape -> Icons.Outlined.Category
    LayerType.Graphic -> Icons.Outlined.AutoAwesome
}

fun videoIcon(kind: SourceKind): ImageVector = when (kind) {
    SourceKind.Camera -> Icons.Outlined.CameraAlt
    SourceKind.Usb -> Icons.Outlined.Usb
    SourceKind.Wifi -> Icons.Outlined.Wifi
    SourceKind.ColorBar -> Icons.Outlined.ViewWeek
    SourceKind.Media -> Icons.Outlined.PermMedia
    SourceKind.Playlist -> Icons.AutoMirrored.Outlined.PlaylistPlay
    SourceKind.Screen -> Icons.Outlined.ScreenShare
    SourceKind.SecondCamera -> Icons.Outlined.Cameraswitch
    SourceKind.Ndi -> Icons.Outlined.Lan
    SourceKind.Color -> Icons.Outlined.Palette
    SourceKind.Web -> Icons.Outlined.Language
    SourceKind.Phone -> Icons.Outlined.PhoneAndroid
    SourceKind.Deck -> Icons.Outlined.CoPresent
    SourceKind.Call -> Icons.Outlined.VideoCall
    SourceKind.None -> Icons.Outlined.AddBox
}

// =============================================================== Audio

@Composable
fun AudioPanel(
    mixer: MixerState,
    /** Level kanal saat ini (0..1); dibaca meternya sendiri. */
    level: (AudioChannel) -> Float,
    onMasterMute: (Boolean) -> Unit,
    onChannelMute: (AudioChannel, Boolean) -> Unit,
    onGain: (AudioChannel, Float) -> Unit,
    onSelectMic: (Int) -> Unit,
    onRefreshMics: () -> Unit,
    onNoiseMode: (Boolean, Boolean) -> Unit,
    noiseAiAvailable: Boolean,
    onLimiter: (Boolean) -> Unit,
    sounds: SoundBoardState,
    onPlaySound: (Int) -> Unit,
    onRemoveSound: (Int) -> Unit,
    onAddSound: () -> Unit,
    onMonitor: (Boolean) -> Unit,
    onPan: (AudioChannel, Float) -> Unit,
    onCompressor: (Boolean) -> Unit,
    onCompThreshold: (Float) -> Unit,
    onCompRatio: (Float) -> Unit,
    onDelay: (AudioChannel, Int) -> Unit = { _, _ -> },
    onEq: (AudioChannel, Float, Float, Float) -> Unit = { _, _, _, _ -> },
    onReverb: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var fxOpen by remember { mutableStateOf<AudioChannel?>(null) }
    // Mikrofon bisa baru dicolok sejak terakhir dibuka.
    LaunchedEffect(Unit) { onRefreshMics() }
    Column(modifier) {
        DockHeader(stringResource(R.string.dock_audio))
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            ToggleRow(stringResource(R.string.dock_master_mute), mixer.masterMuted, onMasterMute)
            HairlineDivider()
            Column(Modifier.padding(horizontal = Dimens.S2, vertical = 10.dp)) {
                // Mikrofon dan capture card dipisah, karena dari namanya saja sering tidak jelas.
                val (cards, mics) = mixer.inputDevices.partition { it.kind == InputKind.Capture }
                Text(stringResource(R.string.mixer_mic_device), style = YukType.Body, color = YukColors.TextPrimary)
                InputGroup(
                    R.string.input_group_mic,
                    listOf(0 to stringResource(R.string.mixer_default_mic)) + mics.map { it.id to inputName(it, mixer.inputDevices) },
                    mixer.micDeviceId, onSelectMic,
                )
                if (cards.isNotEmpty()) {
                    InputGroup(R.string.home_usb_capture, cards.map { it.id to inputName(it, mixer.inputDevices) }, mixer.micDeviceId, onSelectMic)
                }
                mixer.missingUsb.forEach {
                    Spacer(Modifier.height(Dimens.S1))
                    StatusBanner(stringResource(R.string.input_missing, it.name), YukColors.Warning)
                }
                if (mixer.micError) {
                    Spacer(Modifier.height(6.dp))
                    StatusBanner(stringResource(R.string.mixer_mic_error), YukColors.Live)
                }
            }
            HairlineDivider()
            AudioChannel.entries.forEach { ch ->
                val cs = mixer.channels.getValue(ch)
                // Kanal yang tidak dipakai tidak perlu memenuhi daftar.
                if (!cs.active && (ch == AudioChannel.Call || ch == AudioChannel.Usb || ch == AudioChannel.Network || ch == AudioChannel.Screen)) return@forEach
                Column(Modifier.padding(horizontal = Dimens.S2, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Mikrofon dan USB memakai nama perangkat yang sedang dibaca, supaya jelas suara siapa yang diatur.
                        val source = when (ch) {
                            AudioChannel.Mic -> mixer.micInUse()
                            AudioChannel.Usb -> mixer.usbInUse()
                            else -> null
                        }
                        Text(source?.let { inputName(it, mixer.inputDevices) } ?: stringResource(channelLabel(ch)), style = YukType.Body,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (cs.active) YukColors.TextPrimary else YukColors.TextSecondary)
                        // dB seperti OBS; tekan lama untuk kembali ke 0 dB.
                        Text(
                            gainDb(cs.gain), style = YukType.Mono, color = YukColors.TextSecondary,
                            modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { onGain(ch, 1f) }),
                        )
                        Spacer(Modifier.width(Dimens.S1))
                        PillToggle(!cs.muted, { on -> onChannelMute(ch, !on) })
                    }
                    Spacer(Modifier.height(6.dp))
                    ChannelMeter({ if (mixer.masterMuted) 0f else level(ch) })
                    YukSlider(value = cs.gain, onValueChange = { onGain(ch, it) }, valueRange = 0f..2f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.mixer_pan), style = YukType.LabelSmall, color = YukColors.TextSecondary)
                        YukSlider(
                            value = cs.pan, onValueChange = { v -> onPan(ch, if (abs(v) < 0.06f) 0f else v) },
                            valueRange = -1f..1f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(panLabel(cs.pan), style = YukType.Mono, color = YukColors.TextSecondary,
                            modifier = Modifier.width(36.dp).combinedClickable(onClick = {}, onLongClick = { onPan(ch, 0f) }))
                    }
                    // Efek kanal: delay sinkron A/V + EQ 3 pita (+ reverb untuk mic).
                    val fxActive = cs.delayMs > 0 || cs.eqLow != 0f || cs.eqMid != 0f || cs.eqHigh != 0f ||
                        (ch == AudioChannel.Mic && mixer.micReverb > 0f)
                    Text(
                        stringResource(if (fxOpen == ch) R.string.mixer_fx_hide else R.string.mixer_fx_show) +
                            if (fxActive) " •" else "",
                        style = YukType.LabelSmall,
                        color = if (fxActive) YukColors.TextPrimary else YukColors.TextSecondary,
                        modifier = Modifier.clickable { fxOpen = if (fxOpen == ch) null else ch }.padding(vertical = 6.dp),
                    )
                    if (fxOpen == ch) {
                        LabeledSlider(stringResource(R.string.mixer_delay), "${cs.delayMs} ms", cs.delayMs.toFloat(),
                            { onDelay(ch, (it / 10f).roundToInt() * 10) }, valueRange = 0f..900f)
                        LabeledSlider(stringResource(R.string.mixer_eq_low), eqLabel(cs.eqLow), cs.eqLow,
                            { onEq(ch, snapEq(it), cs.eqMid, cs.eqHigh) }, valueRange = -12f..12f)
                        LabeledSlider(stringResource(R.string.mixer_eq_mid), eqLabel(cs.eqMid), cs.eqMid,
                            { onEq(ch, cs.eqLow, snapEq(it), cs.eqHigh) }, valueRange = -12f..12f)
                        LabeledSlider(stringResource(R.string.mixer_eq_high), eqLabel(cs.eqHigh), cs.eqHigh,
                            { onEq(ch, cs.eqLow, cs.eqMid, snapEq(it)) }, valueRange = -12f..12f)
                        if (ch == AudioChannel.Mic) {
                            LabeledSlider(stringResource(R.string.mixer_reverb), "${(mixer.micReverb * 100).roundToInt()}%",
                                mixer.micReverb, onReverb, valueRange = 0f..1f)
                        }
                        Text(stringResource(R.string.mixer_fx_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                        PillButton(stringResource(R.string.mixer_fx_reset), onClick = {
                            onDelay(ch, 0); onEq(ch, 0f, 0f, 0f); if (ch == AudioChannel.Mic) onReverb(0f)
                        }, variant = PillVariant.Secondary, height = 32.dp)
                    }
                }
                HairlineDivider()
            }

            // ---------------- Efek suara (soundboard)
            DockHeader(stringResource(R.string.sfx_title)) {
                DockIcon(Icons.Outlined.Add, stringResource(R.string.sfx_add), onClick = onAddSound)
            }
            if (sounds.pads.isEmpty()) {
                Text(stringResource(R.string.sfx_empty), style = YukType.BodySmall, color = YukColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Dimens.S2, vertical = 6.dp))
            }
            sounds.pads.chunked(2).forEachIndexed { row, pair ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Dimens.S2, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.S1),
                ) {
                    pair.forEachIndexed { col, pad ->
                        val index = row * 2 + col
                        SoundPadButton(pad.title, sounds.playing == index, { onPlaySound(index) }, { onRemoveSound(index) },
                            Modifier.weight(1f))
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(6.dp))
            HairlineDivider()

            // ---------------- Proses suara
            DockHeader(stringResource(R.string.audio_processing)) {}
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(stringResource(R.string.audio_noise), style = YukType.Body, color = YukColors.TextPrimary)
                Spacer(Modifier.height(6.dp))
                // Pasangan (bawaan HP, AI); yang tidak didukung HP ini tidak ditawarkan.
                val modes = listOfNotNull(
                    Triple(false, false, R.string.settings_off),
                    if (mixer.noiseSuppressionAvailable) Triple(true, false, R.string.audio_noise_phone) else null,
                    if (noiseAiAvailable) Triple(false, true, R.string.audio_noise_ai) else null,
                )
                ScrollPills(
                    modes.map { stringResource(it.third) },
                    modes.indexOfFirst { it.first == (mixer.noiseSuppression && !mixer.noiseAi) && it.second == mixer.noiseAi }.coerceAtLeast(0),
                    { i -> onNoiseMode(modes[i].first, modes[i].second) },
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(if (mixer.noiseAi) R.string.audio_noise_ai_hint else R.string.audio_noise_hint),
                    style = YukType.BodySmall, color = YukColors.TextSecondary)
            }
            ToggleRow(stringResource(R.string.audio_limiter), mixer.limiter, onLimiter, subtitle = stringResource(R.string.audio_limiter_hint))
            ToggleRow(stringResource(R.string.audio_monitor), mixer.monitor, onMonitor, subtitle = stringResource(R.string.audio_monitor_hint))
            ToggleRow(
                stringResource(R.string.audio_compressor), mixer.compressor, onCompressor,
                subtitle = if (mixer.compressor && mixer.compReductionDb < -0.5f)
                    stringResource(R.string.audio_compressor_active, -mixer.compReductionDb)
                else stringResource(R.string.audio_compressor_hint),
            )
            if (mixer.compressor) {
                Column(Modifier.padding(horizontal = Dimens.S2)) {
                    LabeledSlider(stringResource(R.string.audio_comp_threshold), "${mixer.compThresholdDb.roundToInt()} dB",
                        mixer.compThresholdDb, onCompThreshold, valueRange = -40f..0f)
                    LabeledSlider(stringResource(R.string.audio_comp_ratio), String.format(Locale.US, "%.1f:1", mixer.compRatio),
                        mixer.compRatio, onCompRatio, valueRange = 1f..10f)
                }
            }
        }
    }
}

// =============================================================== Kontrol

@Composable
fun ControlsPanel(
    engine: EngineState,
    destinations: DestinationState,
    studioMode: Boolean,
    onStudioMode: (Boolean) -> Unit,
    onSelectDestination: (String) -> Unit,
    onMulti: (Boolean) -> Unit,
    onManageDestinations: () -> Unit,
    onUpdateSettings: ((StreamSettings) -> StreamSettings) -> Unit,
    onBitrate: (Int) -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickStinger: () -> Unit = {},
    prompterOn: Boolean = false,
    onPrompter: (Boolean) -> Unit = {},
    onEditPrompter: () -> Unit = {},
    remote: RemoteState = RemoteState(),
    onRemote: (Boolean) -> Unit = {},
    /** Remote control lewat internet, diletakkan di bawah remote Wi-Fi. */
    online: @Composable () -> Unit = {},
    scenes: List<Scene> = emptyList(),
    /** Papan skor yang bisa diubah langsung dari sini. */
    scoreboards: List<OverlayLayer> = emptyList(),
    onScore: (String, Boolean, Int) -> Unit = { _, _, _ -> },
    /** Bagian Otomatis & AI. */
    automation: @Composable () -> Unit = {},
    onSaveProject: () -> Unit = {},
    onOpenProject: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val s = engine.settings
    val locked = engine.isActive || engine.recording
    var bitrateOpen by remember { mutableStateOf(false) }
    if (bitrateOpen) StudioSheet(stringResource(R.string.settings_video_bitrate), { bitrateOpen = false }) {
        // Bisa diganti kapan saja, juga saat sedang live.
        BitrateField(
            s.videoBitrateKbps, onBitrate, StreamSettings.BitrateOptions, StreamSettings.MinVideoBitrate..StreamSettings.MaxVideoBitrate,
            StreamSettings.recommendedBitrate(s.resolution, s.fps),
        )
    }
    Column(modifier) {
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.S2),
        ) {
            if (scoreboards.isNotEmpty()) {
                SectionHeader(stringResource(R.string.layer_scoreboard))
                Group {
                    scoreboards.forEachIndexed { i, l ->
                        if (i > 0) HairlineDivider()
                        QuickScore(l) { teamB, d -> onScore(l.id, teamB, d) }
                    }
                }
                Spacer(Modifier.height(Dimens.S1))
            }
            Fold("show", R.string.fold_show, initial = true) {
            Group {
                ToggleRow(stringResource(R.string.studio_mode), studioMode, onStudioMode, subtitle = stringResource(R.string.studio_mode_hint))
            }
            SectionHeader(stringResource(R.string.quick_section_transition))
            ScrollPills(
                TransitionType.entries.map { stringResource(transitionName(it)) },
                s.transition.ordinal, { i -> onUpdateSettings { it.copy(transition = TransitionType.entries[i]) } },
            )
            if (s.transition != TransitionType.Cut && s.transition != TransitionType.Stinger) {
                Spacer(Modifier.height(Dimens.S1))
                TransitionLength(s.transitionMs) { ms -> onUpdateSettings { it.copy(transitionMs = ms) } }
            }
            if (s.transition == TransitionType.Stinger) {
                Spacer(Modifier.height(Dimens.S1))
                Text(
                    stringResource(if (s.stingerUri.isBlank()) R.string.stinger_none else R.string.stinger_set),
                    style = YukType.BodySmall, color = if (s.stingerUri.isBlank()) YukColors.Warning else YukColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                PillButton(stringResource(R.string.stinger_pick), onClick = onPickStinger, variant = PillVariant.Secondary, height = 32.dp)
                LabeledSlider(
                    stringResource(R.string.stinger_point), "${s.stingerPointMs} ms", s.stingerPointMs.toFloat(),
                    { v -> onUpdateSettings { it.copy(stingerPointMs = (v / 50f).roundToInt() * 50) } }, valueRange = 0f..3000f,
                )
            }
            }
            Fold("tools", R.string.fold_tools) {
            Group {
                ToggleRow(stringResource(R.string.studio_countdown), s.countdown, { on -> onUpdateSettings { it.copy(countdown = on) } },
                    subtitle = stringResource(R.string.studio_countdown_hint))
                HairlineDivider()
                ToggleRow(stringResource(R.string.studio_safe_area), s.safeArea, { on -> onUpdateSettings { it.copy(safeArea = on) } },
                    subtitle = stringResource(R.string.studio_safe_area_hint))
                HairlineDivider()
                ToggleRow(stringResource(R.string.prompter_title), prompterOn, onPrompter,
                    subtitle = stringResource(R.string.prompter_hint))
                if (prompterOn) {
                    HairlineDivider()
                    ListRow(title = stringResource(R.string.prompter_edit), icon = Icons.Outlined.Edit, onClick = onEditPrompter)
                }
                HairlineDivider()
                ToggleRow(stringResource(R.string.remote_title), remote.running, onRemote,
                    subtitle = stringResource(R.string.remote_hint))
                if (remote.running) {
                    HairlineDivider()
                    Column(Modifier.fillMaxWidth().padding(Dimens.S2), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (remote.url == null) {
                            Text(stringResource(R.string.remote_no_wifi), style = YukType.BodySmall, color = YukColors.Warning)
                        } else {
                            val qr = remember(remote.url) { NetworkUtils.qrBitmap(remote.url, 360) }
                            qr?.let {
                                androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.size(150.dp))
                                Spacer(Modifier.height(Dimens.S1))
                            }
                            Text(remote.url, style = YukType.Mono, color = YukColors.TextPrimary)
                            Text(stringResource(R.string.remote_pin, remote.pin), style = YukType.Title, color = YukColors.TextPrimary)
                        }
                    }
                }
                HairlineDivider()
                online()
            }

            }
            Fold("auto", R.string.auto_section) { automation() }

            Fold("safety", R.string.fold_safety) {
            SectionHeader(stringResource(R.string.fallback_title))
            Text(stringResource(R.string.fallback_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(6.dp))
            val backupIds = listOf("") + scenes.map { it.id }
            ScrollPills(
                listOf(stringResource(R.string.fallback_off)) + scenes.map { it.name }, backupIds.indexOf(s.fallbackSceneId).coerceAtLeast(0),
                { i -> onUpdateSettings { it.copy(fallbackSceneId = backupIds[i]) } },
            )

            SectionHeader(stringResource(R.string.replay_play_title))
            if (s.replaySeconds <= 0) {
                Text(stringResource(R.string.msg_replay_off), style = YukType.BodySmall, color = YukColors.TextSecondary)
            } else {
                Text(stringResource(R.string.replay_play_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                ScrollPills(StreamSettings.ReplaySpeedOptions.map { "$it%" }, StreamSettings.ReplaySpeedOptions.indexOf(s.replaySpeed).coerceAtLeast(0),
                    { i -> onUpdateSettings { it.copy(replaySpeed = StreamSettings.ReplaySpeedOptions[i]) } })
                Spacer(Modifier.height(Dimens.S1))
                ScrollPills(StreamSettings.ReplayPlayOptions.map { stringResource(R.string.replay_last, it) },
                    StreamSettings.ReplayPlayOptions.indexOf(s.replayPlaySeconds).coerceAtLeast(0),
                    { i -> onUpdateSettings { it.copy(replayPlaySeconds = StreamSettings.ReplayPlayOptions[i]) } })
            }

            }
            Fold("stream", R.string.fold_stream) {
            SectionHeader(stringResource(R.string.home_section_destinations))
            Group {
                destinations.destinations.forEachIndexed { i, d ->
                    if (i > 0) HairlineDivider()
                    ListRow(
                        title = d.name, subtitle = d.platform.displayName, enabled = !engine.isActive,
                        onClick = { onSelectDestination(d.id) },
                        trailing = { PillToggle(destinations.isOn(d), { onSelectDestination(d.id) }, enabled = !engine.isActive && destinations.canPick(d)) },
                    )
                }
                if (destinations.destinations.isNotEmpty()) HairlineDivider()
                ListRow(stringResource(R.string.home_manage_destinations), showChevron = true, onClick = onManageDestinations)
            }
            if (destinations.destinations.size > 1) Spacer(Modifier.height(Dimens.S1))
            // Sisakan sepertiga upload untuk sinyal yang naik turun.
            val senders = destinations.targets.size + if (s.dualOutput) 1 else 0
            MultiLive(
                destinations, onMulti, enabled = !engine.isActive,
                uploadMbps = ceil(senders * (s.videoBitrateKbps + s.audioBitrateKbps) / 650f).toInt(),
            )

            // Resolusi, orientasi, fps, dan codec hanya diatur di Pengaturan; di sini cukup ringkasannya.
            SectionHeader(stringResource(R.string.settings_section_video))
            Group {
                ListRow(
                    title = listOf(
                        s.resolution.label, "${s.fps} fps",
                        stringResource(
                            when {
                                s.dualOutput -> R.string.orientation_both
                                s.orientation == StreamOrientation.Portrait -> R.string.orientation_portrait
                                else -> R.string.orientation_landscape
                            },
                        ),
                        s.codec.label,
                    ).joinToString(" · "),
                    subtitle = stringResource(if (locked) R.string.quick_locked_live else R.string.quality_open_settings),
                    showChevron = true, onClick = onOpenSettings,
                )
            }
            Spacer(Modifier.height(Dimens.S1))
            Group {
                ListRow(
                    stringResource(R.string.settings_video_bitrate), value = bitrateLabel(s.videoBitrateKbps),
                    showChevron = true, onClick = { bitrateOpen = true },
                )
            }

            }
            SectionHeader(stringResource(R.string.settings_section_manage))
            Group {
                ListRow(stringResource(R.string.screen_subtitle), icon = Icons.Outlined.Subtitles, showChevron = true, onClick = onOpenSubtitle)
            }
            SectionHeader(stringResource(R.string.project_title))
            Group {
                ListRow(stringResource(R.string.project_save), icon = Icons.Outlined.Save, subtitle = stringResource(R.string.project_save_hint), onClick = onSaveProject)
                HairlineDivider()
                ListRow(stringResource(R.string.project_open), icon = Icons.Outlined.FolderOpen, enabled = !locked, onClick = onOpenProject)
            }
            Spacer(Modifier.height(Dimens.S3))
        }
    }
}

/** Bagian yang dibuka-tutup di tab Kontrol tetap seperti terakhir selama aplikasi hidup. */
private val openFolds = mutableStateMapOf<String, Boolean>()

@Composable
private fun Fold(key: String, title: Int, initial: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val open = openFolds[key] ?: initial
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.Button) { openFolds[key] = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(title), style = YukType.TitleSmall, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
            Icon(
                if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                stringResource(if (open) R.string.fold_close else R.string.fold_open), tint = YukColors.TextSecondary,
            )
        }
        if (open) {
            content()
            Spacer(Modifier.height(Dimens.S2))
        }
        HairlineDivider()
    }
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(YukColors.Surface), content = content)
}

// =============================================================== Footer

@Composable
fun StudioFooter(
    engine: EngineState,
    recordElapsed: Long,
    onRecord: () -> Unit,
    onGoLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(YukColors.Black)) {
        HairlineDivider()
        RecordLiveButtons(
            recording = engine.recording,
            recordText = if (engine.recording) formatDuration(recordElapsed) else stringResource(R.string.action_record),
            onRecord = onRecord,
            isLive = engine.isActive,
            liveText = stringResource(if (engine.isActive) R.string.action_end_live else R.string.action_go_live),
            onLive = onGoLive,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.S2, vertical = 8.dp),
        )
    }
}

// =============================================================== Chip scene (portrait)

/** Pindah scene sekali tap tepat di bawah panggung. */
@Composable
fun SceneChips(
    scenes: List<Scene>,
    programId: String,
    editingId: String,
    studioMode: Boolean,
    isLive: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    // Tombol scene yang dipilih digeser ke bagian yang terlihat, juga kalau dipilih dari tempat lain.
    val active = if (studioMode) editingId else programId
    val shown = remember { BringIntoViewRequester() }
    val scroll = rememberScrollState()
    // Lebar barisnya baru diketahui setelah tersusun, dan berubah saat panel atau tombol live muncul.
    LaunchedEffect(active, scenes.size, scroll.maxValue) { shown.bringIntoView() }
    Row(
        modifier.fadingEnd(scroll).horizontalScroll(scroll).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        scenes.forEach { s ->
            val isProgram = s.id == programId
            val isPreview = studioMode && s.id == editingId && !isProgram
            val border = when {
                isProgram && isLive -> YukColors.Live
                isProgram -> YukColors.TextPrimary
                isPreview -> YukColors.Success
                else -> YukColors.BorderStrong
            }
            Row(
                (if (s.id == active) Modifier.bringIntoViewRequester(shown) else Modifier)
                    .height(36.dp)
                    .background(if (isProgram) YukColors.TextPrimary else YukColors.Black, PillShape)
                    .border(1.dp, border, PillShape)
                    .clickable { onSelect(s.id) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isProgram && isLive) {
                    BlinkingDot(YukColors.Live, 6.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    s.name.uppercase(),
                    style = YukType.LabelSmall,
                    color = if (isProgram) YukColors.Black else YukColors.TextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

fun transitionName(t: TransitionType): Int = when (t) {
    TransitionType.Cut -> R.string.transition_cut
    TransitionType.Fade -> R.string.transition_fade
    TransitionType.Slide -> R.string.transition_slide
    TransitionType.Wipe -> R.string.transition_wipe
    TransitionType.Stinger -> R.string.transition_stinger
    TransitionType.Move -> R.string.transition_move
}

/** Grafik kecil bitrate 60 detik terakhir; garis putus = target. */
@Composable
fun BitrateSparkline(stats: StreamStats, modifier: Modifier = Modifier) {
    val color = when (stats.quality) {
        NetworkQuality.Good -> YukColors.Success
        NetworkQuality.Fair -> YukColors.Warning
        NetworkQuality.Poor -> YukColors.Live
        NetworkQuality.Unknown -> YukColors.TextSecondary
    }
    androidx.compose.foundation.Canvas(modifier.width(64.dp).height(20.dp)) {
        val pts = stats.history
        val top = maxOf(stats.targetBitrateKbps, pts.maxOrNull() ?: 0, 1).toFloat() * 1.1f
        val ty = size.height * (1f - stats.targetBitrateKbps / top)
        drawLine(YukColors.BorderStrong, Offset(0f, ty), Offset(size.width, ty),
            strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        if (pts.size < 2) return@Canvas
        val step = size.width / 59f
        val start = size.width - step * (pts.size - 1)
        val path = Path()
        pts.forEachIndexed { i, v ->
            val x = start + i * step
            val y = size.height * (1f - v / top)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 1.5.dp.toPx()))
    }
}

/** Tombol efek suara: tap = putar/berhenti, tekan lama = hapus. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SoundPadButton(title: String, playing: Boolean, onPlay: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .height(44.dp)
            .background(if (playing) YukColors.Accent else YukColors.Black, PillShape)
            .border(1.dp, if (playing) YukColors.Accent else YukColors.BorderStrong, PillShape)
            .clip(PillShape)
            .combinedClickable(onClick = onPlay, onLongClick = onRemove)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, style = YukType.LabelSmall, color = if (playing) YukColors.OnAccent else YukColors.TextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun gainDb(g: Float): String =
    if (g <= 0.001f) "-∞ dB" else String.format(Locale.US, "%+.1f dB", 20f * log10(g))

private fun panLabel(p: Float): String = when {
    abs(p) < 0.05f -> "C"
    p < 0 -> "L${(-p * 100).roundToInt()}"
    else -> "R${(p * 100).roundToInt()}"
}

private fun snapEq(v: Float): Float = if (abs(v) < 0.6f) 0f else (v * 2).roundToInt() / 2f

private fun eqLabel(db: Float): String =
    if (db == 0f) "0 dB" else String.format(Locale.US, "%+.1f dB", db)

/** Satu kelompok masukan suara. Tombolnya turun ke baris berikutnya, jadi tidak ada yang tersembunyi di samping. */
@Composable
private fun InputGroup(title: Int, options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Spacer(Modifier.height(Dimens.S1))
    Text(stringResource(title), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(4.dp))
    SegmentedPills(options.map { it.second }, options.indexOfFirst { it.first == selected }, { onSelect(options[it].first) }, wrap = true)
}

/** Nama masukan suara: yang dari HP memakai nama yang mudah dipahami, yang dari USB memakai nama asli perangkatnya. */
@Composable
private fun inputName(d: InputDevice, all: List<InputDevice>): String {
    val name = when (d.kind) {
        InputKind.Phone -> stringResource(R.string.input_phone)
        InputKind.Headset -> stringResource(R.string.input_headset)
        InputKind.Bluetooth -> stringResource(R.string.input_bluetooth)
        InputKind.Capture, InputKind.Usb -> d.original
    }
    val n = all.numberOf(d)
    return if (n > 0) "$name $n" else name
}
