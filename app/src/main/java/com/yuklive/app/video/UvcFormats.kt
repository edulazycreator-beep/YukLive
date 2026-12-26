package com.yuklive.app.video

import kotlin.math.min

data class UvcFormat(val width: Int, val height: Int, val fps: Int, val mjpeg: Boolean) {
    val label: String get() = "${width}×$height · ${if (mjpeg) "MJPEG" else "YUYV"} · ${fps}fps"

    /** Penanda untuk disimpan. */
    val key: String get() = "${width}x$height|$fps|$mjpeg"
}

/**
 * Fps yang ditawarkan untuk satu resolusi: yang tertinggi, dan 30 (atau 29,97) kalau ada. Capture card sering
 * menawarkan belasan fps, dan yang rendah hanya membuat gambar patah-patah.
 */
fun usefulFps(all: List<Int>): List<Int> {
    val top = all.maxOrNull()?.coerceAtLeast(1) ?: return listOf(1)
    return listOfNotNull(top, all.filter { it in 29..30 && it < top }.maxOrNull())
}

/**
 * Format paling ringan yang masih cukup untuk siaran: fps-nya mencukupi, resolusinya tidak lebih besar
 * dari siaran, dan MJPEG didahulukan. Mengambil lebih dari itu hanya menambah beban HP dan jeda.
 */
fun pickUvcFormat(formats: List<UvcFormat>, shortSide: Int, fps: Int): UvcFormat? {
    val enough = formats.filter { it.fps >= min(fps, 24) }.ifEmpty { formats }
    val fits = enough.filter { min(it.width, it.height) <= shortSide }.ifEmpty { enough }
    return fits.sortedWith(
        compareByDescending<UvcFormat> { it.width * it.height }
            // 29,97 tercatat sebagai 29.
            .thenByDescending { it.fps >= fps - 1 }
            .thenBy { if (it.fps >= fps - 1) it.fps else -it.fps }
            .thenByDescending { it.mjpeg },
    ).firstOrNull()
}
