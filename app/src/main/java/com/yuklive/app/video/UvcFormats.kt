package com.yuklive.app.video

import kotlin.math.abs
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

/** Satu cara membuka capture card. @param fix hitung ulang kebutuhan bandwidth USB, karena sebagian capture card melaporkannya salah. */
data class UvcTry(val format: UvcFormat, val fix: Boolean) {
    /** Penanda untuk disimpan. */
    val key: String get() = "${format.key}|$fix"
}

/**
 * Urutan percobaan kalau gambarnya tidak muncul. Dimulai dari [first], lalu makin ringan: HP yang jalur USB-nya
 * sempit sering menolak 1080p tanpa pesan apa pun, tapi bisa menerima 720p.
 * @param fixes true = perhitungan bandwidth-nya boleh diganti-ganti, false = pengguna sudah menentukannya.
 */
fun uvcPlan(formats: List<UvcFormat>, first: UvcTry, fixes: Boolean): List<UvcTry> {
    val fix = first.fix
    fun best(mjpeg: Boolean, side: Int) = formats.filter { it.mjpeg == mjpeg && min(it.width, it.height) <= side && it.fps >= 10 }
        // Dari yang cukup kecil: yang terbesar, lalu yang fps-nya paling dekat dengan 30.
        .minWithOrNull(compareByDescending<UvcFormat> { it.width * it.height }.thenBy { abs(it.fps - 30) })
    return buildList {
        add(first)
        // Hanya berpengaruh di gambar tanpa kompresi.
        if (!first.format.mjpeg && fixes) add(UvcTry(first.format, !fix))
        best(true, 720)?.let { add(UvcTry(it, fix)) }
        best(true, 480)?.let { add(UvcTry(it, fix)) }
        best(false, 480)?.let {
            add(UvcTry(it, fix))
            if (fixes) add(UvcTry(it, !fix))
        }
        // Tidak ada yang kecil sama sekali.
        formats.minByOrNull { it.width.toLong() * it.height * it.fps * if (it.mjpeg) 1 else 8 }?.let { add(UvcTry(it, fix)) }
    }.distinct()
}
