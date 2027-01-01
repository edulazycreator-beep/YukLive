package com.yuklive.app.feature.studio

import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class MvRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** [big] = Preview & Program (atau Program saja), [scenes] = gambar tiap scene (namanya di bawahnya), semuanya dalam piksel. */
data class MultiviewLayout(val big: List<MvRect>, val scenes: List<MvRect>)

/**
 * Memberi tempat selebar [room] di kanan Program (kotak besar terakhir) untuk meter suara. Susunannya dihitung dulu
 * dengan lebar yang sudah dikurangi [room]; kotak scene di sebelah kanan Program bergeser supaya tidak tertimpa.
 */
internal fun MultiviewLayout.withMeter(room: Float): MultiviewLayout {
    val program = big.lastOrNull() ?: return this
    val edge = program.x + program.w
    return if (scenes.any { it.x < edge }) this else copy(scenes = scenes.map { it.copy(x = it.x + room) })
}

private val BIG_SCALES = floatArrayOf(1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

/**
 * Susunan multiview yang paling mengisi ruang: kotak besar di atas atau di kiri, kotak scene di
 * sisanya. Semua gambar berasio [ratio] dan utuh: nama scene mendapat tempat sendiri setinggi [label] di bawah
 * gambarnya. Kotak besar selalu lebih besar daripada kotak scene.
 */
fun multiviewLayout(width: Float, height: Float, ratio: Float, bigCount: Int, sceneCount: Int, gap: Float, label: Float = 0f): MultiviewLayout {
    if (width <= 0f || height <= 0f || sceneCount <= 0) return MultiviewLayout(emptyList(), emptyList())
    var bestScore = Float.NEGATIVE_INFINITY
    var onTop = true
    var cols = 1
    var scale = 1.25f
    var sw = 0f
    for (top in listOf(true, false)) for (c in 1..sceneCount) for (k in BIG_SCALES) {
        val r = ceil(sceneCount / c.toFloat())
        val s = if (top) {
            minOf((width - (bigCount - 1) * gap) / (bigCount * k), (width - (c - 1) * gap) / c, (height - r * (gap + label)) * ratio / (k + r))
        } else {
            minOf((width - c * gap) / (k + c), (height - (bigCount - 1) * gap) * ratio / (bigCount * k), (height - (r - 1) * gap - r * label) * ratio / r)
        }
        if (s <= 0f) continue
        // Kotak scene yang terbaca sedikit lebih penting daripada Program yang besar.
        val score = 2f * ln(k * s) + 3f * ln(s)
        if (score > bestScore + 1e-4f) {
            bestScore = score
            onTop = top
            cols = c
            scale = k
            sw = s
        }
    }
    if (sw <= 0f) return MultiviewLayout(emptyList(), emptyList())
    val sh = sw / ratio
    val bw = sw * scale
    val bh = bw / ratio
    val rows = ceil(sceneCount / cols.toFloat()).toInt()
    val gridW = cols * sw + (cols - 1) * gap
    val gridH = rows * (sh + label) + (rows - 1) * gap
    val bigW = if (onTop) bigCount * bw + (bigCount - 1) * gap else bw
    val bigH = if (onTop) bh else bigCount * bh + (bigCount - 1) * gap
    val totalW = if (onTop) max(bigW, gridW) else bigW + gap + gridW
    val totalH = if (onTop) bigH + gap + gridH else max(bigH, gridH)
    val x0 = (width - totalW) / 2
    val y0 = (height - totalH) / 2
    val bigX = if (onTop) x0 + (totalW - bigW) / 2 else x0
    val bigY = if (onTop) y0 else y0 + (totalH - bigH) / 2
    val gridX = if (onTop) x0 + (totalW - gridW) / 2 else x0 + bigW + gap
    val gridY = if (onTop) y0 + bigH + gap else y0 + (totalH - gridH) / 2
    return MultiviewLayout(
        big = List(bigCount) { i ->
            if (onTop) MvRect(bigX + i * (bw + gap), bigY, bw, bh) else MvRect(bigX, bigY + i * (bh + gap), bw, bh)
        },
        scenes = List(sceneCount) { i ->
            val row = i / cols
            // Baris terakhir yang tidak penuh ditaruh di tengah.
            val inRow = min(cols, sceneCount - row * cols)
            val shift = (cols - inRow) * (sw + gap) / 2
            MvRect(gridX + shift + (i % cols) * (sw + gap), gridY + row * (sh + label + gap), sw, sh)
        },
    )
}
