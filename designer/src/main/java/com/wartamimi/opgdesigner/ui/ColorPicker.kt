package com.wartamimi.opgdesigner.ui

import android.graphics.Color as Argb
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wartamimi.opgdesigner.R

private val Swatches = longArrayOf(
    0xFFFFFFFF, 0xFFB9BDC7, 0xFF5B5660, 0xFF14080E, 0xFF519D48, 0xFF9BD192, 0xFFE0322B, 0xFF8E1420, 0xFFFF7A1A, 0xFFFFC21A, 0xFF12B5C9, 0xFF1466E0, 0xFF0B2A66, 0xFF6A2BD9, 0xFFE8368F,
).map { it.toInt() }

fun hexOf(c: Int): String = if (c ushr 24 == 0xFF) "#%06X".format(c and 0xFFFFFF) else "#%08X".format(c)

/** "#RRGGBB" atau "#AARRGGBB"; null = belum lengkap. */
fun colorOf(hex: String): Int? = hex.removePrefix("#").let { h ->
    when (h.length) {
        6 -> h.toLongOrNull(16)?.let { (it or 0xFF000000).toInt() }
        8 -> h.toLongOrNull(16)?.toInt()
        else -> null
    }
}

/** Papan catur kecil di belakang warna yang tembus pandang. */
@Composable
private fun Chip(color: Int, modifier: Modifier) = Canvas(modifier.border(1.dp, C.LineStrong)) {
    if (color ushr 24 < 0xFF) checker(5.dp.toPx())
    drawRect(Color(color))
}

/** Satu baris warna: nama, kotak warnanya, dan kodenya. Disentuh = pemilih warna. */
@Composable
fun ColorRow(label: String, color: Int, used: List<Int>, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = true }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = T.Body)
        Text(hexOf(color), style = T.Number, color = C.TextSoft)
        Chip(color, Modifier.size(44.dp, 32.dp))
    }
    if (open) ColorDialog(label, color, used, onPick) { open = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorDialog(title: String, color: Int, used: List<Int>, onPick: (Int) -> Unit, onClose: () -> Unit) = Ask(title, onClose) {
    val start = remember { color }
    // Rona dan kepekatan dipegang sendiri: dari abu-abu atau hitam, rona aslinya tidak bisa dihitung balik.
    val hsv = remember { FloatArray(3).also { Argb.colorToHSV(color, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var bright by remember { mutableFloatStateOf(hsv[2]) }
    var alpha by remember { mutableFloatStateOf((color ushr 24) / 255f) }
    var hex by remember { mutableStateOf(hexOf(color)) }

    fun send() {
        val c = Argb.HSVToColor((alpha * 255).toInt().coerceIn(0, 255), floatArrayOf(hue, sat, bright))
        hex = hexOf(c)
        onPick(c)
    }

    fun take(c: Int, keepAlpha: Boolean) {
        val to = FloatArray(3).also { Argb.colorToHSV(c, it) }
        if (to[1] > 0f) hue = to[0]
        sat = to[1]
        bright = to[2]
        // Dari tembus pandang penuh, memilih warna harus langsung terlihat.
        if (!keepAlpha) alpha = (c ushr 24) / 255f else if (alpha < 0.05f) alpha = 1f
        send()
    }

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Pad(stringResource(R.string.color_tone), Modifier.fillMaxWidth().height(150.dp), { x, y ->
            sat = x
            bright = 1f - y
            send()
        }) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val at = Offset(sat * size.width, (1f - bright) * size.height)
            drawCircle(Color.Black, 9.dp.toPx(), at, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, 8.dp.toPx(), at, style = Stroke(2.dp.toPx()))
        }
        Pad(stringResource(R.string.color_hue), Modifier.fillMaxWidth().height(28.dp), { x, _ ->
            hue = x * 360f
            send()
        }) {
            drawRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }))
            mark(hue / 360f)
        }
        Pad(stringResource(R.string.color_alpha), Modifier.fillMaxWidth().height(28.dp), { x, _ ->
            alpha = x
            send()
        }) {
            checker(7.dp.toPx())
            val c = Color.hsv(hue.coerceIn(0f, 360f), sat, bright)
            drawRect(Brush.horizontalGradient(listOf(c.copy(alpha = 0f), c)))
            mark(alpha)
        }
        TextInput(hex, { v ->
            hex = v.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(9)
            colorOf(hex)?.let { c ->
                val typed = hex
                take(c, keepAlpha = false)
                hex = typed
            }
        }, label = stringResource(R.string.color_code))
        if (used.isNotEmpty()) Field(stringResource(R.string.color_used)) { Swatch(used.take(10)) { take(it, true) } }
        Field(stringResource(R.string.color_basic)) { Swatch(Swatches) { take(it, true) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(R.string.cancel), {
            onPick(start)
            onClose()
        }, Modifier.weight(1f), Kind.Quiet)
        PillButton(stringResource(R.string.done), onClose, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatch(colors: List<Int>, onPick: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    colors.forEach { c -> Box(Modifier.size(36.dp).background(Color(c)).border(1.dp, C.LineStrong).clickable { onPick(c) }.semantics { contentDescription = hexOf(c) }) }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.mark(at: Float) {
    val x = (at * size.width).coerceIn(4.dp.toPx(), size.width - 4.dp.toPx())
    drawRect(Color.Black, Offset(x - 4.dp.toPx(), 0f), Size(8.dp.toPx(), size.height))
    drawRect(Color.White, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
}

/** Bidang yang disentuh atau digeser; posisinya dikirim sebagai 0..1. */
@Composable
private fun Pad(label: String, modifier: Modifier, onMove: (Float, Float) -> Unit, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    val move by rememberUpdatedState(onMove)
    Box(modifier.border(1.dp, C.LineStrong).semantics { contentDescription = label }) {
        Canvas(
            Modifier.fillMaxSize().padding(1.dp).pointerInput(Unit) {
                awaitEachGesture {
                    fun at(p: Offset) = move((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                    val down = awaitFirstDown()
                    down.consume()
                    at(down.position)
                    drag(down.id) {
                        it.consume()
                        at(it.position)
                    }
                }
            },
            onDraw = draw,
        )
    }
}
