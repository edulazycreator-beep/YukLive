package com.yuklive.app.overlay

import java.util.UUID

/** Ada kemiringan, ketebalan, atau gerakan di layer ini atau di dalam grafisnya. */
val OverlayLayer.isSolid: Boolean get() = tiltX != 0f || tiltY != 0f || depth > 0f || motion != LayerMotion.None || parts.any { it.isSolid }

/** Jenis yang sisinya bisa dibuat tebal. */
val LayerType.canExtrude: Boolean get() = when (this) {
    LayerType.Text, LayerType.Clock, LayerType.LowerThird, LayerType.LiveBadge, LayerType.Scoreboard, LayerType.Shape -> true
    else -> false
}

/** Jenis yang boleh dimiringkan. Video digambar jalur lain, teks berjalan selalu selebar layar, subtitle punya gaya sendiri. */
val LayerType.canTilt: Boolean get() = this != LayerType.Video && this != LayerType.Ticker && this != LayerType.Subtitle && !isSound

/** Layer ini dan semua isi grafisnya. */
val OverlayLayer.withParts: List<OverlayLayer> get() = listOf(this) + parts.flatMap { it.withParts }

/** Salinan dengan tanda pengenal baru sampai ke isinya, dan hitung mundur yang mulai dari sekarang. */
fun OverlayLayer.fresh(): OverlayLayer = copy(
    id = UUID.randomUUID().toString(), timerStartedAt = System.currentTimeMillis(), timerAccumMs = 0L, parts = parts.map { it.fresh() },
)

fun OverlayLayer.editPart(id: String, edit: (OverlayLayer) -> OverlayLayer): OverlayLayer = copy(parts = parts.map { if (it.id == id) edit(it) else it })

/** Warna yang benar-benar terlihat di sebuah grafis, dari yang paling sering dipakai. Kepekatannya diabaikan. */
fun OverlayLayer.palette(): List<Int> {
    val count = LinkedHashMap<Int, Int>()
    fun see(c: Int) {
        if (c ushr 24 > 8) count.merge(c or ALPHA, 1, Int::plus)
    }
    for (p in parts) {
        when (p.type) {
            LayerType.Shape -> {
                see(p.fillColor)
                see(p.fillColor2)
            }
            LayerType.Image -> Unit
            else -> {
                see(p.textColor)
                if (p.bgEnabled) see(p.bgColor)
            }
        }
        if (p.borderWidth > 0f) see(p.borderColor)
        if (p.depth > 0f) see(p.depthColor)
    }
    return count.entries.sortedByDescending { it.value }.map { it.key }
}

/** Ganti satu warna di seluruh grafis; kepekatan tiap bagiannya tetap. */
fun OverlayLayer.recolored(from: Int, to: Int): OverlayLayer {
    fun swap(c: Int) = if (c ushr 24 > 8 && c or ALPHA == from or ALPHA) (to and ALPHA.inv()) or (c and ALPHA) else c
    return copy(
        parts = parts.map {
            it.copy(
                textColor = swap(it.textColor), bgColor = swap(it.bgColor), fillColor = swap(it.fillColor), fillColor2 = swap(it.fillColor2),
                borderColor = swap(it.borderColor), depthColor = swap(it.depthColor),
            )
        },
    )
}

private const val ALPHA = 0xFF000000.toInt()

/** Pecah grafis menjadi layer biasa di tempat yang sama. Kemiringan grafisnya diteruskan ke tiap bagian. */
fun OverlayLayer.ungrouped(): List<OverlayLayer> = parts.map { p ->
    val box = p.isBox
    p.fresh().copy(
        x = x + (p.x - 0.5f) * scale, y = y + (p.y - 0.5f) * scale,
        scale = if (box) 1f else p.scale * scale, w = if (box) p.w * scale else 1f, h = if (box) p.h * scale else 1f,
        rotation = p.rotation + rotation, opacity = p.opacity * opacity, tiltX = p.tiltX + tiltX, tiltY = p.tiltY + tiltY,
        animIn = animIn, animOut = animOut, align = 0,
    )
}

/** Jenis layer yang boleh ada di dalam grafis dan file .opg. */
val GraphicParts = setOf(
    LayerType.Text, LayerType.Image, LayerType.Shape, LayerType.Clock, LayerType.LiveBadge, LayerType.LowerThird, LayerType.QrCode, LayerType.Ticker,
)

/** Jadikan beberapa layer satu grafis. [box] = kotak (kiri, atas, kanan, bawah; pecahan frame) yang ditempatinya. */
fun grouped(name: String, layers: List<OverlayLayer>, box: FloatArray): OverlayLayer {
    val (l, t, r, b) = box
    val cx = (l + r) / 2
    val cy = (t + b) / 2
    return OverlayLayer(
        type = LayerType.Graphic, name = name, x = cx, y = cy, w = (r - l).coerceIn(0.02f, 1f), h = (b - t).coerceIn(0.02f, 1f),
        parts = layers.map { it.copy(x = it.x - cx + 0.5f, y = it.y - cy + 0.5f) },
    )
}
