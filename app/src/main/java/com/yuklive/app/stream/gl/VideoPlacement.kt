package com.yuklive.app.stream.gl

import android.opengl.GLES20

/**
 * Posisi satu source video di frame. Koordinat UI (0,0 = kiri atas, 1,1 = kanan bawah).
 * crop = potongan tepi sumber (kiri, atas, kanan, bawah). rotation = 0/90/180/270.
 */
data class VideoPlacement(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
    val cropL: Float = 0f,
    val cropT: Float = 0f,
    val cropR: Float = 0f,
    val cropB: Float = 0f,
    val rotation: Int = 0,
    val alpha: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val mirror: Boolean = false,
    val chromaKey: Boolean = false,
    /** Warna kunci (RGB 0..1). */
    val keyR: Float = 0f,
    val keyG: Float = 1f,
    val keyB: Float = 0f,
    val keySimilarity: Float = 0.35f,
    val keySmooth: Float = 0.08f,
    /** Bingkai: tebal = pecahan tinggi frame, sudut = pecahan sisi terpendek. */
    val borderWidth: Float = 0f,
    val borderColor: Int = 0,
    val corner: Float = 0f,
)

/** Isi uniform bingkai untuk frame berukuran [w] x [h] piksel. Dipakai Program, Preview, dan multiview. */
internal inline fun VideoPlacement.frameUniforms(w: Int, h: Int, u: (String) -> Int) {
    val bw = (right - left) * w
    val bh = (bottom - top) * h
    GLES20.glUniform2f(u("uBox"), bw, bh)
    GLES20.glUniform1f(u("uRadius"), corner.coerceIn(0f, 0.5f) * minOf(bw, bh))
    GLES20.glUniform1f(u("uBorder"), if (borderWidth > 0f) maxOf(1f, borderWidth * h) else 0f)
    GLES20.glUniform3f(
        u("uBorderColor"), android.graphics.Color.red(borderColor) / 255f,
        android.graphics.Color.green(borderColor) / 255f, android.graphics.Color.blue(borderColor) / 255f,
    )
}
