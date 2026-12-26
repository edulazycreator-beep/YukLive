package com.yuklive.app.stream.gl

import com.yuklive.app.stream.vision.CropWindow
import com.yuklive.app.stream.vision.FaceTracker

/** Latar input: apa adanya, dihapus (tembus ke layer di bawahnya), atau diburamkan. */
enum class Cutout { Off, Remove, Blur }

/**
 * Bagian kotak yang keluar dari layar diubah menjadi potongan gambar, tampilannya tetap sama. Dengan
 * begitu gambar yang lebih besar dari layar (mis. 16:9 di output 9:16) punya ruang untuk digeser.
 */
internal fun VideoPlacement.clipped(): VideoPlacement {
    val w = right - left
    val h = bottom - top
    if (rotation % 360 != 0 || w <= 0f || h <= 0f || right <= 0f || left >= 1f || bottom <= 0f || top >= 1f) return this
    val visW = 1f - cropL - cropR
    val visH = 1f - cropT - cropB
    val a = maxOf(0f, -left) / w * visW
    val b = maxOf(0f, right - 1f) / w * visW
    return copy(
        left = maxOf(0f, left), right = minOf(1f, right), top = maxOf(0f, top), bottom = minOf(1f, bottom),
        cropL = cropL + if (mirror) b else a, cropR = cropR + if (mirror) a else b,
        cropT = cropT + maxOf(0f, -top) / h * visH, cropB = cropB + maxOf(0f, bottom - 1f) / h * visH,
    )
}

/** Geser potongan gambar ke wajah; ukuran potongannya tetap, jadi gambar tidak pernah gepeng. */
internal fun VideoPlacement.following(faces: FaceTracker): VideoPlacement {
    val p = clipped()
    val c = faces.window(CropWindow(p.cropL, p.cropT, p.cropR, p.cropB))
    return p.copy(cropL = c.l, cropT = c.t, cropR = c.r, cropB = c.b)
}
