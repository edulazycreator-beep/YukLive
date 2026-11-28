package com.yuklive.app.stream.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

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
    /** Area yang tidak boleh ditimpa (source di atasnya yang sudah tergambar lebih dulu). */
    val masks: List<FloatArray> = emptyList(),
)

private const val VERTEX = """
attribute vec4 aPosition;
attribute vec4 aTextureCoord;
varying vec2 vTextureCoord;
void main() {
  gl_Position = aPosition;
  vTextureCoord = aTextureCoord.xy;
}
"""

private fun fragment(external: Boolean, backgroundBlack: Boolean) = """
${if (external) "#extension GL_OES_EGL_image_external : require" else ""}
precision mediump float;
uniform sampler2D uSampler;
${if (external) "uniform samplerExternalOES uObject;" else ""}
uniform vec4 uRect;
uniform vec4 uCrop;
uniform vec4 uMask0;
uniform vec4 uMask1;
uniform vec4 uMask2;
uniform float uMaskCount;
uniform mat4 uTexMatrix;
uniform float uAlpha;
uniform float uRot;
uniform float uReady;
varying vec2 vTextureCoord;

bool inside(vec4 r, vec2 p) { return p.x >= r.x && p.x <= r.z && p.y >= r.y && p.y <= r.w; }

void main() {
  vec2 p = vTextureCoord;
  vec4 base = ${if (backgroundBlack) "vec4(0.0, 0.0, 0.0, 1.0)" else "texture2D(uSampler, p)"};
  if (uReady < 0.5 || !inside(uRect, p)) { gl_FragColor = base; return; }
  if ((uMaskCount > 0.5 && inside(uMask0, p)) || (uMaskCount > 1.5 && inside(uMask1, p)) ||
      (uMaskCount > 2.5 && inside(uMask2, p))) { gl_FragColor = texture2D(uSampler, p); return; }
  vec2 uv = (p - uRect.xy) / (uRect.zw - uRect.xy);
  if (uRot > 0.5 && uRot < 1.5) uv = vec2(uv.y, 1.0 - uv.x);
  else if (uRot > 1.5 && uRot < 2.5) uv = vec2(1.0 - uv.x, 1.0 - uv.y);
  else if (uRot > 2.5) uv = vec2(1.0 - uv.y, uv.x);
  uv = vec2(mix(uCrop.x, 1.0 - uCrop.z, uv.x), mix(uCrop.w, 1.0 - uCrop.y, uv.y));
  vec2 tc = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;
  vec4 c = ${if (external) "texture2D(uObject, tc)" else "texture2D(uSampler, tc)"};
  gl_FragColor = mix(base, c, uAlpha);
}
"""

/**
 * Filter dasar: menggambar source video ke kotak bebas (posisi, ukuran, crop, putar).
 * - [external] = true: punya SurfaceTexture sendiri (capture card, Wi-Fi, file, color bar).
 * - [external] = false: mengambil gambar dari tahap sebelumnya (kamera HP = sumber utama pipeline),
 *   lalu sisanya diisi hitam.
 */
open class VideoLayoutFilter(
    private val external: Boolean,
    /** Dipanggil di main thread tiap SurfaceTexture baru dibuat (pipeline GL dibuat ulang). */
    private val onSurfaceReady: ((SurfaceTexture) -> Unit)? = null,
) : BaseFilterRender() {

    @Volatile var placement = VideoPlacement()

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(QUAD.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(QUAD).position(0) }
    private var program = -1
    private var aPosition = -1
    private var aTexCoord = -1
    private val uniforms = HashMap<String, Int>()
    private val texId = intArrayOf(-1)
    private var surfaceTexture: SurfaceTexture? = null
    @Volatile private var hasFrame = false
    private val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    override fun initGlFilter(context: Context) {
        program = GlUtil.createProgram(VERTEX, fragment(external, backgroundBlack = !external))
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(program, "aTextureCoord")
        listOf("uSampler", "uObject", "uRect", "uCrop", "uMask0", "uMask1", "uMask2", "uMaskCount",
            "uTexMatrix", "uAlpha", "uRot", "uReady").forEach { uniforms[it] = GLES20.glGetUniformLocation(program, it) }
        if (external) {
            GlUtil.createExternalTextures(1, texId, 0)
            val st = SurfaceTexture(texId[0])
            st.setOnFrameAvailableListener { hasFrame = true }
            surfaceTexture = st
            hasFrame = false
            onSurfaceReady?.let { cb -> Handler(Looper.getMainLooper()).post { cb(st) } }
        } else {
            hasFrame = true
        }
    }

    override fun drawFilter() {
        val p = placement
        if (external) {
            surfaceTexture?.let { st ->
                runCatching {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                }
            }
        }
        GLES20.glUseProgram(program)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 20, quad)
        GLES20.glEnableVertexAttribArray(aPosition)
        quad.position(3)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 20, quad)
        GLES20.glEnableVertexAttribArray(aTexCoord)

        // Koordinat GL: y ke atas.
        GLES20.glUniform4f(u("uRect"), p.left, 1f - p.bottom, p.right, 1f - p.top)
        GLES20.glUniform4f(u("uCrop"), p.cropL, p.cropT, p.cropR, p.cropB)
        val masks = p.masks.take(3)
        masks.forEachIndexed { i, m -> GLES20.glUniform4f(u("uMask$i"), m[0], 1f - m[3], m[2], 1f - m[1]) }
        GLES20.glUniform1f(u("uMaskCount"), masks.size.toFloat())
        GLES20.glUniformMatrix4fv(u("uTexMatrix"), 1, false, if (external) texMatrix else IDENTITY, 0)
        GLES20.glUniform1f(u("uAlpha"), p.alpha)
        GLES20.glUniform1f(u("uRot"), ((p.rotation / 90) % 4).toFloat())
        GLES20.glUniform1f(u("uReady"), if (hasFrame) 1f else 0f)

        GLES20.glUniform1i(u("uSampler"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId)
        if (external) {
            GLES20.glUniform1i(u("uObject"), 1)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId[0])
        }
    }

    private fun u(name: String) = uniforms[name] ?: -1

    override fun disableResources() {
        GlUtil.disableResources(aTexCoord, aPosition)
    }

    override fun release() {
        GLES20.glDeleteProgram(program)
        surfaceTexture?.release()
        surfaceTexture = null
        if (texId[0] != -1) GLES20.glDeleteTextures(1, texId, 0)
        texId[0] = -1
        hasFrame = false
    }

    private companion object {
        val QUAD = floatArrayOf(
            -1f, -1f, 0f, 0f, 0f,
            1f, -1f, 0f, 1f, 0f,
            -1f, 1f, 0f, 0f, 1f,
            1f, 1f, 0f, 1f, 1f,
        )
        val IDENTITY = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    }
}
