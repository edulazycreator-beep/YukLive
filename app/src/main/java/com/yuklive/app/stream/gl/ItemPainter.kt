package com.yuklive.app.stream.gl

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.pedro.encoder.utils.gl.GlUtil
import com.yuklive.app.stream.vision.VisionInput
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Tekstur satu input video yang bisa digambar berkali-kali di frame yang sama. */
interface SourceTexture {
    /** true = tekstur OES (SurfaceTexture), false = tekstur 2D biasa. */
    val isExternal: Boolean
    fun ready(): Boolean
    fun textureId(): Int
    fun copyMatrix(out: FloatArray)
}

/** Gambar diam pengganti file video yang tidak sedang diputar (suaranya tidak boleh ikut tayang). */
class StillFrame(val key: String, val bitmap: Bitmap)

/** Satu kotak video di layar: input (atau gambar diam) + posisi & tampilannya. */
class DrawItem(
    /** Penanda input, untuk memasangkan kotak yang sama di transisi bergerak. */
    val key: String,
    val source: SourceTexture?,
    val placement: VideoPlacement,
    val still: StillFrame? = null,
    val lut: LutData? = null,
    val lutMix: Float = 1f,
    /** Hasil AI untuk input ini; dipakai [cutout] dan [follow]. */
    val vision: VisionInput? = null,
    val cutout: Cutout = Cutout.Off,
    /** Potongan gambar bergeser mengikuti wajah. */
    val follow: Boolean = false,
    /** Gambarnya bisa punya bagian tembus pandang (mis. PNG). Video dan kamera tidak, dan isinya tidak bisa dipercaya. */
    val sheer: () -> Boolean = { false },
) {
    fun at(p: VideoPlacement) = DrawItem(key, source, p, still, lut, lutMix, vision, cutout, follow, sheer)

    /** Tidak ada warna, bentuk, atau latar yang diubah: cukup disalin ke tempatnya. */
    internal val isPlain: Boolean get() = lut == null && cutout == Cutout.Off && placement.run {
        !chromaKey && brightness == 0f && contrast == 1f && saturation == 1f && corner <= 0f && borderWidth <= 0f
    }

    /** Seluruh gambar [texture] memenuhi seluruh frame apa adanya, jadi tidak perlu digambar lagi. */
    internal fun isPlainFrameOf(texture: SourceTexture?): Boolean = texture != null && source === texture && !follow && isPlain && placement.run {
        left == 0f && top == 0f && right == 1f && bottom == 1f && cropL == 0f && cropT == 0f && cropR == 0f && cropB == 0f &&
            rotation == 0 && !mirror && alpha >= 1f
    }
}

/**
 * Menggambar [DrawItem] satu per satu ke permukaan yang sedang aktif. Hanya area kotaknya yang
 * digambar, bukan seluruh layar. Dipakai Program, PREVIEW, dan multiview; tiap konteks GL punya
 * instance sendiri.
 */
class ItemPainter(
    /** Pengecilan halus untuk panel kecil; tanpa ini garis dan tulisan bergerigi. */
    private val smooth: Boolean = false,
) {
    private class Program(val id: Int) {
        val position = GLES20.glGetAttribLocation(id, "aPosition")
        val uv = GLES20.glGetAttribLocation(id, "aUv")
        private val uniforms = HashMap<String, Int>()
        fun u(name: String): Int = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }
    }

    private var oes: Program? = null
    private var flat: Program? = null
    private var plainOes: Program? = null
    private var plainFlat: Program? = null
    private val verts = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val matrix = FloatArray(16)
    private val corners = FloatArray(16)

    /** Tekstur gambar diam & LUT di konteks ini. */
    private val textures = HashMap<String, Int>()

    /** Konteks GL hilang atau baru: lupakan semua id lama. */
    fun reset() {
        oes = null
        flat = null
        plainOes = null
        plainFlat = null
        textures.clear()
    }

    /** Hapus semua milik konteks yang masih aktif. */
    fun release() {
        listOfNotNull(oes, flat, plainOes, plainFlat).forEach { GLES20.glDeleteProgram(it.id) }
        textures.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
        reset()
    }

    fun begin() {
        // Alpha hasil tetap utuh supaya permukaan tidak jadi tembus pandang.
        GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
        GLES20.glEnable(GLES20.GL_BLEND)
    }

    fun end() = GLES20.glDisable(GLES20.GL_BLEND)

    val holdsTextures: Boolean get() = textures.isNotEmpty()

    /** Buang gambar diam & LUT yang sudah tidak dipakai. */
    fun trim(items: List<DrawItem>) {
        if (textures.isEmpty()) return
        val used = items.flatMap { listOfNotNull(it.still?.key, it.lut?.key) }.toSet()
        textures.keys.filter { it !in used }.forEach { key ->
            textures.remove(key)?.let { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
        }
    }

    fun draw(item: DrawItem, frameW: Int, frameH: Int) {
        val vision = item.vision?.takeIf { !it.failed }
        val p = if (item.follow && vision != null) item.placement.following(vision.faces) else item.placement
        if (p.alpha <= 0f || p.right <= p.left || p.bottom <= p.top) return
        val still = item.still
        // Video yang baru mulai diputar: gambar diamnya tetap tampil sampai gambar pertamanya tiba.
        val s = item.source?.takeIf { still == null || it.ready() }
        val texId = when {
            s != null -> if (s.ready()) s.textureId() else -1
            still != null -> textures.getOrPut(still.key) { upload(still.bitmap) }
            else -> -1
        }
        if (texId <= 0) return
        val external = s?.isExternal == true
        if (item.isPlain) {
            drawPlain(p, s, texId, external, frameW, frameH, item.sheer())
            return
        }
        // Unggah LUT sebelum tekstur video diikat, supaya ikatan unit 0 tidak tertimpa.
        val lutTex = item.lut?.let { lutTexture(it) } ?: 0
        val prog = if (external) oes ?: Program(GlUtil.createProgram(VERTEX, fragment(true))).also { oes = it }
        else flat ?: Program(GlUtil.createProgram(VERTEX, fragment(false))).also { flat = it }
        GLES20.glUseProgram(prog.id)
        // UI (y ke bawah) → NDC (y ke atas). uv: (0,0) kiri bawah kotak.
        val l = p.left * 2 - 1; val r = p.right * 2 - 1
        val top = 1 - p.top * 2; val bottom = 1 - p.bottom * 2
        verts.clear()
        verts.put(floatArrayOf(l, bottom, 0f, 0f, r, bottom, 1f, 0f, l, top, 0f, 1f, r, top, 1f, 1f)).position(0)
        GLES20.glVertexAttribPointer(prog.position, 2, GLES20.GL_FLOAT, false, 16, verts)
        GLES20.glEnableVertexAttribArray(prog.position)
        verts.position(2)
        GLES20.glVertexAttribPointer(prog.uv, 2, GLES20.GL_FLOAT, false, 16, verts)
        GLES20.glEnableVertexAttribArray(prog.uv)
        if (s != null) s.copyMatrix(matrix) else flipped(matrix)
        GLES20.glUniformMatrix4fv(prog.u("uTexMatrix"), 1, false, matrix, 0)
        GLES20.glUniform4f(prog.u("uCrop"), p.cropL, p.cropT, p.cropR, p.cropB)
        GLES20.glUniform1f(prog.u("uRot"), ((p.rotation / 90) % 4).toFloat())
        GLES20.glUniform1f(prog.u("uMirror"), if (p.mirror) 1f else 0f)
        GLES20.glUniform1f(prog.u("uAlpha"), p.alpha)
        GLES20.glUniform1f(prog.u("uSheer"), if (item.sheer()) 1f else 0f)
        GLES20.glUniform1f(prog.u("uBright"), p.brightness)
        GLES20.glUniform1f(prog.u("uContrast"), p.contrast)
        GLES20.glUniform1f(prog.u("uSat"), p.saturation)
        GLES20.glUniform1f(prog.u("uKeyOn"), if (p.chromaKey) 1f else 0f)
        GLES20.glUniform3f(prog.u("uKeyColor"), p.keyR, p.keyG, p.keyB)
        GLES20.glUniform1f(prog.u("uKeySim"), p.keySimilarity)
        GLES20.glUniform1f(prog.u("uKeySmooth"), p.keySmooth)
        p.frameUniforms(frameW, frameH) { prog.u(it) }
        if (smooth) {
            // Seperempat piksel layar, dinyatakan dalam koordinat gambar sumber.
            val bw = (p.right - p.left) * frameW
            val bh = (p.bottom - p.top) * frameH
            val turned = (p.rotation / 90) % 2 != 0
            GLES20.glUniform2f(
                prog.u("uSoft"), 0.25f * (1f - p.cropL - p.cropR) / (if (turned) bh else bw), 0.25f * (1f - p.cropT - p.cropB) / (if (turned) bw else bh),
            )
        } else GLES20.glUniform2f(prog.u("uSoft"), 0f, 0f)
        GLES20.glUniform1f(prog.u("uLutMix"), if (lutTex > 0) item.lutMix else 0f)
        GLES20.glUniform1f(prog.u("uLutSize"), (item.lut?.size ?: 2).toFloat())
        GLES20.glUniform1i(prog.u("uLut"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex)
        val cut = if (vision != null) item.cutout else Cutout.Off
        GLES20.glUniform1f(prog.u("uCut"), cut.ordinal.toFloat())
        GLES20.glUniform1i(prog.u("uMask"), 2)
        GLES20.glUniform1i(prog.u("uBack"), 3)
        if (cut != Cutout.Off) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, vision!!.maskTexture)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE3)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, vision.blurTexture)
        }
        GLES20.glUniform1i(prog.u("uObject"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(if (external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, texId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(prog.position)
        GLES20.glDisableVertexAttribArray(prog.uv)
    }

    /**
     * Kotak tanpa filter. Letak titik gambarnya dihitung sekali per sudut, bukan per piksel, dan shader-nya hanya
     * mengambil warna: jauh lebih ringan untuk GPU, hasilnya sama persis.
     */
    private fun drawPlain(p: VideoPlacement, s: SourceTexture?, texId: Int, external: Boolean, frameW: Int, frameH: Int, sheer: Boolean) {
        val prog = if (external) plainOes ?: Program(GlUtil.createProgram(PLAIN_VERTEX, plainFragment(true, smooth))).also { plainOes = it }
        else plainFlat ?: Program(GlUtil.createProgram(PLAIN_VERTEX, plainFragment(false, smooth))).also { plainFlat = it }
        GLES20.glUseProgram(prog.id)
        if (s != null) s.copyMatrix(matrix) else flipped(matrix)
        val turn = ((p.rotation / 90) % 4 + 4) % 4
        /** Titik gambar sumber untuk sudut kotak ([x], [y]) dengan (0,0) = kiri bawah. */
        fun put(at: Int, px: Float, py: Float, x: Float, y: Float) {
            var u = x
            var v = y
            when (turn) {
                1 -> { u = y; v = 1f - x }
                2 -> { u = 1f - x; v = 1f - y }
                3 -> { u = 1f - y; v = x }
            }
            if (p.mirror) u = 1f - u
            u = p.cropL + u * (1f - p.cropR - p.cropL)
            v = p.cropB + v * (1f - p.cropT - p.cropB)
            corners[at] = px
            corners[at + 1] = py
            corners[at + 2] = matrix[0] * u + matrix[4] * v + matrix[12]
            corners[at + 3] = matrix[1] * u + matrix[5] * v + matrix[13]
        }
        val l = p.left * 2 - 1; val r = p.right * 2 - 1
        val top = 1 - p.top * 2; val bottom = 1 - p.bottom * 2
        put(0, l, bottom, 0f, 0f)
        put(4, r, bottom, 1f, 0f)
        put(8, l, top, 0f, 1f)
        put(12, r, top, 1f, 1f)
        verts.clear()
        verts.put(corners).position(0)
        GLES20.glVertexAttribPointer(prog.position, 2, GLES20.GL_FLOAT, false, 16, verts)
        GLES20.glEnableVertexAttribArray(prog.position)
        verts.position(2)
        GLES20.glVertexAttribPointer(prog.uv, 2, GLES20.GL_FLOAT, false, 16, verts)
        GLES20.glEnableVertexAttribArray(prog.uv)
        GLES20.glUniform1f(prog.u("uAlpha"), p.alpha)
        GLES20.glUniform1f(prog.u("uSheer"), if (sheer) 1f else 0f)
        if (smooth) {
            // Seperempat piksel layar ke arah x dan y, dinyatakan dalam koordinat gambar sumber.
            val bw = ((p.right - p.left) * frameW).coerceAtLeast(1f)
            val bh = ((p.bottom - p.top) * frameH).coerceAtLeast(1f)
            GLES20.glUniform4f(
                prog.u("uSoft"), 0.25f * (corners[6] - corners[2]) / bw, 0.25f * (corners[7] - corners[3]) / bw,
                0.25f * (corners[10] - corners[2]) / bh, 0.25f * (corners[11] - corners[3]) / bh,
            )
        }
        GLES20.glUniform1i(prog.u("uObject"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(if (external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, texId)
        // Tanpa tembus pandang tidak perlu dicampur dengan yang di bawahnya.
        val solid = p.alpha >= 1f && !sheer
        if (solid) GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        if (solid) GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glDisableVertexAttribArray(prog.position)
        GLES20.glDisableVertexAttribArray(prog.uv)
    }

    /** Bitmap Android: baris pertama = atas, jadi v dibalik. */
    private fun flipped(m: FloatArray) {
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, 1f, -1f, 1f)
    }

    private fun lutTexture(lut: LutData): Int = textures.getOrPut(lut.key) {
        val bmp = Bitmap.createBitmap(lut.pixels, lut.size * lut.size, lut.size, Bitmap.Config.ARGB_8888)
        upload(bmp).also { bmp.recycle() }
    }

    private fun upload(bitmap: Bitmap): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        smoothTexture()
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return id[0]
    }

    private companion object {
        const val PLAIN_VERTEX = """
attribute vec4 aPosition;
attribute vec2 aUv;
varying vec2 vUv;
void main() { gl_Position = aPosition; vUv = aUv; }
"""

        fun plainFragment(external: Boolean, smooth: Boolean) = """
${if (external) "#extension GL_OES_EGL_image_external : require" else ""}
#ifdef GL_FRAGMENT_PRECISION_HIGH
#define FINE highp
#else
#define FINE mediump
#endif
precision mediump float;
${if (external) "uniform samplerExternalOES uObject;" else "uniform sampler2D uObject;"}
uniform float uAlpha;
uniform float uSheer;
${if (smooth) "uniform FINE vec4 uSoft;" else ""}
varying FINE vec2 vUv;
void main() {
  ${if (smooth) """FINE vec2 a = uSoft.xy + uSoft.zw;
  FINE vec2 b = uSoft.xy - uSoft.zw;
  vec4 c = 0.25 * (texture2D(uObject, vUv + a) + texture2D(uObject, vUv - a) + texture2D(uObject, vUv + b) + texture2D(uObject, vUv - b));""" else "vec4 c = texture2D(uObject, vUv);"}
  // Warna gambar tembus pandang sudah dikalikan alpha-nya oleh Android.
  float t = mix(1.0, c.a, uSheer);
  gl_FragColor = vec4(c.rgb / max(t, 0.004), uAlpha * t);
}
"""

        const val VERTEX = """
attribute vec4 aPosition;
attribute vec2 aUv;
varying vec2 vUv;
void main() { gl_Position = aPosition; vUv = aUv; }
"""

        fun fragment(external: Boolean) = """
${if (external) "#extension GL_OES_EGL_image_external : require" else ""}
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
${if (external) "uniform samplerExternalOES uObject;" else "uniform sampler2D uObject;"}
uniform mat4 uTexMatrix;
uniform vec4 uCrop;
uniform float uRot;
uniform float uMirror;
uniform float uAlpha;
uniform float uSheer;
uniform float uBright;
uniform float uContrast;
uniform float uSat;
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
uniform sampler2D uMask;
uniform sampler2D uBack;
uniform float uCut;
uniform vec2 uSoft;
varying vec2 vUv;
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
vec4 source(vec2 uv) { return texture2D(uObject, (uTexMatrix * vec4(uv, 0.0, 1.0)).xy); }
vec3 blurred(vec2 uv) {
  // Tiga lingkaran titik di gambar yang sudah kecil: cukup untuk blur yang lembut.
  vec3 sum = texture2D(uBack, uv).rgb;
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.7854;
    vec2 d = vec2(cos(a) * 0.5625, sin(a));
    sum += texture2D(uBack, uv + d * 0.022).rgb;
    sum += texture2D(uBack, uv + vec2(cos(a + 0.39) * 0.5625, sin(a + 0.39)) * 0.045).rgb;
    sum += texture2D(uBack, uv + d * 0.07).rgb;
  }
  return sum / 25.0;
}
vec2 chromaUV(vec3 c) {
  return vec2(c.r * -0.169 + c.g * -0.331 + c.b * 0.5 + 0.5, c.r * 0.5 + c.g * -0.419 + c.b * -0.081 + 0.5);
}
void main() {
  vec2 uv = vUv;
  if (uRot > 0.5 && uRot < 1.5) uv = vec2(uv.y, 1.0 - uv.x);
  else if (uRot > 1.5 && uRot < 2.5) uv = vec2(1.0 - uv.x, 1.0 - uv.y);
  else if (uRot > 2.5) uv = vec2(1.0 - uv.y, uv.x);
  if (uMirror > 0.5) uv.x = 1.0 - uv.x;
  uv = vec2(mix(uCrop.x, 1.0 - uCrop.z, uv.x), mix(uCrop.w, 1.0 - uCrop.y, uv.y));
  vec4 c;
  if (uSoft.x > 0.0) {
    c = 0.25 * (source(uv + uSoft) + source(uv - uSoft) + source(uv + vec2(uSoft.x, -uSoft.y)) + source(uv + vec2(-uSoft.x, uSoft.y)));
  } else c = source(uv);
  float t = mix(1.0, c.a, uSheer);
  c.rgb = min(c.rgb / max(t, 0.004), 1.0);
  float a = uAlpha * t;
  if (uCut > 0.5) {
    // Baris pertama mask = tepi atas gambar.
    float person = smoothstep(0.35, 0.75, texture2D(uMask, vec2(uv.x, 1.0 - uv.y)).r);
    if (uCut < 1.5) a *= person;
    else c.rgb = mix(blurred(uv), c.rgb, person);
  }
  if (uKeyOn > 0.5) {
    // Putih dan hitam tidak punya rona, jadi dibandingkan terang-gelapnya.
    float tone = max(uKeyColor.r, max(uKeyColor.g, uKeyColor.b)) - min(uKeyColor.r, min(uKeyColor.g, uKeyColor.b));
    float d = tone > 0.235 ? distance(chromaUV(c.rgb), chromaUV(uKeyColor)) : distance(c.rgb, uKeyColor) * 0.577;
    a *= smoothstep(uKeySim * 0.5, uKeySim * 0.5 + uKeySmooth, d);
  }
  vec3 rgb = (c.rgb - 0.5) * uContrast + 0.5 + uBright;
  float gray = dot(rgb, vec3(0.299, 0.587, 0.114));
  rgb = clamp(mix(vec3(gray), rgb, uSat), 0.0, 1.0);
  if (uLutMix > 0.0) rgb = mix(rgb, applyLut(rgb), uLutMix);
  // Sudut membulat & bingkai: jarak ke tepi kotak dalam piksel (negatif = di dalam).
  if (uRadius > 0.0 || uBorder > 0.0) {
    float d = boxDistance(vUv);
    float onBorder = uBorder > 0.0 ? clamp(d + uBorder + 0.5, 0.0, 1.0) : 0.0;
    rgb = mix(rgb, uBorderColor, onBorder);
    a = mix(a, uAlpha, onBorder);
    if (uRadius > 0.0) a *= clamp(0.5 - d, 0.0, 1.0);
  }
  gl_FragColor = vec4(rgb, a);
}
"""
    }
}
