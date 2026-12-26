package com.yuklive.app.video

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Surface
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.serenegiant.usb.Size
import com.serenegiant.usb.UVCCamera
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

enum class UvcStatus { NoOtg, Idle, WaitingPermission, Opening, Ready, Error }

data class UvcState(
    val status: UvcStatus = UvcStatus.Idle,
    val deviceName: String? = null,
    val formats: List<UvcFormat> = emptyList(),
    val selected: UvcFormat? = null,
    /** true = format dipilih aplikasi, mengikuti kualitas siaran. */
    val auto: Boolean = true,
)

sealed interface UvcEvent {
    data object Detached : UvcEvent
    data object Attached : UvcEvent
    data class Error(val detail: String) : UvcEvent
}

/**
 * Sumber video capture card USB (UVC) lewat USB OTG, memakai UVCAndroid (libuvc).
 * - Deteksi otomatis saat dicolok + minta izin USB.
 * - Pilih resolusi/format (MJPEG / YUYV), otomatis atau oleh pengguna.
 * - Memberi tahu engine saat dicabut supaya bisa fallback ke kamera HP.
 */
@Singleton
class UvcVideoSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : VideoSource() {

    private val main = Handler(Looper.getMainLooper())
    private var helper: ICameraHelper? = null
    private var surface: Surface? = null
    private var running = false
    private var cameraOpen = false
    private var rawSizes: List<Size> = emptyList()

    private val _state = MutableStateFlow(
        UvcState(status = if (hasOtg()) UvcStatus.Idle else UvcStatus.NoOtg),
    )
    val state: StateFlow<UvcState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<UvcEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UvcEvent> = _events.asSharedFlow()

    fun hasOtg(): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)

    /** Mulai memantau colokan USB. Aman dipanggil berkali-kali. Harus dari main thread. */
    fun startMonitoring() {
        if (!hasOtg() || helper != null) return
        helper = runCatching { CameraHelper().also { it.setStateCallback(callback) } }
            .onFailure { _state.update { s -> s.copy(status = UvcStatus.Error) } }
            .getOrNull()
        // Perangkat yang sudah tercolok sebelum aplikasi dibuka.
        helper?.deviceList?.firstOrNull()?.let { callback.onAttach(it) }
    }

    // ---------------------------------------------------------------- Format

    private val prefs = context.getSharedPreferences("uvc_input", Context.MODE_PRIVATE)
    private var shortSide = 1080
    private var wantedFps = 30

    /** Kualitas siaran; menentukan format otomatis. */
    fun prefer(shortSide: Int, fps: Int) {
        if (this.shortSide == shortSide && wantedFps == fps) return
        this.shortSide = shortSide
        wantedFps = fps
        if (cameraOpen && _state.value.auto) switchTo(choose(_state.value.formats))
    }

    /** null = otomatis. Pilihan diingat untuk sesi berikutnya. */
    fun selectFormat(format: UvcFormat?) {
        prefs.edit().putString("format", format?.key).apply()
        _state.update { it.copy(auto = format == null) }
        switchTo(choose(_state.value.formats))
    }

    /** Pilihan pengguna kalau capture card ini mendukungnya, selain itu yang paling cocok. */
    private fun choose(formats: List<UvcFormat>): UvcFormat? {
        val saved = prefs.getString("format", null)
        return formats.firstOrNull { it.key == saved } ?: pickUvcFormat(formats, shortSide, wantedFps)
    }

    private fun sizeOf(f: UvcFormat): Size? = rawSizes
        .firstOrNull { it.width == f.width && it.height == f.height && isMjpeg(it) == f.mjpeg && f.fps in fpsOf(it) }
        // Tanpa fps yang disebut, pustaka selalu memakai fps tertinggi.
        ?.clone()?.also { it.fps = f.fps }

    private fun fpsOf(s: Size): List<Int> = s.fpsList.orEmpty().filter { it > 0 }.ifEmpty { listOf(s.fps.coerceAtLeast(1)) }

    private fun switchTo(format: UvcFormat?) {
        if (format == null || format == _state.value.selected) return
        val size = sizeOf(format) ?: return
        _state.update { it.copy(selected = format) }
        val h = helper ?: return
        if (!cameraOpen) return
        runCatching {
            surface?.let { h.removeSurface(it) }
            h.stopPreview()
            h.setPreviewSize(size)
            h.startPreview()
            attachSurfaceIfReady()
            boostDecoder()
        }.onFailure { _events.tryEmit(UvcEvent.Error(it.message.orEmpty())) }
    }

    /**
     * Pustaka membuka gambar MJPEG di satu thread dengan prioritas biasa. Dinaikkan supaya tidak kalah
     * oleh pekerjaan lain; kalau thread ini tertinggal, gambar mengantre dan telat.
     */
    private fun boostDecoder() {
        listOf(500L, 2_000L).forEach { wait ->
            main.postDelayed({
                Thread {
                    java.io.File("/proc/self/task").listFiles().orEmpty().forEach { t ->
                        runCatching {
                            if (java.io.File(t, "comm").readText().trim() == "preview_thread") {
                                Process.setThreadPriority(t.name.toInt(), Process.THREAD_PRIORITY_URGENT_DISPLAY)
                            }
                        }
                    }
                }.start()
            }, wait)
        }
    }

    val isReady: Boolean get() = _state.value.status == UvcStatus.Ready

    // ---------------------------------------------------------------- VideoSource

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        this.surfaceTexture = surfaceTexture
        if (running) return
        surfaceTexture.setDefaultBufferSize(width, height)
        surface = Surface(surfaceTexture)
        running = true
        main.post { attachSurfaceIfReady() }
    }

    override fun stop() {
        running = false
        val s = surface ?: return
        main.post {
            runCatching { helper?.removeSurface(s) }
            s.release()
        }
        surface = null
    }

    override fun release() {
        // Sumber dipakai ulang; tidak dilepas saat ganti sumber.
    }

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    // ---------------------------------------------------------------- Callback UVC

    private fun attachSurfaceIfReady() {
        val s = surface ?: return
        if (!cameraOpen) return
        // Permukaan seukuran gambar capture card, supaya tidak diperkecil dulu.
        _state.value.selected?.let { f -> runCatching { surfaceTexture?.setDefaultBufferSize(f.width, f.height) } }
        runCatching { helper?.addSurface(s, false) }
    }

    private val callback = object : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            _state.update { it.copy(status = UvcStatus.WaitingPermission, deviceName = device.productName ?: device.deviceName) }
            _events.tryEmit(UvcEvent.Attached)
            helper?.selectDevice(device) // memicu dialog izin USB
        }

        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            _state.update { it.copy(status = UvcStatus.Opening) }
            runCatching { helper?.openCamera() }
                .onFailure { _state.update { s -> s.copy(status = UvcStatus.Error) } }
        }

        override fun onCameraOpen(device: UsbDevice) {
            cameraOpen = true
            val h = helper ?: return
            rawSizes = runCatching { h.supportedSizeList }.getOrNull().orEmpty()
            val formats = rawSizes
                .flatMap { z -> usefulFps(fpsOf(z)).map { fps -> UvcFormat(z.width, z.height, fps, isMjpeg(z)) } }
                .distinct()
                .sortedWith(compareByDescending<UvcFormat> { it.width * it.height }.thenByDescending { it.mjpeg }.thenByDescending { it.fps })
            val chosen = choose(formats)
            chosen?.let(::sizeOf)?.let { runCatching { h.setPreviewSize(it) } }
            runCatching { h.startPreview() }
            _state.update { it.copy(status = UvcStatus.Ready, formats = formats, selected = chosen, auto = chosen?.key != prefs.getString("format", null)) }
            attachSurfaceIfReady()
            boostDecoder()
        }

        override fun onCameraClose(device: UsbDevice) {
            cameraOpen = false
        }

        override fun onDeviceClose(device: UsbDevice) {
            cameraOpen = false
        }

        override fun onDetach(device: UsbDevice) {
            cameraOpen = false
            rawSizes = emptyList()
            _state.update { UvcState(status = UvcStatus.Idle) }
            _events.tryEmit(UvcEvent.Detached)
        }

        override fun onCancel(device: UsbDevice) {
            _state.update { it.copy(status = UvcStatus.Error) }
            _events.tryEmit(UvcEvent.Error("permission"))
        }
    }

    private fun isMjpeg(size: Size): Boolean =
        size.type == UVCCamera.UVC_VS_FRAME_MJPEG || size.type == UVCCamera.UVC_VS_FORMAT_MJPEG
}
