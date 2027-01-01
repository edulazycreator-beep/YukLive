package com.wartamimi.opgdesigner.core

import java.util.UUID
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Satu rancangan. Posisi [layers] = pecahan frame 16:9, urut dari yang paling bawah. Sisanya berlaku untuk grafis utuhnya. */
data class Design(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val layers: List<OverlayLayer> = emptyList(),
    val animIn: LayerAnim = LayerAnim.Fade,
    val animOut: LayerAnim = LayerAnim.Fade,
    val tiltX: Float = 0f,
    val tiltY: Float = 0f,
    val motion: LayerMotion = LayerMotion.None,
    val opacity: Float = 1f,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun layer(id: String?): OverlayLayer? = if (id == null) null else layers.firstOrNull { it.id == id }

    fun edit(id: String, change: (OverlayLayer) -> OverlayLayer): Design = copy(layers = layers.map { if (it.id == id) change(it) else it })

    /** Pindahkan bagian [id] ke urutan [to] (0 = paling bawah). */
    fun move(id: String, to: Int): Design {
        val from = layers.indexOfFirst { it.id == id }
        if (from < 0) return this
        val list = layers.toMutableList()
        val item = list.removeAt(from)
        list.add(to.coerceIn(0, list.size), item)
        return copy(layers = list)
    }

    /**
     * Jadi satu grafis seperti yang disimpan di .opg. [box] = area isinya, dari Renderer.boxOf; (0,5 ; 0,5) di dalamnya =
     * tengah kotak itu. Bagian yang disembunyikan tidak ikut.
     */
    fun packed(box: FloatArray): OverlayLayer {
        val (l, t, r, b) = box
        val cx = (l + r) / 2
        val cy = (t + b) / 2
        return OverlayLayer(
            id = id, type = LayerType.Graphic, name = name, x = cx, y = cy, w = r - l, h = b - t, opacity = opacity,
            animIn = animIn, animOut = animOut, tiltX = tiltX, tiltY = tiltY, motion = motion,
            parts = layers.filter { it.visible }.map { it.copy(x = it.x - cx + 0.5f, y = it.y - cy + 0.5f) },
        )
    }

    /** Untuk kanvas editor: selayar penuh, tanpa kemiringan grafisnya, supaya kotak pilihannya pas. */
    fun flat(): OverlayLayer = OverlayLayer(id = id, type = LayerType.Graphic, name = name, opacity = opacity, parts = layers)

    companion object {
        const val MAX_LAYERS = 80
        const val MAX_NAME = 32

        /** Urai satu grafis menjadi rancangan. Skala dan putaran grafisnya diteruskan ke tiap bagian. */
        fun from(g: OverlayLayer, name: String): Design {
            val a = Math.toRadians(g.rotation.toDouble())
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            return Design(
                name = name.take(MAX_NAME), animIn = g.animIn, animOut = g.animOut, tiltX = g.tiltX, tiltY = g.tiltY, motion = g.motion, opacity = g.opacity,
                layers = g.parts.filter { it.type != LayerType.Graphic }.map { p ->
                    val px = (p.x - 0.5f) * g.scale * 16f
                    val py = (p.y - 0.5f) * g.scale * 9f
                    p.baked(g.scale).copy(x = g.x + (px * c - py * s) / 16f, y = g.y + (px * s + py * c) / 9f, rotation = turn(p.rotation + g.rotation)).tidy()
                },
            )
        }
    }
}

/** Derajat di antara -180 dan 180. */
fun turn(deg: Float): Float {
    var d = deg % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

/** Pindahkan skala (milik layer dan [outer]) ke ukuran aslinya, supaya yang tampil di properti adalah ukuran sebenarnya. */
fun OverlayLayer.baked(outer: Float = 1f): OverlayLayer {
    val k = scale * outer
    return when {
        type == LayerType.Shape -> copy(w = w * k, h = h * k, borderWidth = borderWidth * k, depth = depth * k, scale = 1f)
        type.isWords -> copy(textSize = textSize * k, w = if (w < 1f) min(w * k, 0.999f) else 1f, depth = depth * k, scale = 1f)
        else -> copy(scale = k, borderWidth = borderWidth * outer)
    }
}

/** Teks berjalan selebar grafisnya, jadi selalu di tengah. */
fun OverlayLayer.tidy(): OverlayLayer = if (type == LayerType.Ticker) copy(x = 0.5f, rotation = 0f) else this

/**
 * Kotak grafis yang aman untuk OPhoneLive. Di sana grafis yang lebih lebar dari 94% frame dikecilkan supaya muat di layar
 * tegak, kecuali yang selebar penuh; jadi yang selebar itu dijadikan penuh.
 */
fun tidyBox(l: Float, t: Float, r: Float, b: Float): FloatArray {
    var left = l.coerceIn(0f, 0.98f)
    var right = r.coerceIn(left + 0.02f, 1f)
    val top = t.coerceIn(0f, 0.98f)
    val bottom = max(top + 0.02f, min(b, 1f)).coerceAtMost(1f)
    if (right - left > 0.935f) {
        left = 0f
        right = 1f
    }
    return floatArrayOf(left, top, right, bottom)
}

/** Riwayat Undo / Redo. Perubahan beruntun pada hal yang sama ([key]) dihitung satu langkah. */
class EditHistory(private val limit: Int = 60, private val groupMs: Long = 900) {
    private val undo = ArrayDeque<Design>()
    private val redo = ArrayDeque<Design>()
    private var lastAt = Long.MIN_VALUE / 2
    private var lastKey: Any? = null

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()

    fun record(before: Design, key: Any?, now: Long) {
        if (key == null || key != lastKey || now - lastAt > groupMs) {
            undo.addLast(before)
            if (undo.size > limit) undo.removeFirst()
        }
        lastKey = key
        lastAt = now
        redo.clear()
    }

    fun undo(current: Design): Design? {
        val to = undo.removeLastOrNull() ?: return null
        redo.addLast(current)
        lastKey = null
        return to
    }

    fun redo(current: Design): Design? {
        val to = redo.removeLastOrNull() ?: return null
        undo.addLast(current)
        lastKey = null
        return to
    }

    fun clear() {
        undo.clear()
        redo.clear()
        lastKey = null
    }
}
