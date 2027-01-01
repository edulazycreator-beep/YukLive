package com.wartamimi.opgdesigner.core

import java.util.UUID

/** Jenis bagian yang boleh ada di file .opg, ditambah [Graphic] = grafisnya sendiri. */
enum class LayerType { Text, Image, LowerThird, Clock, LiveBadge, Ticker, QrCode, Shape, Graphic }

enum class ClockMode { Clock, Timer, Countdown, Stopwatch }

enum class LayerAnim { None, Fade, Slide, Pop, /** Berputar masuk dalam 3D. */ Flip }

/** Gerakan yang berulang selama tampil. */
enum class LayerMotion { None, Swing, Spin, Float, Pulse }

enum class ShapeKind { Box, Oval, Slant }

/**
 * Satu bagian grafis. Nama kolom dan artinya sama dengan OverlayLayer di OPhoneLive: posisi (x, y) = titik tengah sebagai
 * pecahan frame 16:9, ukuran teks dan tebal garis = pecahan tinggi frame.
 */
data class OverlayLayer(
    val id: String = UUID.randomUUID().toString(),
    val type: LayerType,
    val name: String,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val text: String = "",
    val subText: String = "",
    val fontKey: String = FontRegistry.KEY_HOST,
    val fontWeight: Int = 700,
    val textSize: Float = 0.06f,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val strokeColor: Int = 0xFF000000.toInt(),
    val strokeWidth: Float = 0f,
    val bgColor: Int = 0xCC000000.toInt(),
    val bgEnabled: Boolean = false,
    val imagePath: String? = null,
    val clockMode: ClockMode = ClockMode.Clock,
    val countdownSeconds: Int = 300,
    val timerStartedAt: Long = System.currentTimeMillis(),
    val timerPaused: Boolean = false,
    val timerAccumMs: Long = 0L,
    val timerEndText: String = "",
    val tickerSpeed: Float = 0.12f,
    val animIn: LayerAnim = LayerAnim.Fade,
    val animOut: LayerAnim = LayerAnim.Fade,
    /** Bentuk: lebar dan tinggi. Teks dan jam: [w] = lebar terbesar, 1 = tanpa batas. */
    val w: Float = 1f,
    val h: Float = 1f,
    val chromaKey: Boolean = false,
    val keyColor: Int = 0xFF00FF00.toInt(),
    val keySimilarity: Float = 0.35f,
    val keySmooth: Float = 0.08f,
    val keyOutside: Boolean = false,
    val borderWidth: Float = 0f,
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    val corner: Float = 0f,
    val fillColor: Int = 0xFF0A84FF.toInt(),
    val tiltX: Float = 0f,
    val tiltY: Float = 0f,
    val depth: Float = 0f,
    val depthColor: Int = 0xFF2A1A22.toInt(),
    val motion: LayerMotion = LayerMotion.None,
    val shape: ShapeKind = ShapeKind.Box,
    /** Warna kedua untuk gradasi; 0 = polos. */
    val fillColor2: Int = 0,
    val fillDown: Boolean = false,
    val parts: List<OverlayLayer> = emptyList(),
    val align: Int = 0,
)

/** Ada kemiringan, ketebalan, atau gerakan di layer ini atau di dalam grafisnya. */
val OverlayLayer.isSolid: Boolean get() = tiltX != 0f || tiltY != 0f || depth > 0f || motion != LayerMotion.None || parts.any { it.isSolid }

/** Jenis yang sisinya bisa dibuat tebal. */
val LayerType.canExtrude: Boolean get() = when (this) {
    LayerType.Text, LayerType.Clock, LayerType.LowerThird, LayerType.LiveBadge, LayerType.Shape -> true
    else -> false
}

/** Teks berjalan selalu selebar grafisnya, jadi tidak dimiringkan. */
val LayerType.canTilt: Boolean get() = this != LayerType.Ticker

/** Jenis yang ukurannya diatur lewat ukuran hurufnya. */
val LayerType.isWords: Boolean get() = when (this) {
    LayerType.Text, LayerType.Clock, LayerType.LowerThird, LayerType.LiveBadge, LayerType.Ticker -> true
    else -> false
}

val OverlayLayer.isBox: Boolean get() = type == LayerType.Shape
val OverlayLayer.canFrame: Boolean get() = type == LayerType.Shape || type == LayerType.Image || type == LayerType.QrCode

/** Salinan dengan tanda pengenal baru sampai ke isinya, dan jam yang mulai dari sekarang. */
fun OverlayLayer.fresh(): OverlayLayer = copy(
    id = UUID.randomUUID().toString(), timerStartedAt = System.currentTimeMillis(), timerAccumMs = 0L, parts = parts.map { it.fresh() },
)

/** Lebih besar atau kecil [k] kali, dengan kolom yang dipakai jenisnya. Tebal garis hurufnya ikut karena pecahan ukuran huruf. */
fun OverlayLayer.sized(k: Float): OverlayLayer = when {
    type == LayerType.Shape -> copy(w = (w * k).coerceIn(MIN_SIDE, 2f), h = (h * k).coerceIn(MIN_SIDE, 2f))
    type.isWords -> copy(textSize = (textSize * k).coerceIn(MIN_TEXT, MAX_TEXT), w = if (w < 1f) (w * k).coerceIn(0.01f, 0.999f) else w)
    else -> copy(scale = (scale * k).coerceIn(0.05f, 8f))
}

const val MIN_SIDE = 0.002f
const val MIN_TEXT = 0.01f
const val MAX_TEXT = 0.6f

private const val ALPHA = 0xFF000000.toInt()

/** Warna yang terlihat di [layers], dari yang paling sering dipakai. Kepekatannya diabaikan. */
fun paletteOf(layers: List<OverlayLayer>): List<Int> {
    val count = LinkedHashMap<Int, Int>()
    fun see(c: Int) {
        if (c ushr 24 > 8) count[c or ALPHA] = (count[c or ALPHA] ?: 0) + 1
    }
    for (p in layers) {
        when (p.type) {
            LayerType.Shape -> {
                see(p.fillColor)
                see(p.fillColor2)
            }
            LayerType.Image -> Unit
            else -> {
                see(p.textColor)
                if (p.bgEnabled || p.type == LayerType.QrCode) see(p.bgColor)
            }
        }
        if (p.borderWidth > 0f) see(p.borderColor)
        if (p.strokeWidth > 0f) see(p.strokeColor)
        if (p.depth > 0f) see(p.depthColor)
    }
    return count.entries.sortedByDescending { it.value }.map { it.key }
}

/** Ganti satu warna di semua bagian; kepekatan tiap bagiannya tetap. */
fun List<OverlayLayer>.recolored(from: Int, to: Int): List<OverlayLayer> {
    fun swap(c: Int) = if (c ushr 24 > 8 && c or ALPHA == from or ALPHA) (to and ALPHA.inv()) or (c and ALPHA) else c
    return map {
        it.copy(
            textColor = swap(it.textColor), bgColor = swap(it.bgColor), fillColor = swap(it.fillColor), fillColor2 = swap(it.fillColor2),
            borderColor = swap(it.borderColor), strokeColor = swap(it.strokeColor), depthColor = swap(it.depthColor),
        )
    }
}
