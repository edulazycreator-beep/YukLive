package com.yuklive.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.os.Handler
import android.util.Size
import android.view.Surface
import kotlin.math.min

/**
 * Capture card lewat kamera bawaan Android. Hanya sebagian HP yang mengenali kamera USB sendiri, tapi di sana jalur
 * ini bisa berhasil saat jalur USB langsung tidak.
 */
internal class SystemUsbCamera(context: Context, private val main: Handler, private val listener: Listener) {
    interface Listener {
        /** Kamera USB terbuka dan siap diberi permukaan. */
        fun onOpened(size: Size)
        fun onFrame()
        /** Dicabut, dipakai aplikasi lain, atau gagal dibuka. */
        fun onLost()
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var surface: Surface? = null
    /** Bertambah setiap kali dibuka atau ditutup; jawaban dari pembukaan lama diabaikan. */
    private var turn = 0

    fun find(): String? = runCatching {
        manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_EXTERNAL }
    }.getOrNull()

    fun watch(onAvailable: () -> Unit) {
        runCatching {
            manager.registerAvailabilityCallback(object : CameraManager.AvailabilityCallback() {
                override fun onCameraAvailable(cameraId: String) {
                    if (device == null && find() == cameraId) onAvailable()
                }
            }, main)
        }
    }

    /** Izin kamera sudah diperiksa pemanggil. */
    @SuppressLint("MissingPermission")
    fun open(id: String, shortSide: Int) {
        close()
        val mine = ++turn
        fun lost() {
            if (mine != turn) return
            close()
            listener.onLost()
        }
        try {
            val sizes = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val size = pick(sizes, shortSide) ?: return lost()
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (mine != turn) return camera.close()
                    device = camera
                    listener.onOpened(size)
                    connect()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    lost()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    lost()
                }
            }, main)
        } catch (_: Exception) {
            lost()
        }
    }

    /** null = berhenti menggambar. */
    fun show(target: Surface?) {
        if (surface === target) return
        surface = target
        runCatching { session?.close() }
        session = null
        connect()
    }

    @Suppress("DEPRECATION")
    private fun connect() {
        val camera = device ?: return
        val target = surface ?: return
        val mine = turn
        runCatching {
            camera.createCaptureSession(listOf(target), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (mine != turn || surface !== target) return
                    session = s
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(target) }.build()
                        s.setRepeatingRequest(request, object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) = listener.onFrame()
                        }, main)
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) = Unit
            }, main)
        }
    }

    fun close() {
        turn++
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
    }

    companion object {
        /** Terbesar yang tidak melebihi siaran; bentuk 16:9 didahulukan. */
        fun pick(sizes: List<Size>, shortSide: Int): Size? {
            val fits = sizes.filter { min(it.width, it.height) <= shortSide }.ifEmpty { sizes }
            return fits.sortedWith(compareByDescending<Size> { it.width * 9 == it.height * 16 }.thenByDescending { it.width * it.height }).firstOrNull()
        }
    }
}
