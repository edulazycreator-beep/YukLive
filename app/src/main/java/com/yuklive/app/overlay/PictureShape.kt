package com.yuklive.app.overlay

import com.yuklive.app.core.settings.SourceKind
import kotlin.math.abs

/** Kamera HP dan layar HP selalu sebentuk frame siaran. Isi playlist bermacam-macam, jadi kotaknya mengikuti frame. */
private val SourceKind.followsFrame: Boolean get() = this == SourceKind.Camera || this == SourceKind.Screen || this == SourceKind.Playlist

/** Bentuk gambar input ini sebelum dipotong (lebar : tinggi). [frame] = bentuk frame siaran. */
fun OverlayLayer.pictureRatio(frame: Float): Float = when {
    videoSource.followsFrame -> frame
    mediaRatio > 0f -> mediaRatio
    else -> 16f / 9f
}

/** Ukuran terbesar yang muat di frame tanpa gepeng, di tengah. Warna polos dan color bar memenuhi frame. */
fun OverlayLayer.fittedTo(frame: Float, picture: Float = pictureRatio(frame)): OverlayLayer {
    if (videoSource.isPattern) return copy(x = 0.5f, y = 0.5f, w = 1f, h = 1f)
    val seen = picture * (1 - cropL - cropR) / (1 - cropT - cropB).coerceAtLeast(0.05f)
    val (w, h) = if (seen >= frame) 1f to frame / seen else seen / frame to 1f
    return copy(x = 0.5f, y = 0.5f, w = w, h = h)
}

/** Isi kotaknya diganti gambar lain: lebarnya tetap, tingginya mengikuti bentuk gambar yang baru. */
fun OverlayLayer.reboxedFor(frame: Float): OverlayLayer = copy(cropL = 0f, cropT = 0f, cropR = 0f, cropB = 0f, h = w * frame / pictureRatio(frame)).shrunk()

/** Frame siaran berganti bentuk (landscape ke portrait atau sebaliknya): kotaknya ikut, supaya gambarnya tidak gepeng. */
fun OverlayLayer.reshaped(from: Float, to: Float): OverlayLayer {
    if (type != LayerType.Video || videoSource.isPattern || videoSource.followsFrame) return this
    val l = copy(h = h * to / from).shrunk()
    // Kotak yang tadinya utuh di dalam frame tidak boleh jadi keluar.
    fun inside(center: Float, size: Float, was: Float) =
        if (center - was / 2 >= -EPS && center + was / 2 <= 1 + EPS && size <= 1f) center.coerceIn(size / 2, 1 - size / 2) else center
    return l.copy(x = inside(x, l.w, w), y = inside(y, l.h, h))
}

private fun OverlayLayer.shrunk() = if (h > 1f) copy(w = w / h, h = 1f) else this

/** Memenuhi frame persis seperti saat baru ditambahkan di versi lama. */
internal val OverlayLayer.isUntouchedFull: Boolean
    get() = type == LayerType.Video && !videoSource.isPattern && !videoSource.followsFrame && rotation == 0f &&
        w > 0.995f && h > 0.995f && cropL + cropT + cropR + cropB < EPS

/**
 * Letak gambar berbentuk [picture] di kotak layer ini: seluruhnya terlihat di tengah, atau memenuhi kotak dengan
 * tepi terpotong kalau [OverlayLayer.fill]. Dipakai playlist, yang bentuk isinya berganti-ganti.
 */
fun OverlayLayer.holding(picture: Float, frame: Float): OverlayLayer {
    val quarter = Math.round(rotation / 90f) % 2 != 0
    val box = (w * frame / h.coerceAtLeast(0.01f)).let { if (quarter) 1f / it else it }
    if (abs(box / picture - 1f) < EPS) return this
    if (fill) {
        val (cx, cy) = cropToFill(picture, box)
        return copy(cropL = cx, cropR = cx, cropT = cy, cropB = cy)
    }
    val keep = if (picture > box) box / picture else picture / box
    // Sisi yang menyusut: tinggi kalau gambarnya lebih lebar dari kotaknya (terbalik kalau diputar 90 derajat).
    return if ((picture > box) != quarter) copy(h = h * keep) else copy(w = w * keep)
}

private const val EPS = 0.01f
