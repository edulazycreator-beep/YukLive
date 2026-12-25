package com.yuklive.app.video

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Input "Color bar" dan "Warna polos", digambar dengan Canvas ke SurfaceTexture.
 */
@Singleton
class ColorBarSource(private val blank: Boolean) : VideoSource() {

    /** Instance color bar biasa (Hilt). Pakai `ColorBarSource(blank = true)` untuk latar hitam polos. */
    @Inject constructor() : this(false)

    /** Pola yang digambar: [STYLE_FULL] atau [STYLE_SMPTE_HD]. */
    @Volatile var style: Int = STYLE_FULL
        set(value) {
            if (field == value) return
            field = value
            handler?.post { if (running) draw() }
        }

    /** Tidak null = isi warna polos, bukan color bar. */
    @Volatile var color: Int? = null
        set(value) {
            if (field == value) return
            field = value
            handler?.post { if (running) draw() }
        }

    private var barW = 1920
    private var barH = 1080
    private var surface: Surface? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var running = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean {
        // Selalu digambar landscape; pipeline yang menyesuaikan ke orientasi stream.
        barW = maxOf(width, height)
        barH = minOf(width, height)
        return true
    }

    override fun start(surfaceTexture: SurfaceTexture) {
        surfaceTexture.setDefaultBufferSize(barW, barH)
        surface = Surface(surfaceTexture)
        val t = HandlerThread("ColorBar").also { it.start() }
        thread = t
        handler = Handler(t.looper)
        running = true
        handler?.post(drawLoop)
    }

    private val drawLoop: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            draw()
            // Kirim ulang frame tiap 500 ms agar encoder tetap menerima gambar.
            handler?.postDelayed(this, 500)
        }
    }

    private fun draw() {
        val s = surface ?: return
        val canvas = runCatching { s.lockCanvas(null) }.getOrNull() ?: return
        try {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            canvas.drawColor(Color.BLACK)
            if (blank) return
            val solid = color
            when {
                solid != null -> canvas.drawColor(solid or 0xFF000000.toInt())
                style == STYLE_SMPTE_HD -> drawSmpteHd(canvas, w, h)
                else -> drawFullBars(canvas, w, h)
            }
        } finally {
            runCatching { s.unlockCanvasAndPost(canvas) }
        }
    }

    private fun row(canvas: Canvas, y0: Float, y1: Float, cells: List<Pair<Float, Int>>) {
        var x = 0f
        cells.forEach { (cw, c) ->
            paint.color = c
            canvas.drawRect(x, y0, x + cw, y1, paint)
            x += cw
        }
    }

    /** Bar tegak setinggi layar: putih 100%, lalu warna 75%, hitam di ujung (EBU 100/0/75/0). */
    private fun drawFullBars(canvas: Canvas, w: Float, h: Float) = row(
        canvas, 0f, h,
        listOf(0xFFFFFFFF, 0xFFBFBF00, 0xFF00BFBF, 0xFF00BF00, 0xFFBF00BF, 0xFFBF0000, 0xFF0000BF, 0xFF000000)
            .map { w / 8 to it.toInt() },
    )

    /** SMPTE RP 219 (HD): bar 75% diapit abu-abu, dengan baris putih, ramp, dan pluge di bawah. */
    private fun drawSmpteHd(canvas: Canvas, w: Float, h: Float) {
        val d = w / 8 // panel samping
        val c = w * 3 / 4 / 7 // satu bar
        val y1 = h * 7 / 12
        val y2 = h * 8 / 12
        val y3 = h * 9 / 12
        val gray40 = 0xFF666666.toInt()
        val gray15 = 0xFF262626.toInt()
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val bars = listOf(0xFFBFBFBF, 0xFFBFBF00, 0xFF00BFBF, 0xFF00BF00, 0xFFBF00BF, 0xFFBF0000, 0xFF0000BF).map { c to it.toInt() }
        row(canvas, 0f, y1, listOf(d to gray40) + bars + (d to gray40))
        row(canvas, y1, y2, listOf(d to 0xFF00FFFF.toInt(), c to white, c * 6 to 0xFFBFBFBF.toInt(), d to 0xFF0000FF.toInt()))
        row(canvas, y2, y3, listOf(d to 0xFFFFFF00.toInt(), c to black, c * 5 to black, c to white, d to 0xFFFF0000.toInt()))
        paint.shader = LinearGradient(d + c, 0f, d + c * 6, 0f, black, white, Shader.TileMode.CLAMP)
        canvas.drawRect(d + c, y2, d + c * 6, y3, paint)
        paint.shader = null
        val p = c / 3
        row(canvas, y3, h, listOf(
            d to gray15, c * 1.5f to black, c * 2 to white, c * 5 / 6 to black,
            p to 0xFF000000.toInt(), p to black, p to 0xFF050505.toInt(), p to black, p to 0xFF0A0A0A.toInt(),
            c to black, d to gray15,
        ))
    }

    override fun stop() {
        running = false
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        thread = null
        handler = null
        runCatching { surface?.release() }
        surface = null
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    companion object {
        const val STYLE_FULL = 0
        const val STYLE_SMPTE_HD = 1
    }
}
