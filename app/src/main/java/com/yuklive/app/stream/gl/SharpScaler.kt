package com.yuklive.app.stream.gl

import android.opengl.GLES20
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mengecilkan satu tekstur ke ukuran panel dengan empat titik ambil per piksel. Khusus thread GL. */
internal class SharpScaler {
    private var program = 0
    private val target = GlTarget()
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))

    val texture: Int get() = target.texture

    /** Konteks GL baru: id lama tidak berlaku. */
    fun reset() {
        program = 0
        target.forget()
    }

    /** @return false = gagal; pakai gambar aslinya. */
    fun draw(source: Int, width: Int, height: Int): Boolean {
        val ok = runCatching {
            if (program == 0) program = GlUtil.createProgram(VERTEX, FRAGMENT)
            target.bind(width, height)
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
        return clearGlErrors() && ok
    }

    fun release() {
        target.release()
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
