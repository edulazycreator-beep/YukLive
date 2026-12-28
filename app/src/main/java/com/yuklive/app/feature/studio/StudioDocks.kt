package com.yuklive.app.feature.studio

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Replay
import com.yuklive.app.overlay.OverlayLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.ViewWeek
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Scoreboard
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.MixerState
import com.yuklive.app.core.destination.DestinationState
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayDocument
import com.yuklive.app.overlay.Scene
import com.yuklive.app.stream.EngineState
import com.yuklive.app.stream.NetworkQuality
import com.yuklive.app.stream.StreamPhase
import com.yuklive.app.stream.StreamStats
import com.yuklive.app.ui.components.BlinkingDot
import com.yuklive.app.ui.components.GoLiveButton
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.SectionHeader
import com.yuklive.app.ui.components.StatusBadge
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.formatDuration
import kotlin.math.roundToInt

enum class DockTab { Scenes, Overlay, Audio, Controls }

fun dockIcon(tab: DockTab): ImageVector = when (tab) {
    DockTab.Scenes -> Icons.Outlined.Dashboard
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
        if (scroll.canScrollForward) {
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
    perf: com.yuklive.app.stream.gl.PreviewPerf = com.yuklive.app.stream.gl.PreviewPerf(),
    /** Layar sempit (portrait): info siaran di baris sendiri, supaya tidak terpotong tombol. */
    stacked: Boolean = false,
    /** Mode Mudah: tombol untuk pindah ke tampilan lengkap. */
    onFullMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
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
                        tint = YukColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${engine.settings.replaySpeed}%", style = YukType.Mono, color = YukColors.TextPrimary)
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
            if (perf.fps > 0 && !perfSlow && !engine.isActive && stacked) Stat(stringResource(R.string.studio_perf_ok, perf.fps))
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
    BoxWithConstraints(modifier.fillMaxWidth().background(YukColors.Black)) {
      // HP kecil: status ON-AIR juga pindah ke baris sendiri, jangan sampai terpotong.
      val twoRows = stacked || (onMultiview != null && maxWidth < 440.dp)
      Column {
        Row(Modifier.fillMaxWidth().height(BAR_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            DockIcon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onClick = onExit)
            if (onMultiview != null) BarTool(Icons.Outlined.GridView, stringResource(R.string.multiview_title), multiview) { onMultiview(!multiview) }
            if (cameraPanel != null) BarTool(Icons.Outlined.CameraAlt, stringResource(R.string.bar_camera), cameraPanel) { onCameraPanel(!cameraPanel) }
            if (onAi != null) BarTool(Icons.Outlined.AutoAwesome, "AI", if (aiOn) true else null, onAi)
            if (undo != null) {
                DockIcon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.action_undo), enabled = undo.first, onClick = onUndo)
                DockIcon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.action_redo), enabled = undo.second, onClick = onRedo)
            }
            if (twoRows) Spacer(Modifier.weight(1f)) else info(Modifier.weight(1f).height(BAR_HEIGHT))
            if (onFullMode != null) {
                PillButton(stringResource(R.string.mode_full), onClick = onFullMode, variant = PillVariant.Secondary, height = 40.dp,
                    modifier = Modifier.padding(end = Dimens.S1))
            }
        }
        if (twoRows) info(Modifier.fillMaxWidth().height(if (engine.isActive || engine.recording) 40.dp else 28.dp).padding(start = Dimens.S1))
      }
    }
}

@Composable
private fun Stat(text: String, color: androidx.compose.ui.graphics.Color = YukColors.TextSecondary) {
    Text(text, style = YukType.Mono, color = color)
}

@Composable
private fun IconStat(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
        Text(text, style = YukType.Mono, color = color)
    }
}

// =============================================================== Dock

@Composable
fun DockTabs(
    tabs: List<DockTab>,
    selected: DockTab,
    onSelect: (DockTab) -> Unit,
    labels: Map<DockTab, String>,
    collapsed: Boolean = false,
    collapseIcon: ImageVector? = null,
    onToggleCollapse: (() -> Unit)? = null,
) {
    BoxWithConstraints {
      val small = maxWidth < 320.dp
      Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        tabs.forEach { t ->
            val sel = t == selected && !collapsed
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    labels.getValue(t).uppercase(), style = if (small) YukType.LabelSmall else YukType.Label, maxLines = 1,
                    color = if (sel) YukColors.TextPrimary else YukColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(0.6f).height(2.dp).background(if (sel) YukColors.Accent else YukColors.Black))
            }
        }
        if (onToggleCollapse != null && collapseIcon != null) {
            Box(Modifier.width(1.dp).height(24.dp).background(YukColors.Border))
            DockIcon(collapseIcon, stringResource(if (collapsed) R.string.dock_expand else R.string.dock_minimize), onClick = onToggleCollapse)
        }
      }
    }
    HairlineDivider()
}

/**
 * Dock yang di-minimize (landscape): rel tipis berisi ikon tab, REC, dan LIVE,
 * supaya panggung hampir selebar layar.
 */
@Composable
fun CollapsedDockRail(
    engine: EngineState,
    labels: Map<DockTab, String>,
    onExpand: (DockTab?) -> Unit,
    onRecord: () -> Unit,
    onGoLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxHeight().width(72.dp).background(YukColors.Black).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DockIcon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.dock_expand)) { onExpand(null) }
        HairlineDivider(Modifier.width(40.dp))
        // Ikon tab boleh digeser di layar pendek; REC dan LIVE selalu utuh di bawah.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            DockTab.entries.forEach { t ->
                Column(
                    Modifier.width(72.dp).height(48.dp).clickable(role = Role.Button) { onExpand(t) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(dockIcon(t), null, tint = YukColors.TextSecondary, modifier = Modifier.size(20.dp))
                    Text(labels.getValue(t), style = YukType.LabelSmall.copy(letterSpacing = TextUnit.Unspecified), color = YukColors.TextSecondary, maxLines = 1)
                }
            }
        }
        // REC
        Box(
            Modifier
                .size(48.dp)
                .border(1.dp, YukColors.BorderStrong, PillShape)
                .clip(PillShape)
                .clickable(onClick = onRecord),
            contentAlignment = Alignment.Center,
        ) {
            if (engine.recording) BlinkingDot(YukColors.Live, 14.dp)
            else Box(Modifier.size(14.dp).background(YukColors.Live, PillShape))
        }
        Spacer(Modifier.height(Dimens.S1))
        // LIVE
        val live = engine.isActive
        Box(
            Modifier
                .size(56.dp)
                .background(if (live) YukColors.Live else YukColors.Accent, PillShape)
                .clip(PillShape)
                .clickable(onClick = onGoLive),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(if (live) R.string.rail_end else R.string.rail_live),
                style = YukType.LabelSmall,
                color = if (live) YukColors.TextPrimary else YukColors.OnAccent,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(Dimens.S1))
    }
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
fun DockIcon(icon: ImageVector, label: String, enabled: Boolean = true, size: androidx.compose.ui.unit.Dp = 48.dp, onClick: () -> Unit) {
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
                        androidx.compose.material3.HorizontalDivider(color = YukColors.Border)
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
private fun StudioMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.material3.DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = YukColors.Surface,
        shape = com.yuklive.app.ui.theme.SharpShape,
        border = androidx.compose.foundation.BorderStroke(1.dp, YukColors.BorderStrong),
        content = content,
    )
}

@Composable
private fun StudioMenuItem(text: String, danger: Boolean = false, onClick: () -> Unit) {
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(text, style = YukType.Body, color = if (danger) YukColors.Live else YukColors.TextPrimary) },
        onClick = onClick,
    )
}

@Composable
private fun SceneTag(text: String, color: androidx.compose.ui.graphics.Color) {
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
    ToTop, Up, Down, ToBottom, ToggleVisible, ToggleLock, Delete,
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
                DockIcon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.action_move_up)) { onAction(selected, SourceAction.Up) }
                DockIcon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.action_move_down)) { onAction(selected, SourceAction.Down) }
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
                com.yuklive.app.ui.components.PillButton(stringResource(R.string.add_input), onClick = onAdd, icon = Icons.Outlined.Add, height = 40.dp)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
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
                        // Gembok hanya muncul kalau terkunci; menguncinya lewat menu.
                        if (layer != null && layer.locked) {
                            DockIcon(Icons.Outlined.Lock, stringResource(R.string.dock_unlock)) { onToggleLock(layer.id) }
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
    val visual = layer != null && layer.type != LayerType.Music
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
        if (layer != null) {
            entry(R.string.action_rename, SourceAction.Rename)
            entry(R.string.action_duplicate, SourceAction.Duplicate)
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
        if (layer != null) {
            header(R.string.menu_order)
            entry(R.string.menu_to_top, SourceAction.ToTop)
            entry(R.string.action_move_up, SourceAction.Up)
            entry(R.string.action_move_down, SourceAction.Down)
            entry(R.string.menu_to_bottom, SourceAction.ToBottom)
        }
        androidx.compose.material3.HorizontalDivider(color = YukColors.Border)
        entry(R.string.dock_toggle_visible, SourceAction.ToggleVisible)
        if (visual) entry(if (layer?.locked == true) R.string.dock_unlock else R.string.dock_toggle_lock, SourceAction.ToggleLock)
        if (layer != null) entry(R.string.action_delete, SourceAction.Delete, danger = true)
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
    LayerType.Subtitle -> Icons.Outlined.Subtitles
    LayerType.Slideshow -> Icons.Outlined.Slideshow
    LayerType.QrCode -> Icons.Outlined.QrCode2
    LayerType.Scoreboard -> Icons.Outlined.Scoreboard
}

fun videoIcon(kind: SourceKind): ImageVector = when (kind) {
    SourceKind.Camera -> Icons.Outlined.CameraAlt
    SourceKind.Usb -> Icons.Outlined.Usb
    SourceKind.Wifi -> Icons.Outlined.Wifi
    SourceKind.ColorBar -> Icons.Outlined.ViewWeek
    SourceKind.Media -> Icons.Outlined.PermMedia
    SourceKind.Screen -> Icons.Outlined.ScreenShare
    SourceKind.SecondCamera -> Icons.Outlined.Cameraswitch
    SourceKind.Ndi -> Icons.Outlined.Lan
    SourceKind.Color -> Icons.Outlined.Palette
    SourceKind.Web -> Icons.Outlined.Language
    SourceKind.Phone -> Icons.Outlined.PhoneAndroid
    SourceKind.None -> Icons.Outlined.AddBox
}

// =============================================================== Audio

@Composable
fun AudioPanel(
    mixer: MixerState,
    onMasterMute: (Boolean) -> Unit,
    onChannelMute: (AudioChannel, Boolean) -> Unit,
    onGain: (AudioChannel, Float) -> Unit,
    onSelectMic: (Int) -> Unit,
    onRefreshMics: () -> Unit,
    onNoiseMode: (Boolean, Boolean) -> Unit,
    noiseAiAvailable: Boolean,
    onLimiter: (Boolean) -> Unit,
    sounds: com.yuklive.app.audio.SoundBoardState,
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
            AudioChannel.entries.forEach { ch ->
                val cs = mixer.channels.getValue(ch)
                Column(Modifier.padding(horizontal = Dimens.S2, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(channelLabel(ch)), style = YukType.Body, modifier = Modifier.weight(1f),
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
                    PeakMeter(if (cs.muted || mixer.masterMuted) 0f else cs.level)
                    com.yuklive.app.ui.components.YukSlider(value = cs.gain, onValueChange = { onGain(ch, it) }, valueRange = 0f..2f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.mixer_pan), style = YukType.LabelSmall, color = YukColors.TextSecondary)
                        com.yuklive.app.ui.components.YukSlider(
                            value = cs.pan, onValueChange = { v -> onPan(ch, if (kotlin.math.abs(v) < 0.06f) 0f else v) },
                            valueRange = -1f..1f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(panLabel(cs.pan), style = YukType.Mono, color = YukColors.TextSecondary,
                            modifier = Modifier.width(36.dp).combinedClickable(onClick = {}, onLongClick = { onPan(ch, 0f) }))
                    }
                    if (ch == AudioChannel.Mic) {
                        val mics = listOf(0 to stringResource(R.string.mixer_default_mic)) + mixer.inputDevices.map { it.id to it.name }
                        Text(stringResource(R.string.mixer_mic_device), style = YukType.LabelSmall, color = YukColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        ScrollPills(mics.map { it.second }, mics.indexOfFirst { it.first == mixer.micDeviceId }.coerceAtLeast(0), { onSelectMic(mics[it].first) })
                        if (mixer.micError) {
                            Spacer(Modifier.height(6.dp))
                            StatusBanner(stringResource(R.string.mixer_mic_error), YukColors.Live)
                        }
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
                    LabeledSlider(stringResource(R.string.audio_comp_ratio), String.format(java.util.Locale.US, "%.1f:1", mixer.compRatio),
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
    onManageDestinations: () -> Unit,
    onUpdateSettings: ((StreamSettings) -> StreamSettings) -> Unit,
    onBitrate: (Int) -> Unit,
    onRecordWithLive: (Boolean) -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickStinger: () -> Unit = {},
    multiview: Boolean = false,
    onMultiview: (Boolean) -> Unit = {},
    prompterOn: Boolean = false,
    onPrompter: (Boolean) -> Unit = {},
    onEditPrompter: () -> Unit = {},
    remote: com.yuklive.app.stream.RemoteState = com.yuklive.app.stream.RemoteState(),
    onRemote: (Boolean) -> Unit = {},
    scenes: List<Scene> = emptyList(),
    /** Papan skor yang bisa diubah langsung dari sini. */
    scoreboards: List<OverlayLayer> = emptyList(),
    onScore: (String, Boolean, Int) -> Unit = { _, _, _ -> },
    /** Bagian Otomatis & AI. */
    automation: @Composable () -> Unit = {},
    onEasyMode: () -> Unit = {},
    onGuide: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val s = engine.settings
    val locked = engine.isActive || engine.recording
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
            Spacer(Modifier.height(Dimens.S1))
            Group {
                ListRow(stringResource(R.string.mode_easy), subtitle = stringResource(R.string.mode_easy_switch), showChevron = true, onClick = onEasyMode)
                HairlineDivider()
                ListRow(stringResource(R.string.guide_open), icon = Icons.Outlined.Info, showChevron = true, onClick = onGuide)
            }
            Fold("show", R.string.fold_show, initial = true) {
            Group {
                ToggleRow(stringResource(R.string.studio_mode), studioMode, onStudioMode, subtitle = stringResource(R.string.studio_mode_hint))
                HairlineDivider()
                ToggleRow(stringResource(R.string.multiview_title), multiview, onMultiview, subtitle = stringResource(R.string.multiview_hint))
            }
            SectionHeader(stringResource(R.string.quick_section_transition))
            ScrollPills(
                TransitionType.entries.map { stringResource(transitionName(it)) },
                s.transition.ordinal, { i -> onUpdateSettings { it.copy(transition = TransitionType.entries[i]) } },
            )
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
                            val qr = remember(remote.url) { com.yuklive.app.core.device.NetworkUtils.qrBitmap(remote.url, 360) }
                            qr?.let {
                                androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.size(150.dp))
                                Spacer(Modifier.height(Dimens.S1))
                            }
                            Text(remote.url, style = YukType.Mono, color = YukColors.TextPrimary)
                            Text(stringResource(R.string.remote_pin, remote.pin), style = YukType.Title, color = YukColors.TextPrimary)
                        }
                    }
                }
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
                        trailing = { PillToggle(d.id == destinations.selected?.id, { onSelectDestination(d.id) }, enabled = !engine.isActive) },
                    )
                }
                if (destinations.destinations.isNotEmpty()) HairlineDivider()
                ListRow(stringResource(R.string.home_manage_destinations), showChevron = true, onClick = onManageDestinations)
            }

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
            var bitrate by remember(s.videoBitrateKbps) { mutableFloatStateOf(s.videoBitrateKbps.toFloat()) }
            LabeledSlider(
                stringResource(R.string.settings_video_bitrate),
                stringResource(R.string.studio_bitrate_value, bitrate.roundToInt()),
                bitrate, { bitrate = (it / 100f).roundToInt() * 100f },
                valueRange = StreamSettings.MinVideoBitrate.toFloat()..StreamSettings.MaxVideoBitrate.toFloat(),
            )
            LaunchedEffect(bitrate) {
                kotlinx.coroutines.delay(400)
                if (bitrate.roundToInt() != s.videoBitrateKbps) onBitrate(bitrate.roundToInt())
            }
            Group {
                ToggleRow(stringResource(R.string.dock_record_with_live), s.recordLocally, onRecordWithLive,
                    subtitle = stringResource(R.string.quick_record_hint))
            }

            }
            SectionHeader(stringResource(R.string.settings_section_manage))
            Group {
                ListRow(stringResource(R.string.screen_subtitle), icon = Icons.Outlined.Subtitles, showChevron = true, onClick = onOpenSubtitle)
                HairlineDivider()
                ListRow(stringResource(R.string.screen_settings), icon = Icons.Outlined.Settings, showChevron = true, onClick = onOpenSettings)
            }
            Spacer(Modifier.height(Dimens.S3))
        }
    }
}

/** Bagian yang dibuka-tutup di tab Kontrol tetap seperti terakhir selama aplikasi hidup. */
private val openFolds = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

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
    /** Tombol cepat mikrofon & kamera di samping Rekam; null = hanya Rekam dan Go Live. */
    quick: QuickActions? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(YukColors.Black)) {
        HairlineDivider()
        if (quick != null) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Dimens.S1, vertical = 8.dp)) {
                // Go Live tidak boleh menyempit: di layar kecil tombol cepatnya berkurang.
                val room = maxWidth
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    QuickButton(
                        if (engine.recording) formatDuration(recordElapsed) else stringResource(R.string.action_record), onRecord,
                    ) {
                        if (engine.recording) BlinkingDot(YukColors.Live, 18.dp) else Box(Modifier.size(18.dp).background(YukColors.Live, PillShape))
                    }
                    if (room >= 250.dp) QuickButton(
                        stringResource(if (quick.micOn) R.string.quick_mic_on else R.string.quick_mic_off), quick.onMic, alert = !quick.micOn,
                    ) {
                        Icon(if (quick.micOn) Icons.Outlined.Mic else Icons.Outlined.MicOff, null,
                            tint = if (quick.micOn) YukColors.TextPrimary else YukColors.Live, modifier = Modifier.size(22.dp))
                    }
                    if (quick.onFlip != null && room >= 300.dp) QuickButton(stringResource(R.string.quick_flip), quick.onFlip) {
                        Icon(Icons.Outlined.Cameraswitch, null, tint = YukColors.TextPrimary, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    GoLiveButton(
                        isLive = engine.isActive,
                        goLiveText = stringResource(R.string.action_go_live),
                        endText = stringResource(R.string.action_end_live),
                        onClick = onGoLive,
                        height = 52.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Dimens.S2, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.S1),
        ) {
            PillButton(
                text = if (engine.recording) formatDuration(recordElapsed) else stringResource(R.string.action_record),
                onClick = onRecord,
                variant = PillVariant.Secondary,
                height = 52.dp,
                leading = {
                    if (engine.recording) BlinkingDot(YukColors.Live, 10.dp)
                    else Box(Modifier.size(10.dp).background(YukColors.Live, PillShape))
                },
            )
            GoLiveButton(
                isLive = engine.isActive,
                goLiveText = stringResource(R.string.action_go_live),
                endText = stringResource(R.string.action_end_live),
                onClick = onGoLive,
                height = 52.dp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickButton(label: String, onClick: () -> Unit, alert: Boolean = false, icon: @Composable () -> Unit) {
    Column(
        Modifier.width(54.dp).height(52.dp).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.height(2.dp))
        Text(label, style = YukType.LabelSmall.copy(letterSpacing = TextUnit.Unspecified), maxLines = 1,
            color = if (alert) YukColors.Live else YukColors.TextPrimary)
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
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Dimens.S2, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(Dimens.S1),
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
                Modifier
                    .height(40.dp)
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
        drawLine(YukColors.BorderStrong, androidx.compose.ui.geometry.Offset(0f, ty), androidx.compose.ui.geometry.Offset(size.width, ty),
            strokeWidth = 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        if (pts.size < 2) return@Canvas
        val step = size.width / 59f
        val start = size.width - step * (pts.size - 1)
        val path = androidx.compose.ui.graphics.Path()
        pts.forEachIndexed { i, v ->
            val x = start + i * step
            val y = size.height * (1f - v / top)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
    }
}

/** Tombol efek suara: tap = putar/berhenti, tekan lama = hapus. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    if (g <= 0.001f) "-∞ dB" else String.format(java.util.Locale.US, "%+.1f dB", 20f * kotlin.math.log10(g))

private fun panLabel(p: Float): String = when {
    kotlin.math.abs(p) < 0.05f -> "C"
    p < 0 -> "L${(-p * 100).roundToInt()}"
    else -> "R${(p * 100).roundToInt()}"
}

/** Meter level ala OBS: hijau / kuning / merah + penanda puncak yang turun perlahan. */
@Composable
fun PeakMeter(level: Float, modifier: Modifier = Modifier) {
    var peak by remember { mutableStateOf(0f) }
    var peakAt by remember { mutableStateOf(0L) }
    val now = System.currentTimeMillis()
    if (level >= peak || now - peakAt > 1500) {
        peak = level
        peakAt = now
    }
    androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(6.dp)) {
        drawRect(YukColors.Border)
        val w = size.width * level.coerceIn(0f, 1f)
        val yellow = size.width * 0.7f
        val red = size.width * 0.9f
        drawRect(YukColors.Success, size = androidx.compose.ui.geometry.Size(minOf(w, yellow), size.height))
        if (w > yellow) drawRect(YukColors.Warning, androidx.compose.ui.geometry.Offset(yellow, 0f),
            androidx.compose.ui.geometry.Size(minOf(w, red) - yellow, size.height))
        if (w > red) drawRect(YukColors.Live, androidx.compose.ui.geometry.Offset(red, 0f),
            androidx.compose.ui.geometry.Size(w - red, size.height))
        val px = size.width * peak.coerceIn(0f, 1f)
        drawRect(YukColors.TextPrimary, androidx.compose.ui.geometry.Offset((px - 2f).coerceAtLeast(0f), 0f),
            androidx.compose.ui.geometry.Size(2f, size.height))
    }
}

private fun snapEq(v: Float): Float = if (kotlin.math.abs(v) < 0.6f) 0f else (v * 2).roundToInt() / 2f

private fun eqLabel(db: Float): String =
    if (db == 0f) "0 dB" else String.format(java.util.Locale.US, "%+.1f dB", db)
