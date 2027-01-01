package com.wartamimi.opgdesigner.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wartamimi.opgdesigner.AppModel
import com.wartamimi.opgdesigner.R
import com.wartamimi.opgdesigner.core.Images
import com.wartamimi.opgdesigner.core.LayerMotion
import com.wartamimi.opgdesigner.core.LayerType
import com.wartamimi.opgdesigner.core.MIN_SIDE
import com.wartamimi.opgdesigner.core.OverlayLayer
import com.wartamimi.opgdesigner.core.Placement
import com.wartamimi.opgdesigner.core.sized
import com.wartamimi.opgdesigner.core.turn
import com.wartamimi.opgdesigner.still
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Perbesaran kanvas: 1 = seluruh frame terlihat. */
@Stable
class StageView {
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)

    fun reset() {
        zoom = 1f
        pan = Offset.Zero
    }
}

/** Kotak frame 16:9 di layar. */
private data class Frame(val x: Float, val y: Float, val w: Float, val h: Float)

private fun frameIn(w: Float, h: Float, margin: Float, view: StageView): Frame {
    val fw = min(w - margin * 2, (h - margin * 2) * 16 / 9).coerceAtLeast(1f) * view.zoom
    val fh = fw * 9 / 16
    return Frame((w - fw) / 2 + view.pan.x, (h - fh) / 2 + view.pan.y, fw, fh)
}

/** Pegangan kotak pilihan: arah mendatar dan tegaknya (-1, 0, 1), atau pemutar. */
private data class Grip(val sx: Int, val sy: Int, val turner: Boolean = false)

private val Corners = listOf(Grip(-1, -1), Grip(1, -1), Grip(1, 1), Grip(-1, 1))
private val Sides = listOf(Grip(0, -1), Grip(1, 0), Grip(0, 1), Grip(-1, 0))
private val Turner = Grip(0, -1, turner = true)

/** Pegangan sisi hanya ada kalau sisinya cukup panjang ([room] piksel). */
private fun gripsOf(l: OverlayLayer, p: Placement, room: Float): List<Grip> = when {
    l.locked || l.type == LayerType.Ticker -> emptyList()
    l.type == LayerType.Shape -> listOf(Turner) + Corners + Sides.filter { if (it.sx == 0) p.hw > room else p.hh > room }
    else -> listOf(Turner) + Corners
}

private fun rotated(x: Float, y: Float, deg: Float): Offset {
    val a = deg * PI.toFloat() / 180f
    return Offset(x * cos(a) - y * sin(a), x * sin(a) + y * cos(a))
}

/** Titik pegangan di layar. */
private fun Placement.grip(g: Grip, f: Frame, away: Float): Offset {
    val y = if (g.turner) -hh - away else g.sy * hh
    return Offset(f.x + cx, f.y + cy) + rotated(g.sx * hw, y, rotation)
}

private fun Placement.has(p: Offset, f: Frame, slack: Float): Boolean {
    val d = rotated(p.x - f.x - cx, p.y - f.y - cy, -rotation)
    return abs(d.x) <= max(hw, slack) && abs(d.y) <= max(hh, slack)
}

/** Garis bantu yang sedang ditempeli, dalam pecahan frame. */
private class Guides(val x: Float?, val y: Float?)

/**
 * Kanvas rancangan. Satu jari: pilih, geser, tarik pegangan. Dua jari: besar-kecil dan putar bagian yang dipilih, atau
 * perbesar kanvasnya kalau tidak ada yang dipilih.
 */
@Composable
fun Stage(model: AppModel, view: StageView, modifier: Modifier = Modifier) {
    val design = model.design ?: return
    val whole = model.tab == PropTab.Graphic
    val live = whole || model.tab == PropTab.Solid
    var guides by remember { mutableStateOf<Guides?>(null) }
    var tick by remember { mutableIntStateOf(0) }

    val graphic = remember(design, whole, live) {
        val still = design.copy(layers = design.layers.map { l -> l.still().let { if (live) it else it.copy(motion = LayerMotion.None) } })
        if (whole) model.graphicOf(still) else still.flat()
    }
    val moving = live && (graphic.motion != LayerMotion.None || graphic.parts.any { it.motion != LayerMotion.None })
    LaunchedEffect(moving) { if (moving) while (true) withFrameNanos { tick++ } }
    LaunchedEffect(graphic) {
        // Hapus latar gambar dihitung di latar belakang: gambar ulang sampai hasilnya siap.
        while (graphic.parts.any { l -> l.imagePath?.let { Images.pending(l, it) } == true }) {
            tick++
            delay(40)
        }
        tick++
    }

    val name = stringResource(R.string.stage)
    BoxWithConstraints(modifier.background(C.Pit).clipToBounds().semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val margin = with(density) { 14.dp.toPx() }
        val reach = with(density) { 22.dp.toPx() }
        val away = with(density) { 26.dp.toPx() }
        val stick = with(density) { 7.dp.toPx() }
        val wide = constraints.maxWidth.toFloat()
        val tall = constraints.maxHeight.toFloat()

        Canvas(
            Modifier.fillMaxSize().pointerInput(wide, tall) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val at = down.position
                    val f = frameIn(wide, tall, margin, view)
                    fun spot(l: OverlayLayer) = model.renderer.place(l, f.w, f.h)
                    fun hit(p: Offset): OverlayLayer? = model.design?.layers?.lastOrNull { it.visible && !it.locked && spot(it).has(p, f, reach * 0.5f) }

                    val chosen = model.layer?.takeIf { it.visible && !it.locked }
                    val grip = chosen?.let { l ->
                        val p = spot(l)
                        // Bagian yang kecil tertutup semua pegangannya: sentuhan di dalamnya berarti menggeser.
                        if (min(p.hw, p.hh) < reach * 1.3f && p.has(at, f, 0f)) null
                        else gripsOf(l, p, reach).map { it to (p.grip(it, f, away) - at).getDistance() }.filter { it.second < reach }.minByOrNull { it.second }?.first
                    }
                    // Kunci Undo: satu sapuan jari = satu langkah.
                    val stroke = Any()
                    var start: OverlayLayer? = null
                    var moved = false
                    var two = false
                    var zoom = 1f
                    var spin = 0f
                    var shift = Offset.Zero

                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.filter { it.pressed }
                        if (fingers.isEmpty()) {
                            event.changes.forEach { it.consume() }
                            break
                        }
                        if (fingers.size >= 2 && grip == null) {
                            if (!two) {
                                two = true
                                guides = null
                                start = model.layer?.takeIf { it.visible && !it.locked }
                            }
                            val target = start
                            if (target == null) {
                                val z = event.calculateZoom()
                                val next = (view.zoom * z).coerceIn(1f, 8f)
                                val mid = event.calculateCentroid(useCurrent = false)
                                if (mid.isSpecified()) {
                                    // Titik di antara dua jari tetap di tempatnya.
                                    val c = Offset(wide / 2, tall / 2) + view.pan
                                    val pan = view.pan + event.calculatePan() + (mid - c) * (1f - next / view.zoom)
                                    view.zoom = next
                                    view.pan = if (next == 1f) Offset.Zero else pan.within(frameIn(wide, tall, margin, view), wide, tall)
                                }
                            } else {
                                zoom *= event.calculateZoom()
                                spin += event.calculateRotation()
                                shift += event.calculatePan()
                                // Putaran kecil yang tidak disengaja saat mencubit diabaikan.
                                val turnBy = if (abs(spin) < 8f) 0f else spin - 8f * (if (spin > 0) 1 else -1)
                                model.editLayer(target.id, stroke) { l ->
                                    val big = target.sized(zoom)
                                    if (l.type == LayerType.Ticker) big.copy(y = (target.y + shift.y / f.h).coerceIn(0f, 1f))
                                    else big.copy(x = (target.x + shift.x / f.w).coerceIn(-0.5f, 1.5f), y = (target.y + shift.y / f.h).coerceIn(-0.5f, 1.5f), rotation = upright(target.rotation + turnBy))
                                }
                            }
                        } else if (!two) {
                            val finger = fingers.first()
                            val d = finger.position - at
                            if (!moved && d.getDistance() > viewConfiguration.touchSlop * 0.6f) {
                                moved = true
                                // Bagian yang sudah dipilih didahulukan, walaupun ada yang lain di atasnya.
                                start = chosen?.takeIf { grip != null || spot(it).has(at, f, reach * 0.5f) } ?: hit(at)
                                start?.let { model.pick(it.id) }
                            }
                            val from = start
                            if (moved && from != null) {
                                val p = spot(from)
                                if (grip != null) model.editLayer(from.id, stroke) { pulled(from, p, grip, f, at, finger.position) }
                                else {
                                    val (to, lines) = slid(from, p, d, f, if (model.snapping) stick else 0f, model.design?.layers.orEmpty().filter { it.id != from.id && it.visible }.map(::spot))
                                    guides = lines
                                    model.editLayer(from.id, stroke) { it.copy(x = to.x, y = to.y) }
                                }
                            } else if (moved && view.zoom > 1f) {
                                view.pan = (view.pan + finger.position - finger.previousPosition).within(frameIn(wide, tall, margin, view), wide, tall)
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    guides = null
                    if (!moved && !two && grip == null) model.pick(hit(at)?.id)
                }
            },
        ) {
            tick
            val f = frameIn(size.width, size.height, margin, view)
            val at = Offset(f.x, f.y)
            val area = Size(f.w, f.h)
            clipRect(f.x, f.y, f.x + f.w, f.y + f.h) {
                backdrop(model.backdrop, at, area)
                drawIntoCanvas {
                    val canvas = it.nativeCanvas
                    canvas.save()
                    canvas.translate(f.x, f.y)
                    model.renderer.draw(canvas, f.w, f.h, graphic, SystemClock.elapsedRealtime())
                    canvas.restore()
                }
            }
            drawRect(C.LineStrong, at, area, style = Stroke(1.dp.toPx()))
            guides?.let { g ->
                g.x?.let { x -> drawLine(C.AccentSoft, Offset(f.x + x * f.w, f.y), Offset(f.x + x * f.w, f.y + f.h), 1.dp.toPx()) }
                g.y?.let { y -> drawLine(C.AccentSoft, Offset(f.x, f.y + y * f.h), Offset(f.x + f.w, f.y + y * f.h), 1.dp.toPx()) }
            }
            if (!whole) model.layer?.takeIf { it.visible }?.let { outline(it, model.renderer.place(it, f.w, f.h), f, away) }
        }
    }
}

private fun Offset.isSpecified() = this != Offset.Unspecified && !x.isNaN()

/** Kanvas yang diperbesar tidak bisa digeser sampai hilang dari layar. */
private fun Offset.within(f: Frame, w: Float, h: Float): Offset {
    val mx = max(0f, (f.w - w) / 2 + w * 0.1f)
    val my = max(0f, (f.h - h) / 2 + h * 0.1f)
    return Offset(x.coerceIn(-mx, mx), y.coerceIn(-my, my))
}

/** Menempel di kelipatan 45 derajat. */
private fun upright(deg: Float): Float {
    val near = round(deg / 45f) * 45f
    return turn(if (abs(deg - near) < 3f) near else deg)
}

/** Hasil menarik pegangan [g] dari [from] ke [to] (piksel layar). */
private fun pulled(l: OverlayLayer, p: Placement, g: Grip, f: Frame, from: Offset, to: Offset): OverlayLayer {
    val center = Offset(f.x + p.cx, f.y + p.cy)
    if (g.turner) {
        fun angle(o: Offset) = atan2(o.y - center.y, o.x - center.x) * 180f / PI.toFloat()
        return l.copy(rotation = upright(l.rotation + angle(to) - angle(from)))
    }
    if (l.type != LayerType.Shape) {
        val k = (to - center).getDistance() / (from - center).getDistance().coerceAtLeast(1f)
        return l.sized(k.coerceIn(0.02f, 50f))
    }
    // Sisi atau sudut di seberangnya tetap diam.
    val d = rotated(to.x - from.x, to.y - from.y, -l.rotation)
    val w = if (g.sx == 0) l.w else (l.w + g.sx * d.x / f.w).coerceIn(MIN_SIDE, 2f)
    val h = if (g.sy == 0) l.h else (l.h + g.sy * d.y / f.h).coerceIn(MIN_SIDE, 2f)
    val move = rotated(g.sx * (w - l.w) * f.w / 2, g.sy * (h - l.h) * f.h / 2, l.rotation)
    return l.copy(w = w, h = h, x = l.x + move.x / f.w, y = l.y + move.y / f.h)
}

/** Posisi baru setelah digeser sejauh [d], menempel ke tengah dan tepi frame atau bagian lain kalau jaraknya di bawah [stick]. */
private fun slid(l: OverlayLayer, p: Placement, d: Offset, f: Frame, stick: Float, others: List<Placement>): Pair<Offset, Guides?> {
    val level = abs(p.rotation) < 0.5f
    fun near(center: Float, half: Float, lines: List<Float>): Pair<Float, Float>? {
        val mine = if (level) listOf(center, center - half, center + half) else listOf(center)
        return mine.flatMap { m -> lines.map { line -> line - m to line } }.filter { abs(it.first) < stick }.minByOrNull { abs(it.first) }
    }
    val dx = if (l.type == LayerType.Ticker) 0f else d.x
    val calm = others.filter { abs(it.rotation) < 0.5f }
    val sx = if (stick <= 0f || l.type == LayerType.Ticker) null else near(p.cx + dx, p.hw, FrameLines.map { it * f.w } + calm.flatMap { listOf(it.cx, it.cx - it.hw, it.cx + it.hw) })
    val sy = if (stick <= 0f) null else near(p.cy + d.y, p.hh, FrameLines.map { it * f.h } + calm.flatMap { listOf(it.cy, it.cy - it.hh, it.cy + it.hh) })
    val to = Offset((l.x + (dx + (sx?.first ?: 0f)) / f.w).coerceIn(-0.5f, 1.5f), (l.y + (d.y + (sy?.first ?: 0f)) / f.h).coerceIn(-0.5f, 1.5f))
    return to to if (sx == null && sy == null) null else Guides(sx?.let { it.second / f.w }, sy?.let { it.second / f.h })
}

/** Tepi, tengah, dan batas aman 5%. */
private val FrameLines = listOf(0f, 0.05f, 0.5f, 0.95f, 1f)

private fun DrawScope.outline(l: OverlayLayer, p: Placement, f: Frame, away: Float) {
    val path = Path()
    Corners.forEachIndexed { i, g -> p.grip(g, f, away).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
    path.close()
    drawPath(path, Color.Black.copy(alpha = 0.5f), style = Stroke(3.dp.toPx()))
    drawPath(path, if (l.locked) C.TextSoft else C.AccentSoft, style = Stroke(1.5.dp.toPx(), pathEffect = if (l.locked) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null))
    gripsOf(l, p, 22.dp.toPx()).forEach { g ->
        val o = p.grip(g, f, away)
        if (g.turner) drawLine(C.AccentSoft, p.grip(Grip(0, -1), f, away), o, 1.5.dp.toPx())
        val r = if (g.turner || g.sx != 0 && g.sy != 0) 6.5.dp.toPx() else 4.5.dp.toPx()
        drawCircle(Color.Black.copy(alpha = 0.5f), r + 1.5.dp.toPx(), o)
        drawCircle(if (g.turner) C.Accent else Color.White, r, o)
    }
}
