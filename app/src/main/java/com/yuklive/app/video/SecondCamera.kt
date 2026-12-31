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
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import com.pedro.encoder.input.sources.video.VideoSource
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SecondStatus { Off, Opening, Running, Refused }

/**
 * Kamera kedua yang menyala bersama kamera utama.
 *
 * Android punya daftar resmi "kamera yang boleh menyala bersamaan", tapi banyak HP mengosongkannya padahal bisa.
 * Karena itu daftarnya tidak dipakai untuk menolak: kameranya langsung dicoba, dan hasilnya diperiksa.
 * 1. Kamera kedua dibuka selagi kamera utama jalan.
 * 2. Kalau gagal atau kamera utamanya mati, keduanya dibuka dulu baru dijalankan, dengan gambar lebih kecil.
 *    Sebagian HP baru membagi tenaganya kalau tahu dari awal bahwa dua kamera akan dipakai.
 * 3. Kalau tetap gagal, kamera utama dikembalikan dan tidak dicoba lagi sampai diminta.
 *
 * Semua keadaan hanya disentuh di main thread.
 */
class SecondCamera(context: Context, private val mainLens: () -> CameraLens?, private val lenses: () -> List<CameraLens>) : VideoSource() {
    /** Yang dibutuhkan dari kamera utama; diisi mesin siaran. */
    interface Host {
        /** Kamera utama sedang dipakai siaran atau Preview. */
        fun mainWanted(): Boolean
        fun mainOpen(): Boolean
        /** Waktu gambar terakhir dari kamera utama; tidak berubah = gambarnya beku. */
        fun mainStamp(): Long
        fun stopMain()
        fun startMain()
    }

    var host: Host? = null

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val prefs = context.getSharedPreferences("second_camera", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow(SecondStatus.Off)
    val status: StateFlow<SecondStatus> = _status.asStateFlow()

    private val _choice = MutableStateFlow(LensKind.entries.firstOrNull { it.name == prefs.getString("lens", null) })
    /** Lensa pilihan pengguna; null = berlawanan arah dari kamera utama. */
    val choice: StateFlow<LensKind?> = _choice.asStateFlow()

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var surface: Surface? = null
    private var running = false
    private var openId: String? = null
    private var small = false
    private var frames = 0
    /** Kamera utama sedang dihentikan sebentar untuk percobaan ini. */
    private var held = false
    /** Bertambah setiap kali dibuka atau ditutup; jawaban dari pembukaan lama diabaikan. */
    private var turn = 0

    // ---------------------------------------------------------------- Pilihan

    /** Lensa yang bisa menemani kamera utama. Lensa di dalam kamera yang sama tidak bisa dibuka dua kali. */
    fun options(first: CameraLens? = mainLens()): List<CameraLens> = lenses().filter { it.cameraId != first?.cameraId }.distinctBy { it.cameraId }

    private fun pick(first: CameraLens? = mainLens()): CameraLens? {
        val can = options(first)
        val front = first?.kind == LensKind.Front
        return can.firstOrNull { it.kind == _choice.value }
            ?: can.firstOrNull { if (front) it.kind == LensKind.Back else it.kind == LensKind.Front }
            ?: can.firstOrNull()
    }

    fun choose(kind: LensKind?) {
        _choice.value = kind
        prefs.edit().putString("lens", kind?.name).apply()
        retry()
    }

    /** Coba lagi dari awal. */
    fun retry() {
        close()
        small = false
        _status.value = SecondStatus.Off
        if (running) later(300) { open(together = false) }
    }

    /** Kamera utama akan pindah ke [lens]: lepaskan dulu kalau sedang dipakai di sini, lalu ambil lensa lain. */
    fun beforeMain(lens: CameraLens) {
        if (!running || _status.value == SecondStatus.Refused) return
        if (openId != null && pick(lens)?.cameraId == openId) return
        close()
        _status.value = SecondStatus.Opening
        later(1_500) { open(together = false) }
    }

    // ---------------------------------------------------------------- VideoSource

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        if (running) stop()
        this.surfaceTexture = surfaceTexture
        running = true
        _status.value = SecondStatus.Opening
        surface = Surface(surfaceTexture)
        // Kamera utama didahulukan.
        later(if (host?.mainWanted() == true && host?.mainOpen() == false) 1_500 else 200) { open(together = false) }
    }

    override fun stop() {
        running = false
        close()
        surface?.release()
        surface = null
        if (_status.value != SecondStatus.Refused) _status.value = SecondStatus.Off
    }

    override fun release() = Unit
    override fun isRunning(): Boolean = running

    // ---------------------------------------------------------------- Membuka

    private fun later(ms: Long, task: () -> Unit) {
        val mine = turn
        main.postDelayed({ if (mine == turn && running) task() }, ms)
    }

    private fun close() {
        turn++
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        openId = null
        if (held) returnMain()
    }

    /** Kamera utama jangan ikut jadi korban. Ditunda sebentar: bisa jadi siarannya memang sedang ditutup. */
    private fun returnMain() {
        held = false
        val h = host ?: return
        main.postDelayed({ if (!held && h.mainWanted()) h.startMain() }, 500)
    }

    /** @param together true = buka kedua kamera dulu, baru jalankan gambarnya. Izin kamera sudah diminta sebelum Studio dibuka. */
    @SuppressLint("MissingPermission")
    private fun open(together: Boolean) {
        close()
        val lens = pick() ?: return refuse()
        val mine = turn
        small = together
        openId = lens.cameraId
        _status.value = SecondStatus.Opening
        val withMain = host?.mainWanted() == true
        if (together && withMain) {
            held = true
            host?.stopMain()
        }
        fun lost() {
            if (mine == turn) failed(together)
        }
        fun begin() {
            try {
                manager.openCamera(lens.cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (mine != turn) return camera.close()
                        device = camera
                        if (!together || !withMain) return show(camera, lens)
                        held = false
                        host?.startMain()
                        waitMain(camera, lens, SystemClock.elapsedRealtime() + 4_000)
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
        // Kamera utama perlu waktu untuk benar-benar dilepas.
        if (together && withMain) later(500, ::begin) else begin()
    }

    private fun waitMain(camera: CameraDevice, lens: CameraLens, until: Long) {
        if (host?.mainOpen() == true) return show(camera, lens)
        if (SystemClock.elapsedRealtime() > until) return failed(together = true)
        later(150) { waitMain(camera, lens, until) }
    }

    @Suppress("DEPRECATION")
    private fun show(camera: CameraDevice, lens: CameraLens) {
        val texture = surfaceTexture
        val target = surface
        if (texture == null || target == null) return
        val mine = turn
        frames = 0
        val chars = runCatching { manager.getCameraCharacteristics(lens.cameraId) }.getOrNull()
        val sizes = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        val size = pickSize(sizes, if (small) 540 else 720) ?: return failed(small)
        try {
            texture.setDefaultBufferSize(size.width, size.height)
            camera.createCaptureSession(listOf(target), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (mine != turn) return
                    session = s
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(target)
                            val focus = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                            if (chars?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(focus) == true) set(CaptureRequest.CONTROL_AF_MODE, focus)
                        }.build()
                        s.setRepeatingRequest(request, object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
                                if (mine == turn) frames++
                            }
                        }, main)
                    } catch (_: Exception) {
                        if (mine == turn) failed(small)
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    if (mine == turn) failed(small)
                }
            }, main)
        } catch (_: Exception) {
            return failed(small)
        }
        // Terbuka belum tentu jalan: kedua kamera harus benar-benar mengirim gambar.
        later(2_500) {
            val before = host?.mainStamp() ?: 0L
            later(1_000) { check(before) }
        }
    }

    private fun check(before: Long) {
        val h = host
        val mainFine = h == null || !h.mainWanted() || (h.mainOpen() && h.mainStamp().let { it == 0L || it != before })
        if (frames > 0 && mainFine) {
            _status.value = SecondStatus.Running
            later(WATCH_MS) { watch(missed = 0) }
            return
        }
        // Kamera utama terbuka tapi gambarnya beku: harus dimulai ulang.
        if (!mainFine) h?.stopMain()
        failed(small)
    }

    /** Kamera utama yang baru dipasang belakangan bisa gagal karena kamera kedua sudah menyala. */
    private fun watch(missed: Int) {
        val lost = host?.let { it.mainWanted() && !it.mainOpen() } == true
        if (lost && missed >= 1) return failed(small)
        later(WATCH_MS) { watch(if (lost) missed + 1 else 0) }
    }

    private fun failed(together: Boolean) {
        close()
        if (!running) return
        val mainWanted = host?.mainWanted() == true
        // Sempat berjalan lalu mati, mis. kamera direbut aplikasi lain, atau percobaan pertama yang gagal.
        if (!together && mainWanted) {
            _status.value = SecondStatus.Opening
            later(600) { open(together = true) }
        } else refuse()
    }

    private fun refuse() {
        close()
        _status.value = SecondStatus.Refused
        returnMain()
    }

    private companion object {
        const val WATCH_MS = 2_000L

        /** 16:9 terbesar yang sisi pendeknya tidak melebihi [side]; kalau tidak ada, yang terkecil. */
        fun pickSize(sizes: List<Size>, side: Int): Size? {
            val wide = sizes.filter { abs(it.width * 9 - it.height * 16) <= it.height / 10 }.ifEmpty { sizes }
            return wide.filter { it.height <= side }.maxByOrNull { it.width * it.height } ?: wide.minByOrNull { it.width * it.height }
        }
    }
}
