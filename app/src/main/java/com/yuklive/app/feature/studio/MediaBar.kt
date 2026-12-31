package com.yuklive.app.feature.studio

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.yuklive.app.audio.radio.RadioStatus
import com.yuklive.app.overlay.isSound
import com.yuklive.app.ui.util.VisibleEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.SlideClocks
import com.yuklive.app.ui.components.YukSlider
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.MediaStatus
import com.yuklive.app.video.deck.DeckPlace
import kotlinx.coroutines.delay
import java.util.Locale

/** Input ini punya tombol sendiri di bar media. */
private fun OverlayLayer.hasControls(isVideoFile: (String?) -> Boolean): Boolean = when (type) {
    LayerType.Video -> when (videoSource) {
        SourceKind.Media -> isVideoFile(mediaUri)
        SourceKind.Playlist -> tracks.isNotEmpty()
        SourceKind.Deck, SourceKind.Web, SourceKind.Call -> mediaUri != null
        else -> false
    }
    LayerType.Music -> true
    LayerType.Radio -> !mediaUri.isNullOrBlank()
    LayerType.Slideshow -> slides.size > 1
    else -> false
}

internal fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/** Keadaan pemutar file video, diperbarui empat kali per detik. */
@Composable
internal fun rememberMediaStatus(layer: OverlayLayer, vm: StudioViewModel): MediaStatus? {
    var status by remember(layer.id, layer.mediaUri) { mutableStateOf(vm.mediaStatus(layer.id)) }
    VisibleEffect(layer.id, layer.mediaUri) {
        while (true) {
            status = vm.mediaStatus(layer.id)
            delay(250)
        }
    }
    return status
}

/** Posisi penggeser waktu: mengikuti jari selama digeser, lalu melompat ke sana. */
@Composable
internal fun rememberSeek(key: Any?, onSeek: (Long) -> Unit): Pair<Float?, (Float) -> Unit> {
    var target by remember(key) { mutableStateOf<Float?>(null) }
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        delay(200)
        onSeek(t.toLong())
        delay(300)
        target = null
    }
    return target to { target = it }
}

/**
 * Input yang punya tombol sendiri: yang sedang tayang dulu, lalu yang sedang disiapkan di scene lain. Musik dan radio
 * paling akhir, karena video atau presentasi lebih sering dikontrol.
 */
@Composable
internal fun rememberMediaInputs(onAir: List<OverlayLayer>, other: List<OverlayLayer>, vm: StudioViewModel): List<OverlayLayer> {
    val all = (onAir + other).distinctBy { it.id }
    // Jenis filenya dibaca di belakang layar. Yang belum bisa dibaca dicoba lagi, tidak dianggap foto.
    val files = remember { mutableStateMapOf<String, Boolean>() }
    val unknown = all.filter { it.type == LayerType.Video && it.videoSource == SourceKind.Media }.mapNotNull { it.mediaUri }.filter { it !in files }.distinct()
    LaunchedEffect(unknown) {
        repeat(20) {
            val left = unknown.filter { it !in files }
            if (left.isEmpty()) return@LaunchedEffect
            left.forEach { u -> withContext(Dispatchers.IO) { vm.mediaKind(u) }?.let { files[u] = it } }
            if (left.any { it !in files }) delay(700)
        }
    }
    fun pick(list: List<OverlayLayer>) = list.filter { l -> l.hasControls { files[it] == true } }.reversed().sortedBy { it.type.isSound }
    return pick(all.take(onAir.size)) + pick(all.drop(onAir.size))
}

/**
 * Bar media di bawah panggung: tombol untuk video, musik, presentasi, slideshow, halaman web, dan OPLCall di
 * scene ini, tanpa membuka properti. Kalau ada beberapa, tap ikonnya untuk memilih yang mana.
 */
@Composable
internal fun MediaBar(
    /** Hasil [rememberMediaInputs]. */
    list: List<OverlayLayer>,
    selectedKey: String?,
    vm: StudioViewModel,
    /** Layer di scene yang sedang tayang. */
    onAir: Set<String>,
    onOpen: (OverlayLayer) -> Unit,
    onWebControl: (OverlayLayer) -> Unit,
    onShareCall: (OverlayLayer) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    if (list.isEmpty()) return
    var picked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedKey) { if (list.any { it.id == selectedKey }) picked = selectedKey }
    val layer = list.firstOrNull { it.id == picked } ?: list.firstOrNull { it.visible } ?: list.first()
    BoxWithConstraints(modifier.background(YukColors.Surface)) {
        val wide = maxWidth >= 480.dp
        val tight = maxWidth < 300.dp
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Which(layer, list, wide, onPick = { picked = it }, onOpen = { onOpen(layer) })
            when {
                layer.type == LayerType.Music -> MusicButtons(vm)
                layer.type == LayerType.Radio -> RadioButtons(layer, vm)
                layer.type == LayerType.Slideshow -> SlideshowButtons(layer)
                layer.videoSource == SourceKind.Media || layer.videoSource == SourceKind.Playlist -> VideoButtons(layer, vm, wide, tight, layer.id in onAir)
                layer.videoSource == SourceKind.Deck -> DeckButtons(layer, vm) { onOpen(layer) }
                layer.videoSource == SourceKind.Web -> {
                    Spacer(Modifier.weight(1f))
                    TextTool(Icons.Outlined.TouchApp, stringResource(R.string.web_control)) { onWebControl(layer) }
                }
                layer.videoSource == SourceKind.Call -> CallButtons(layer, vm) { onShareCall(layer) }
            }
        }
    }
}

/** Ikon dan nama input yang sedang dikontrol. */
@Composable
private fun Which(layer: OverlayLayer, list: List<OverlayLayer>, wide: Boolean, onPick: (String) -> Unit, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.height(48.dp).clickable(role = Role.Button) { if (list.size > 1) menu = true else onOpen() }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (layer.type == LayerType.Video) videoIcon(layer.videoSource) else layerIcon(layer.type), layer.name,
                tint = YukColors.AccentSoft, modifier = Modifier.size(18.dp))
            if (list.size > 1) Text(" ${list.size}", style = YukType.LabelSmall, color = YukColors.TextSecondary)
            if (wide) {
                Spacer(Modifier.width(8.dp))
                Text(layer.name, style = YukType.BodySmall, color = YukColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(90.dp))
            }
        }
        StudioMenu(menu, { menu = false }) {
            list.forEach { l -> StudioMenuItem(l.name) { menu = false; onPick(l.id) } }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, enabled: Boolean = true, on: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(width = 40.dp, height = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (!enabled) YukColors.TextDisabled else if (on) YukColors.AccentSoft else YukColors.TextPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TextTool(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.height(48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = YukColors.AccentSoft, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = YukType.Body, color = YukColors.TextPrimary, maxLines = 1)
    }
}

/** Tombolnya selalu ada; selama videonya belum siap hanya diredupkan, tidak diganti tulisan. */
@Composable
private fun RowScope.VideoButtons(layer: OverlayLayer, vm: StudioViewModel, wide: Boolean, tight: Boolean, onAir: Boolean) {
    val st = rememberMediaStatus(layer, vm)
    val ready = st != null
    val list = layer.videoSource == SourceKind.Playlist
    val (target, drag) = rememberSeek(Triple(layer.id, layer.mediaUri, st?.index)) { vm.seekMedia(layer.id, it) }
    val total = st?.durationMs ?: 0L
    val position = st?.positionMs ?: 0L
    val length = total.coerceAtLeast(1L).toFloat()
    val at = (target ?: position.toFloat()).coerceIn(0f, length)
    val playing = st?.playing == true
    if (list) Tool(Icons.Outlined.SkipPrevious, stringResource(R.string.music_prev), ready) { vm.stepMedia(layer.id, -1) }
    else Tool(Icons.Outlined.SkipPrevious, stringResource(R.string.media_restart), ready) { vm.seekMedia(layer.id, 0L) }
    if (wide && !list) Tool(Icons.Outlined.Replay10, stringResource(R.string.media_back10), ready) { vm.seekMedia(layer.id, (position - 10_000).coerceAtLeast(0L)) }
    Tool(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(if (playing) R.string.media_pause else R.string.media_play), ready) { vm.toggleMedia(layer.id) }
    if (wide && !list) Tool(Icons.Outlined.Forward10, stringResource(R.string.media_forward10), ready) { vm.seekMedia(layer.id, (position + 10_000).coerceAtMost(total)) }
    if (list) Tool(Icons.Outlined.SkipNext, stringResource(R.string.music_next), ready) { vm.stepMedia(layer.id, 1) }
    YukSlider(at, drag, Modifier.weight(1f), valueRange = 0f..length, enabled = ready)
    Spacer(Modifier.width(6.dp))
    Text(
        when {
            !ready -> if (onAir) "0:00" else stringResource(R.string.media_not_on_air_short)
            list -> "${st!!.index + 1}/${st.count}" + if (wide) " · ${clock(at.toLong())}" else ""
            wide -> "${clock(at.toLong())} / ${clock(total)}"
            else -> clock((length - at).toLong())
        },
        style = YukType.Mono, color = YukColors.TextSecondary, maxLines = 1,
    )
    // Tempat sempit: penggeser waktunya lebih penting; ulang tetap ada di properti.
    if (!list) Tool(Icons.Outlined.History, stringResource(R.string.media_resume), on = layer.resume) { vm.editInput(layer.id) { it.copy(resume = !it.resume) } }
    if (!tight) Tool(Icons.Outlined.Repeat, stringResource(R.string.media_loop), on = layer.loop) { vm.editInput(layer.id) { it.copy(loop = !it.loop) } }
    MuteTool(layer.muted) { vm.editInput(layer.id) { it.copy(muted = !it.muted) } }
}

@Composable
private fun RowScope.RadioButtons(layer: OverlayLayer, vm: StudioViewModel) {
    val states by vm.radio.states.collectAsStateWithLifecycle()
    val st = states[layer.mediaUri]
    val line = st?.title?.takeIf { it.isNotBlank() && st.status == RadioStatus.Playing } ?: (layer.name + " · " + stringResource(radioStatusText(st?.status)))
    Text(line, style = YukType.BodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = if (st?.status == RadioStatus.Playing) YukColors.TextPrimary else YukColors.TextSecondary, modifier = Modifier.weight(1f))
    val on = st?.status == RadioStatus.Playing || st?.status == RadioStatus.Connecting
    Tool(if (on) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(if (on) R.string.media_pause else R.string.media_play), st != null) { vm.toggleRadio(layer) }
    MuteTool(layer.muted) { vm.editLayer(layer.id) { it.copy(muted = !it.muted) } }
}

@Composable
private fun MuteTool(muted: Boolean, onToggle: () -> Unit) =
    Tool(if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
        stringResource(if (muted) R.string.media_unmute else R.string.media_mute), on = !muted, onClick = onToggle)

@Composable
private fun RowScope.MusicButtons(vm: StudioViewModel) {
    val music by vm.music.state.collectAsStateWithLifecycle()
    Text(music.current?.title ?: stringResource(R.string.music_empty_short), style = YukType.BodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = if (music.playing) YukColors.TextPrimary else YukColors.TextSecondary, modifier = Modifier.weight(1f))
    val any = music.tracks.isNotEmpty()
    Tool(Icons.Outlined.SkipPrevious, stringResource(R.string.music_prev), any, onClick = vm.music::previous)
    Tool(if (music.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(R.string.music_play), any, onClick = vm.music::toggle)
    Tool(Icons.Outlined.SkipNext, stringResource(R.string.music_next), any, onClick = vm.music::next)
}

@Composable
private fun RowScope.SlideshowButtons(layer: OverlayLayer) {
    @Suppress("UNUSED_VARIABLE") val changed = SlideClocks.version
    var index by remember(layer.id) { mutableIntStateOf(SlideClocks.index(layer)) }
    VisibleEffect(layer.id, layer.slides, layer.slideSeconds, changed) {
        while (true) {
            index = SlideClocks.index(layer)
            delay(300)
        }
    }
    val paused = SlideClocks.paused(layer.id)
    Text("${index + 1} / ${layer.slides.size}", style = YukType.Mono, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
    Tool(Icons.Outlined.SkipPrevious, stringResource(R.string.deck_prev)) { SlideClocks.step(layer, -1) }
    Tool(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, stringResource(if (paused) R.string.media_play else R.string.media_pause)) {
        SlideClocks.setPaused(layer, !paused)
    }
    Tool(Icons.Outlined.SkipNext, stringResource(R.string.deck_next)) { SlideClocks.step(layer, 1) }
}

@Composable
private fun RowScope.DeckButtons(layer: OverlayLayer, vm: StudioViewModel, onAll: () -> Unit) {
    val decks by vm.deckList.collectAsStateWithLifecycle()
    val places by vm.deckPlaces.collectAsStateWithLifecycle()
    val deck = decks[layer.mediaUri]
    if (deck == null) {
        Text(stringResource(R.string.deck_missing), style = YukType.BodySmall, color = YukColors.Warning, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        return
    }
    val page = (places[deck.id] ?: DeckPlace()).page
    Tool(Icons.Outlined.GridView, stringResource(R.string.deck_all), onClick = onAll)
    Spacer(Modifier.weight(1f))
    // Tombol besar: dipakai tanpa melihat layar selama presentasi.
    Big(Icons.Outlined.SkipPrevious, stringResource(R.string.deck_prev), page > 0) { vm.stepSlide(deck.id, -1) }
    Text("${page + 1} / ${deck.pages}", style = YukType.Mono, color = YukColors.TextPrimary, modifier = Modifier.padding(horizontal = 4.dp))
    Big(Icons.Outlined.SkipNext, stringResource(R.string.deck_next), page < deck.pages - 1) { vm.stepSlide(deck.id, 1) }
}

@Composable
private fun Big(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(width = 72.dp, height = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) YukColors.TextPrimary else YukColors.TextDisabled, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun RowScope.CallButtons(layer: OverlayLayer, vm: StudioViewModel, onShare: () -> Unit) {
    val states by vm.callStates.collectAsStateWithLifecycle()
    val state = states[layer.mediaUri]
    Text(callStatusText(state), style = YukType.BodySmall, color = callStatusColor(state), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    MuteTool(layer.muted) { vm.editInput(layer.id) { it.copy(muted = !it.muted) } }
    TextTool(Icons.Outlined.Share, stringResource(R.string.call_invite), onShare)
}
