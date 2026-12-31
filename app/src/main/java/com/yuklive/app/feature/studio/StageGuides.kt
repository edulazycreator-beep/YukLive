package com.yuklive.app.feature.studio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.isEmpty
import com.yuklive.app.overlay.isEmptySlot
import com.yuklive.app.overlay.isSound
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import kotlin.math.abs
import kotlin.math.roundToInt

// ================================================================ NO INPUT

private val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
private val slotText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    letterSpacing = 0.12f
}

/**
 * Tanda "NO INPUT" untuk scene kosong dan kotak split yang belum diisi. Hanya terlihat di aplikasi;
 * penonton melihat hitam di tempat itu.
 */
internal fun DrawScope.drawNoInput(scene: Scene, renderer: OverlayRenderer, withButton: Boolean) {
    drawIntoCanvas { c ->
        val canvas = c.nativeCanvas
        if (scene.isEmpty) {
            drawSlot(canvas, RectF(0f, 0f, size.width, size.height), 0f, withButton)
            return@drawIntoCanvas
        }
        scene.layers.forEachIndexed { i, l ->
            if (!l.isEmptySlot || !l.visible) return@forEachIndexed
            canvas.save()
            // Layer di atasnya tetap terlihat.
            scene.layers.drop(i + 1).forEach { above ->
                if (above.visible && !above.type.isSound && above.type != LayerType.Subtitle) {
                    canvas.clipOutRect(renderer.bounds(above, size.width, size.height))
                }
            }
            val r = renderer.bounds(l, size.width, size.height)
            drawSlot(canvas, r, l.corner.coerceIn(0f, 0.5f) * minOf(r.width(), r.height()), withButton)
            canvas.restore()
        }
    }
}

private fun DrawScope.drawSlot(canvas: Canvas, r: RectF, radius: Float, withButton: Boolean) {
    slotPaint.style = Paint.Style.FILL
    slotPaint.color = YukColors.Surface.toArgb()
    canvas.drawRoundRect(r, radius, radius, slotPaint)
    slotPaint.style = Paint.Style.STROKE
    slotPaint.strokeWidth = 1.dp.toPx()
    slotPaint.color = YukColors.BorderStrong.toArgb()
    canvas.drawRoundRect(r, radius, radius, slotPaint)
    if (r.height() < 28.dp.toPx() || (withButton && r.height() < 84.dp.toPx())) return
    slotText.color = YukColors.TextSecondary.toArgb()
    slotText.textSize = minOf(16.dp.toPx(), r.width() / 8f)
    val cy = r.centerY() - if (withButton) 26.dp.toPx() else 0f
    canvas.drawText("NO INPUT", r.centerX(), cy + slotText.textSize * 0.35f, slotText)
}

/** Tombol "Tambah input" di atas tiap kotak kosong. null = scene masih kosong sama sekali. */
@Composable
internal fun AddInputButtons(scene: Scene, w: Dp, h: Dp, onAdd: (String?) -> Unit) {
    if (scene.isEmpty) {
        AddInputButton(0.dp, 0.dp, w, h) { onAdd(null) }
        return
    }
    scene.layers.forEachIndexed { i, l ->
        if (!l.isEmptySlot || !l.visible || l.locked) return@forEachIndexed
        val covered = scene.layers.drop(i + 1).any { it.visible && it.type == LayerType.Video && it.contains(l.x, l.y) }
        if (!covered) AddInputButton(w * (l.x - l.w / 2), h * (l.y - l.h / 2), w * l.w, h * l.h) { onAdd(l.id) }
    }
}

private fun OverlayLayer.contains(px: Float, py: Float) = abs(px - x) < w / 2 && abs(py - y) < h / 2

@Composable
private fun AddInputButton(x: Dp, y: Dp, w: Dp, h: Dp, onClick: () -> Unit) {
    val label = stringResource(R.string.add_input)
    Box(Modifier.offset(x, y).size(w.coerceAtLeast(1.dp), h.coerceAtLeast(1.dp)), contentAlignment = Alignment.Center) {
        // Teks "NO INPUT" digambar tepat di atas tombol kalau kotaknya cukup tinggi.
        Column(Modifier.offset(y = if (h >= 84.dp) 12.dp else 0.dp), verticalArrangement = Arrangement.Center) {
            if (w >= 190.dp && h >= 84.dp) {
                PillButton(label, onClick = onClick, icon = Icons.Outlined.Add, height = 40.dp)
            } else {
                Box(
                    Modifier.size(if (minOf(w, h) < 44.dp) 32.dp else 40.dp).clip(PillShape).background(YukColors.Accent).clickable(onClick = onClick),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Add, label, tint = YukColors.OnAccent, modifier = Modifier.size(20.dp)) }
            }
        }
    }
}

// ================================================================ Angka penepat

/** Posisi label angka di keempat sudut: kiri atas, kanan atas, kiri bawah, kanan bawah. */
internal class CornerLabels(val leftX: FloatArray, val topY: FloatArray, val inside: Boolean)

/**
 * Letakkan label di dalam sudut kotak; kalau kotaknya terlalu kecil, di luar. Hasilnya selalu di
 * dalam frame dan tidak saling menimpa.
 * @param widths lebar label urut kiri atas, kanan atas, kiri bawah, kanan bawah.
 */
internal fun placeCornerLabels(
    left: Float, top: Float, right: Float, bottom: Float, widths: FloatArray, lineH: Float, pad: Float, frameW: Float, frameH: Float,
): CornerLabels {
    val inside = right - left >= maxOf(widths[0] + widths[1], widths[2] + widths[3]) + pad * 3 && bottom - top >= lineH * 3 + pad * 2
    fun row(wl: Float, wr: Float): Pair<Float, Float> {
        val dl = if (inside) left + pad else minOf(left, (left + right - pad) / 2 - wl)
        val dr = if (inside) right - pad - wr else maxOf(right - wr, (left + right + pad) / 2)
        val l = dl.coerceAtMost(frameW - wl - wr - pad).coerceAtLeast(0f)
        return l to dr.coerceAtMost(frameW - wr).coerceAtLeast(l + wl + pad)
    }
    val (tl, tr) = row(widths[0], widths[1])
    val (bl, br) = row(widths[2], widths[3])
    val dt = if (inside) top + pad else top - pad - lineH
    val db = if (inside) bottom - pad - lineH else bottom + pad
    val ty = dt.coerceAtMost(frameH - lineH * 2 - pad).coerceAtLeast(0f)
    val by = db.coerceAtMost(frameH - lineH).coerceAtLeast(ty + lineH + pad)
    return CornerLabels(floatArrayOf(tl, tr, bl, br), floatArrayOf(ty, ty, by, by), inside)
}

private val measureText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }

/**
 * Angka di keempat sudut layer: jarak ke tepi layar terdekat dalam piksel video, dan ukurannya di
 * tengah. Hijau = jarak kiri dan kanan (atau atas dan bawah) sudah sama persis.
 */
internal fun DrawScope.drawMeasure(r: RectF, output: Pair<Int, Int>) {
    val sx = output.first / size.width
    val sy = output.second / size.height
    val l = (r.left * sx).roundToInt()
    val t = (r.top * sy).roundToInt()
    val rt = ((size.width - r.right) * sx).roundToInt()
    val b = ((size.height - r.bottom) * sy).roundToInt()
    val evenX = abs(l - rt) <= 1
    val evenY = abs(t - b) <= 1
    measureText.textSize = 11.dp.toPx()
    val fm = measureText.fontMetrics
    val padIn = 3.dp.toPx()
    val lineH = fm.descent - fm.ascent + padIn * 2
    val space = measureText.measureText(" ")
    // Tiap label: angka mendatar lalu angka tegak.
    val parts = listOf("← $l" to "↑ $t", "$rt →" to "↑ $t", "← $l" to "↓ $b", "$rt →" to "↓ $b")
    val widths = FloatArray(4) { measureText.measureText(parts[it].first) + space + measureText.measureText(parts[it].second) + padIn * 2 }
    val pos = placeCornerLabels(r.left, r.top, r.right, r.bottom, widths, lineH, 6.dp.toPx(), size.width, size.height)
    val white = Color.WHITE
    val even = 0xFF34C759.toInt()
    drawIntoCanvas { c ->
        val canvas = c.nativeCanvas
        fun chip(x: Float, y: Float, w: Float) {
            slotPaint.style = Paint.Style.FILL
            slotPaint.color = 0xCC000000.toInt()
            canvas.drawRect(x, y, x + w, y + lineH, slotPaint)
        }
        parts.forEachIndexed { i, (h, v) ->
            val x = pos.leftX[i]
            val y = pos.topY[i]
            chip(x, y, widths[i])
            val base = y + padIn - fm.ascent
            measureText.color = if (evenX) even else white
            canvas.drawText(h, x + padIn, base, measureText)
            measureText.color = if (evenY) even else white
            canvas.drawText(v, x + padIn + measureText.measureText(h) + space, base, measureText)
        }
        val text = "${(r.width() * sx).roundToInt()} × ${(r.height() * sy).roundToInt()}"
        val tw = measureText.measureText(text) + padIn * 2
        if (pos.inside && r.height() > lineH * 4) {
            val x = (r.centerX() - tw / 2).coerceIn(0f, (size.width - tw).coerceAtLeast(0f))
            val y = (r.centerY() - lineH / 2).coerceIn(0f, (size.height - lineH).coerceAtLeast(0f))
            chip(x, y, tw)
            measureText.color = white
            canvas.drawText(text, x + padIn, y + padIn - fm.ascent, measureText)
        }
    }
}
