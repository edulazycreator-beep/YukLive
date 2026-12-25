package com.yuklive.app.stream.gl

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.view.Surface
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Gambar diam pengganti file video yang tidak sedang diputar (suaranya tidak boleh ikut tayang). */
class StillFrame(val key: String, val bitmap: android.graphics.Bitmap)

/** Satu source di panel PREVIEW / multiview: tekstur dari filter source (atau gambar diam) + posisinya. */
class PvwItem(
    val filter: VideoLayoutFilter?,
    val placement: VideoPlacement,
    val still: StillFrame? = null,
    val lut: LutData? = null,
    val lutMix: Float = 1f,
)

/** Satu kotak scene di multiview. Posisi = pecahan permukaan multiview (0,0 = kiri atas). */
class MultiviewTile(val left: Float, val top: Float, val right: Float, val bottom: Float, val items: List<PvwItem>)

/**
 * Panel PREVIEW Studio Mode dengan video langsung untuk susunan apa pun.
 *
 * Filter ini diletakkan paling akhir di pipeline dan meneruskan frame tanpa mengubahnya.
 * Sebelum itu, ia menyusun ulang tekstur semua source (yang sudah diperbarui filter masing-masing
 * di frame yang sama) menurut tata letak scene Preview, langsung ke permukaan panel PREVIEW
 * memakai konteks EGL kedua yang berbagi tekstur dengan konteks pipeline.
 *
 * Multiview memakai cara yang sama: semua kotak scene digambar ke satu permukaan, sekitar 15 kali
 * per detik supaya HP tidak cepat panas.
 */
class PreviewComposer : BaseFilterRender() {

    @Volatile var items: List<PvwItem> = emptyList()

    /** Kotak scene multiview. */
    @Volatile var tiles: List<MultiviewTile> = emptyList()

    private data class Target(val surface: Surface, val width: Int, val height: Int)

    /** Satu permukaan tujuan (panel PREVIEW atau multiview) dengan EGLSurface-nya. */
    private class Window {
        @Volatile var target: Target? = null
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var bound: Target? = null
        var lastDrawn = 0L
    }

    private val preview = Window()
    private val multiview = Window()

    fun setTarget(surface: Surface?, width: Int, height: Int) {
        preview.target = if (surface == null) null else Target(surface, width, height)
    }

    fun clearTarget(surface: Surface) {
        if (preview.target?.surface === surface) preview.target = null
    }

    fun setMultiviewTarget(surface: Surface?, width: Int, height: Int) {
        multiview.target = if (surface == null) null else Target(surface, width, height)
    }

    fun clearMultiviewTarget(surface: Surface) {
        if (multiview.target?.surface === surface) multiview.target = null
    }

    // ---------------------------------------------------------------- Pass-through
    private val quad: FloatBuffer = floatBuffer(
        -1f, -1f, 0f, 0f, 0f,
        1f, -1f, 0f, 1f, 0f,
        -1f, 1f, 0f, 0f, 1f,
        1f, 1f, 0f, 1f, 1f,
    )
    private var passProgram = -1
    private var passPos = -1
    private var passTex = -1
    private var passSampler = -1

    override fun initGlFilter(context: Context) {
        passProgram = GlUtil.createProgram(
            "attribute vec4 aPosition; attribute vec2 aTextureCoord; varying vec2 v; void main(){ gl_Position = aPosition; v = aTextureCoord; }",
            "precision mediump float; uniform sampler2D uSampler; varying vec2 v; void main(){ gl_FragColor = texture2D(uSampler, v); }",
        )
        passPos = GLES20.glGetAttribLocation(passProgram, "aPosition")
        passTex = GLES20.glGetAttribLocation(passProgram, "aTextureCoord")
        passSampler = GLES20.glGetUniformLocation(passProgram, "uSampler")
    }

    override fun draw() {
        runCatching {
            compose(preview, 0L) { t ->
                clear(0f, 0f, 0f)
                GLES20.glViewport(0, 0, t.width, t.height)
                items.forEach { drawItem(it, t.width, t.height) }
            }
        }
        runCatching { compose(multiview, MULTIVIEW_INTERVAL_NS) { drawTiles(it) } }
        super.draw()
    }

    override fun drawFilter() {
        GLES20.glUseProgram(passProgram)
        quad.position(0)
        GLES20.glVertexAttribPointer(passPos, 3, GLES20.GL_FLOAT, false, 20, quad)
        GLES20.glEnableVertexAttribArray(passPos)
        quad.position(3)
        GLES20.glVertexAttribPointer(passTex, 2, GLES20.GL_FLOAT, false, 20, quad)
        GLES20.glEnableVertexAttribArray(passTex)
        GLES20.glUniform1i(passSampler, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId)
    }

    override fun disableResources() {
        GlUtil.disableResources(passTex, passPos)
    }

    // ---------------------------------------------------------------- Konteks EGL panel
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var progOes = -1
    private var prog2d = -1
    private val verts = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val matrix = FloatArray(16)

    /** Gambar ke permukaan [win] lewat konteks kedua; [minInterval] = jarak minimum antar gambar (ns). */
    private inline fun compose(win: Window, minInterval: Long, content: (Target) -> Unit) {
        val t = win.target
        if (t == null || !t.surface.isValid) {
            if (win.bound != null) destroyWindow(win)
            return
        }
        val now = System.nanoTime()
        if (win.bound == t && now - win.lastDrawn < minInterval) return
        win.lastDrawn = now
        // Selesaikan perintah GL konteks pipeline (tekstur source) sebelum dibaca konteks kedua.
        GLES20.glFlush()
        val curDisplay = EGL14.eglGetCurrentDisplay()
        val curDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val curRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val curCtx = EGL14.eglGetCurrentContext()
        if (curCtx == EGL14.EGL_NO_CONTEXT) return
        if (ctx == EGL14.EGL_NO_CONTEXT && !createContext(curDisplay, curCtx)) return
        if (win.bound != t) {
            destroyWindow(win)
            win.surface = EGL14.eglCreateWindowSurface(display, config!!, t.surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (win.surface == EGL14.EGL_NO_SURFACE) return
            win.bound = t
        }
        try {
            if (!EGL14.eglMakeCurrent(display, win.surface, win.surface, ctx)) return
            ensurePrograms()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glEnable(GLES20.GL_BLEND)
            content(t)
            trimTextures()
            GLES20.glDisable(GLES20.GL_BLEND)
            EGL14.eglSwapBuffers(display, win.surface)
        } finally {
            EGL14.eglMakeCurrent(curDisplay, curDraw, curRead, curCtx)
        }
    }

    private fun clear(r: Float, g: Float, b: Float) {
        GLES20.glClearColor(r, g, b, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    /** Semua kotak scene: latar aplikasi di sela kotak, hitam di dalam kotak, lalu source-nya. */
    private fun drawTiles(t: Target) {
        val list = tiles
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        clear(0x14 / 255f, 0x08 / 255f, 0x0E / 255f)
        list.forEach { tile ->
            val x = Math.round(tile.left * t.width)
            val y = Math.round((1f - tile.bottom) * t.height)
            val w = Math.round(tile.right * t.width) - x
            val h = Math.round((1f - tile.top) * t.height) - y
            if (w <= 0 || h <= 0) return@forEach
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glScissor(x, y, w, h)
            clear(0f, 0f, 0f)
            GLES20.glViewport(x, y, w, h)
            tile.items.forEach { drawItem(it, w, h) }
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    /** Buang gambar diam & LUT yang sudah tidak dipakai panel mana pun. */
    private fun trimTextures() {
        if (itemTextures.isEmpty()) return
        val used = (tiles.flatMap { it.items } + items).flatMap { listOfNotNull(it.still?.key, it.lut?.key) }.toSet()
        itemTextures.keys.filter { it !in used }.forEach { key ->
            itemTextures.remove(key)?.let { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
        }
    }

    /** Tekstur gambar diam & LUT di konteks kedua. */
    private val itemTextures = HashMap<String, Int>()

    private fun stillTexture(still: StillFrame): Int = itemTextures.getOrPut(still.key) { upload(still.bitmap) }

    private fun lutTexture(lut: LutData): Int = itemTextures.getOrPut(lut.key) {
        val bmp = android.graphics.Bitmap.createBitmap(lut.pixels, lut.size * lut.size, lut.size, android.graphics.Bitmap.Config.ARGB_8888)
        upload(bmp).also { bmp.recycle() }
    }

    private fun upload(bitmap: android.graphics.Bitmap): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return id[0]
    }

    private var config: EGLConfig? = null

    private fun createContext(d: EGLDisplay, shared: EGLContext): Boolean {
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        if (!EGL14.eglChooseConfig(d, attribs, 0, configs, 0, 1, num, 0) || num[0] == 0) return false
        val c = EGL14.eglCreateContext(d, configs[0], shared, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (c == EGL14.EGL_NO_CONTEXT) return false
        display = d
        config = configs[0]
        ctx = c
        progOes = -1
        prog2d = -1
        itemTextures.clear()
        return true
    }

    private fun ensurePrograms() {
        if (progOes == -1) progOes = GlUtil.createProgram(VERTEX, fragment(true))
        if (prog2d == -1) prog2d = GlUtil.createProgram(VERTEX, fragment(false))
    }

    private fun drawItem(item: PvwItem, frameW: Int, frameH: Int) {
        val p = item.placement
        if (p.alpha <= 0f) return
        val f = item.filter
        val still = item.still
        val texId = when {
            f != null -> if (f.ready()) f.sourceTextureId() else -1
            still != null -> stillTexture(still)
            else -> -1
        }
        if (texId <= 0) return
        val external = f?.isExternal == true
        // Unggah LUT sebelum tekstur video diikat, supaya ikatan unit 0 tidak tertimpa.
        val lutTex = item.lut?.let { lutTexture(it) } ?: 0
        val prog = if (external) progOes else prog2d
        GLES20.glUseProgram(prog)
        // UI (y ke bawah) → NDC (y ke atas). uv: (0,0) kiri bawah kotak.
        val l = p.left * 2 - 1; val r = p.right * 2 - 1
        val top = 1 - p.top * 2; val bottom = 1 - p.bottom * 2
        verts.clear()
        verts.put(floatArrayOf(l, bottom, 0f, 0f, r, bottom, 1f, 0f, l, top, 0f, 1f, r, top, 1f, 1f)).position(0)
        val aPos = GLES20.glGetAttribLocation(prog, "aPosition")
        val aUv = GLES20.glGetAttribLocation(prog, "aUv")
        verts.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, verts)
        GLES20.glEnableVertexAttribArray(aPos)
        verts.position(2)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, verts)
        GLES20.glEnableVertexAttribArray(aUv)
        fun u(n: String) = GLES20.glGetUniformLocation(prog, n)
        when {
            f != null && external -> f.copyTexMatrix(matrix)
            f != null -> Matrix.setIdentityM(matrix, 0)
            else -> {
                // Bitmap Android: baris pertama = atas, jadi v dibalik.
                Matrix.setIdentityM(matrix, 0)
                Matrix.translateM(matrix, 0, 0f, 1f, 0f)
                Matrix.scaleM(matrix, 0, 1f, -1f, 1f)
            }
        }
        GLES20.glUniformMatrix4fv(u("uTexMatrix"), 1, false, matrix, 0)
        GLES20.glUniform4f(u("uCrop"), p.cropL, p.cropT, p.cropR, p.cropB)
        GLES20.glUniform1f(u("uRot"), ((p.rotation / 90) % 4).toFloat())
        GLES20.glUniform1f(u("uMirror"), if (p.mirror) 1f else 0f)
        GLES20.glUniform1f(u("uAlpha"), p.alpha)
        GLES20.glUniform1f(u("uBright"), p.brightness)
        GLES20.glUniform1f(u("uContrast"), p.contrast)
        GLES20.glUniform1f(u("uSat"), p.saturation)
        GLES20.glUniform1f(u("uKeyOn"), if (p.chromaKey) 1f else 0f)
        GLES20.glUniform3f(u("uKeyColor"), p.keyR, p.keyG, p.keyB)
        GLES20.glUniform1f(u("uKeySim"), p.keySimilarity)
        GLES20.glUniform1f(u("uKeySmooth"), p.keySmooth)
        p.frameUniforms(frameW, frameH) { u(it) }
        GLES20.glUniform1f(u("uLutMix"), if (lutTex > 0) item.lutMix else 0f)
        GLES20.glUniform1f(u("uLutSize"), (item.lut?.size ?: 2).toFloat())
        GLES20.glUniform1i(u("uLut"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex)
        GLES20.glUniform1i(u("uObject"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(if (external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, texId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
    }

    private fun destroyWindow(win: Window) {
        if (win.surface != EGL14.EGL_NO_SURFACE && display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglDestroySurface(display, win.surface)
        }
        win.surface = EGL14.EGL_NO_SURFACE
        win.bound = null
    }

    override fun release() {
        GLES20.glDeleteProgram(passProgram)
        destroyWindow(preview)
        destroyWindow(multiview)
        if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, ctx)
        ctx = EGL14.EGL_NO_CONTEXT
        progOes = -1
        prog2d = -1
        itemTextures.clear()
    }

    private companion object {
        /** Sedikit di bawah 1/15 detik supaya pas dengan kelipatan frame 30/60 fps. */
        const val MULTIVIEW_INTERVAL_NS = 60_000_000L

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
    float d = boxDistance(vUv);
    float onBorder = uBorder > 0.0 ? clamp(d + uBorder + 0.5, 0.0, 1.0) : 0.0;
    rgb = mix(rgb, uBorderColor, onBorder);
    a = mix(a, uAlpha, onBorder);
    if (uRadius > 0.0) a *= clamp(0.5 - d, 0.0, 1.0);
  }
  gl_FragColor = vec4(rgb, a);
}
"""

        fun floatBuffer(vararg v: Float): FloatBuffer =
            ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v).position(0) }
    }
}
