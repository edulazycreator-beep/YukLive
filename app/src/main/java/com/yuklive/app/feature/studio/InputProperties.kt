package com.yuklive.app.feature.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.SplitLayout
import com.yuklive.app.overlay.VideoInputs
import com.yuklive.app.ui.components.ColorSwatches
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.rememberLocalNetworkAccess
import com.yuklive.app.video.phone.PhoneCameraHub
import com.yuklive.app.video.phone.PhoneLink
import com.yuklive.app.video.phone.PhoneStatus
import kotlin.math.roundToInt

/** Daftar input video. Input yang sudah tampil di scene ini boleh dipakai lagi di kotak lain. */
@Composable
fun VideoInputList(used: (SourceKind) -> Boolean, onPick: (SourceKind) -> Unit) {
    RowGroup {
        VideoInputs.forEachIndexed { i, k ->
            if (i > 0) HairlineDivider()
            ListRow(
                title = stringResource(SceneEditorViewModel.sourceName(k)),
                icon = videoIcon(k),
                value = if (used(k)) stringResource(R.string.input_used_note) else null,
                onClick = { onPick(k) },
            )
        }
    }
}

/** Template split 1 sampai 9 kamera dengan gambar kecil susunannya. */
@Composable
fun SplitPicker(ratio: Float, onPick: (SplitLayout) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SplitLayout.entries.forEach { layout ->
            val label = pluralStringResource(R.plurals.split_cameras, layout.count, layout.count)
            Column(
                Modifier.clickable { onPick(layout) }.semantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val h = 60.dp
                Box(Modifier.height(h).width((h * ratio).coerceAtMost(120.dp)).border(1.dp, YukColors.BorderStrong)) {
                    Canvas(Modifier.fillMaxSize()) {
                        layout.boxes(ratio).forEach { b ->
                            val at = Offset(b.x * size.width, b.y * size.height)
                            val sz = Size(b.w * size.width, b.h * size.height)
                            drawRect(YukColors.Border, at, sz)
                            drawRect(YukColors.AccentSoft, at, sz, style = Stroke(1.dp.toPx()))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(label, style = YukType.LabelSmall, color = YukColors.TextSecondary)
            }
        }
    }
}

/** Bingkai & sudut membulat untuk layer berbentuk kotak. */
@Composable
fun FrameProperties(layer: OverlayLayer, onUpdate: ((OverlayLayer) -> OverlayLayer) -> Unit) {
    YukLabel(stringResource(R.string.frame_title))
    Spacer(Modifier.height(6.dp))
    // Angka = piksel pada video 1080p.
    LabeledSlider(stringResource(R.string.frame_border), "${(layer.borderWidth * 1080).roundToInt()} px", layer.borderWidth,
        { v -> onUpdate { it.copy(borderWidth = if (v < 0.0005f) 0f else v) } }, valueRange = 0f..0.03f)
    if (layer.borderWidth > 0f) {
        ColorSwatches(layer.borderColor, { c -> onUpdate { it.copy(borderColor = c) } })
        Spacer(Modifier.height(Dimens.S1))
    }
    LabeledSlider(stringResource(R.string.frame_corner), "${(layer.corner * 200).roundToInt()}%", layer.corner,
        { v -> onUpdate { it.copy(corner = v) } }, valueRange = 0f..0.5f)
}

@Composable
fun ColorBarProperties(layer: OverlayLayer, onUpdate: ((OverlayLayer) -> OverlayLayer) -> Unit) {
    ScrollPills(
        listOf(stringResource(R.string.bars_full), stringResource(R.string.bars_smpte)), layer.barStyle.coerceIn(0, 1),
        { i -> onUpdate { it.copy(barStyle = i) } },
    )
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.colorbar_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

@Composable
fun WebProperties(layer: OverlayLayer, onReload: () -> Unit, onUpdate: ((OverlayLayer) -> OverlayLayer) -> Unit) {
    var address by remember(layer.id) { mutableStateOf(layer.mediaUri.orEmpty()) }
    YukTextField(address, { address = it }, label = stringResource(R.string.web_address), placeholder = "https://", keyboardType = KeyboardType.Uri)
    Spacer(Modifier.height(Dimens.S1))
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(stringResource(R.string.web_open), enabled = address.isNotBlank(), height = 40.dp, onClick = {
            val a = address.trim()
            val url = if (a.startsWith("http://", true) || a.startsWith("https://", true)) a else "https://$a"
            address = url
            if (url == layer.mediaUri) onReload() else onUpdate { it.copy(mediaUri = url) }
        })
        if (!layer.mediaUri.isNullOrBlank()) {
            PillButton(stringResource(R.string.web_reload), onClick = onReload, variant = PillVariant.Secondary, height = 40.dp)
        }
    }
    Spacer(Modifier.height(Dimens.S1))
    RowGroup {
        ToggleRow(
            stringResource(R.string.web_transparent), layer.chromaKey,
            { on -> onUpdate { it.copy(chromaKey = on, keyColor = 0xFF00FF00.toInt(), keySimilarity = 0.35f) } },
            subtitle = stringResource(R.string.web_transparent_hint),
        )
    }
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.web_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

@Composable
fun SlideshowProperties(layer: OverlayLayer, viewModel: SceneEditorViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) viewModel.addSlides(layer.id, uris)
    }
    fun upd(t: (OverlayLayer) -> OverlayLayer) = viewModel.update(layer.id, t)
    RowGroup {
        layer.slides.forEachIndexed { i, path ->
            Row(Modifier.fillMaxWidth().padding(start = Dimens.S2, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.slide_number, i + 1), style = YukType.Body, modifier = Modifier.weight(1f))
                DockIcon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.action_move_up), enabled = i > 0) {
                    upd { l -> l.copy(slides = l.slides.toMutableList().apply { if (i in 1 until size) add(i - 1, removeAt(i)) }) }
                }
                DockIcon(Icons.Outlined.Close, stringResource(R.string.action_delete)) { upd { l -> l.copy(slides = l.slides - path) } }
            }
            HairlineDivider()
        }
        ListRow(title = stringResource(R.string.slide_add), icon = Icons.Outlined.Add, onClick = { picker.launch("image/*") })
    }
    LabeledSlider(stringResource(R.string.slide_seconds), stringResource(R.string.seconds_short, layer.slideSeconds), layer.slideSeconds.toFloat(),
        { v -> upd { it.copy(slideSeconds = v.roundToInt().coerceIn(2, 60)) } }, valueRange = 2f..60f)
}

@Composable
fun ScoreboardProperties(layer: OverlayLayer, onScore: (Boolean, Int) -> Unit, onReset: () -> Unit, onUpdate: ((OverlayLayer) -> OverlayLayer) -> Unit) {
    ScoreRow(layer.text, layer.scoreA, { v -> onUpdate { it.copy(text = v.take(16)) } }) { d -> onScore(false, d) }
    ScoreRow(layer.subText, layer.scoreB, { v -> onUpdate { it.copy(subText = v.take(16)) } }) { d -> onScore(true, d) }
    PillButton(stringResource(R.string.score_reset), onClick = onReset, variant = PillVariant.Secondary, height = 36.dp)
    Text(stringResource(R.string.score_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

/** Tombol skor besar di tab Kontrol, supaya bisa ditekan tanpa membuka properti. */
@Composable
fun QuickScore(layer: OverlayLayer, onScore: (Boolean, Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(Dimens.S1), horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        listOf(layer.text to layer.scoreA, layer.subText to layer.scoreB).forEachIndexed { i, (name, score) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                YukLabel(name.ifBlank { stringResource(R.string.score_team) })
                Text("$score", style = YukType.Headline, color = YukColors.TextPrimary, modifier = Modifier.padding(vertical = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScoreButton("−1", stringResource(R.string.score_minus, name), Modifier.weight(1f), false) { onScore(i == 1, -1) }
                    ScoreButton("+1", stringResource(R.string.score_plus, name), Modifier.weight(1.6f), true) { onScore(i == 1, 1) }
                }
            }
        }
    }
}

@Composable
private fun ScoreButton(text: String, label: String, modifier: Modifier, primary: Boolean, onClick: () -> Unit) {
    Box(
        modifier.height(48.dp)
            .clip(PillShape)
            .background(if (primary) YukColors.Accent else YukColors.Border)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = YukType.Title, color = if (primary) YukColors.OnAccent else YukColors.TextPrimary) }
}

/** Pilih HP kamera yang ditemukan di Wi-Fi yang sama, atau isi alamatnya. */
@Composable
fun PhoneProperties(layer: OverlayLayer, viewModel: StudioViewModel, onPick: (String, String) -> Unit) {
    val peers by viewModel.phonePeers.collectAsStateWithLifecycle()
    val links by viewModel.phoneLinks.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkAccess { denied = true }
    DisposableEffect(Unit) {
        var on = false
        withLocalNetwork {
            on = true
            viewModel.browsePhones(true)
        }
        onDispose { if (on) viewModel.browsePhones(false) }
    }
    val id = layer.mediaUri
    val link = links[id]
    if (denied) StatusBanner(stringResource(R.string.local_network_denied), YukColors.Warning)
    else if (id != null) StatusBanner(phoneStatusText(link), if (link?.status == PhoneStatus.Playing) YukColors.Success else YukColors.Warning)
    Spacer(Modifier.height(Dimens.S2))
    YukLabel(stringResource(R.string.phone_found))
    Spacer(Modifier.height(6.dp))
    if (peers.isEmpty()) {
        Text(stringResource(R.string.phone_empty), style = YukType.BodySmall, color = YukColors.TextSecondary)
    } else RowGroup {
        peers.forEachIndexed { i, p ->
            if (i > 0) HairlineDivider()
            ListRow(
                title = p.name, subtitle = p.host, onClick = { onPick(p.id, p.name) },
                trailing = { PillToggle(p.id == id, { onPick(p.id, p.name) }) },
            )
        }
    }
    Spacer(Modifier.height(Dimens.S2))
    var ip by remember(layer.id) { mutableStateOf(id?.takeIf { it.startsWith(PhoneCameraHub.MANUAL) }?.removePrefix(PhoneCameraHub.MANUAL).orEmpty()) }
    YukTextField(
        ip, { v -> ip = v.filter { it.isDigit() || it == '.' }.take(15) },
        label = stringResource(R.string.phone_ip), placeholder = "192.168.1.20", keyboardType = KeyboardType.Decimal,
    )
    Spacer(Modifier.height(6.dp))
    PillButton(
        stringResource(R.string.phone_connect), enabled = ip.count { it == '.' } == 3, height = 36.dp, variant = PillVariant.Secondary,
        onClick = { onPick(PhoneCameraHub.MANUAL + ip, "") },
    )
    Text(stringResource(R.string.phone_hint), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.padding(top = 6.dp))
}

@Composable
fun phoneStatusText(link: PhoneLink?): String = when (link?.status) {
    null, PhoneStatus.Searching -> stringResource(R.string.phone_searching)
    PhoneStatus.Connecting -> stringResource(R.string.ndi_connecting)
    PhoneStatus.WaitingApproval -> stringResource(R.string.phone_waiting)
    PhoneStatus.Denied -> stringResource(R.string.phone_denied)
    PhoneStatus.Playing -> stringResource(R.string.ndi_playing, link.width, link.height, link.fps)
    PhoneStatus.Lost -> stringResource(R.string.phone_lost)
}

/** Perbesar gambar di dalam kotaknya dan geser bagian yang terlihat. */
@Composable
fun ZoomProperties(layer: OverlayLayer, viewModel: SceneEditorViewModel) {
    val z = viewModel.zoomOf(layer)
    YukLabel(stringResource(R.string.zoom_title))
    LabeledSlider(stringResource(R.string.zoom_amount), String.format(java.util.Locale.US, "%.1fx", z.zoom), z.zoom,
        { v -> viewModel.setZoom(layer.id) { it.copy(zoom = v) } }, valueRange = 1f..com.yuklive.app.overlay.ImageZoom.MAX)
    // Posisinya ditentukan wajah.
    if (layer.followFace) return
    if (layer.cropL + layer.cropR > 0.01f) {
        LabeledSlider(stringResource(R.string.zoom_x), "${(z.centerX * 100).roundToInt()}%", z.centerX,
            { v -> viewModel.setZoom(layer.id) { it.copy(centerX = v) } })
    }
    if (layer.cropT + layer.cropB > 0.01f) {
        LabeledSlider(stringResource(R.string.zoom_y), "${(z.centerY * 100).roundToInt()}%", z.centerY,
            { v -> viewModel.setZoom(layer.id) { it.copy(centerY = v) } })
    }
}

@Composable
private fun ScoreRow(name: String, score: Int, onName: (String) -> Unit, onScore: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { YukTextField(name, onName, placeholder = stringResource(R.string.score_team)) }
        Spacer(Modifier.width(Dimens.S1))
        DockIcon(Icons.Outlined.Remove, stringResource(R.string.score_minus, name)) { onScore(-1) }
        Text("$score", style = YukType.Title, modifier = Modifier.padding(horizontal = 6.dp))
        DockIcon(Icons.Outlined.Add, stringResource(R.string.score_plus, name)) { onScore(1) }
    }
}

/** Konfirmasi sebelum menghapus scene atau input. */
@Composable
fun ConfirmDeleteDialog(title: String, body: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
        title = { Text(title, style = YukType.Title) },
        text = { Text(body, style = YukType.Body, color = YukColors.TextSecondary) },
        confirmButton = {
            PillButton(stringResource(R.string.action_delete), onClick = {
                onConfirm()
                onDismiss()
            }, height = 40.dp)
        },
        dismissButton = {
            PillButton(stringResource(R.string.action_cancel), onClick = onDismiss, variant = PillVariant.Secondary, height = 40.dp)
        },
    )
}
