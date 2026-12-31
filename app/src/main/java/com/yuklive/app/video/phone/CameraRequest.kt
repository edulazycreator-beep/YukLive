package com.yuklive.app.video.phone

import android.graphics.Rect
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.os.Build
import android.util.Range
import com.yuklive.app.video.CameraUiState
import com.yuklive.app.video.WhiteBalance
import com.yuklive.app.video.kelvinGains
import kotlin.math.roundToInt

/** Pasang semua pengaturan di [st] ke permintaan kamera. */
internal fun CaptureRequest.Builder.tune(st: CameraUiState, exposureLocked: Boolean, spot: MeteringRectangle?, fps: Range<Int>, active: Rect?) {
    val m = st.manual
    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
    set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
    if (m.exposureManual && st.manualSupported) {
        val frame = 1_000_000_000L / fps.upper.coerceAtLeast(1)
        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
        set(CaptureRequest.SENSOR_SENSITIVITY, (m.iso ?: 400).coerceIn(st.isoRange.first, st.isoRange.last))
        set(CaptureRequest.SENSOR_EXPOSURE_TIME, (m.shutterNs ?: 16_666_666L).coerceIn(st.shutterRange.first, st.shutterRange.last).coerceAtMost(frame))
        set(CaptureRequest.SENSOR_FRAME_DURATION, frame)
    } else {
        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, st.exposure)
        set(CaptureRequest.CONTROL_AE_LOCK, exposureLocked)
    }
    if (m.focus != null && st.minFocusDiopter > 0f) {
        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
        set(CaptureRequest.LENS_FOCUS_DISTANCE, m.focus.coerceIn(0f, st.minFocusDiopter))
    } else {
        // AUTO tanpa pemicu = lensanya diam di tempat.
        set(CaptureRequest.CONTROL_AF_MODE, if (st.focusLocked) CaptureRequest.CONTROL_AF_MODE_AUTO else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
    }
    // null mengembalikan ke seluruh gambar.
    val regions = spot?.let { arrayOf(it) }
    set(CaptureRequest.CONTROL_AF_REGIONS, regions)
    set(CaptureRequest.CONTROL_AE_REGIONS, regions)
    if (m.kelvin != null) {
        val g = kelvinGains(m.kelvin)
        set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
        set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_FAST)
        set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(g[0], g[1], g[1], g[2]))
    } else {
        set(CaptureRequest.CONTROL_AWB_MODE, st.whiteBalance.awbMode ?: CaptureRequest.CONTROL_AWB_MODE_AUTO)
        set(CaptureRequest.CONTROL_AWB_LOCK, st.whiteBalance == WhiteBalance.Locked)
    }
    set(
        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
        if (st.stabilization) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
    )
    set(CaptureRequest.FLASH_MODE, if (st.torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) set(CaptureRequest.CONTROL_ZOOM_RATIO, st.zoom)
    else active?.let { set(CaptureRequest.SCALER_CROP_REGION, zoomed(it, st.zoom)) }
}

private fun zoomed(a: Rect, zoom: Float): Rect {
    val w = (a.width() / zoom).toInt()
    val h = (a.height() / zoom).toInt()
    val x = (a.width() - w) / 2
    val y = (a.height() - h) / 2
    return Rect(x, y, x + w, y + h)
}

/**
 * Titik yang diketuk di gambar ([x], [y] = 0..1) menjadi kotak di sensor. Gambar 16:9 diambil dari tengah sensor yang
 * lebih tinggi. [mirrored]: kamera depan, [upsideDown]: sensor dipasang terbalik.
 */
internal fun meteringSpot(x: Float, y: Float, active: Rect, zoom: Float, mirrored: Boolean, upsideDown: Boolean): MeteringRectangle {
    // Mulai Android 11 koordinatnya sudah mengikuti zoom.
    val a = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Rect(0, 0, active.width(), active.height()) else zoomed(active, zoom)
    val (cx, cy) = spotCenter(x, y, a.width(), a.height(), mirrored, upsideDown)
    val half = (minOf(a.width(), a.height()) * 0.08f).roundToInt()
    val left = (a.left + cx - half).coerceIn(a.left, a.right - half * 2)
    val top = (a.top + cy - half).coerceIn(a.top, a.bottom - half * 2)
    return MeteringRectangle(left, top, half * 2, half * 2, MeteringRectangle.METERING_WEIGHT_MAX)
}

internal fun spotCenter(x: Float, y: Float, width: Int, height: Int, mirrored: Boolean, upsideDown: Boolean): Pair<Int, Int> {
    val fx = (if (mirrored != upsideDown) 1f - x else x).coerceIn(0f, 1f)
    val fy = (if (upsideDown) 1f - y else y).coerceIn(0f, 1f)
    val shown = minOf(height.toFloat(), width * 9f / 16f)
    return (fx * width).roundToInt() to ((height - shown) / 2f + fy * shown).roundToInt()
}
