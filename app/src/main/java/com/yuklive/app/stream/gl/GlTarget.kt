package com.yuklive.app.stream.gl

import android.opengl.GLES20

/**
 * Tekstur yang bisa digambari. Tanpa penyangga kedalaman seperti bawaan pustaka: semua gambarnya datar, jadi
 * penyangga itu hanya menghabiskan memori. Khusus thread GL.
 */
internal class GlTarget {
    private val fbo = IntArray(1)
    private val tex = IntArray(1)
    private var w = 0
    private var h = 0

    /** 0 = belum pernah digambari. */
    val texture: Int get() = tex[0]

    /** Buat kalau belum ada, tanpa menggambar apa pun. */
    fun ensure(width: Int, height: Int) {
        if (tex[0] != 0 && w == width && h == height) return
        create(width, height)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    /** Jadikan tujuan gambar berikutnya, seukuran [width] x [height]. */
    fun bind(width: Int, height: Int) {
        if (tex[0] == 0 || w != width || h != height) create(width, height)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glViewport(0, 0, width, height)
    }

    private fun create(width: Int, height: Int) {
        release()
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        smoothTexture()
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glGenFramebuffers(1, fbo, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        w = width
        h = height
    }

    /** Hapus dari konteks yang sedang aktif. */
    fun release() {
        if (fbo[0] != 0) GLES20.glDeleteFramebuffers(1, fbo, 0)
        if (tex[0] != 0) GLES20.glDeleteTextures(1, tex, 0)
        forget()
    }

    /** Konteks lamanya sudah hilang: id-nya tidak berlaku lagi. */
    fun forget() {
        fbo[0] = 0
        tex[0] = 0
        w = 0
        h = 0
    }
}

/** Tekstur 2D yang sedang terikat: dihaluskan saat diubah ukurannya, tanpa mengulang di tepi. */
internal fun smoothTexture() {
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
}

/** Pustaka siaran melempar error kalau menemukan sisa galat GL milik gambar kita. @return true = tidak ada galat. */
internal fun clearGlErrors(): Boolean {
    var clean = true
    repeat(8) {
        if (GLES20.glGetError() == GLES20.GL_NO_ERROR) return clean
        clean = false
    }
    return clean
}
