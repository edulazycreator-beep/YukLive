package com.yuklive.app.feature.studio

import com.yuklive.app.core.Edition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.stream.EngineState
import com.yuklive.app.stream.NetworkQuality
import androidx.compose.ui.text.style.TextOverflow
import com.yuklive.app.stream.RelayStatus
import com.yuklive.app.stream.StreamPhase
import com.yuklive.app.stream.StreamStats
import com.yuklive.app.stream.gl.PreviewPerf
import com.yuklive.app.ui.components.BlinkingDot
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.formatDuration
import java.util.Locale
import kotlin.math.roundToInt

internal val TOOL_RAIL = 64.dp

private val small @Composable get() = YukType.LabelSmall.copy(letterSpacing = TextUnit.Unspecified)

/** Ikon dengan nama kecil di bawahnya. [on] null = bukan tombol nyala/mati. */
@Composable
private fun RailTool(icon: ImageVector, name: String, height: Dp, on: Boolean? = null, onClick: () -> Unit) {
    val tint = if (on == true) YukColors.AccentSoft else YukColors.TextPrimary
    Box(
        Modifier.fillMaxWidth().height(height).then(
            if (on == null) Modifier.clickable(role = Role.Button, onClick = onClick)
            else Modifier.toggleable(on, role = Role.Switch, onValueChange = { onClick() }),
        ),
    ) {
        if (on == true) Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(24.dp).background(YukColors.Accent, PillShape))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            // Kalau tempatnya tidak cukup untuk namanya, ikonnya saja: lebih baik daripada terpotong.
            val named = height >= 36.dp
            Icon(icon, if (named) null else name, tint = tint, modifier = Modifier.size(20.dp))
            if (named) Text(name, style = small, color = tint, maxLines = 1)
        }
    }
}

/**
 * Landscape: alat Studio dan info siaran berdiri di tepi kiri. Bar mendatar di atas dan bawah memakan tinggi,
 * padahal tinggilah yang menentukan besar gambar di layar landscape.
 */
@Composable
internal fun ToolRail(
    engine: EngineState,
    stats: StreamStats,
    perf: PreviewPerf,
    elapsedMs: Long,
    onExit: () -> Unit,
    multiview: Boolean,
    onMultiview: (Boolean) -> Unit,
    /** null = scene ini tidak memakai kamera HP. */
    cameraPanel: Boolean?,
    onCameraPanel: (Boolean) -> Unit,
    aiOn: Boolean,
    onAi: () -> Unit,
    big: Boolean,
    onBig: (Boolean) -> Unit,
    undo: Pair<Boolean, Boolean>,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    Column(Modifier.fillMaxHeight().width(TOOL_RAIL).background(YukColors.Black), horizontalAlignment = Alignment.CenterHorizontally) {
        DockIcon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), size = 40.dp, onClick = onExit)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val count = if (cameraPanel != null) 4 else 3
            // Layar yang pendek: tombolnya dirapatkan supaya tombol urungkan di bawahnya tidak terpotong.
            val step = ((maxHeight - 36.dp) / count).coerceIn(30.dp, 52.dp)
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RailTool(Icons.Outlined.GridView, stringResource(R.string.multiview_title), step, multiview) { onMultiview(!multiview) }
                if (cameraPanel != null) RailTool(Icons.Outlined.Videocam, stringResource(R.string.bar_camera), step, cameraPanel) { onCameraPanel(!cameraPanel) }
                RailTool(Icons.Outlined.AutoAwesome, "AI", step, if (aiOn) true else null, onAi)
                RailTool(if (big) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, stringResource(if (big) R.string.stage_normal else R.string.stage_big), step, big) { onBig(!big) }
                Row {
                    Half(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.action_undo), undo.first, onUndo)
                    Half(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.action_redo), undo.second, onRedo)
                }
            }
        }
        RailStatus(engine, stats, perf, elapsedMs)
    }
}

@Composable
private fun Half(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(TOOL_RAIL / 2, 36.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) YukColors.TextPrimary else YukColors.TextDisabled, modifier = Modifier.size(20.dp))
    }
}

/** Yang terpenting selalu terlihat; ketuk untuk angka lengkapnya. */
@Composable
private fun RailStatus(engine: EngineState, stats: StreamStats, perf: PreviewPerf, elapsedMs: Long) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.status_details)
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = title) { open = true }.padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val (name, color) = when (engine.phase) {
                StreamPhase.Live -> stringResource(R.string.rail_live) to YukColors.Live
                StreamPhase.Idle -> stringResource(R.string.status_offline) to YukColors.TextDisabled
                else -> stringResource(R.string.rail_connecting) to YukColors.Warning
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlinkingDot(color, 6.dp, blinking = engine.isActive)
                Spacer(Modifier.width(5.dp))
                Text(name, style = small, color = if (engine.isActive) YukColors.TextPrimary else YukColors.TextSecondary, maxLines = 1)
            }
            if (engine.isActive) {
                Text(formatDuration(elapsedMs), style = small, color = YukColors.TextPrimary, maxLines = 1)
                Text(String.format(Locale.getDefault(), "%.1f Mbps", stats.bitrateKbps / 1000f), style = small, color = qualityColor(stats.quality), maxLines = 1)
            }
            val d = engine.device
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                d.temperatureC?.let { Text("${it.roundToInt()}°", style = small, color = if (d.isHot) YukColors.Warning else YukColors.TextSecondary) }
                d.batteryPercent?.let { Text("$it%", style = small, color = if (d.isBatteryLow) YukColors.Warning else YukColors.TextSecondary) }
            }
        }
        StudioMenu(open, { open = false }) { StatusDetails(engine, stats, perf, elapsedMs) }
    }
}

private fun qualityColor(q: NetworkQuality): Color = when (q) {
    NetworkQuality.Good -> YukColors.Success
    NetworkQuality.Fair -> YukColors.Warning
    NetworkQuality.Poor -> YukColors.Live
    NetworkQuality.Unknown -> YukColors.TextSecondary
}

@Composable
private fun StatusDetails(engine: EngineState, stats: StreamStats, perf: PreviewPerf, elapsedMs: Long) {
    val rows = buildList {
        if (engine.isActive) {
            if (engine.relays.isEmpty()) add(Triple(stringResource(R.string.session_destination), engine.destinationName.orEmpty(), YukColors.TextPrimary))
            else {
                val (state, tint) = when {
                    engine.lostMain != null -> R.string.multi_failed to YukColors.Live
                    engine.phase == StreamPhase.Live -> R.string.multi_live to YukColors.Success
                    else -> R.string.multi_connecting to YukColors.Warning
                }
                add(Triple(engine.mainName, stringResource(state), tint))
                engine.relays.forEach { r ->
                    add(when (r.status) {
                        RelayStatus.Live -> Triple(r.name, stringResource(R.string.multi_live), YukColors.Success)
                        RelayStatus.Failed -> Triple(r.name, stringResource(R.string.multi_failed), YukColors.Live)
                        else -> Triple(r.name, stringResource(R.string.multi_connecting), YukColors.Warning)
                    })
                }
            }
            add(Triple(stringResource(R.string.session_duration), formatDuration(elapsedMs), YukColors.TextPrimary))
            add(Triple(stringResource(R.string.detail_sent), stringResource(R.string.studio_bitrate_value, stats.bitrateKbps), qualityColor(stats.quality)))
            add(Triple(stringResource(R.string.detail_target), stringResource(R.string.studio_bitrate_value, stats.targetBitrateKbps), YukColors.TextPrimary))
            add(Triple(stringResource(R.string.detail_fps), "${stats.fps}", YukColors.TextPrimary))
            add(Triple(stringResource(R.string.session_dropped), "${stats.droppedFrames}", if (stats.droppedFrames > 0) YukColors.Warning else YukColors.TextPrimary))
        }
        if (perf.fps > 0) add(Triple(stringResource(R.string.detail_preview), stringResource(R.string.detail_preview_value, perf.fps, perf.frameMs),
            if (perf.fps < engine.settings.fps * 0.85f) YukColors.Warning else YukColors.TextPrimary))
        val d = engine.device
        d.temperatureC?.let { add(Triple(stringResource(R.string.detail_temp), stringResource(R.string.studio_temp_value, it.roundToInt()), if (d.isHot) YukColors.Warning else YukColors.TextPrimary)) }
        d.batteryPercent?.let { p ->
            val left = engine.batteryMinutesLeft?.let { " " + stringResource(R.string.studio_battery_left, it / 60, it % 60) }.orEmpty()
            add(Triple(stringResource(R.string.detail_battery), stringResource(R.string.studio_battery_value, p) + left, if (d.isBatteryLow) YukColors.Warning else YukColors.TextPrimary))
        }
    }
    Column(Modifier.widthIn(min = 232.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { (k, v, c) ->
            Row(Modifier.fillMaxWidth()) {
                Text(k, style = YukType.BodySmall, color = YukColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(104.dp))
                Text(v, style = YukType.BodySmall, color = c, maxLines = 1)
            }
        }
        if (engine.isActive) BitrateSparkline(stats, Modifier.padding(top = 4.dp))
    }
}

/** Panel yang ditutup (landscape): tab, REC, dan LIVE. Ukurannya mengikuti tinggi layar, supaya tidak ada yang terpotong. */
@Composable
internal fun DockRail(
    engine: EngineState,
    labels: Map<DockTab, String>,
    onExpand: (DockTab) -> Unit,
    onRecord: () -> Unit,
    onGoLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.background(YukColors.Black)) {
        val tabs = ((maxHeight - 112.dp) / DockTab.entries.size).coerceIn(42.dp, 58.dp)
        Column(Modifier.fillMaxHeight().fillMaxWidth().padding(end = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                DockTab.entries.forEach { t -> RailTool(dockIcon(t), labels.getValue(t), tabs) { onExpand(t) } }
            }
            RailButton(
                stringResource(R.string.rail_rec), YukColors.TextPrimary, Modifier.border(1.dp, YukColors.BorderStrong, RailShape), stringResource(R.string.action_record), onRecord,
            ) {
                if (engine.recording) BlinkingDot(YukColors.Live, 13.dp) else Box(Modifier.size(13.dp).background(YukColors.Live, PillShape))
            }
            Spacer(Modifier.height(6.dp))
            val live = engine.isActive
            val ink = if (live) YukColors.OnLive else YukColors.OnAccent
            RailButton(
                stringResource(if (live) R.string.rail_end else R.string.rail_live), ink,
                Modifier.background(if (live) YukColors.Live else YukColors.Accent, RailShape),
                stringResource(if (live) R.string.action_end_live else R.string.action_go_live), onGoLive,
            ) { Icon(if (live) Icons.Outlined.Stop else Icons.Outlined.Sensors, null, tint = ink, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.height(4.dp))
        }
    }
}

private val RailShape = RoundedCornerShape(14.dp)

@Composable
private fun RailButton(text: String, ink: Color, look: Modifier, label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(
        look.size(58.dp, 46.dp).clip(RailShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) { icon() }
        Text(text, style = small, color = ink, maxLines = 1)
    }
}

/** Tombol yang hanya ada selama live atau merekam. */
internal class LiveActions(
    val markers: Int, val onMarker: () -> Unit, val replaySeconds: Int, val onReplay: () -> Unit, val replaying: Boolean, val onPlayReplay: () -> Unit,
)

/**
 * Satu baris di bawah panggung: scene, kontrol media, dan tombol live. Kosong kalau tidak ada yang perlu
 * dikontrol, jadi tempatnya dipakai panggung.
 */
@Composable
internal fun StageBar(
    chips: (@Composable (Modifier) -> Unit)?,
    media: List<OverlayLayer>,
    actions: LiveActions?,
    mediaBar: @Composable (Modifier) -> Unit,
) {
    if (chips == null && media.isEmpty() && actions == null) return
    HairlineDivider()
    BoxWithConstraints(Modifier.fillMaxWidth().background(YukColors.Black)) {
        val width = maxWidth
        val split = chips != null && media.isNotEmpty() && width < 520.dp
        Column {
            if (split) mediaBar(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    chips == null && media.isEmpty() -> Spacer(Modifier.weight(1f))
                    media.isEmpty() || split -> chips?.invoke(Modifier.weight(1f))
                    else -> {
                        if (chips != null) {
                            chips(Modifier.widthIn(max = width * (if (actions != null) 0.32f else 0.4f)))
                            Box(Modifier.width(1.dp).height(28.dp).background(YukColors.Border))
                        }
                        mediaBar(Modifier.weight(1f))
                    }
                }
                actions?.let { Actions(it) }
            }
        }
    }
}

@Composable
private fun Actions(a: LiveActions) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            DockIcon(Icons.Outlined.BookmarkAdd, stringResource(R.string.marker_add), size = 44.dp, onClick = a.onMarker)
            if (a.markers > 0) Text("${a.markers}", style = small, color = YukColors.AccentSoft, modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp))
        }
        if (a.replaySeconds > 0) {
            DockIcon(Icons.Outlined.Replay, stringResource(R.string.replay_save), size = 44.dp, onClick = a.onReplay)
            if (Edition.PRO) Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = a.onPlayReplay), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.SlowMotionVideo, stringResource(if (a.replaying) R.string.replay_stop else R.string.replay_play),
                    tint = if (a.replaying) YukColors.Live else YukColors.TextPrimary, modifier = Modifier.size(20.dp))
            }
        }
    }
}
