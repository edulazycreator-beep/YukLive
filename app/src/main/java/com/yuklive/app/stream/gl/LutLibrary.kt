package com.yuklive.app.stream.gl

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.floor
import kotlin.math.min

/** LUT 3D siap unggah: warna ARGB dengan tata letak [b * n + r, g] (lebar n*n, tinggi n). */
class LutData(val key: String, val size: Int, val pixels: IntArray)

enum class LutPreset(val id: String) { Warm("warm"), Cool("cool"), Mono("bw"), Vintage("vintage"), Cinematic("cine"), Vivid("vivid") }

/**
 * Preset warna (dibuat dari rumus) + file .cube impor (CapCut, Premiere, DaVinci, dll.).
 * Kunci LUT: "preset:<id>" atau "file:<nama>".
 */
@Singleton
class LutLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dir = File(context.filesDir, "luts").apply { mkdirs() }
    private val cache = HashMap<String, LutData>()
    private val _files = MutableStateFlow(listFiles())
    /** Nama file .cube yang sudah diimpor. */
    val files: StateFlow<List<String>> = _files.asStateFlow()

    @Synchronized
    fun get(key: String): LutData? {
        if (key.isBlank()) return null
        cache[key]?.let { return it }
        val data = when {
            key.startsWith("preset:") -> LutPreset.entries.firstOrNull { "preset:${it.id}" == key }?.let { buildPreset(key, it) }
            key.startsWith("file:") -> runCatching { parseCube(key, File(dir, key.removePrefix("file:")).readText()) }.getOrNull()
            else -> null
        } ?: return null
        cache[key] = data
        return data
    }

    /** Impor file .cube; mengembalikan kunci LUT atau null kalau gagal dibaca. */
    fun import(uri: Uri): String? = runCatching {
        val name = (context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "lut.cube").replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        val key = "file:$name"
        parseCube(key, text) // validasi
        File(dir, name).writeText(text)
        cache.remove(key)
        _files.value = listFiles()
        key
    }.getOrNull()

    fun delete(name: String) {
        File(dir, name).delete()
        cache.remove("file:$name")
        _files.value = listFiles()
    }

    fun file(name: String) = File(dir, name)

    /** Baca lagi isi foldernya (setelah project dibuka). */
    fun refresh() {
        _files.value = listFiles()
    }

    private fun listFiles() = dir.listFiles()?.filter { it.name.endsWith(".cube", true) }?.map { it.name }?.sorted().orEmpty()

    // ---------------------------------------------------------------- .cube

    private fun parseCube(key: String, text: String): LutData {
        var n = 0
        val values = ArrayList<Float>()
        var minR = 0f; var minG = 0f; var minB = 0f
        var maxR = 1f; var maxG = 1f; var maxB = 1f
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val parts = line.split(Regex("\\s+"))
            when (parts[0].uppercase()) {
                "LUT_3D_SIZE" -> n = parts[1].toInt()
                "DOMAIN_MIN" -> { minR = parts[1].toFloat(); minG = parts[2].toFloat(); minB = parts[3].toFloat() }
                "DOMAIN_MAX" -> { maxR = parts[1].toFloat(); maxG = parts[2].toFloat(); maxB = parts[3].toFloat() }
                "TITLE", "LUT_1D_SIZE", "LUT_1D_INPUT_RANGE", "LUT_3D_INPUT_RANGE" -> Unit
                else -> if (parts.size >= 3 && parts[0].first().let { it.isDigit() || it == '-' || it == '.' }) {
                    values += parts[0].toFloat(); values += parts[1].toFloat(); values += parts[2].toFloat()
                }
            }
        }
        require(n in 2..128 && values.size >= n * n * n * 3) { "bukan LUT 3D" }
        fun src(r: Int, g: Int, b: Int, c: Int): Float {
            // Urutan .cube: r tercepat, lalu g, lalu b.
            val v = values[((b * n + g) * n + r) * 3 + c]
            return when (c) {
                0 -> (v - minR) / (maxR - minR)
                1 -> (v - minG) / (maxG - minG)
                else -> (v - minB) / (maxB - minB)
            }
        }
        // LUT besar diperkecil ke 33 supaya lebar tekstur ≤ 1089 piksel.
        val out = min(n, 33)
        val pixels = IntArray(out * out * out)
        for (b in 0 until out) for (g in 0 until out) for (r in 0 until out) {
            val rgb = FloatArray(3) { c ->
                if (out == n) src(r, g, b, c) else trilinear(n, r * (n - 1f) / (out - 1), g * (n - 1f) / (out - 1), b * (n - 1f) / (out - 1)) { ri, gi, bi -> src(ri, gi, bi, c) }
            }
            pixels[g * out * out + b * out + r] = argb(rgb[0], rgb[1], rgb[2])
        }
        return LutData(key, out, pixels)
    }

    private fun trilinear(n: Int, r: Float, g: Float, b: Float, f: (Int, Int, Int) -> Float): Float {
        val r0 = floor(r).toInt().coerceIn(0, n - 1); val r1 = min(r0 + 1, n - 1); val fr = r - r0
        val g0 = floor(g).toInt().coerceIn(0, n - 1); val g1 = min(g0 + 1, n - 1); val fg = g - g0
        val b0 = floor(b).toInt().coerceIn(0, n - 1); val b1 = min(b0 + 1, n - 1); val fb = b - b0
        val c00 = lerp(f(r0, g0, b0), f(r1, g0, b0), fr)
        val c10 = lerp(f(r0, g1, b0), f(r1, g1, b0), fr)
        val c01 = lerp(f(r0, g0, b1), f(r1, g0, b1), fr)
        val c11 = lerp(f(r0, g1, b1), f(r1, g1, b1), fr)
        return lerp(lerp(c00, c10, fg), lerp(c01, c11, fg), fb)
    }

    // ---------------------------------------------------------------- Preset

    private fun lerp(a: Float, c: Float, t: Float) = a + (c - a) * t

    private fun buildPreset(key: String, p: LutPreset): LutData {
        val n = 17
        val pixels = IntArray(n * n * n)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val c = grade(p, r / (n - 1f), g / (n - 1f), b / (n - 1f))
            pixels[g * n * n + b * n + r] = argb(c[0], c[1], c[2])
        }
        return LutData(key, n, pixels)
    }

    private fun grade(p: LutPreset, r: Float, g: Float, b: Float): FloatArray {
        val l = 0.299f * r + 0.587f * g + 0.114f * b
        fun sat(c: FloatArray, s: Float) = FloatArray(3) { i -> l + (c[i] - l) * s }
        fun contrast(c: FloatArray, k: Float) = FloatArray(3) { i -> (c[i] - 0.5f) * k + 0.5f }
        var c = floatArrayOf(r, g, b)
        when (p) {
            LutPreset.Warm -> c = contrast(floatArrayOf(r * 1.07f + 0.02f, g * 1.02f + 0.01f, b * 0.86f), 1.04f)
            LutPreset.Cool -> c = contrast(floatArrayOf(r * 0.9f, g * 0.99f + 0.01f, b * 1.08f + 0.03f), 1.04f)
            LutPreset.Mono -> c = contrast(floatArrayOf(l, l, l), 1.12f)
            LutPreset.Vintage -> {
                c = sat(c, 0.65f)
                c = floatArrayOf(c[0] * 0.92f + 0.08f, c[1] * 0.88f + 0.07f, c[2] * 0.72f + 0.08f)
            }
            LutPreset.Cinematic -> {
                // Teal di bayangan, oranye di highlight.
                val sh = (1f - l * 2f).coerceAtLeast(0f)
                val hi = (l * 2f - 1f).coerceAtLeast(0f)
                c = floatArrayOf(r - 0.05f * sh + 0.07f * hi, g + 0.02f * sh + 0.02f * hi, b + 0.06f * sh - 0.06f * hi)
                c = sat(contrast(c, 1.1f), 1.08f)
            }
            LutPreset.Vivid -> c = sat(contrast(c, 1.08f), 1.35f)
        }
        return c
    }

    private fun argb(r: Float, g: Float, b: Float): Int {
        fun ch(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
