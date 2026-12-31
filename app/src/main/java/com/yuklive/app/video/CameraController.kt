package com.yuklive.app.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.RggbChannelVector
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.input.video.CameraCallbacks
import com.pedro.encoder.input.video.CameraHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class LensKind { Back, UltraWide, Tele, Front }

data class CameraLens(
    val cameraId: String,
    val physicalId: String?,
    val kind: LensKind,
    /** Perbandingan focal length terhadap kamera utama (mis. 0.6x, 1x, 3x). */
    val zoomFactor: Float,
)

enum class WhiteBalance(val awbMode: Int?) {
    Auto(CaptureRequest.CONTROL_AWB_MODE_AUTO),
    Daylight(CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
    Cloudy(CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    Indoor(CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
    Fluorescent(CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT),
    Locked(null),
}

data class CameraUiState(
    val lenses: List<CameraLens> = emptyList(),
    val selected: CameraLens? = null,
    val zoom: Float = 1f,
    val zoomRange: ClosedFloatingPointRange<Float> = 1f..1f,
    val exposure: Int = 0,
    val exposureRange: IntRange = 0..0,
    val torch: Boolean = false,
    val torchAvailable: Boolean = false,
    val focusLocked: Boolean = false,
    val whiteBalance: WhiteBalance = WhiteBalance.Auto,
    val stabilization: Boolean = false,
    val isOpen: Boolean = false,
    // ---- Manual (Camera2 MANUAL_SENSOR)
    val manualSupported: Boolean = false,
    val isoRange: IntRange = 100..1600,
    /** Rentang shutter (ns), dibatasi agar tidak menurunkan fps. */
    val shutterRange: LongRange = 125_000L..33_333_333L,
    val minFocusDiopter: Float = 0f,
    val manual: ManualCamera = ManualCamera(),
    val zoomSpeed: ZoomSpeed = ZoomSpeed.Medium,
)

/** Rentang fps kamera yang paling dekat dengan [target] tanpa melebihinya, dan paling tetap. Kalau semuanya melebihi, yang paling lambat. */
internal fun pickFpsRange(ranges: List<Pair<Int, Int>>, target: Int): Pair<Int, Int>? =
    ranges.filter { it.second <= target }.maxWithOrNull(compareBy({ it.second }, { it.first })) ?: ranges.minWithOrNull(compareBy({ it.second }, { -it.first }))

/** Kecepatan zoom halus dalam kelipatan dua per detik (1 = dari 1x ke 2x dalam sekitar satu detik). */
enum class ZoomSpeed(val octavesPerSecond: Float) { Slow(0.22f), Medium(0.6f), Fast(1.6f) }

/** Gerak zoom: posisi dan kecepatan dalam log2, supaya mulai dan berhentinya halus. */
internal class ZoomGlide {
    private var position = 0f
    private var velocity = 0f
    private var goal: Float? = null
    private var direction = 0
    private var speed = 1f
    /** Mengikuti jari: langsung menyusul, tanpa ancang-ancang. */
    private var quick = false

    val done: Boolean get() = goal == null && direction == 0 && abs(velocity) < 0.002f

    fun sync(level: Float) {
        position = log2(level.coerceAtLeast(0.05f))
        velocity = 0f
        goal = null
        direction = 0
    }

    fun goalOr(level: Float): Float = goal?.let { 2f.pow(it) } ?: level

    fun goTo(level: Float, octavesPerSecond: Float, follow: Boolean = false) {
        goal = log2(level.coerceAtLeast(0.05f))
        direction = 0
        speed = octavesPerSecond
        quick = follow
    }

    fun hold(dir: Int, octavesPerSecond: Float) {
        direction = dir
        goal = null
        speed = octavesPerSecond
        quick = false
    }

    /** Maju [dt] detik. @return zoom yang harus dipasang sekarang. */
    fun step(dt: Float, range: ClosedFloatingPointRange<Float>): Float {
        val low = log2(range.start.coerceAtLeast(0.05f))
        val high = log2(range.endInclusive.coerceAtLeast(range.start + 0.001f))
        val target = goal?.coerceIn(low, high)
        // Hasil kali keduanya paling besar 0,25: berhenti pas di tujuan, tidak kelewatan lalu mundur lagi.
        val approach = if (quick) 12f else 2.7f
        val ease = if (quick) 0.02f else 0.09f
        val wanted = when {
            target != null -> ((target - position) * approach).coerceIn(-speed, speed)
            // Mendekati ujung rentang: melambat dulu, tidak berhenti mendadak.
            direction > 0 -> ((high - position) * approach).coerceIn(0f, speed)
            direction < 0 -> ((low - position) * approach).coerceIn(-speed, 0f)
            else -> 0f
        }
        velocity += (wanted - velocity) * (1f - exp(-dt / ease))
        position = (position + velocity * dt).coerceIn(low, high)
        if (target != null && abs(target - position) < 0.0015f && abs(velocity) < 0.02f) {
            position = target
            velocity = 0f
            goal = null
        }
        return 2f.pow(position)
    }
}

/** Pengaturan manual; null = otomatis. */
data class ManualCamera(
    val iso: Int? = null,
    val shutterNs: Long? = null,
    /** Fokus manual (diopter: 0 = jauh/tak hingga). */
    val focus: Float? = null,
    /** White balance manual (Kelvin). */
    val kelvin: Int? = null,
) {
    val exposureManual: Boolean get() = iso != null || shutterNs != null
}

/** Preset kamera yang disimpan pengguna (mis. "Siang outdoor", "Lampu ring"). */
data class CameraPreset(
    val name: String,
    val lensKind: LensKind?,
    val zoom: Float,
    val exposure: Int,
    val whiteBalance: WhiteBalance,
    val stabilization: Boolean,
    val manual: ManualCamera,
)

sealed interface CameraEvent {
    data object InUseByOtherApp : CameraEvent
    data class Error(val detail: String) : CameraEvent
}

/**
 * Membungkus Camera2Source milik RootEncoder: pemilihan lensa (depan/belakang/ultrawide/tele)
 * dan kontrol manual (zoom, fokus, exposure, white balance, stabilisasi, torch).
 */
@Singleton
class CameraController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val source = Camera2Source(context)

    /**
     * Kamera untuk mesin siaran. Fps yang sanggup dipakai kameranya ditentukan sebelum dibuka: menggantinya setelah
     * terbuka membuat gambarnya beku sebentar.
     */
    val output: VideoSource = object : VideoSource() {
        override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = source.init(width, height, fps, rotation)
        override fun start(surfaceTexture: SurfaceTexture) {
            this.surfaceTexture = surfaceTexture
            source.fps = fpsRange()?.upper ?: fps
            source.start(surfaceTexture)
        }
        override fun stop() = source.stop()
        override fun release() = source.release()
        override fun isRunning(): Boolean = source.isRunning()
        override fun getOrientationConfig() = source.getOrientationConfig()
    }

    /** Kamera kedua; dipakai bersama kamera utama. */
    val second = SecondCamera(context, { _state.value.selected }, { _state.value.lenses })

    /** Fps stream: menentukan durasi frame (dan batas shutter) saat exposure manual. */
    @Volatile var targetFps: Int = 30
    /** Ukuran gambar yang diminta dari kamera. Sebagian kamera hanya bisa 60 fps di ukuran kecil. */
    @Volatile var targetSize = 1920 to 1080
    private val frameNs: Long get() = 1_000_000_000L / targetFps.coerceIn(15, 120)

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val main = Handler(Looper.getMainLooper())

    private val prefs = context.getSharedPreferences("camera_presets", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<CameraEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<CameraEvent> = _events.asSharedFlow()

    init {
        val lenses = runCatching { discoverLenses() }.getOrDefault(emptyList())
        _state.update { it.copy(zoomSpeed = ZoomSpeed.entries.firstOrNull { s -> s.name == prefs.getString("zoomSpeed", null) } ?: ZoomSpeed.Medium, lenses = lenses, selected = lenses.firstOrNull { l -> l.kind == LensKind.Back } ?: lenses.firstOrNull()) }
        source.setCameraCallback(object : CameraCallbacks {
            override fun onCameraChanged(facing: CameraHelper.Facing) = refreshCapabilities()
            override fun onCameraOpened() {
                main.post {
                    _state.update { it.copy(isOpen = true) }
                    refreshCapabilities()
                    // Kamera dibuka ulang → terapkan lagi pengaturan manual.
                    main.postDelayed({ applyManual() }, 400)
                }
            }
            override fun onCameraDisconnected() {
                _state.update { it.copy(isOpen = false) }
            }
            override fun onCameraError(error: String) {
                val inUse = error.contains("in use", true) || error.contains("ERROR_CAMERA_IN_USE", true) ||
                    error.contains("max cameras", true) || error.contains("disabled", true)
                _state.update { it.copy(isOpen = false) }
                _events.tryEmit(if (inUse) CameraEvent.InUseByOtherApp else CameraEvent.Error(error))
            }
        })
    }

    /**
     * Sebelum kamera dinyalakan: langsung ke arah lensa pilihan. Pustaka selalu mulai dari kamera belakang, padahal
     * kamera belakang bisa sedang dipakai kamera kedua.
     */
    fun aim() {
        val lens = _state.value.selected ?: return
        if (source.isRunning()) return
        val want = if (lens.kind == LensKind.Front) CameraHelper.Facing.FRONT else CameraHelper.Facing.BACK
        if (source.getCameraFacing() != want) source.switchCamera()
    }

    /** Dipanggil setelah kamera mulai jalan supaya lensa pilihan pengguna dipakai. */
    fun applySelectedLens() {
        val lens = _state.value.selected ?: return
        if (!source.isRunning()) return
        runCatching {
            if (source.getCurrentCameraId() != lens.cameraId) {
                source.openCameraId(lens.cameraId)
                appliedPhysical = null
            }
            if (lens.physicalId != appliedPhysical && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                source.openPhysicalCamera(lens.physicalId)
                appliedPhysical = lens.physicalId
            }
        }
    }

    /** Kamera ditutup (ganti sumber / preview berhenti): pemilihan lensa harus diterapkan ulang. */
    fun onClosed() {
        gliding = false
        appliedPhysical = null
        _state.update { it.copy(isOpen = false, torch = false) }
    }

    private var appliedPhysical: String? = null

    companion object {
        /** Kecepatan saat zoom mengikuti jari (penggeser atau cubitan). */
        private const val FOLLOW_SPEED = 7f
        val ZOOM_PRESETS = listOf(0.6f, 1f, 2f, 3f, 5f, 10f)
    }

    fun selectLens(lens: CameraLens) {
        gliding = false
        second.beforeMain(lens)
        _state.update { it.copy(selected = lens, torch = false, focusLocked = false, whiteBalance = WhiteBalance.Auto) }
        applySelectedLens()
    }

    // ---------------------------------------------------------------- Zoom halus

    /**
     * Zoom selalu bergerak mulus menuju tujuannya, dengan percepatan di awal dan perlambatan di akhir.
     * Dihitung dalam skala perkalian, jadi 1x ke 2x terasa sama cepatnya dengan 2x ke 4x.
     */
    private val glide = ZoomGlide()
    private var gliding = false
    private var lastFrame = 0L
    private var lastApplied = 0L

    private val zoomFrame = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            val st = _state.value
            if (!gliding || !source.isRunning()) {
                gliding = false
                return
            }
            val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastFrame = now
            val level = glide.step(dt, st.zoomRange)
            val done = glide.done
            // Layar 120 Hz: kamera cukup menerima 60 perubahan per detik.
            if (done || now - lastApplied >= 15_000_000L) {
                lastApplied = now
                applyZoom(level)
            }
            if (done) gliding = false else Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun startGlide() {
        if (gliding || !source.isRunning()) return
        glide.sync(zoomNow())
        gliding = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(zoomFrame)
    }

    private fun applyZoom(level: Float) = runIfOpen {
        source.setZoom(level)
        _state.update { it.copy(zoom = zoomNow()) }
    }

    /** Pustaka kamera melaporkan 0 selama zoom belum pernah diatur, padahal gambarnya 1x. */
    private fun zoomNow(): Float = source.getZoom().takeIf { it > 0f } ?: 1f

    fun setZoomSpeed(speed: ZoomSpeed) {
        _state.update { it.copy(zoomSpeed = speed) }
        prefs.edit().putString("zoomSpeed", speed.name).apply()
    }

    /** Menuju [level] dengan kecepatan pilihan pengguna. */
    fun zoomTo(level: Float) {
        startGlide()
        glide.goTo(level, _state.value.zoomSpeed.octavesPerSecond)
    }

    /** Selama tombol ditahan: [direction] 1 = mendekat, -1 = menjauh, 0 = dilepas (berhenti perlahan). */
    fun zoomHold(direction: Int) {
        if (direction != 0) startGlide()
        glide.hold(direction, _state.value.zoomSpeed.octavesPerSecond)
    }

    /** Mengikuti jari (penggeser): cepat, tapi tetap tanpa patah-patah. */
    fun setZoom(level: Float) {
        startGlide()
        glide.goTo(level, FOLLOW_SPEED, follow = true)
    }

    /** Zoom relatif (dari gestur cubit). */
    fun zoomBy(factor: Float) {
        startGlide()
        val r = _state.value.zoomRange
        glide.goTo((glide.goalOr(_state.value.zoom) * factor).coerceIn(r.start, r.endInclusive), FOLLOW_SPEED, follow = true)
    }

    /** Fokus di titik (x, y) pada [view] preview. */
    fun focusAt(view: View, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0)
        tapToFocus(view, ev)
        ev.recycle()
    }

    fun tapToFocus(view: View, event: MotionEvent) = runIfOpen {
        source.tapToFocus(view, event)
        source.tapToMeterExposure(view, event)
        _state.update { it.copy(focusLocked = false) }
    }

    fun setFocusLocked(locked: Boolean) = runIfOpen {
        if (locked) source.disableAutoFocus() else source.enableAutoFocus()
        _state.update { it.copy(focusLocked = locked) }
    }

    fun setExposure(level: Int) = runIfOpen {
        source.setExposure(level)
        _state.update { it.copy(exposure = source.getExposure()) }
    }

    fun setTorch(on: Boolean) = runIfOpen {
        if (on) source.enableLantern() else source.disableLantern()
        _state.update { it.copy(torch = source.isLanternEnabled()) }
    }

    fun setWhiteBalance(wb: WhiteBalance) = runIfOpen {
        if (wb == WhiteBalance.Locked) {
            source.enableWhiteBalanceLock()
        } else {
            source.disableWhiteBalanceLock()
            wb.awbMode?.let { source.enableAutoWhiteBalance(it) }
        }
        _state.update { it.copy(whiteBalance = wb) }
    }

    fun setStabilization(on: Boolean) = runIfOpen {
        val ok = if (on) {
            source.enableVideoStabilization() || source.enableOpticalVideoStabilization()
        } else {
            source.disableVideoStabilization()
            source.disableOpticalVideoStabilization()
            false
        }
        _state.update { it.copy(stabilization = on && ok) }
    }

    // ---------------------------------------------------------------- Manual

    fun setManual(update: (ManualCamera) -> ManualCamera) {
        _state.update { it.copy(manual = update(it.manual)) }
        applyManual()
    }

    fun resetManual() = setManual { ManualCamera() }

    private fun applyManual() = runIfOpen {
        val st = _state.value
        val m = st.manual
        source.setCustomRequest { b ->
            if (m.exposureManual && st.manualSupported) {
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                b.set(CaptureRequest.SENSOR_SENSITIVITY, (m.iso ?: 400).coerceIn(st.isoRange.first, st.isoRange.last))
                val exp = (m.shutterNs ?: 16_666_666L).coerceIn(st.shutterRange.first, st.shutterRange.last)
                    .coerceAtMost(frameNs)
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, frameNs)
            } else {
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            // Hanya kalau berbeda, mis. setelah pindah lensa: menggantinya memulai ulang kamera di sebagian HP.
            fpsRange()?.takeIf { it != b.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE) }?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
            if (m.focus != null && st.minFocusDiopter > 0f) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                b.set(CaptureRequest.LENS_FOCUS_DISTANCE, m.focus.coerceIn(0f, st.minFocusDiopter))
            } else if (!st.focusLocked) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }
            if (m.kelvin != null) {
                val g = kelvinGains(m.kelvin)
                b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
                b.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_FAST)
                b.set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(g[0], g[1], g[1], g[2]))
            } else if (st.whiteBalance != WhiteBalance.Locked) {
                b.set(CaptureRequest.CONTROL_AWB_MODE, st.whiteBalance.awbMode ?: CaptureRequest.CONTROL_AWB_MODE_AUTO)
            }
        }
    }

    /**
     * Kecepatan kamera. Kalau kameranya tidak punya fps siaran (mis. 60), pustaka memakai pilihan pertama di daftar HP,
     * yang di sebagian HP hanya belasan fps atau kurang.
     */
    private fun fpsRange(): Range<Int>? = runCatching {
        val chars = manager.getCameraCharacteristics(_state.value.selected?.cameraId ?: source.getCurrentCameraId())
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        val shortest = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputMinFrameDuration(SurfaceTexture::class.java, Size(targetSize.first, targetSize.second)) ?: 0L
        // 33.333.333 ns = 30 fps; dibulatkan supaya tidak menjadi 29.
        val most = if (shortest > 0) ((1_000_000_000L + shortest / 2) / shortest).toInt() else Int.MAX_VALUE
        pickFpsRange(ranges.map { it.lower to it.upper }, minOf(targetFps, most))?.let { (lower, upper) -> Range(lower, upper) }
    }.getOrNull()

    /** Perkiraan gain RGB untuk suhu warna (Kelvin): makin rendah = kompensasi lampu kuning. */
    private fun kelvinGains(k: Int): FloatArray {
        val t = k.coerceIn(2000, 10000) / 100.0
        val r = if (t <= 66) 255.0 else (329.698727446 * Math.pow(t - 60, -0.1332047592)).coerceIn(0.0, 255.0)
        val g = if (t <= 66) (99.4708025861 * Math.log(t) - 161.1195681661).coerceIn(0.0, 255.0)
        else (288.1221695283 * Math.pow(t - 60, -0.0755148492)).coerceIn(0.0, 255.0)
        val b = if (t >= 66) 255.0 else if (t <= 19) 0.0 else (138.5177312231 * Math.log(t - 10) - 305.0447927307).coerceIn(1.0, 255.0)
        // Gain = kebalikan warna sumber cahaya, dinormalisasi ke hijau.
        return floatArrayOf((g / r).toFloat().coerceIn(0.5f, 4f), 1f, (g / b).toFloat().coerceIn(0.5f, 4f))
    }

    // ---------------------------------------------------------------- Preset

    private val _presets = MutableStateFlow(loadPresets())
    val presets: StateFlow<List<CameraPreset>> = _presets.asStateFlow()

    fun savePreset(name: String) {
        val st = _state.value
        val p = CameraPreset(name, st.selected?.kind, st.zoom, st.exposure, st.whiteBalance, st.stabilization, st.manual)
        _presets.update { (it.filterNot { x -> x.name == name } + p).take(12) }
        storePresets()
    }

    fun deletePreset(name: String) {
        _presets.update { it.filterNot { x -> x.name == name } }
        storePresets()
    }

    fun applyPreset(p: CameraPreset) {
        val lens = p.lensKind?.let { k -> _state.value.lenses.firstOrNull { it.kind == k } }
        val otherLens = lens != null && lens != _state.value.selected
        if (otherLens) selectLens(lens)
        _state.update { it.copy(whiteBalance = p.whiteBalance, manual = p.manual) }
        main.postDelayed({
            // Lensa yang sama: zoom-nya bergeser halus seperti operator kamera.
            if (otherLens) setZoom(p.zoom) else zoomTo(p.zoom)
            setExposure(p.exposure)
            setStabilization(p.stabilization)
            if (p.whiteBalance != WhiteBalance.Auto) setWhiteBalance(p.whiteBalance)
            applyManual()
        }, if (otherLens) 700 else 0)
    }

    private fun storePresets() {
        val arr = org.json.JSONArray()
        _presets.value.forEach { p ->
            arr.put(
                org.json.JSONObject().put("name", p.name).put("lens", p.lensKind?.name ?: "").put("zoom", p.zoom.toDouble())
                    .put("ev", p.exposure).put("wb", p.whiteBalance.name).put("stab", p.stabilization)
                    .put("iso", p.manual.iso ?: -1).put("shutter", p.manual.shutterNs ?: -1L)
                    .put("focus", p.manual.focus?.toDouble() ?: -1.0).put("kelvin", p.manual.kelvin ?: -1),
            )
        }
        prefs.edit().putString("list", arr.toString()).apply()
    }

    private fun loadPresets(): List<CameraPreset> = runCatching {
        val arr = org.json.JSONArray(prefs.getString("list", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            CameraPreset(
                name = o.getString("name"),
                lensKind = LensKind.entries.firstOrNull { it.name == o.optString("lens") },
                zoom = o.optDouble("zoom", 1.0).toFloat(),
                exposure = o.optInt("ev", 0),
                whiteBalance = WhiteBalance.entries.firstOrNull { it.name == o.optString("wb") } ?: WhiteBalance.Auto,
                stabilization = o.optBoolean("stab", false),
                manual = ManualCamera(
                    iso = o.optInt("iso", -1).takeIf { it > 0 },
                    shutterNs = o.optLong("shutter", -1L).takeIf { it > 0 },
                    focus = o.optDouble("focus", -1.0).takeIf { it >= 0 }?.toFloat(),
                    kelvin = o.optInt("kelvin", -1).takeIf { it > 0 },
                ),
            )
        }
    }.getOrDefault(emptyList())

    private fun refreshCapabilities() {
        runCatching {
            val range: Range<Float> = source.getZoomRange()
            val id = source.getCurrentCameraId()
            val chars = manager.getCameraCharacteristics(id)
            val ae = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val manualOk = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            val iso = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val exp = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            _state.update {
                it.copy(
                    manualSupported = manualOk,
                    isoRange = if (iso != null) iso.lower..iso.upper else 100..1600,
                    shutterRange = if (exp != null) exp.lower..minOf(exp.upper, frameNs) else 125_000L..frameNs,
                    minFocusDiopter = minFocus,
                    zoom = zoomNow(),
                    zoomRange = range.lower..range.upper,
                    exposure = source.getExposure(),
                    exposureRange = if (ae != null) ae.lower..ae.upper else 0..0,
                    torchAvailable = flash,
                )
            }
        }
    }

    private inline fun runIfOpen(block: () -> Unit) {
        if (source.isRunning()) runCatching(block)
    }

    // ---------------------------------------------------------------- Deteksi lensa

    private fun discoverLenses(): List<CameraLens> {
        data class Raw(val id: String, val physical: String?, val facing: Int?, val focal: Float)

        val raws = mutableListOf<Raw>()
        for (id in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(id)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: 0f
            raws += Raw(id, null, facing, focal)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && facing == CameraCharacteristics.LENS_FACING_BACK) {
                for (pid in chars.physicalCameraIds) {
                    val pf = runCatching {
                        manager.getCameraCharacteristics(pid)
                            .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
                    }.getOrNull() ?: continue
                    raws += Raw(id, pid, facing, pf)
                }
            }
        }

        val mainBack = raws.firstOrNull { it.facing == CameraCharacteristics.LENS_FACING_BACK && it.physical == null }
        val result = mutableListOf<CameraLens>()
        mainBack?.let { result += CameraLens(it.id, null, LensKind.Back, 1f) }

        val mainFocal = mainBack?.focal?.takeIf { it > 0f } ?: 1f
        raws.filter { it.facing == CameraCharacteristics.LENS_FACING_BACK && it !== mainBack && it.focal > 0f }
            .forEach { r ->
                val ratio = r.focal / mainFocal
                val kind = when {
                    ratio < 0.8f -> LensKind.UltraWide
                    ratio > 1.6f -> LensKind.Tele
                    else -> null
                }
                if (kind != null && result.none { it.kind == kind }) {
                    result += CameraLens(r.id, r.physical, kind, ratio)
                }
            }

        raws.firstOrNull { it.facing == CameraCharacteristics.LENS_FACING_FRONT }?.let {
            result += CameraLens(it.id, null, LensKind.Front, 1f)
        }
        return result.sortedBy { it.kind.ordinal }
    }
}
