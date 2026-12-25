package com.yuklive.app.video

import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Izin rekam layar (MediaProjection) untuk source "Layar HP".
 * Token dibuat oleh StreamService (Android 14+ wajib di dalam foreground service tipe mediaProjection).
 *
 * Android 14+ hanya mengizinkan SATU layar virtual per izin, sedangkan pipeline video bisa menyala
 * ulang kapan saja (ganti tampilan, kembali ke aplikasi). Karena itu layar virtual dibuat sekali di
 * sini dan hanya permukaan tujuannya yang diganti.
 */
@Singleton
class ScreenCapture @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private val main = Handler(Looper.getMainLooper())
    private val _projection = MutableStateFlow<MediaProjection?>(null)
    val projection: StateFlow<MediaProjection?> = _projection.asStateFlow()

    private var display: VirtualDisplay? = null
    private var surface: Surface? = null

    /** Intent dialog izin sistem. */
    fun permissionIntent(): Intent = manager.createScreenCaptureIntent()

    /** Dipanggil oleh service setelah startForeground(mediaProjection). false = ditolak sistem. */
    fun create(resultCode: Int, data: Intent): Boolean {
        val p = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull() ?: return false
        stop() // izin lama tidak dipakai lagi
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                // Dihentikan pengguna lewat status bar atau oleh sistem.
                if (_projection.value === p) {
                    releaseDisplay()
                    _projection.value = null
                }
            }
        }, main)
        _projection.value = p
        return true
    }

    /** Arahkan gambar layar ke [texture]. */
    @Synchronized
    internal fun show(texture: SurfaceTexture, width: Int, height: Int) {
        val p = _projection.value ?: error("izin rekam layar belum ada")
        texture.setDefaultBufferSize(width, height)
        val target = Surface(texture)
        val dpi = context.resources.displayMetrics.densityDpi
        val d = display
        if (d == null) {
            display = p.createVirtualDisplay(
                "OPhoneLive", width, height, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, target, null, main,
            )
        } else {
            d.resize(width, height, dpi)
            d.surface = target
        }
        surface?.release()
        surface = target
    }

    /** Lepas permukaan tanpa mematikan layar virtual, supaya bisa dipakai lagi. */
    @Synchronized
    internal fun hide() {
        runCatching { display?.surface = null }
        surface?.release()
        surface = null
    }

    @Synchronized
    private fun releaseDisplay() {
        hide()
        runCatching { display?.release() }
        display = null
    }

    fun stop() {
        val p = _projection.value ?: return
        releaseDisplay()
        _projection.value = null
        runCatching { p.stop() }
    }
}

/** Source video "Layar HP". Ukurannya mengikuti orientasi stream; sistem menambah bilah hitam bila perlu. */
class ScreenMirrorSource(private val capture: ScreenCapture, private val portrait: () -> Boolean) : VideoSource() {
    @Volatile private var running = false

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        if (portrait()) capture.show(surfaceTexture, 1080, 1920) else capture.show(surfaceTexture, 1920, 1080)
        running = true
    }

    override fun stop() {
        if (!running) return
        running = false
        capture.hide()
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)
}
