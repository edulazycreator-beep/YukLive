package com.yuklive.app.overlay

import kotlin.math.ceil
import kotlin.math.floor

/** Kotak dalam piksel; kanan dan bawah tidak termasuk. */
data class PatchRect(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w: Int get() = r - l
    val h: Int get() = b - t
    val area: Long get() = w.toLong() * h
    fun union(o: PatchRect) = PatchRect(minOf(l, o.l), minOf(t, o.t), maxOf(r, o.r), maxOf(b, o.b))
}

/** Memilih bagian gambar yang perlu digambar dan dikirim ulang. */
object DirtyRects {
    /** Bulatkan keluar dan potong ke ukuran gambar; null = di luar gambar. */
    fun clip(l: Float, t: Float, r: Float, b: Float, width: Int, height: Int): PatchRect? {
        val p = PatchRect(
            floor(l).coerceIn(0f, width.toFloat()).toInt(), floor(t).coerceIn(0f, height.toFloat()).toInt(),
            ceil(r).coerceIn(0f, width.toFloat()).toInt(), ceil(b).coerceIn(0f, height.toFloat()).toInt(),
        )
        return if (p.w > 0 && p.h > 0) p else null
    }

    /**
     * Gabungkan jadi paling banyak [max] kotak yang tidak saling menimpa, dengan luas sekecil mungkin.
     * @return null = lebih baik mengirim gambar penuh.
     */
    fun merge(rects: List<PatchRect>, width: Int, height: Int, max: Int = 2): List<PatchRect>? {
        val list = rects.distinct().toMutableList()
        while (list.size > 1) {
            var bestA = -1
            var bestB = -1
            var cost = Long.MAX_VALUE
            for (a in list.indices) for (b in a + 1 until list.size) {
                val extra = list[a].union(list[b]).area - list[a].area - list[b].area
                if (extra < cost) {
                    cost = extra
                    bestA = a
                    bestB = b
                }
            }
            // Yang bertumpuk atau hampir menempel selalu digabung.
            if (list.size <= max && cost > 0 && !touches(list[bestA], list[bestB])) break
            val u = list[bestA].union(list[bestB])
            list.removeAt(bestB)
            list.removeAt(bestA)
            list += u
        }
        return if (list.sumOf { it.area } > width.toLong() * height * 6 / 10) null else list
    }

    private fun touches(a: PatchRect, b: PatchRect) = a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b
}
