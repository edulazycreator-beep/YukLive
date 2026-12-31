package com.yuklive.app.video

import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Surface

/** Menjalankan [draw] seirama [FrameClock], di thread sendiri. */
class FramePacer(private val draw: () -> Unit) {
    private val clock = FrameClock()
    private var thread: HandlerThread? = null
    @Volatile private var handler: Handler? = null
    private var rate = 0
    val isRunning: Boolean get() = handler != null

    private val onInput = Runnable {
        if (handler == null) return@Runnable
        if (clock.onInput(System.nanoTime())) draw()
        schedule()
    }

    private val timer: Runnable = Runnable {
        if (handler == null) return@Runnable
        val now = System.nanoTime()
        if (clock.wait(now) == 0L) {
            clock.onTimer(now)
            draw()
        }
        schedule()
    }

    private fun schedule() {
        val h = handler ?: return
        h.removeCallbacks(timer)
        h.postDelayed(timer, clock.wait(System.nanoTime()) / 1_000_000L + 1)
    }

    /** @param fps dipakai kalau [setRate] belum pernah dipanggil. */
    fun start(fps: Int) {
        if (isRunning) return
        val t = HandlerThread("FrameClock", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        val interval = intervalOf(if (rate > 0) rate else fps)
        thread = t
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

    /** Ganti kecepatannya selagi berjalan, mis. karena HP terlalu panas. */
    fun setRate(fps: Int) {
        rate = fps
        handler?.post { clock.interval = intervalOf(fps) }
    }

    /** @param surface dilepas setelah gambar yang sedang ditulis selesai. */
    fun stop(surface: Surface? = null) {
        val h = handler ?: return
        handler = null
        thread?.endWith(h, surface)
        thread = null
    }

    private fun intervalOf(fps: Int) = 1_000_000_000L / fps.coerceIn(10, 60)
}
