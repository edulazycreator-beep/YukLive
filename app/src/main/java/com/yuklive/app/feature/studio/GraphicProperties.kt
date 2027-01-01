package com.yuklive.app.feature.studio

import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.mutableLongStateOf
import android.os.SystemClock
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.graphics.GraphicFiles
import com.yuklive.app.overlay.ClockMode
import com.yuklive.app.overlay.LayerMotion
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.ShapeKind
import com.yuklive.app.overlay.TemplateKind
import com.yuklive.app.overlay.Templates
import com.yuklive.app.overlay.canExtrude
import com.yuklive.app.overlay.editPart
import com.yuklive.app.overlay.isSolid
import com.yuklive.app.overlay.palette
import com.yuklive.app.overlay.recolored
import com.yuklive.app.ui.components.ColorSwatches
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StreamColors
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import java.util.Locale
import kotlin.math.roundToInt

// =============================================================== Tab Template

/** Galeri template. Gambar kecilnya digambar oleh penggambar yang sama dengan siaran, jadi persis seperti hasilnya. */
@Composable
internal fun TemplateTab(scenes: SceneEditorViewModel, onDone: () -> Unit) {
    val saved by scenes.savedGraphics.collectAsStateWithLifecycle()
    LaunchedEffect(scenes) { scenes.loadGraphics() }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scenes.importGraphic(it)
            onDone()
        }
    }
    val mine = saved.orEmpty()
    val kinds = TemplateKind.entries
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val showMine = tab == kinds.size && mine.isNotEmpty()
    val indonesian = stringResource(R.string.language_code) == "id"

    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        PillButton(stringResource(R.string.opg_import), onClick = { importer.launch(arrayOf("*/*")) }, variant = PillVariant.Secondary, height = 36.dp)
        val all = remember { scenes.graphicOf(null) }
        if (all != null) ExportButton(R.string.opg_export_scene, all, scenes)
    }
    Spacer(Modifier.height(Dimens.S1))
    ScrollPills(
        kinds.map { stringResource(it.label) } + if (mine.isEmpty()) emptyList() else listOf(stringResource(R.string.tpl_kind_mine)),
        if (showMine) kinds.size else tab.coerceIn(0, kinds.lastIndex), { tab = it },
    )
    Spacer(Modifier.height(Dimens.S1))
    val moving = !showMine && kinds[tab.coerceIn(0, kinds.lastIndex)] in listOf(TemplateKind.Wedding, TemplateKind.Islamic, TemplateKind.Church)
    Text(stringResource(if (showMine) R.string.tpl_mine_hint else if (moving) R.string.tpl_bumper_hint else R.string.tpl_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(Dimens.S1))
    if (showMine) PreviewGrid(
        mine.map { g -> Preview(g.id, g.layer.name, listOf(g.layer), onDelete = { scenes.deleteGraphic(g.id) }) { scenes.addLayers(listOf(g.layer)); onDone() } }, scenes.renderer,
    ) else {
        val kind = kinds[tab.coerceIn(0, kinds.lastIndex)]
        val items = remember(kind, indonesian) {
            Templates.All.filter { it.kind == kind }.map { t ->
                val layers = t.build(indonesian)
                Preview(t.id, t.name(indonesian), layers, bumper = t.bumper) { scenes.addTemplate(t, t.name(indonesian), layers); onDone() }
            }
        }
        PreviewGrid(items, scenes.renderer, scenes::poster)
    }
}

private class Preview(val id: String, val label: String, val layers: List<OverlayLayer>, val onDelete: (() -> Unit)? = null, val bumper: String? = null, val onPick: () -> Unit)

@Composable
private fun PreviewGrid(items: List<Preview>, renderer: OverlayRenderer, poster: suspend (String) -> Bitmap? = { null }) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val cols = (maxWidth / 150.dp).toInt().coerceIn(2, 5)
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        items.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                row.forEach { key(it.id) { PreviewTile(it, renderer, poster, Modifier.weight(1f)) } }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PreviewTile(item: Preview, renderer: OverlayRenderer, poster: suspend (String) -> Bitmap?, modifier: Modifier) {
    val picture by produceState<ImageBitmap?>(null, item.bumper) { value = item.bumper?.let { poster(it) }?.asImageBitmap() }
    Column(modifier.background(YukColors.Black).border(1.dp, YukColors.Border).clickable(role = Role.Button, onClick = item.onPick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Canvas(Modifier.fillMaxSize().clipToBounds()) {
                // Pengganti gambar kamera, supaya grafis yang transparan tetap terlihat.
                if (item.bumper != null) picture?.let { drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())) } else {
                    drawStandIn()
                }
                drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width, size.height, item.layers, null, PREVIEW_AT, slot = null) }
            }
            if (item.onDelete != null) Box(
                Modifier.align(Alignment.TopEnd).size(36.dp).background(YukColors.Overlay).clickable(onClick = item.onDelete), contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Close, stringResource(R.string.action_delete), tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
        Text(
            item.label, style = YukType.BodySmall, color = YukColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

/** Orang tiruan pengganti gambar kamera. */
private fun DrawScope.drawStandIn() {
    val u = minOf(size.height, size.width)
    val neck = center.y + u * 0.12f
    drawRect(Brush.verticalGradient(listOf(Color(0xFF5A6478), Color(0xFF272C38))))
    drawCircle(Color(0xFF8792A8), u * 0.15f, center.copy(y = neck - u * 0.2f))
    drawRoundRect(Color(0xFF8792A8), center.copy(x = center.x - u * 0.34f, y = neck), Size(u * 0.68f, size.height), CornerRadius(u * 0.34f))
}

/** Yang punya gambar sendiri di layar. Chat dan subtitle baru terisi saat siaran, jadi tidak ada yang bisa dicontohkan. */
internal val LayerType.hasPreview: Boolean
    get() = this !in listOf(LayerType.Video, LayerType.Subtitle, LayerType.Music, LayerType.Radio, LayerType.Chat)

/** Contoh hasil satu overlay di atas gambar tiruan, digambar oleh penggambar siaran. Bergerak, supaya teks berjalan dan jam terlihat. */
@Composable
internal fun LayerPreview(layer: OverlayLayer, ratio: Float, renderer: OverlayRenderer, modifier: Modifier) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { }
            now = SystemClock.elapsedRealtime()
            delay(50)
        }
    }
    val shown = remember(layer) { listOf(layer.copy(visible = true)) }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.aspectRatio(ratio).clipToBounds().border(1.dp, YukColors.Border)) {
            drawStandIn()
            drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width, size.height, shown, null, now, slot = null) }
        }
    }
}

/** Simpan [graphic] sebagai file .opg di tempat pilihan pengguna. */
@Composable
private fun ExportButton(label: Int, graphic: OverlayLayer, scenes: SceneEditorViewModel, modifier: Modifier = Modifier) {
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { scenes.exportGraphic(it, graphic) } }
    PillButton(stringResource(label), onClick = {
        saver.launch("${graphic.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "OPhoneLive" }}.${GraphicFiles.EXTENSION}")
    }, variant = PillVariant.Secondary, height = 36.dp, modifier = modifier)
}

// =============================================================== Properti

/** Isi grafis yang biasa diganti: teks, hitung mundur, dan gambar. */
@Composable
internal fun GraphicProperties(layer: OverlayLayer, upd: Edit, scenes: SceneEditorViewModel) {
    val words = layer.parts.filter { it.text.isNotEmpty() && it.type in listOf(LayerType.Text, LayerType.Ticker, LayerType.LiveBadge, LayerType.LowerThird, LayerType.QrCode) }
    var number = 0
    words.forEach { p ->
        number++
        // Dipegang di sini, supaya kotaknya tidak hilang saat teksnya dikosongkan sebentar.
        YukTextField(
            p.text.trimEnd('\u200B'), { v -> upd { l -> l.editPart(p.id) { it.copy(text = v.take(500).ifEmpty { "\u200B" }) } } },
            label = p.name.ifBlank { stringResource(R.string.prop_text) + if (words.size > 1) " $number" else "" }, singleLine = '\n' !in p.text,
        )
        if (p.type == LayerType.LowerThird) YukTextField(p.subText, { v -> upd { l -> l.editPart(p.id) { it.copy(subText = v.take(200)) } } }, label = stringResource(R.string.prop_lt_title))
    }
    layer.parts.filter { it.type == LayerType.Clock && it.clockMode == ClockMode.Countdown }.forEach { p ->
        val edit: Edit = { t -> upd { l -> l.editPart(p.id, t) } }
        LabeledSlider(
            stringResource(R.string.prop_countdown), String.format(Locale.US, "%d:%02d", p.countdownSeconds / 60, p.countdownSeconds % 60), p.countdownSeconds / 60f,
            { v -> edit { it.copy(countdownSeconds = (v * 2).roundToInt().coerceAtLeast(1) * 30) } }, valueRange = 0.5f..120f,
        )
        YukTextField(p.timerEndText, { v -> edit { it.copy(timerEndText = v.take(40)) } }, label = stringResource(R.string.prop_timer_end_text))
        TimerButtons(p, edit)
    }
    layer.parts.filter { it.type == LayerType.Image }.forEachIndexed { i, p ->
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { scenes.importPartImage(layer.id, p.id, it) } }
        PillButton(stringResource(R.string.graphic_image, p.name.ifBlank { "${i + 1}" }), onClick = { picker.launch("image/*") }, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth())
    }
    if (words.isEmpty()) Hint(R.string.graphic_no_text)
    ExportButton(R.string.opg_export, layer, scenes, Modifier.fillMaxWidth())
    PillButton(stringResource(R.string.opg_ungroup), onClick = { scenes.ungroup(layer.id) }, variant = PillVariant.Secondary, height = 36.dp, modifier = Modifier.fillMaxWidth())
    Hint(R.string.opg_ungroup_hint)
}

/** Tiap warna di grafis diganti sekaligus di semua bagiannya. */
@Composable
internal fun GraphicColors(layer: OverlayLayer, upd: Edit) = layer.palette().take(6).forEachIndexed { i, c ->
    YukLabel(stringResource(R.string.graphic_color, i + 1))
    ColorSwatches(c, { to -> upd { it.recolored(c, to) } }, colors = (listOf(c) + StreamColors).distinct())
}

@Composable
internal fun ShapeProperties(layer: OverlayLayer, upd: Edit) {
    YukLabel(stringResource(R.string.shape_kind))
    ScrollPills(listOf(R.string.shape_box, R.string.shape_oval, R.string.shape_slant).map { stringResource(it) }, layer.shape.ordinal, { i -> upd { it.copy(shape = ShapeKind.entries[i]) } })
    YukLabel(stringResource(R.string.shape_color))
    ColorSwatches(layer.fillColor, { c -> upd { it.copy(fillColor = c) } }, colors = (StreamColors + layer.fillColor).distinct())
    RowGroup {
        ToggleRow(stringResource(R.string.shape_gradient), layer.fillColor2 != 0, { on -> upd { it.copy(fillColor2 = if (on) StreamColors[5] else 0) } })
        if (layer.fillColor2 != 0) {
            HairlineDivider()
            ToggleRow(stringResource(R.string.shape_down), layer.fillDown, { on -> upd { it.copy(fillDown = on) } })
        }
    }
    if (layer.fillColor2 != 0) {
        YukLabel(stringResource(R.string.shape_color2))
        ColorSwatches(layer.fillColor2, { c -> upd { it.copy(fillColor2 = c) } })
    }
}

/** Kemiringan, ketebalan, dan gerakan. */
@Composable
internal fun SolidProperties(layer: OverlayLayer, upd: Edit) {
    YukLabel(stringResource(R.string.solid_title))
    LabeledSlider(stringResource(R.string.solid_tilt_y), "${layer.tiltY.roundToInt()}°", layer.tiltY, { v -> upd { it.copy(tiltY = snap(v)) } }, valueRange = -60f..60f)
    LabeledSlider(stringResource(R.string.solid_tilt_x), "${layer.tiltX.roundToInt()}°", layer.tiltX, { v -> upd { it.copy(tiltX = snap(v)) } }, valueRange = -60f..60f)
    if (layer.type.canExtrude) {
        LabeledSlider(stringResource(R.string.solid_depth), "${(layer.depth * 1000).roundToInt()}", layer.depth, { v -> upd { it.copy(depth = if (v < 0.003f) 0f else v) } }, valueRange = 0f..0.1f)
        if (layer.depth > 0f) {
            YukLabel(stringResource(R.string.solid_side))
            ColorSwatches(layer.depthColor, { c -> upd { it.copy(depthColor = c) } }, colors = (listOf(layer.depthColor) + StreamColors).distinct())
        }
    }
    YukLabel(stringResource(R.string.solid_motion))
    ScrollPills(
        listOf(R.string.motion_none, R.string.motion_swing, R.string.motion_spin, R.string.motion_float, R.string.motion_pulse).map { stringResource(it) },
        layer.motion.ordinal, { i -> upd { it.copy(motion = LayerMotion.entries[i]) } },
    )
    if (layer.copy(parts = emptyList()).isSolid) PillButton(
        stringResource(R.string.solid_reset), onClick = { upd { it.copy(tiltX = 0f, tiltY = 0f, depth = 0f, motion = LayerMotion.None) } }, variant = PillVariant.Secondary, height = 32.dp,
    )
}

/** Menempel di 0 supaya mudah diluruskan lagi. */
private fun snap(v: Float) = if (kotlin.math.abs(v) < 2f) 0f else v

/** Saat yang dipakai gambar kecil, supaya grafis yang bergerak terlihat miring. */
private const val PREVIEW_AT = 700L
