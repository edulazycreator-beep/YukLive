package com.yuklive.app.stream.gl

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.view.Surface
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender

/** Satu kotak scene di multiview. Posisi = pecahan permukaan multiview (0,0 = kiri atas). */
class MultiviewTile(val left: Float, val top: Float, val right: Float, val bottom: Float, val items: List<DrawItem>)

/**
 * Panel PREVIEW Studio Mode dengan video langsung untuk susunan apa pun.
 *
 * Filter ini diletakkan paling akhir di pipeline dan tidak menggambar apa pun ke frame Program.
 * Ia menyusun ulang tekstur semua input (yang sudah diperbarui [SceneFilter] di frame yang sama)
 * menurut tata letak scene Preview, langsung ke permukaan panel PREVIEW memakai konteks EGL kedua
 * yang berbagi tekstur dengan konteks pipeline.
 *
 * Program di layar HP juga dikecilkan di sini dengan cara yang lebih halus ([SharpScaler]); pustaka
 * mengecilkannya sekali ambil sehingga garis tipis bergerigi.
 *
 * Multiview memakai cara yang sama: semua kotak scene digambar ke satu permukaan, sekitar 15 kali
 * per detik supaya HP tidak cepat panas.
 */
class PreviewComposer : BaseFilterRender() {

    @Volatile var items: List<DrawItem> = emptyList()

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
    private val soloWindow = Window()
    private val portraitWindow = Window()

    /** Tata letak 9:16 (output Keduanya): gambar Program di kotaknya. */
    @Volatile var portrait: DrawItem? = null

    fun setPortraitTarget(surface: Surface, width: Int, height: Int) {
        portraitWindow.target = Target(surface, width, height)
    }

    fun clearPortraitTarget(surface: Surface) {
        if (portraitWindow.target?.surface === surface) portraitWindow.target = null
    }

    /** Satu input yang ditampilkan penuh di layar kontrol (halaman web). */
    @Volatile var solo: DrawItem? = null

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

    fun setSoloTarget(surface: Surface, width: Int, height: Int) {
        soloWindow.target = Target(surface, width, height)
    }

    fun clearSoloTarget(surface: Surface) {
        if (soloWindow.target?.surface === surface) soloWindow.target = null
    }

    // Tidak mengubah frame Program: hasil filter sebelumnya diteruskan apa adanya.
    override fun getTexId(): Int = if (scaled) scaler.texture else previousTexId
    override fun initFBOLink() = Unit
    override fun initGlFilter(context: Context) = scaler.reset()
    override fun drawFilter() = Unit
    override fun disableResources() = Unit

    private val scaler = SharpScaler()
    private var scaled = false

    /** Ukuran panel Program di layar (piksel); 0 = belum diketahui. */
    @Volatile var programSize = 0 to 0

    /** Gambar Program juga dipakai output lain (9:16, rekaman bersih), jadi ukurannya tidak boleh diubah. */
    @Volatile var keepProgramSize = false

    /** Dipanggil setelah semua panel selesai digambar. */
    @Volatile var onDone: (() -> Unit)? = null

    override fun draw() {
        val (pw, ph) = programSize
        // Hanya kalau memang mengecil cukup jauh; kalau hampir sama besar, hasil pustaka sudah tajam.
        scaled = !keepProgramSize && pw > 0 && ph > 0 && width >= pw * 1.2f && scaler.draw(previousTexId, pw, ph)
        runCatching {
            compose(preview, PREVIEW_INTERVAL_NS) { t ->
                clear(0f, 0f, 0f)
                GLES20.glViewport(0, 0, t.width, t.height)
                items.forEach { painter.draw(it, t.width, t.height) }
            }
        }
        runCatching { compose(multiview, MULTIVIEW_INTERVAL_NS) { drawTiles(it) } }
        runCatching { compose(soloWindow, PREVIEW_INTERVAL_NS) { single(it, solo) } }
        runCatching { compose(portraitWindow, PREVIEW_INTERVAL_NS) { single(it, portrait) } }
        onDone?.invoke()
    }

    // ---------------------------------------------------------------- Konteks EGL panel
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private val painter = ItemPainter(smooth = true)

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
        val fresh = win.bound != t
        if (fresh) {
            destroyWindow(win)
            win.surface = EGL14.eglCreateWindowSurface(display, config!!, t.surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (win.surface == EGL14.EGL_NO_SURFACE) return
            win.bound = t
        }
        try {
            if (!EGL14.eglMakeCurrent(display, win.surface, win.surface, ctx)) return
            // Jangan menunggu layar: thread ini juga menggambar siaran.
            if (fresh) EGL14.eglSwapInterval(display, 0)
            painter.begin()
            content(t)
            if (painter.holdsTextures) painter.trim(tiles.flatMap { it.items } + items + listOfNotNull(solo))
            painter.end()
            EGL14.eglSwapBuffers(display, win.surface)
        } finally {
            EGL14.eglMakeCurrent(curDisplay, curDraw, curRead, curCtx)
        }
    }

    private fun single(t: Target, item: DrawItem?) {
        clear(0f, 0f, 0f)
        GLES20.glViewport(0, 0, t.width, t.height)
        item?.let { painter.draw(it, t.width, t.height) }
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
            tile.items.forEach { painter.draw(it, w, h) }
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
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
        painter.reset()
        return true
    }

    private fun destroyWindow(win: Window) {
        if (win.surface != EGL14.EGL_NO_SURFACE && display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglDestroySurface(display, win.surface)
        }
        win.surface = EGL14.EGL_NO_SURFACE
        win.bound = null
    }

    override fun releaseFilter() = release()

    override fun release() {
        destroyWindow(preview)
        destroyWindow(multiview)
        destroyWindow(soloWindow)
        destroyWindow(portraitWindow)
        if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, ctx)
        ctx = EGL14.EGL_NO_CONTEXT
        painter.reset()
        scaler.release()
        scaled = false
    }

    private companion object {
        /** Sedikit di bawah 1/15 detik supaya pas dengan kelipatan frame 30/60 fps. */
        const val MULTIVIEW_INTERVAL_NS = 60_000_000L

        /** Siaran 60 fps cukup tampil 30 fps di panel PREVIEW. Longgar supaya 30 fps tidak ikut terlewat. */
        const val PREVIEW_INTERVAL_NS = 20_000_000L
    }
}
