package com.yuklive.app.video

import android.graphics.Color
import android.graphics.SurfaceTexture
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.video.VideoSource

/**
 * Latar hitam sekaligus detak pipeline kalau scene tidak memakai kamera HP. Pustaka siaran hanya
 * menggambar saat sumber utamanya mengirim gambar, jadi sumber ini harus mengirim terus sesuai
 * [FramePacer]; tanpa itu capture card dan input lain ikut tersendat.
 */
class ClockSource : VideoSource() {
    private val pacer = FramePacer(::push)
    @Volatile private var surface: Surface? = null

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        stop()
        this.surfaceTexture = surfaceTexture
        // Hanya hitam polos, jadi cukup kecil.
        surfaceTexture.setDefaultBufferSize(WIDTH, HEIGHT)
        surface = Surface(surfaceTexture)
        pacer.start(fps)
    }

    /** Input utama baru mengirim gambar. Boleh dari thread mana pun. */
    fun frameArrived() = pacer.frameArrived()

    fun setRate(fps: Int) = pacer.setRate(fps)

    private fun push() {
        val s = surface ?: return
        runCatching {
            val canvas = s.lockCanvas(null)
            canvas.drawColor(Color.BLACK)
            s.unlockCanvasAndPost(canvas)
        }
    }

    override fun stop() {
        val s = surface
        surface = null
        pacer.stop(s)
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = pacer.isRunning

    // Bukan LANDSCAPE: arah frame harus tetap mengikuti siaran. Kalau dipaksa mendatar, seluruh susunan scene
    // portrait digepengkan ke pita 16:9 di tengah layar.
    override fun getOrientationConfig() = OrientationConfig(cameraOrientation = 0)

    private companion object {
        const val WIDTH = 160
        const val HEIGHT = 90
    }
}
