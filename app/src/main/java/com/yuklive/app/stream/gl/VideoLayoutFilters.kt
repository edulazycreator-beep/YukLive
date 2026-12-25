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
    /** Area yang tidak boleh ditimpa (source di atasnya yang sudah tergambar lebih dulu). */
    val masks: List<FloatArray> = emptyList(),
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

private const val VERTEX = """
attribute vec4 aPosition;
attribute vec4 aTextureCoord;
varying vec2 vTextureCoord;
void main() {
  gl_Position = aPosition;
  vTextureCoord = aTextureCoord.xy;
}
"""

private fun fragment(external: Boolean) = """
${if (external) "#extension GL_OES_EGL_image_external : require" else ""}
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uSampler;
${if (external) "uniform samplerExternalOES uObject;" else "uniform sampler2D uObject;"}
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
uniform float uBright;
uniform float uContrast;
uniform float uSat;
uniform float uMirror;
uniform float uKeyOn;
uniform vec3 uKeyColor;
uniform float uKeySim;
uniform float uKeySmooth;
uniform sampler2D uLut;
uniform float uLutSize;
uniform float uLutMix;
uniform vec2 uBox;
uniform float uRadius;
uniform float uBorder;
uniform vec3 uBorderColor;
varying vec2 vTextureCoord;

float boxDistance(vec2 uv) {
  vec2 q = abs((uv - 0.5) * uBox) - uBox * 0.5 + uRadius;
  return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - uRadius;
}

vec3 applyLut(vec3 c) {
  float n = uLutSize;
  float bz = c.b * (n - 1.0);
  float b0 = floor(bz);
  float b1 = min(b0 + 1.0, n - 1.0);
  float x = c.r * (n - 1.0) + 0.5;
  float y = (c.g * (n - 1.0) + 0.5) / n;
  vec3 a = texture2D(uLut, vec2((b0 * n + x) / (n * n), y)).rgb;
  vec3 b = texture2D(uLut, vec2((b1 * n + x) / (n * n), y)).rgb;
  return mix(a, b, bz - b0);
}

vec2 chromaUV(vec3 c) {
  return vec2(c.r * -0.169 + c.g * -0.331 + c.b * 0.5 + 0.5, c.r * 0.5 + c.g * -0.419 + c.b * -0.081 + 0.5);
}

bool inside(vec4 r, vec2 p) { return p.x >= r.x && p.x <= r.z && p.y >= r.y && p.y <= r.w; }

void main() {
  vec2 p = vTextureCoord;
  vec4 base = texture2D(uSampler, p);
  if (uReady < 0.5 || !inside(uRect, p)) { gl_FragColor = base; return; }
  if ((uMaskCount > 0.5 && inside(uMask0, p)) || (uMaskCount > 1.5 && inside(uMask1, p)) ||
      (uMaskCount > 2.5 && inside(uMask2, p))) { gl_FragColor = texture2D(uSampler, p); return; }
  vec2 uv = (p - uRect.xy) / (uRect.zw - uRect.xy);
  vec2 boxUv = uv;
  if (uRot > 0.5 && uRot < 1.5) uv = vec2(uv.y, 1.0 - uv.x);
  else if (uRot > 1.5 && uRot < 2.5) uv = vec2(1.0 - uv.x, 1.0 - uv.y);
  else if (uRot > 2.5) uv = vec2(1.0 - uv.y, uv.x);
  if (uMirror > 0.5) uv.x = 1.0 - uv.x;
  uv = vec2(mix(uCrop.x, 1.0 - uCrop.z, uv.x), mix(uCrop.w, 1.0 - uCrop.y, uv.y));
  vec2 tc = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;
  vec4 c = texture2D(uObject, tc);
  float a = uAlpha;
  if (uKeyOn > 0.5) {
    float d = distance(chromaUV(c.rgb), chromaUV(uKeyColor));
    a *= smoothstep(uKeySim * 0.5, uKeySim * 0.5 + uKeySmooth, d);
  }
  vec3 rgb = (c.rgb - 0.5) * uContrast + 0.5 + uBright;
  float gray = dot(rgb, vec3(0.299, 0.587, 0.114));
  rgb = clamp(mix(vec3(gray), rgb, uSat), 0.0, 1.0);
  if (uLutMix > 0.0) rgb = mix(rgb, applyLut(rgb), uLutMix);
  // Sudut membulat & bingkai: jarak ke tepi kotak dalam piksel (negatif = di dalam).
  if (uRadius > 0.0 || uBorder > 0.0) {
    float d = boxDistance(boxUv);
    float onBorder = uBorder > 0.0 ? clamp(d + uBorder + 0.5, 0.0, 1.0) : 0.0;
    rgb = mix(rgb, uBorderColor, onBorder);
    a = mix(a, uAlpha, onBorder);
    if (uRadius > 0.0) a *= clamp(0.5 - d, 0.0, 1.0);
  }
  gl_FragColor = vec4(mix(base.rgb, rgb, a), 1.0);
}
"""

/** Menyimpan tekstur kamera (keluaran sumber utama pipeline) untuk dipakai filter kamera di urutan mana pun. */
class CameraTexture {
    @Volatile var id: Int = -1
}

/**
 * Filter pertama: menyimpan tekstur kamera lalu mengosongkan frame jadi hitam,
 * supaya semua source (termasuk kamera) bisa ditumpuk bebas sesuai urutan.
 */
class CameraTapFilter(private val holder: CameraTexture) : BaseFilterRender() {
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 0f, 1f, -1f, 0f, -1f, 1f, 0f, 1f, 1f, 0f)).position(0) }
    private var program = -1
    private var aPosition = -1

    override fun initGlFilter(context: Context) {
        program = GlUtil.createProgram(
            "attribute vec4 aPosition; void main() { gl_Position = aPosition; }",
            "precision mediump float; void main() { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); }",
        )
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
    }

    override fun drawFilter() {
        holder.id = previousTexId
        GLES20.glUseProgram(program)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 12, quad)
        GLES20.glEnableVertexAttribArray(aPosition)
    }

    override fun disableResources() {
        GlUtil.disableResources(aPosition)
    }

    override fun release() {
        GLES20.glDeleteProgram(program)
    }
}

/**
 * Filter satu source video di kotak bebas (posisi, ukuran, crop, putar, filter warna, chroma key).
 * - [camera] == null: punya SurfaceTexture sendiri (capture card, Wi-Fi, file, color bar).
 * - [camera] != null: mengambil tekstur kamera HP yang disimpan [CameraTapFilter].
 */
open class VideoLayoutFilter(
    private val camera: CameraTexture? = null,
    /** Dipanggil di main thread tiap SurfaceTexture baru dibuat (pipeline GL dibuat ulang). */
    private val onSurfaceReady: ((SurfaceTexture) -> Unit)? = null,
) : BaseFilterRender() {
    private val external = camera == null

    @Volatile var placement = VideoPlacement()

    /** LUT warna (null = tanpa LUT) & kekuatannya 0..1. */
    @Volatile var lut: LutData? = null
    @Volatile var lutMix: Float = 1f
    private var lutTex = intArrayOf(-1)
    private var lutKey: String? = null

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
        program = GlUtil.createProgram(VERTEX, fragment(external))
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(program, "aTextureCoord")
        listOf("uSampler", "uObject", "uRect", "uCrop", "uMask0", "uMask1", "uMask2", "uMaskCount",
            "uTexMatrix", "uAlpha", "uRot", "uReady", "uBright", "uContrast", "uSat", "uMirror",
            "uKeyOn", "uKeyColor", "uKeySim", "uKeySmooth", "uLut", "uLutSize", "uLutMix",
            "uBox", "uRadius", "uBorder", "uBorderColor").forEach { uniforms[it] = GLES20.glGetUniformLocation(program, it) }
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
        GLES20.glUniform1f(u("uReady"), if (hasFrame && (external || camera!!.id != -1)) 1f else 0f)
        GLES20.glUniform1f(u("uBright"), p.brightness)
        GLES20.glUniform1f(u("uContrast"), p.contrast)
        GLES20.glUniform1f(u("uSat"), p.saturation)
        GLES20.glUniform1f(u("uMirror"), if (p.mirror) 1f else 0f)
        GLES20.glUniform1f(u("uKeyOn"), if (p.chromaKey) 1f else 0f)
        GLES20.glUniform3f(u("uKeyColor"), p.keyR, p.keyG, p.keyB)
        GLES20.glUniform1f(u("uKeySim"), p.keySimilarity)
        GLES20.glUniform1f(u("uKeySmooth"), p.keySmooth)
        p.frameUniforms(width, height) { u(it) }
        val l = lut
        if (l != null && l.key != lutKey) uploadLut(l)
        GLES20.glUniform1f(u("uLutMix"), if (l != null && lutTex[0] != -1) lutMix else 0f)
        GLES20.glUniform1f(u("uLutSize"), (l?.size ?: 2).toFloat())
        GLES20.glUniform1i(u("uLut"), 2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (lutTex[0] != -1) lutTex[0] else previousTexId)

        GLES20.glUniform1i(u("uSampler"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId)
        GLES20.glUniform1i(u("uObject"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        if (external) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId[0])
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, camera!!.id)
        }
    }

    private fun u(name: String) = uniforms[name] ?: -1

    // Dipakai PreviewComposer (thread GL yang sama, setelah drawFilter frame ini).
    val isExternal: Boolean get() = external
    fun sourceTextureId(): Int = if (external) texId[0] else camera!!.id
    fun ready(): Boolean = hasFrame && (external || camera!!.id != -1)
    fun copyTexMatrix(out: FloatArray) = System.arraycopy(texMatrix, 0, out, 0, 16)

    private fun uploadLut(l: LutData) {
        if (lutTex[0] == -1) GLES20.glGenTextures(1, lutTex, 0)
        val bmp = android.graphics.Bitmap.createBitmap(l.pixels, l.size * l.size, l.size, android.graphics.Bitmap.Config.ARGB_8888)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        lutKey = l.key
    }

    override fun disableResources() {
        GlUtil.disableResources(aTexCoord, aPosition)
    }

    override fun release() {
        GLES20.glDeleteProgram(program)
        surfaceTexture?.release()
        surfaceTexture = null
        if (texId[0] != -1) GLES20.glDeleteTextures(1, texId, 0)
        texId[0] = -1
        if (lutTex[0] != -1) GLES20.glDeleteTextures(1, lutTex, 0)
        lutTex[0] = -1
        lutKey = null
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
