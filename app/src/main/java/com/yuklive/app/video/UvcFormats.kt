package com.yuklive.app.video

import kotlin.math.abs
import kotlin.math.min

data class UvcFormat(val width: Int, val height: Int, val fps: Int, val mjpeg: Boolean) {
    val label: String get() = "${width}×$height · ${if (mjpeg) "MJPEG" else "YUY2"} · ${fps}fps"

    /** Penanda untuk disimpan. */
    val key: String get() = "${width}x$height|$fps|$mjpeg"
}

/**
 * Fps yang ditawarkan untuk satu resolusi: 24 sampai 60. Yang lebih rendah hanya membuat gambar patah-patah, dan yang
 * lebih tinggi hanya menambah beban karena siarannya paling cepat 60. Kalau tidak ada, dipakai yang tertinggi.
 */
fun usefulFps(all: List<Int>): List<Int> =
    all.filter { it in 23..60 }.distinct().sortedDescending().ifEmpty { listOf(all.maxOrNull()?.coerceAtLeast(1) ?: 1) }

/** Pilihan resolusi capture card. */
enum class UvcSize(val label: String, val width: Int, val height: Int) {
    P480("480p", 0, 480), P720("720p", 1280, 720), P1080("1080p", 1920, 1080), P1440("1440p", 2560, 1440),
    Uhd("4K UHD", 3840, 2160), Dci("4K DCI", 4096, 2160);

    /** Lebar 480p berbeda-beda (640, 720, 854), jadi hanya tingginya yang dilihat. */
    fun fits(f: UvcFormat) = f.height == height && (width == 0 || f.width == width)

    companion object {
        fun of(f: UvcFormat?): UvcSize? = f?.let { entries.firstOrNull { s -> s.fits(it) } }
    }
}

/** Pilihan fps. Yang tercatat 59 atau 29 sebenarnya 59,94 dan 29,97. */
val UvcRates = listOf(24, 25, 30, 50, 60)

/** Angka fps yang ditampilkan untuk [fps]. */
fun uvcRate(fps: Int): Int = when (fps) {
    23 -> 24
    29 -> 30
    59 -> 60
    else -> fps
}

/** Fps yang ditawarkan capture card untuk [size]. */
fun uvcRates(formats: List<UvcFormat>, size: UvcSize, mjpeg: Boolean? = null): Set<Int> =
    formats.filter { size.fits(it) && (mjpeg == null || it.mjpeg == mjpeg) }.map { uvcRate(it.fps) }.toSet()

/** Pilihan fps di layar. Yang di bawah 24 hanya ditampilkan untuk YUY2, yang di resolusi besar memang tidak bisa lebih cepat. */
fun uvcRateChoices(formats: List<UvcFormat>, size: UvcSize, mjpeg: Boolean): List<Int> {
    val offered = uvcRates(formats, size, mjpeg)
    return if (mjpeg && offered.any { it in UvcRates }) UvcRates else (UvcRates + offered).distinct().sorted()
}

/**
 * Format untuk [size] dengan fps [rate], atau fps terdekat yang ditawarkan. Kompresinya mengikuti [mjpeg] kalau ada
 * untuk ukuran itu.
 */
fun findUvcFormat(formats: List<UvcFormat>, size: UvcSize, rate: Int, mjpeg: Boolean = true): UvcFormat? = formats
    .filter { size.fits(it) }
    .minWithOrNull(compareBy({ it.mjpeg != mjpeg }, { abs(uvcRate(it.fps) - rate) }, { -it.width }, { -it.fps }))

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
 */
fun uvcPlan(formats: List<UvcFormat>, first: UvcTry): List<UvcTry> {
    val fix = first.fix
    fun best(mjpeg: Boolean, side: Int) = formats.filter { it.mjpeg == mjpeg && min(it.width, it.height) <= side && it.fps >= 10 }
        // Dari yang cukup kecil: yang terbesar, lalu yang fps-nya paling dekat dengan 30.
        .minWithOrNull(compareByDescending<UvcFormat> { it.width * it.height }.thenBy { abs(it.fps - 30) })
    return buildList {
        add(first)
        // Hanya berpengaruh di gambar tanpa kompresi.
        if (!first.format.mjpeg) add(UvcTry(first.format, !fix))
        best(true, 720)?.let { add(UvcTry(it, fix)) }
        best(true, 480)?.let { add(UvcTry(it, fix)) }
        best(false, 480)?.let {
            add(UvcTry(it, fix))
            add(UvcTry(it, !fix))
        }
        // Tidak ada yang kecil sama sekali.
        formats.minByOrNull { it.width.toLong() * it.height * it.fps * if (it.mjpeg) 1 else 8 }?.let { add(UvcTry(it, fix)) }
    }.distinct()
}
