package com.wartamimi.opgdesigner.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Pengaturan chroma key satu gambar. [outside] = hanya latar yang menyambung dari tepi gambar. */
data class KeySpec(val path: String, val color: Int, val similarity: Float, val smooth: Float, val outside: Boolean)

/**
 * Disalin dari OverlayImages.kt milik OPhoneLive, supaya hasil hapus latarnya sama. Chroma key dihitung sekali di thread latar lalu
 * disimpan, jadi menggambar overlay-nya tetap ringan. Selama penggeser digerakkan, hasil terakhir tetap
 * dipakai sampai yang baru selesai.
 */
object Images {
    private val plain = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private class Cut(val spec: KeySpec, val bitmap: Bitmap?)
    private val cuts = LruCache<String, Cut>(8)
    private val wanted = ConcurrentHashMap<String, KeySpec>()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "OverlayKey").apply { priority = Thread.NORM_PRIORITY - 1 } }

    fun load(path: String): Bitmap? = plain.get(path) ?: runCatching { BitmapFactory.decodeFile(path) }.getOrNull()?.also { plain.put(path, it) }

    fun of(layer: OverlayLayer, path: String): Bitmap? = if (layer.chromaKey) cut(layer.id + path, layer.keySpec(path)) else load(path)

    /** Hasil chroma key layer ini masih dihitung. */
    fun pending(layer: OverlayLayer, path: String): Boolean = layer.chromaKey && cuts.get(layer.id + path)?.spec != layer.keySpec(path)

    private fun OverlayLayer.keySpec(path: String) = KeySpec(path, keyColor, keySimilarity, keySmooth, keyOutside)

    private fun cut(slot: String, spec: KeySpec): Bitmap? {
        val now = cuts.get(slot)
        if (now?.spec == spec) return now.bitmap
        if (wanted.put(slot, spec) != spec) worker.execute {
            // Hanya permintaan terbaru yang dikerjakan.
            if (wanted[slot] == spec) {
                cuts.put(slot, Cut(spec, load(spec.path)?.let { runCatching { apply(it, spec) }.getOrNull() }))
                wanted.remove(slot, spec)
            }
        }
        return now?.bitmap
    }

    /** Warna latar di pojok gambar, untuk pilihan "Dari gambar". */
    fun cornerColor(path: String): Int? {
        val b = load(path) ?: return null
        val s = min(8, min(b.width, b.height))
        val corners = listOf(0 to 0, b.width - s to 0, 0 to b.height - s, b.width - s to b.height - s).map { (x, y) ->
            val px = IntArray(s * s)
            b.getPixels(px, 0, s, x, y, s, s)
            fun mean(shift: Int) = px.sumOf { it ushr shift and 0xFF } / px.size
            (0xFF shl 24) or (mean(16) shl 16) or (mean(8) shl 8) or mean(0)
        }
        // Pojok yang paling mirip dengan pojok lain = latarnya.
        fun gap(a: Int, c: Int) = listOf(16, 8, 0).sumOf { abs((a ushr it and 0xFF) - (c ushr it and 0xFF)) }
        return corners.minByOrNull { c -> corners.sumOf { gap(it, c) } }
    }

    // ---------------------------------------------------------------- Perhitungan

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    internal fun apply(src: Bitmap, spec: KeySpec): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        apply(px, w, h, spec)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Rumus yang sama dengan chroma key video; warna kunci tanpa rona (putih, hitam) memakai jarak RGB. */
    internal fun apply(px: IntArray, w: Int, h: Int, spec: KeySpec) {
        val kr = (spec.color ushr 16 and 0xFF) / 255f
        val kg = (spec.color ushr 8 and 0xFF) / 255f
        val kb = (spec.color and 0xFF) / 255f
        val colored = isColored(spec.color)
        val ku = -0.168736f * kr - 0.331264f * kg + 0.5f * kb
        val kv = 0.5f * kr - 0.418688f * kg - 0.081312f * kb
        val low = spec.similarity * 0.5f
        val high = low + spec.smooth.coerceAtLeast(0.005f)
        val keep = ByteArray(px.size)
        for (i in px.indices) {
            val c = px[i]
            val r = (c ushr 16 and 0xFF) / 255f
            val g = (c ushr 8 and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val d = if (colored) {
                val u = -0.168736f * r - 0.331264f * g + 0.5f * b - ku
                val v = 0.5f * r - 0.418688f * g - 0.081312f * b - kv
                sqrt(u * u + v * v)
            } else sqrt(((r - kr) * (r - kr) + (g - kg) * (g - kg) + (b - kb) * (b - kb)) / 3f)
            keep[i] = (smoothstep(low, high, d) * 255f).toInt().toByte()
        }
        val open = if (spec.outside) reachable(keep, w, h) else null
        for (i in px.indices) {
            val a = if (open == null || open[i]) keep[i].toInt() and 0xFF else 255
            if (a == 255 && !colored) continue
            val c = px[i]
            val alpha = (c ushr 24) * a / 255
            if (alpha == 0) {
                px[i] = 0
                continue
            }
            var r = c ushr 16 and 0xFF
            var g = c ushr 8 and 0xFF
            var b = c and 0xFF
            if (colored) {
                // Pantulan warna latar di tepi objek dikurangi sampai setara kanal lainnya.
                if (open == null || open[i] || a < 255) {
                    if (kg >= kr && kg >= kb) g = min(g, max(r, b) + (g - max(r, b)).coerceAtLeast(0) * a / 512)
                    else if (kb >= kr) b = min(b, max(r, g) + (b - max(r, g)).coerceAtLeast(0) * a / 512)
                }
            } else {
                // Tepi yang bercampur dengan latar dikembalikan ke warna aslinya, supaya tidak tersisa garis putih.
                fun clean(v: Int, k: Float) = ((v - k * 255f * (255 - a) / 255f) * 255f / a).toInt().coerceIn(0, 255)
                r = clean(r, kr)
                g = clean(g, kg)
                b = clean(b, kb)
            }
            px[i] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    fun isColored(color: Int): Boolean {
        val r = color ushr 16 and 0xFF
        val g = color ushr 8 and 0xFF
        val b = color and 0xFF
        return max(r, max(g, b)) - min(r, min(g, b)) > 60
    }

    /** Bagian latar yang menyambung sampai ke tepi gambar. */
    private fun reachable(keep: ByteArray, w: Int, h: Int): BooleanArray {
        val seen = BooleanArray(keep.size)
        val stack = IntArray(keep.size)
        var n = 0
        fun visit(i: Int) {
            if (!seen[i] && keep[i] != 255.toByte()) {
                seen[i] = true
                // Piksel yang sudah hampir utuh ikut dihaluskan, tapi tidak diteruskan ke dalam objek.
                if ((keep[i].toInt() and 0xFF) < 200) stack[n++] = i
            }
        }
        for (x in 0 until w) {
            visit(x)
            visit((h - 1) * w + x)
        }
        for (y in 0 until h) {
            visit(y * w)
            visit(y * w + w - 1)
        }
        while (n > 0) {
            val i = stack[--n]
            val x = i % w
            if (x > 0) visit(i - 1)
            if (x < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < keep.size - w) visit(i + w)
        }
        return seen
    }
}
