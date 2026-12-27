package com.yuklive.app.stream.gl

import android.opengl.GLES20
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mengecilkan satu tekstur ke ukuran panel dengan empat titik ambil per piksel. Khusus thread GL. */
internal class SharpScaler {
    private var program = 0
    private var fbo = 0
    private var tex = 0
    private var w = 0
    private var h = 0
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))

    val texture: Int get() = tex

    /** Konteks GL baru: id lama tidak berlaku. */
    fun reset() {
        program = 0
        fbo = 0
        tex = 0
        w = 0
        h = 0
    }

    /** @return false = gagal; pakai gambar aslinya. */
    fun draw(source: Int, width: Int, height: Int): Boolean {
        val ok = runCatching {
            if (program == 0) program = GlUtil.createProgram(VERTEX, FRAGMENT)
            if (w != width || h != height) resize(width, height)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(program)
            quad.position(0)
            val pos = GLES20.glGetAttribLocation(program, "aPosition")
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 8, quad)
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uSoft"), 0.25f / width, 0.25f / height)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uSource"), 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(pos)
        }.isSuccess
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        // Pustaka melempar error kalau masih ada sisa galat GL.
        var clean = true
        repeat(8) { if (GLES20.glGetError() != GLES20.GL_NO_ERROR) clean = false }
        return ok && clean
    }

    private fun resize(width: Int, height: Int) {
        free()
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        tex = id[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glGenFramebuffers(1, id, 0)
        fbo = id[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
        w = width
        h = height
    }

    private fun free() {
        if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        fbo = 0
        tex = 0
        w = 0
        h = 0
    }

    fun release() {
        free()
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
    }

    private companion object {
        const val VERTEX = """
attribute vec2 aPosition;
varying vec2 vUv;
void main() { gl_Position = vec4(aPosition, 0.0, 1.0); vUv = aPosition * 0.5 + 0.5; }
"""
        const val FRAGMENT = """
precision highp float;
uniform sampler2D uSource;
uniform vec2 uSoft;
varying vec2 vUv;
void main() {
  gl_FragColor = 0.25 * (texture2D(uSource, vUv + uSoft) + texture2D(uSource, vUv - uSoft)
    + texture2D(uSource, vUv + vec2(uSoft.x, -uSoft.y)) + texture2D(uSource, vUv + vec2(-uSoft.x, uSoft.y)));
}
"""
    }
}
