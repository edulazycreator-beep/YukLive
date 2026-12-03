package com.yuklive.app.video

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Izin rekam layar (MediaProjection) untuk source "Layar HP".
 * Token dibuat oleh StreamService (Android 14+ wajib di dalam foreground service tipe mediaProjection).
 */
@Singleton
class ScreenCapture @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private val _projection = MutableStateFlow<MediaProjection?>(null)
    val projection: StateFlow<MediaProjection?> = _projection.asStateFlow()

    /** Intent dialog izin sistem. */
    fun permissionIntent(): Intent = manager.createScreenCaptureIntent()

    /** Dipanggil oleh service setelah startForeground(mediaProjection). */
    fun create(resultCode: Int, data: Intent) {
        val p = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull() ?: return
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (_projection.value === p) _projection.value = null
            }
        }, Handler(Looper.getMainLooper()))
        _projection.value = p
    }

    fun stop() {
        _projection.value?.stop()
        _projection.value = null
    }
}
