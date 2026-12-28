package com.yuklive.app.video.deck

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.LruCache
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.min

/** Input presentasi: menggambar slide yang sedang dipilih di [DeckStore], berganti dengan memudar sebentar. */
class DeckVideoSource(private val store: DeckStore, private val id: String) : VideoSource() {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var surface: Surface? = null
    private var scope: CoroutineScope? = null
    @Volatile private var running = false

    // Hanya dipakai di [thread].
    private val pages = object : LruCache<Int, Bitmap>(4) {}
    private var shown = -1
    private var before = -1
    private var changedAt = 0L
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        surfaceTexture.setDefaultBufferSize(W, H)
        surface = Surface(surfaceTexture)
        val t = HandlerThread("Deck").also { it.start() }
        val h = Handler(t.looper)
        thread = t
        handler = h
        running = true
        shown = -1
        store.started(id)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            combine(store.places, store.decks) { p, d -> (p[id]?.page ?: 0) to d[id] }.distinctUntilChanged().collect { (page, deck) ->
                if (deck != null) h.post { turn(page, deck.pages) }
            }
        }
        h.post(refresh)
    }

    /** Gambarnya diam; dikirim ulang sesekali supaya permukaan baru tidak kosong. */
    private val refresh: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            draw()
            handler?.postDelayed(this, 500)
        }
    }

    private fun turn(page: Int, count: Int) {
        if (!running || page == shown) return
        before = shown
        shown = page
        changedAt = SystemClock.elapsedRealtime()
        page(page)
        fade.run()
        // Slide sebelah disiapkan sekarang, jadi tombol berikutnya langsung menampilkan gambarnya.
        listOf(page + 1, page - 1).filter { it in 0 until count }.forEach { next -> handler?.post { if (running) page(next) } }
    }

    private val fade: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            draw()
            if (SystemClock.elapsedRealtime() - changedAt < FADE_MS) handler?.postDelayed(this, 16)
        }
    }

    private fun page(n: Int): Bitmap? = pages.get(n) ?: runCatching { BitmapFactory.decodeFile(store.image(id, n).path) }.getOrNull()?.also { pages.put(n, it) }

    private fun draw() {
        val s = surface ?: return
        val canvas = runCatching { s.lockCanvas(null) }.getOrNull() ?: return
        try {
            canvas.drawColor(Color.BLACK)
            val t = ((SystemClock.elapsedRealtime() - changedAt) / FADE_MS.toFloat()).coerceIn(0f, 1f)
            if (t < 1f && before >= 0) place(canvas, before, 255)
            if (shown >= 0) place(canvas, shown, if (before >= 0) (t * 255).toInt() else 255)
        } finally {
            runCatching { s.unlockCanvasAndPost(canvas) }
        }
    }

    private fun place(canvas: Canvas, n: Int, alpha: Int) {
        val b = page(n) ?: return
        val fit = min(canvas.width / b.width.toFloat(), canvas.height / b.height.toFloat())
        val w = b.width * fit
        val h = b.height * fit
        paint.alpha = alpha
        canvas.drawBitmap(b, null, RectF((canvas.width - w) / 2, (canvas.height - h) / 2, (canvas.width + w) / 2, (canvas.height + h) / 2), paint)
    }

    override fun stop() {
        if (!running) return
        running = false
        store.stopped(id)
        scope?.cancel()
        scope = null
        val s = surface
        surface = null
        handler?.removeCallbacksAndMessages(null)
        handler?.post {
            pages.evictAll()
            runCatching { s?.release() }
        }
        thread?.quitSafely()
        thread = null
        handler = null
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    private companion object {
        const val W = 1920
        const val H = 1080
        const val FADE_MS = 180L
    }
}
