package com.yuklive.app.video

import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.video.VideoSource

/**
 * Latar hitam sekaligus detak pipeline kalau scene tidak memakai kamera HP. Pustaka siaran hanya
 * menggambar saat sumber utamanya mengirim gambar, jadi sumber ini harus mengirim terus sesuai
 * [FrameClock]; tanpa itu capture card dan input lain ikut tersendat.
 */
class ClockSource : VideoSource() {
    private val clock = FrameClock()
    private var surface: Surface? = null
    private var thread: HandlerThread? = null
    @Volatile private var handler: Handler? = null
    @Volatile private var running = false

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        if (running) stop()
        this.surfaceTexture = surfaceTexture
        // Hanya hitam polos, jadi cukup kecil.
        surfaceTexture.setDefaultBufferSize(WIDTH, HEIGHT)
        surface = Surface(surfaceTexture)
        val t = HandlerThread("FrameClock", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        val interval = 1_000_000_000L / fps.coerceIn(10, 60)
        thread = t
        running = true
        handler = Handler(t.looper).also {
            it.post { clock.interval = interval }
            it.post(timer)
        }
    }

    /** Input utama baru mengirim gambar. Boleh dari thread mana pun. */
    fun frameArrived() {
        val h = handler ?: return
        h.removeCallbacks(onInput)
        h.post(onInput)
    }

    private val onInput = Runnable {
        if (running && clock.onInput(System.nanoTime())) push()
    }

    private val timer = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            if (clock.wait(now) == 0L) {
                clock.onTimer(now)
                push()
            }
            handler?.postDelayed(this, clock.wait(System.nanoTime()) / 1_000_000L + 1)
        }
    }

    private fun push() {
        val s = surface ?: return
        runCatching {
            val canvas = s.lockCanvas(null)
            canvas.drawColor(Color.BLACK)
            s.unlockCanvasAndPost(canvas)
        }
    }

    override fun stop() {
        running = false
        handler?.removeCallbacksAndMessages(null)
        handler = null
        thread?.quitSafely()
        thread = null
        runCatching { surface?.release() }
        surface = null
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    // Bukan LANDSCAPE: arah frame harus tetap mengikuti siaran. Kalau dipaksa mendatar, seluruh susunan scene
    // portrait digepengkan ke pita 16:9 di tengah layar.
    override fun getOrientationConfig() = OrientationConfig(cameraOrientation = 0)

    private companion object {
        const val WIDTH = 160
        const val HEIGHT = 90
    }
}
