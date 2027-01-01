package com.wartamimi.opgdesigner.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlignHorizontalCenter
import androidx.compose.material.icons.outlined.AlignHorizontalLeft
import androidx.compose.material.icons.outlined.AlignHorizontalRight
import androidx.compose.material.icons.outlined.AlignVerticalBottom
import androidx.compose.material.icons.outlined.AlignVerticalCenter
import androidx.compose.material.icons.outlined.AlignVerticalTop
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Rectangle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wartamimi.opgdesigner.AppModel
import com.wartamimi.opgdesigner.R
import com.wartamimi.opgdesigner.core.ClockMode
import com.wartamimi.opgdesigner.core.Design
import com.wartamimi.opgdesigner.core.FontRegistry
import com.wartamimi.opgdesigner.core.Images
import com.wartamimi.opgdesigner.core.LayerAnim
import com.wartamimi.opgdesigner.core.LayerMotion
import com.wartamimi.opgdesigner.core.LayerType
import com.wartamimi.opgdesigner.core.MAX_TEXT
import com.wartamimi.opgdesigner.core.MIN_TEXT
import com.wartamimi.opgdesigner.core.OverlayLayer
import com.wartamimi.opgdesigner.core.ShapeKind
import com.wartamimi.opgdesigner.core.canExtrude
import com.wartamimi.opgdesigner.core.canFrame
import com.wartamimi.opgdesigner.core.canTilt
import com.wartamimi.opgdesigner.core.isSolid
import com.wartamimi.opgdesigner.core.isWords
import com.wartamimi.opgdesigner.core.paletteOf
import com.wartamimi.opgdesigner.core.recolored
import com.wartamimi.opgdesigner.core.turn
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Bagian panel di bawah (atau di samping) kanvas. */
enum class PropTab(val label: Int, val needsLayer: Boolean) {
    Layers(R.string.tab_layers, false), Content(R.string.tab_content, true), Look(R.string.tab_look, true), Place(R.string.tab_place, true), Solid(R.string.tab_solid, true), Graphic(R.string.tab_graphic, false),
}

private typealias Edit = (key: String, change: (OverlayLayer) -> OverlayLayer) -> Unit

@Composable
fun typeName(l: OverlayLayer): String = stringResource(
    when (l.type) {
        LayerType.Text -> R.string.type_text
        LayerType.Image -> R.string.type_image
        LayerType.LowerThird -> R.string.type_lower
        LayerType.Clock -> if (l.clockMode == ClockMode.Countdown) R.string.type_countdown else R.string.type_clock
        LayerType.LiveBadge -> R.string.type_badge
        LayerType.Ticker -> R.string.type_ticker
        LayerType.QrCode -> R.string.type_qr
        LayerType.Shape -> when (l.shape) {
            ShapeKind.Box -> R.string.shape_box
            ShapeKind.Oval -> R.string.shape_oval
            ShapeKind.Slant -> R.string.shape_slant
        }
        LayerType.Graphic -> R.string.tab_graphic
    },
)

fun iconOf(type: LayerType, shape: ShapeKind = ShapeKind.Box): ImageVector = when (type) {
    LayerType.Text -> Icons.Outlined.TextFields
    LayerType.Image -> Icons.Outlined.Image
    LayerType.LowerThird -> Icons.Outlined.Badge
    LayerType.Clock -> Icons.Outlined.Schedule
    LayerType.LiveBadge -> Icons.Outlined.FiberManualRecord
    LayerType.Ticker -> Icons.Outlined.Subtitles
    LayerType.QrCode -> Icons.Outlined.QrCode2
    LayerType.Shape -> when (shape) {
        ShapeKind.Box -> Icons.Outlined.Rectangle
        ShapeKind.Oval -> Icons.Outlined.Circle
        ShapeKind.Slant -> Slant
    }
    LayerType.Graphic -> Icons.Outlined.Category
}

/** Bidang miring; tidak ada di kumpulan ikon bawaan. */
private val Slant: ImageVector by lazy {
    ImageVector.Builder("Slant", 24.dp, 24.dp, 24f, 24f).path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
        moveTo(7.5f, 6f)
        lineTo(21f, 6f)
        lineTo(16.5f, 18f)
        lineTo(3f, 18f)
        close()
    }.build()
}

@Composable
fun Panel(model: AppModel, tab: PropTab) {
    val design = model.design ?: return
    val layer = model.layer
    if (tab == PropTab.Layers) return LayerList(model, design)
    if (tab == PropTab.Graphic) return GraphicPanel(model, design)
    if (layer == null) return
    // Kunci per bagian: kotak isian dan pemilih warna tidak terbawa ke bagian lain.
    key(layer.id) {
        if (layer.locked) {
            Hint(stringResource(R.string.locked_hint))
            PillButton(stringResource(R.string.unlock), { model.editLayer { it.copy(locked = false) } }, kind = Kind.Quiet, icon = Icons.Outlined.LockOpen)
        } else {
            val edit: Edit = { k, change -> model.editLayer(layer.id, k, change) }
            val used = remember(design) { paletteOf(design.layers) }
            when (tab) {
                PropTab.Content -> ContentPanel(model, layer, edit, used)
                PropTab.Look -> LookPanel(layer, edit, used)
                PropTab.Place -> PlacePanel(model, layer, edit)
                PropTab.Solid -> SolidPanel(layer, edit, used)
            }
        }
    }
}

// =============================================================== Lapisan

/** Urut dari yang paling depan. Pegangan di kanan digeser untuk mengubah urutan. */
@Composable
private fun LayerList(model: AppModel, design: Design) {
    if (design.layers.isEmpty()) {
        Hint(stringResource(R.string.layers_empty))
        return
    }
    val rowHeight = 52.dp
    val px = with(LocalDensity.current) { rowHeight.toPx() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    Column {
        design.layers.asReversed().forEach { l ->
            key(l.id) {
                val on = l.id == model.selected
                Row(
                    Modifier.fillMaxWidth().height(rowHeight).zIndex(if (dragged == l.id) 1f else 0f).graphicsLayer { translationY = if (dragged == l.id) offset else 0f }
                        .background(if (on) C.Line else C.Ground).clickable {
                            model.pick(l.id)
                            model.tab = PropTab.Content
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(3.dp, rowHeight).background(if (on) C.Accent else Color.Transparent))
                    Icon(iconOf(l.type, l.shape), null, Modifier.padding(start = 9.dp).size(20.dp), tint = if (l.visible) C.TextSoft else C.TextOff)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        val words = l.text.lineSequence().firstOrNull().orEmpty()
                        val title = l.name.ifBlank { if (l.type != LayerType.Clock) words else "" }.ifBlank { typeName(l) }
                        Text(title, style = T.Item, color = if (l.visible) C.Text else C.TextOff, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (title != typeName(l)) Text(typeName(l), style = T.Small, color = C.TextSoft, maxLines = 1)
                    }
                    IconTap(
                        if (l.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, stringResource(if (l.visible) R.string.hide else R.string.show),
                        { model.editLayer(l.id) { it.copy(visible = !it.visible) } }, tint = if (l.visible) C.TextSoft else C.TextOff,
                    )
                    IconTap(
                        if (l.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, stringResource(if (l.locked) R.string.unlock else R.string.lock),
                        { model.editLayer(l.id) { it.copy(locked = !it.locked) } }, tint = if (l.locked) C.AccentSoft else C.TextOff,
                    )
                    val stroke = remember { mutableStateOf(Any()) }
                    Box(
                        Modifier.size(44.dp).pointerInput(l.id) {
                            detectDragGestures(
                                onDragStart = {
                                    dragged = l.id
                                    offset = 0f
                                    stroke.value = Any()
                                },
                                onDragEnd = { dragged = null }, onDragCancel = { dragged = null },
                            ) { change, by ->
                                change.consume()
                                offset += by.y
                                val steps = (offset / px).roundToInt()
                                val now = model.design?.layers?.indexOfFirst { it.id == l.id } ?: return@detectDragGestures
                                val to = (now - steps).coerceIn(0, model.design!!.layers.lastIndex)
                                if (to != now) {
                                    model.edit(stroke.value) { it.move(l.id, to) }
                                    offset -= (now - to) * px
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.DragHandle, stringResource(R.string.reorder), Modifier.size(20.dp), tint = C.TextSoft) }
                }
            }
        }
    }
    if (design.layers.any { !it.visible }) Hint(stringResource(R.string.hidden_hint))
}

// =============================================================== Isi

@Composable
private fun ContentPanel(model: AppModel, l: OverlayLayer, edit: Edit, used: List<Int>) {
    when (l.type) {
        LayerType.Text -> {
            TextInput(l.text, { v -> edit("text") { it.copy(text = v.take(500)) } }, label = stringResource(R.string.type_text), lines = 2)
            FontField(model, l, edit)
            SizeRow(l, edit)
            Field(stringResource(R.string.align)) {
                Choices(listOf(R.string.left, R.string.center, R.string.right).map { stringResource(it) }, l.align + 1, { i ->
                    // Titik x berpindah ke sisi yang dipilih, jadi teksnya tetap di tempat.
                    val at = model.renderer.place(l, 1600f, 900f)
                    val to = i - 1
                    edit("align") { it.copy(align = to, x = (at.cx + to * model.renderer.textHalf(l, 1600f, 900f)) / 1600f) }
                })
            }
            WidthRow(l, edit)
        }
        LayerType.Clock -> {
            Field(stringResource(R.string.clock_kind)) {
                Choices(listOf(R.string.clock_now, R.string.clock_countdown, R.string.clock_stopwatch, R.string.clock_live).map { stringResource(it) }, ClockOrder.indexOf(l.clockMode), { i -> edit("mode") { it.copy(clockMode = ClockOrder[i]) } })
            }
            if (l.clockMode == ClockMode.Countdown) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberInput(stringResource(R.string.minutes), l.countdownSeconds / 60, { m -> edit("min") { it.copy(countdownSeconds = (m * 60 + it.countdownSeconds % 60).coerceAtLeast(1)) } }, Modifier.weight(1f), 0..999)
                    NumberInput(stringResource(R.string.seconds), l.countdownSeconds % 60, { s -> edit("sec") { it.copy(countdownSeconds = (it.countdownSeconds / 60 * 60 + s).coerceAtLeast(1)) } }, Modifier.weight(1f), 0..59, 5)
                }
                TextInput(l.timerEndText, { v -> edit("end") { it.copy(timerEndText = v.take(40)) } }, label = stringResource(R.string.end_text), placeholder = stringResource(R.string.end_text_hint))
            }
            TextInput(l.text, { v -> edit("text") { it.copy(text = v.take(100)) } }, label = stringResource(R.string.clock_words), placeholder = stringResource(R.string.clock_words_hint))
            if (l.text.isNotBlank() && "{t}" !in l.text) Hint(stringResource(R.string.clock_words_need))
            FontField(model, l, edit)
            SizeRow(l, edit)
            WidthRow(l, edit)
        }
        LayerType.Ticker -> {
            TextInput(l.text, { v -> edit("text") { it.copy(text = v.take(1_000)) } }, label = stringResource(R.string.type_ticker), lines = 2)
            SlideRow(stringResource(R.string.speed), "${(l.tickerSpeed * 100).roundToInt()}", l.tickerSpeed, { v -> edit("speed") { it.copy(tickerSpeed = v) } }, 0.02f..0.5f)
            FontField(model, l, edit)
            SizeRow(l, edit)
        }
        LayerType.LiveBadge -> {
            TextInput(l.text, { v -> edit("text") { it.copy(text = v.take(40)) } }, label = stringResource(R.string.type_text), placeholder = "LIVE")
            FontField(model, l, edit)
            SizeRow(l, edit)
        }
        LayerType.LowerThird -> {
            TextInput(l.text, { v -> edit("text") { it.copy(text = v.take(100)) } }, label = stringResource(R.string.lower_name))
            TextInput(l.subText, { v -> edit("sub") { it.copy(subText = v.take(100)) } }, label = stringResource(R.string.lower_role))
            FontField(model, l, edit)
            SizeRow(l, edit)
        }
        LayerType.QrCode -> {
            TextInput(l.text, { v -> edit("text") { it.copy(text = v.take(500)) } }, label = stringResource(R.string.qr_text), placeholder = "https://")
            if (l.text.isBlank()) Hint(stringResource(R.string.qr_empty))
            ScaleRow(l, edit)
        }
        LayerType.Shape -> {
            Field(stringResource(R.string.shape)) { Choices(listOf(R.string.shape_box, R.string.shape_oval, R.string.shape_slant).map { stringResource(it) }, l.shape.ordinal, { i -> edit("shape") { it.copy(shape = ShapeKind.entries[i]) } }) }
            if (l.shape == ShapeKind.Box) SlideRow(stringResource(R.string.corner), percent(l.corner * 2), l.corner, { v -> edit("corner") { it.copy(corner = v) } }, 0f..0.5f)
            FillFields(l, edit, used)
        }
        LayerType.Image -> ImageFields(model, l, edit, used)
        LayerType.Graphic -> Unit
    }
    TextInput(l.name, { v -> edit("name") { it.copy(name = v.take(Design.MAX_NAME)) } }, label = stringResource(R.string.layer_name), placeholder = typeName(l))
    Hint(stringResource(R.string.layer_name_hint))
}

private val ClockOrder = listOf(ClockMode.Clock, ClockMode.Countdown, ClockMode.Stopwatch, ClockMode.Timer)

@Composable
private fun SizeRow(l: OverlayLayer, edit: Edit) =
    SlideRow(stringResource(R.string.size), "${(l.textSize * 1080).roundToInt()} px", l.textSize, { v -> edit("size") { it.copy(textSize = v.coerceIn(MIN_TEXT, MAX_TEXT)) } }, MIN_TEXT..0.35f)

@Composable
private fun ScaleRow(l: OverlayLayer, edit: Edit) =
    SlideRow(stringResource(R.string.size), "${(l.scale * 480).roundToInt()} px", l.scale, { v -> edit("size") { it.copy(scale = v) } }, 0.05f..4f)

/** Lebar terbesar: teks yang lebih panjang dikecilkan, supaya saat diganti di OPhoneLive tidak keluar dari kotaknya. */
@Composable
private fun WidthRow(l: OverlayLayer, edit: Edit) {
    SlideRow(stringResource(R.string.max_width), if (l.w >= 1f) stringResource(R.string.free) else "${(l.w * 1920).roundToInt()} px", l.w, { v -> edit("width") { it.copy(w = if (v > 0.985f) 1f else v) } }, 0.05f..1f)
    Hint(stringResource(R.string.max_width_hint))
}

@Composable
private fun FontField(model: AppModel, l: OverlayLayer, edit: Edit) {
    val fonts by model.fonts.options.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::importFont) }
    Field(stringResource(R.string.font)) {
        Column(Modifier.fillMaxWidth().border(1.dp, C.LineStrong)) {
            fonts.forEach { f ->
                val on = f.key == l.fontKey
                Row(
                    Modifier.fillMaxWidth().height(44.dp).background(if (on) C.Line else Color.Transparent).clickable(role = Role.RadioButton) { edit("font") { it.copy(fontKey = f.key) } }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val face = remember(f.key) { FontFamily(model.fonts.typeface(f.key, 700)) }
                    Text(f.label, Modifier.weight(1f), style = T.Body.copy(fontFamily = face, fontWeight = null, fontSize = 17.sp), color = if (on) C.AccentSoft else C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (on) Box(Modifier.size(8.dp).background(C.Accent, Pill))
                }
            }
        }
        PillButton(stringResource(R.string.font_add), { picker.launch(arrayOf("*/*")) }, kind = Kind.Quiet, height = 40.dp)
    }
    // Bebas Neue dan Anton hanya punya satu ketebalan.
    if (l.fontKey != FontRegistry.KEY_BEBAS && l.fontKey != FontRegistry.KEY_ANTON) Field(stringResource(R.string.weight)) {
        val steps = if (l.fontKey == FontRegistry.KEY_POPPINS) listOf(400, 700, 900) else listOf(400, 600, 700, 800)
        val names = mapOf(400 to R.string.weight_400, 600 to R.string.weight_600, 700 to R.string.weight_700, 800 to R.string.weight_800, 900 to R.string.weight_800)
        Choices(steps.map { stringResource(names.getValue(it)) }, steps.indexOf(steps.minBy { abs(it - l.fontWeight) }), { i -> edit("weight") { it.copy(fontWeight = steps[i]) } })
    }
}

@Composable
private fun ImageFields(model: AppModel, l: OverlayLayer, edit: Edit, used: List<Int>) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(model::replaceImage) }
    PillButton(stringResource(R.string.image_replace), { picker.launch("image/*") }, kind = Kind.Quiet, icon = Icons.Outlined.Image)
    ScaleRow(l, edit)
    SlideRow(stringResource(R.string.corner), percent(l.corner * 2), l.corner, { v -> edit("corner") { it.copy(corner = v) } }, 0f..0.5f)
    SwitchRow(stringResource(R.string.key_on), l.chromaKey, { on ->
        // Warna latarnya langsung ditebak dari pojok gambar.
        val corner = l.imagePath?.let { Images.cornerColor(it) }
        edit("key") { it.copy(chromaKey = on, keyColor = if (on && corner != null) corner else it.keyColor, keySimilarity = if (on) 0.2f else it.keySimilarity, keyOutside = if (on) true else it.keyOutside) }
    })
    if (l.chromaKey) {
        ColorRow(stringResource(R.string.key_color), l.keyColor or 0xFF000000.toInt(), used, { c -> edit("keyColor") { it.copy(keyColor = c or 0xFF000000.toInt()) } })
        SlideRow(stringResource(R.string.key_amount), percent(l.keySimilarity), l.keySimilarity, { v -> edit("keySim") { it.copy(keySimilarity = v) } }, 0.01f..0.8f)
        SwitchRow(stringResource(R.string.key_outside), l.keyOutside, { on -> edit("keyOut") { it.copy(keyOutside = on) } })
    }
}

// =============================================================== Gaya

@Composable
private fun FillFields(l: OverlayLayer, edit: Edit, used: List<Int>) {
    ColorRow(stringResource(R.string.color), l.fillColor, used, { c -> edit("fill") { it.copy(fillColor = c) } })
    SwitchRow(stringResource(R.string.gradient), l.fillColor2 != 0, { on -> edit("grad") { it.copy(fillColor2 = if (on) used.firstOrNull { c -> c != (l.fillColor or 0xFF000000.toInt()) } ?: 0xFF14080E.toInt() else 0) } })
    if (l.fillColor2 != 0) {
        // 0 berarti polos, jadi warna kedua yang tembus pandang penuh disimpan sebagai hampir tembus pandang.
        ColorRow(stringResource(R.string.color2), l.fillColor2, used, { c -> edit("fill2") { it.copy(fillColor2 = if (c == 0) 0x00FFFFFF else c) } })
        Choices(listOf(stringResource(R.string.grad_side), stringResource(R.string.grad_down)), if (l.fillDown) 1 else 0, { i -> edit("down") { it.copy(fillDown = i == 1) } })
    }
}

@Composable
private fun LookPanel(l: OverlayLayer, edit: Edit, used: List<Int>) {
    when {
        l.type == LayerType.Shape -> FillFields(l, edit, used)
        l.type == LayerType.QrCode -> {
            ColorRow(stringResource(R.string.qr_dark), l.textColor, used, { c -> edit("ink") { it.copy(textColor = c or 0xFF000000.toInt()) } })
            ColorRow(stringResource(R.string.qr_light), l.bgColor, used, { c -> edit("bg") { it.copy(bgColor = c or 0xFF000000.toInt()) } })
            SlideRow(stringResource(R.string.corner), percent(l.corner * 2), l.corner, { v -> edit("corner") { it.copy(corner = v) } }, 0f..0.5f)
        }
        l.type.isWords -> {
            ColorRow(stringResource(R.string.text_color), l.textColor, used, { c -> edit("ink") { it.copy(textColor = c) } })
            SlideRow(stringResource(R.string.stroke), if (l.strokeWidth <= 0f) stringResource(R.string.off) else percent(l.strokeWidth), l.strokeWidth, { v -> edit("stroke") { it.copy(strokeWidth = if (v < 0.01f) 0f else v) } }, 0f..0.3f)
            if (l.strokeWidth > 0f) ColorRow(stringResource(R.string.stroke_color), l.strokeColor, used, { c -> edit("strokeColor") { it.copy(strokeColor = c) } })
            SwitchRow(stringResource(R.string.back_fill), l.bgEnabled, { on -> edit("bgOn") { it.copy(bgEnabled = on) } })
            if (l.bgEnabled) ColorRow(stringResource(R.string.back_color), l.bgColor, used, { c -> edit("bg") { it.copy(bgColor = c) } })
        }
    }
    if (l.canFrame) {
        SlideRow(stringResource(R.string.border), if (l.borderWidth <= 0f) stringResource(R.string.off) else "${(l.borderWidth * 1080).roundToInt()} px", l.borderWidth, { v -> edit("border") { it.copy(borderWidth = if (v < 0.0008f) 0f else v) } }, 0f..0.04f)
        if (l.borderWidth > 0f) ColorRow(stringResource(R.string.border_color), l.borderColor, used, { c -> edit("borderColor") { it.copy(borderColor = c) } })
    }
    SlideRow(stringResource(R.string.opacity), percent(l.opacity), l.opacity, { v -> edit("opacity") { it.copy(opacity = v) } }, 0f..1f)
}

// =============================================================== Posisi

@Composable
private fun PlacePanel(model: AppModel, l: OverlayLayer, edit: Edit) {
    /** Geser supaya kotaknya menempel di [fx], [fy] (0 = kiri/atas, 1 = tengah, 2 = kanan/bawah); null = tidak berubah. */
    fun put(fx: Int?, fy: Int?) {
        val p = model.renderer.place(l, 1600f, 900f)
        fun to(f: Int, size: Float, half: Float) = when (f) {
            0 -> size * EDGE + half
            1 -> size / 2
            else -> size * (1 - EDGE) - half
        }
        edit("put$fx$fy") { it.copy(x = if (fx == null) it.x else it.x + (to(fx, 1600f, p.hw) - p.cx) / 1600f, y = if (fy == null) it.y else it.y + (to(fy, 900f, p.hh) - p.cy) / 900f) }
    }
    Field(stringResource(R.string.put_at)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val sideways = l.type != LayerType.Ticker
            IconTap(Icons.Outlined.AlignHorizontalLeft, stringResource(R.string.left), { put(0, null) }, enabled = sideways)
            IconTap(Icons.Outlined.AlignHorizontalCenter, stringResource(R.string.center), { put(1, null) }, enabled = sideways)
            IconTap(Icons.Outlined.AlignHorizontalRight, stringResource(R.string.right), { put(2, null) }, enabled = sideways)
            IconTap(Icons.Outlined.AlignVerticalTop, stringResource(R.string.top), { put(null, 0) })
            IconTap(Icons.Outlined.AlignVerticalCenter, stringResource(R.string.middle), { put(null, 1) })
            IconTap(Icons.Outlined.AlignVerticalBottom, stringResource(R.string.bottom), { put(null, 2) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (l.type != LayerType.Ticker) NumberInput(stringResource(R.string.pos_x), (l.x * 1920).roundToInt(), { v -> edit("x") { it.copy(x = v / 1920f) } }, Modifier.weight(1f), -960..2880)
        NumberInput(stringResource(R.string.pos_y), (l.y * 1080).roundToInt(), { v -> edit("y") { it.copy(y = v / 1080f) } }, Modifier.weight(1f), -540..1620)
    }
    if (l.type == LayerType.Shape) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberInput(stringResource(R.string.width), (l.w * 1920).roundToInt(), { v -> edit("w") { it.copy(w = v / 1920f) } }, Modifier.weight(1f), 2..3840)
            NumberInput(stringResource(R.string.height), (l.h * 1080).roundToInt(), { v -> edit("h") { it.copy(h = v / 1080f) } }, Modifier.weight(1f), 2..2160)
        }
        PillButton(stringResource(R.string.fill_screen), { edit("full") { it.copy(x = 0.5f, y = 0.5f, w = 1f, h = 1f, rotation = 0f) } }, kind = Kind.Quiet, height = 40.dp)
    }
    if (l.type != LayerType.Ticker) SlideRow(stringResource(R.string.rotation), "${l.rotation.roundToInt()}°", l.rotation, { v -> edit("rotation") { it.copy(rotation = turn(snap(v.roundToInt().toFloat(), 4f))) } }, -180f..180f, center = true)
}

/** Jarak aman dari tepi layar. */
private const val EDGE = 0.05f

/** Menempel di 0 supaya mudah diluruskan lagi. */
private fun snap(v: Float, near: Float = 2f) = if (abs(v) < near) 0f else v

// =============================================================== 3D

@Composable
private fun SolidPanel(l: OverlayLayer, edit: Edit, used: List<Int>) {
    if (!l.type.canTilt) {
        Hint(stringResource(R.string.no_tilt))
        return
    }
    SlideRow(stringResource(R.string.tilt_y), "${l.tiltY.roundToInt()}°", l.tiltY, { v -> edit("tiltY") { it.copy(tiltY = snap(v)) } }, -60f..60f, center = true)
    SlideRow(stringResource(R.string.tilt_x), "${l.tiltX.roundToInt()}°", l.tiltX, { v -> edit("tiltX") { it.copy(tiltX = snap(v)) } }, -60f..60f, center = true)
    if (l.type.canExtrude) {
        SlideRow(stringResource(R.string.depth), if (l.depth <= 0f) stringResource(R.string.off) else "${(l.depth * 1080).roundToInt()} px", l.depth, { v -> edit("depth") { it.copy(depth = if (v < 0.003f) 0f else v) } }, 0f..0.1f)
        if (l.depth > 0f) ColorRow(stringResource(R.string.depth_color), l.depthColor, used, { c -> edit("depthColor") { it.copy(depthColor = c) } })
    }
    Field(stringResource(R.string.motion)) { MotionChoices(l.motion) { m -> edit("motion") { it.copy(motion = m) } } }
    if (l.isSolid) PillButton(stringResource(R.string.solid_reset), { edit("flat") { it.copy(tiltX = 0f, tiltY = 0f, depth = 0f, motion = LayerMotion.None) } }, kind = Kind.Quiet, height = 40.dp)
}

@Composable
private fun MotionChoices(now: LayerMotion, onPick: (LayerMotion) -> Unit) =
    Choices(listOf(R.string.motion_none, R.string.motion_swing, R.string.motion_spin, R.string.motion_float, R.string.motion_pulse).map { stringResource(it) }, now.ordinal, { onPick(LayerMotion.entries[it]) })

// =============================================================== Seluruh grafis

@Composable
private fun GraphicPanel(model: AppModel, d: Design) {
    val anims = listOf(R.string.anim_none, R.string.anim_fade, R.string.anim_slide, R.string.anim_pop, R.string.anim_flip).map { stringResource(it) }
    Hint(stringResource(R.string.graphic_hint))
    TextInput(d.name, { v -> model.edit("name") { it.copy(name = v.take(Design.MAX_NAME)) } }, label = stringResource(R.string.graphic_name))
    Field(stringResource(R.string.anim_in)) { Choices(anims, d.animIn.ordinal, { i -> model.edit { it.copy(animIn = LayerAnim.entries[i]) } }) }
    Field(stringResource(R.string.anim_out)) { Choices(anims, d.animOut.ordinal, { i -> model.edit { it.copy(animOut = LayerAnim.entries[i]) } }) }
    Field(stringResource(R.string.motion)) { MotionChoices(d.motion) { m -> model.edit { it.copy(motion = m) } } }
    SlideRow(stringResource(R.string.tilt_y), "${d.tiltY.roundToInt()}°", d.tiltY, { v -> model.edit("tiltY") { it.copy(tiltY = snap(v)) } }, -60f..60f, center = true)
    SlideRow(stringResource(R.string.tilt_x), "${d.tiltX.roundToInt()}°", d.tiltX, { v -> model.edit("tiltX") { it.copy(tiltX = snap(v)) } }, -60f..60f, center = true)
    SlideRow(stringResource(R.string.opacity), percent(d.opacity), d.opacity, { v -> model.edit("opacity") { it.copy(opacity = v) } }, 0f..1f)
    val colors = paletteOf(d.layers).take(8)
    if (colors.isNotEmpty()) Field(stringResource(R.string.recolor)) {
        Hint(stringResource(R.string.recolor_hint))
        colors.forEachIndexed { i, c ->
            // Warna yang sedang diganti tetap di barisnya, walaupun urutannya berubah selama dipilih.
            key(i) { RecolorRow(stringResource(R.string.color_n, i + 1), c, colors) { from, to -> model.edit("recolor$i") { it.copy(layers = it.layers.recolored(from, to)) } } }
        }
    }
}

/** Satu warna grafis, diganti di semua bagian yang memakainya. */
@Composable
private fun RecolorRow(label: String, color: Int, used: List<Int>, onSwap: (Int, Int) -> Unit) {
    // Dipegang sendiri: beberapa gerakan jari bisa tiba sebelum layarnya digambar ulang.
    val now = remember { intArrayOf(color) }
    now[0] = color
    ColorRow(label, color, used, { c ->
        val to = c or 0xFF000000.toInt()
        // Dua warna yang menjadi sama tidak bisa dipisahkan lagi, jadi dibedakan sedikit sekali.
        val free = listOf(to, to xor 1, to xor 0x100, to xor 0x101).firstOrNull { it == now[0] || it !in used } ?: to
        onSwap(now[0], free)
        now[0] = free
    })
}
