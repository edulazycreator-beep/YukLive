package com.yuklive.app.stream.gl

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Posisi di antara [a] dan [b]; yang tidak bisa dicampur (putar, cermin) mengikuti tujuan. */
internal fun mix(a: VideoPlacement, b: VideoPlacement, t: Float): VideoPlacement = b.copy(
    left = lerp(a.left, b.left, t), top = lerp(a.top, b.top, t),
    right = lerp(a.right, b.right, t), bottom = lerp(a.bottom, b.bottom, t),
    cropL = lerp(a.cropL, b.cropL, t), cropT = lerp(a.cropT, b.cropT, t),
    cropR = lerp(a.cropR, b.cropR, t), cropB = lerp(a.cropB, b.cropB, t),
    alpha = lerp(a.alpha, b.alpha, t),
    brightness = lerp(a.brightness, b.brightness, t),
    contrast = lerp(a.contrast, b.contrast, t),
    saturation = lerp(a.saturation, b.saturation, t),
    borderWidth = lerp(a.borderWidth, b.borderWidth, t),
    corner = lerp(a.corner, b.corner, t),
)

/** Mulai dan berakhir pelan. */
internal fun ease(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

/**
 * Susunan di tengah transisi bergerak ([t] 0..1). Input yang ada di kedua scene bergeser ke posisi
 * barunya, yang baru muncul perlahan, dan yang hilang memudar di lapisan paling atas.
 */
internal fun <T> blendScenes(
    from: List<T>, to: List<T>, t: Float, key: (T) -> String, placement: (T) -> VideoPlacement, with: (T, VideoPlacement) -> T,
): List<T> {
    // Input yang tampil di beberapa kotak dipasangkan menurut urutannya.
    fun keyed(list: List<T>): List<Pair<String, T>> {
        val count = HashMap<String, Int>()
        return list.map { item ->
            val n = count.merge(key(item), 1, Int::plus)
            "${key(item)}#$n" to item
        }
    }
    val before = keyed(from).toMap()
    val after = keyed(to)
    val e = ease(t)
    val moving = after.map { (k, item) ->
        val target = placement(item)
        val old = before[k]
        if (old != null) with(item, mix(placement(old), target, e))
        else with(item, target.copy(alpha = target.alpha * (e * 2).coerceAtMost(1f)))
    }
    val names = after.map { it.first }.toSet()
    val leaving = keyed(from).filter { it.first !in names }.map { (_, item) ->
        placement(item).let { p -> with(item, p.copy(alpha = p.alpha * (1 - e))) }
    }
    return moving + leaving
}
