package com.yuklive.app.video

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Surface
import androidx.core.content.ContextCompat
import com.herohan.uvcapp.CameraException
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.serenegiant.usb.IFrameCallback
import com.serenegiant.usb.Size
import com.serenegiant.usb.UVCCamera
import com.serenegiant.usb.UVCParam
import com.yuklive.app.BuildConfig
import com.yuklive.app.core.settings.enumOr
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class UvcStatus { NoOtg, Idle, NeedCamera, WaitingPermission, Opening, Ready, Error }

enum class UvcProblem {
    /** Izin USB ditolak. */
    Denied,
    /** Dipakai aplikasi lain. */
    Busy,
    OpenFailed,
    /** Tidak menawarkan MJPEG atau YUYV. */
    NoFormat,
    /** Terbuka, tapi tidak ada gambar yang datang. */
    NoPicture,
}

/** Perhitungan bandwidth USB; Auto = menurut jenis HP dan hasil percobaan. */
enum class UvcBandwidth { Auto, On, Off }

/** Setelan lanjutan capture card. */
data class UvcOptions(
    /** Coba format lain sendiri kalau gambarnya tidak muncul. */
    val rescue: Boolean = true,
    val bandwidth: UvcBandwidth = UvcBandwidth.Auto,
    /** Lewat kamera bawaan Android, bukan langsung ke USB. */
    val system: Boolean = false,
    val allFormats: Boolean = false,
)

data class UvcDevice(val id: Int, val name: String)

data class UvcState(
    val status: UvcStatus = UvcStatus.Idle,
    val deviceName: String? = null,
    val formats: List<UvcFormat> = emptyList(),
    val selected: UvcFormat? = null,
    /** true = format dipilih aplikasi, mengikuti kualitas siaran. */
    val auto: Boolean = true,
    val problem: UvcProblem? = null,
    /** Gambar sedang mengalir. */
    val receiving: Boolean = false,
    /** Percobaan ke berapa dari berapa; 0 = belum perlu mencoba format lain. */
    val attempt: Int = 0,
    val attempts: Int = 0,
    val devices: List<UvcDevice> = emptyList(),
    val device: Int? = null,
    val options: UvcOptions = UvcOptions(),
    /** HP ini mengenali kamera USB sendiri, jadi jalur sistem bisa dipilih. */
    val systemSupported: Boolean = false,
    /** Izin sudah diminta beberapa kali, tapi Android tidak menampilkan pertanyaannya. */
    val unasked: Boolean = false,
)

sealed interface UvcEvent {
    data object Detached : UvcEvent
    data object Attached : UvcEvent
    data class Failed(val problem: UvcProblem) : UvcEvent
}

/**
 * Sumber video capture card USB (UVC) lewat USB OTG, memakai UVCAndroid (libuvc).
 * - Deteksi otomatis saat dicolok + minta izin USB.
 * - Pilih resolusi/format (MJPEG / YUYV), otomatis atau oleh pengguna.
 * - Memastikan gambarnya benar-benar datang. Banyak HP menerima sebuah format lalu tidak mengirim apa pun; format
 *   lain dicoba satu per satu, dan yang berhasil diingat untuk capture card itu.
 * - Memberi tahu engine saat dicabut supaya bisa fallback ke kamera HP.
 *
 * Semua keadaan hanya disentuh di main thread, kecuali penghitung gambar.
 */
@Singleton
class UvcVideoSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : VideoSource() {

    private val main = Handler(Looper.getMainLooper())
    private val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val prefs = context.getSharedPreferences("uvc_input", Context.MODE_PRIVATE)
    private var helper: ICameraHelper? = null
    private var surface: Surface? = null
    private var running = false
    private var cameraOpen = false
    private var rawSizes: List<Size> = emptyList()

    /** Capture card yang tercolok, dan yang sedang dipakai. */
    private val attached = LinkedHashMap<Int, UsbDevice>()
    private var device: UsbDevice? = null
    /** Bertambah setiap kali mulai lagi; pekerjaan tertunda dari sebelumnya diabaikan. */
    private var turn = 0
    private var plan: List<UvcTry> = emptyList()
    private var step = 0
    /** Semua percobaan sudah habis: tunggu saja, tanpa membuka ulang terus-menerus. */
    private var settled = false
    private var openFailures = 0
    private var stalls = 0
    private var closing = false
    /** Bandwidth yang dipakai saat capture card ini dibuka; hanya bisa diganti dengan membukanya lagi. */
    private var fixNow = false
    private var startedAt = 0L

    private val frames = AtomicInteger()
    @Volatile private var lastFrame = 0L
    private var counted = 0

    private val _state = MutableStateFlow(
        UvcState(
            status = if (usb == null) UvcStatus.NoOtg else UvcStatus.Idle, auto = prefs.getString("format", null) == null,
            options = UvcOptions(
                prefs.getBoolean("rescue", true), enumOr(prefs.getString("bandwidth", null).orEmpty(), UvcBandwidth.Auto),
                prefs.getBoolean("system", false), prefs.getBoolean("all", false),
            ),
        ),
    )
    val state: StateFlow<UvcState> = _state.asStateFlow()

    private val _fps = MutableStateFlow(0)
    /** Gambar yang benar-benar datang per detik. */
    val frameRate: StateFlow<Int> = _fps.asStateFlow()

    private val _events = MutableSharedFlow<UvcEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UvcEvent> = _events.asSharedFlow()

    /** Pernah terbuka sejak dicolok. Tetap true selagi format lain dicoba, supaya kotaknya tidak bongkar pasang. */
    private var opened = false
    val isReady: Boolean get() = opened

    /**
     * Mulai memantau colokan USB. Aman dipanggil berkali-kali. Harus dari main thread.
     * Tanda "mendukung USB OTG" dari HP tidak dipakai untuk menolak: sebagian HP tidak mencantumkannya padahal bisa.
     */
    fun startMonitoring() {
        if (usb == null) return
        if (helper != null) {
            if (_state.value.status == UvcStatus.NeedCamera) device?.let {
                turn++
                ask(it)
            }
            return
        }
        ContextCompat.registerReceiver(context, permission, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(screens)
        // Yang sudah tercolok sebelum aplikasi dibuka ikut dilaporkan lewat onAttach.
        helper = runCatching { CameraHelper().also { it.setStateCallback(callback) } }
            .onFailure { fail(UvcProblem.OpenFailed) }
            .getOrNull()
        _state.update { it.copy(systemSupported = context.packageManager.hasSystemFeature("android.hardware.camera.external") || system.find() != null) }
        system.watch {
            _state.update { it.copy(systemSupported = true) }
            if (_state.value.options.system) openSystem()
        }
        main.postDelayed(::watch, WATCH_MS)
    }

    // ---------------------------------------------------------------- Pilihan pengguna

    private var shortSide = 1080
    private var wantedFps = 30

    /** Kualitas siaran; menentukan format otomatis. */
    fun prefer(shortSide: Int, fps: Int) {
        if (this.shortSide == shortSide && wantedFps == fps) return
        this.shortSide = shortSide
        wantedFps = fps
        if (cameraOpen && _state.value.auto && !settled && step == 0) replan()
    }

    /** null = otomatis. Pilihan diingat untuk sesi berikutnya. */
    fun selectFormat(format: UvcFormat?) {
        prefs.edit().putString("format", format?.key).apply()
        device?.let { prefs.edit().remove(memory(it)).apply() }
        _state.update { it.copy(auto = format == null) }
        if (cameraOpen) replan() else retry()
    }

    fun setOptions(next: UvcOptions) {
        val old = _state.value.options
        if (next == old) return
        prefs.edit().putBoolean("rescue", next.rescue).putString("bandwidth", next.bandwidth.name).putBoolean("system", next.system).putBoolean("all", next.allFormats).apply()
        _state.update { it.copy(options = next, formats = if (cameraOpen) readFormats(next.allFormats) else it.formats) }
        if (next.copy(allFormats = old.allFormats) != old) retry()
    }

    /** Mulai lagi dari awal, seperti dicabut lalu dicolok. */
    fun retry() {
        device?.let { prefs.edit().remove(memory(it)).apply() }
        val next = device ?: attached.values.firstOrNull()
        if (_state.value.options.system) {
            close { openSystem() }
        } else {
            system.close()
            if (next != null) close { use(next) }
        }
    }

    fun useDevice(id: Int) {
        val next = attached[id]?.takeIf { it != device } ?: return
        prefs.edit().putString("device", keyOf(next)).apply()
        close { use(next) }
    }

    // ---------------------------------------------------------------- Izin

    private fun use(d: UsbDevice) {
        turn++
        device = d
        plan = emptyList()
        step = 0
        settled = false
        openFailures = 0
        stalls = 0
        closing = false
        _state.update { UvcState(UvcStatus.WaitingPermission, nameOf(d), auto = it.auto, options = it.options, systemSupported = it.systemSupported, devices = names(), device = d.deviceId) }
        asks = 0
        // Saat dicolok, Android bisa menampilkan "Buka OPhoneLive?" lebih dulu. Dua pertanyaan sekaligus saling menutup,
        // jadi ditunggu sebentar; menjawabnya juga memberi izin.
        if (!_state.value.options.system) return later(if (permitted(d)) 0 else ATTACH_WAIT_MS) { ask(d) }
        // Android perlu waktu sebentar untuk mengenali kamera yang baru dicolok.
        _state.update { it.copy(status = UvcStatus.Opening) }
        later(2_500) { if (!cameraOpen) openSystem() }
    }

    /**
     * Izinnya diminta sendiri, bukan lewat pustaka: pustaka berhenti bekerja sampai ada jawaban, dan di sebagian HP
     * jawabannya tidak pernah sampai. Karena itu izinnya juga diperiksa berkala.
     */
    private fun ask(d: UsbDevice) {
        val manager = usb ?: return
        // Tanpa izin kamera, Android menolak izin USB untuk kamera tanpa menampilkan pertanyaan apa pun.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _state.update { it.copy(status = UvcStatus.NeedCamera) }
            return later(1_000) { ask(d) }
        }
        if (permitted(d)) return select()
        _state.update { it.copy(status = UvcStatus.WaitingPermission) }
        // Pertanyaan yang diminta saat aplikasi tertutup jendela lain bisa hilang tanpa jawaban.
        if (!front) return later(400) { ask(d) }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val answer = PendingIntent.getBroadcast(context, 0, Intent(ACTION_PERMISSION).setPackage(context.packageName), flags)
        asks++
        askedAt = SystemClock.elapsedRealtime()
        questionSeen = false
        if (runCatching { manager.requestPermission(d, answer) }.isFailure) return fail(UvcProblem.Denied)
        val hadFocus = focused()
        var backAt = 0L
        fun wait() {
            if (_state.value.status != UvcStatus.WaitingPermission) return
            if (permitted(d)) return select()
            val now = SystemClock.elapsedRealtime()
            if (!front || hadFocus && !focused()) { // pertanyaannya sedang tampil di atas aplikasi
                questionSeen = true
                backAt = 0L
            } else {
                if (backAt == 0L) backAt = now
                val lost = if (questionSeen) now - backAt > ANSWER_WAIT_MS else now - askedAt > QUESTION_WAIT_MS
                if (lost && asks < MAX_ASKS) return ask(d)
                if (lost && !_state.value.unasked) _state.update { it.copy(unasked = true) }
            }
            later(500, ::wait)
        }
        later(500, ::wait)
    }

    private fun permitted(d: UsbDevice) = runCatching { usb?.hasPermission(d) }.getOrNull() == true

    /** Minta izin USB dari awal, atas permintaan pengguna. */
    fun askAgain() {
        val d = device
        if (d == null || opened || permitted(d)) return retry()
        turn++
        asks = 0
        _state.update { it.copy(status = UvcStatus.WaitingPermission, problem = null, unasked = false) }
        ask(d)
    }

    private var asks = 0
    private var askedAt = 0L
    /** Pertanyaan izin terakhir sempat tampil di layar. */
    private var questionSeen = false
    private var front = true
    private var screen: WeakReference<Activity>? = null

    private fun focused() = screen?.get()?.hasWindowFocus() ?: true

    private val screens = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            screen = WeakReference(activity)
            front = true
        }
        override fun onActivityPaused(activity: Activity) {
            if (screen == null || screen?.get() === activity) front = false
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private val permission = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val d = device ?: return
            if (_state.value.status != UvcStatus.WaitingPermission) return
            if (permitted(d)) return select()
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) return
            // Ditolak seketika tanpa ada yang sempat menjawab: itu penolakan dari sistem HP, bukan dari pengguna.
            if (!questionSeen && SystemClock.elapsedRealtime() - askedAt < 1_000 && asks < MAX_ASKS) {
                turn++
                later(ATTACH_WAIT_MS) { ask(d) }
            } else {
                fail(UvcProblem.Denied)
            }
        }
    }

    // ---------------------------------------------------------------- Membuka

    private fun defaultFix(): Boolean = when (_state.value.options.bandwidth) {
        UvcBandwidth.On -> true
        UvcBandwidth.Off -> false
        UvcBandwidth.Auto -> remembered()?.fix ?: (UVCCamera.getRecommendedPlatformQuirks() and UVCCamera.UVC_QUIRK_FIX_BANDWIDTH != 0)
    }

    private fun select() {
        val d = device ?: return
        closing = false
        fixNow = plan.getOrNull(step)?.fix ?: defaultFix()
        _state.update { it.copy(status = UvcStatus.Opening, receiving = false, unasked = false) }
        helper?.selectDevice(d)
        later(OPEN_MS) { if (!cameraOpen) openFailed(UvcProblem.OpenFailed) }
    }

    private fun openFailed(problem: UvcProblem) {
        if (closing) return
        if (++openFailures < 3) reopen(1_500) else fail(problem)
    }

    private fun fail(problem: UvcProblem) {
        turn++
        closing = true
        opened = false
        cameraOpen = false
        _state.update { it.copy(status = UvcStatus.Error, problem = problem, receiving = false) }
        _events.tryEmit(UvcEvent.Failed(problem))
    }

    /** Tutup lalu buka lagi, supaya jalur USB-nya benar-benar dilepas. */
    private fun reopen(wait: Long = 700) {
        turn++
        close(wait) { select() }
    }

    private fun close(wait: Long = 700, then: () -> Unit) {
        turn++
        val busy = device != null && _state.value.status.let { it != UvcStatus.WaitingPermission && it != UvcStatus.NeedCamera }
        closing = true
        cameraOpen = false
        system.close()
        _fps.value = 0
        surface?.let { s -> runCatching { helper?.removeSurface(s) } }
        if (busy) runCatching { helper?.closeCamera() }
        later(if (busy) wait else 0, then)
    }

    private fun later(ms: Long, task: () -> Unit) {
        val mine = turn
        main.postDelayed({ if (mine == turn) task() }, ms)
    }

    // ---------------------------------------------------------------- Format

    private fun readFormats(all: Boolean): List<UvcFormat> = rawSizes
        .flatMap { z -> (if (all) fpsOf(z) else usefulFps(fpsOf(z))).map { fps -> UvcFormat(z.width, z.height, fps, isMjpeg(z)) } }
        .distinct()
        .sortedWith(compareByDescending<UvcFormat> { it.width * it.height }.thenByDescending { it.mjpeg }.thenByDescending { it.fps })

    /** Pilihan pengguna, lalu yang dulu berhasil, lalu yang paling cocok untuk siaran. */
    private fun makePlan(): List<UvcTry> {
        val formats = readFormats(all = false)
        val saved = prefs.getString("format", null)
        val fixed = _state.value.options.bandwidth != UvcBandwidth.Auto
        val known = remembered()?.takeIf { t -> formats.any { it == t.format } && min(t.format.width, t.format.height) <= shortSide }
        val chosen = readFormats(all = true).firstOrNull { it.key == saved } ?: known?.format ?: pickUvcFormat(formats, shortSide, wantedFps) ?: return emptyList()
        val first = UvcTry(chosen, if (fixed) defaultFix() else known?.takeIf { it.format == chosen }?.fix ?: fixNow)
        return if (_state.value.options.rescue) uvcPlan(formats, first, !fixed) else listOf(first)
    }

    private fun replan() {
        plan = makePlan()
        step = 0
        settled = false
        play()
    }

    /** Putar percobaan yang sekarang. */
    private fun play() {
        val h = helper ?: return
        val t = plan.getOrNull(step) ?: return fail(UvcProblem.NoFormat)
        if (t.fix != fixNow) return reopen()
        val size = sizeOf(t.format) ?: return fail(UvcProblem.NoFormat)
        runCatching {
            surface?.let { h.removeSurface(it) }
            if (_state.value.selected != null) h.stopPreview()
            h.setPreviewSize(size)
            // Format RGBX diteruskan apa adanya, jadi menghitung gambar tidak menambah beban.
            h.setFrameCallback(onFrame, UVCCamera.PIXEL_FORMAT_RGBX)
            h.startPreview()
        }
        opened = true
        lastFrame = 0L
        startedAt = SystemClock.elapsedRealtime()
        _state.update {
            it.copy(
                status = UvcStatus.Ready, selected = t.format, auto = prefs.getString("format", null) == null, receiving = false,
                attempt = if (step > 0) step + 1 else 0, attempts = plan.size,
            )
        }
        attachSurfaceIfReady()
        boostDecoder()
    }

    private val onFrame = IFrameCallback { arrived() }

    private fun arrived() {
        frames.incrementAndGet()
        lastFrame = SystemClock.elapsedRealtime()
    }

    /** Sekali sedetik: hitung gambarnya, dan bertindak kalau tidak ada yang datang. */
    private fun watch() {
        main.postDelayed(::watch, WATCH_MS)
        val total = frames.get()
        val now = SystemClock.elapsedRealtime()
        _fps.value = if (cameraOpen) total - counted else 0
        counted = total
        if (!cameraOpen) return
        val last = lastFrame
        val flowing = last != 0L && now - last < STALL_MS
        if (flowing != _state.value.receiving) {
            _state.update { it.copy(receiving = flowing, problem = if (flowing) null else it.problem) }
            if (flowing) remember()
        }
        // Berjalan lancar cukup lama: gangguan sebelumnya dilupakan.
        if (flowing && now - startedAt > 60_000) {
            stalls = 0
            openFailures = 0
        }
        if (flowing || settled) return
        if (_state.value.options.system) {
            if (surface != null && now - maxOf(last, startedAt) > 2 * FIRST_FRAME_MS) giveUp()
            return
        }
        if (last == 0L) {
            if (now - startedAt > FIRST_FRAME_MS) next()
        } else if (now - last > STALL_MS) {
            // Tadinya jalan lalu berhenti, mis. kabel goyang atau sumber HDMI-nya mati.
            if (++stalls <= 3) reopen() else giveUp()
        }
    }

    private fun next() {
        if (step + 1 < plan.size) {
            step++
            reopen()
        } else giveUp()
    }

    /** Tidak ada yang berhasil: kembali ke percobaan pertama dan biarkan menyala, siapa tahu sumbernya baru dinyalakan. */
    private fun giveUp() {
        settled = true
        _state.update { it.copy(problem = UvcProblem.NoPicture, attempt = 0) }
        _events.tryEmit(UvcEvent.Failed(UvcProblem.NoPicture))
        if (step != 0) {
            step = 0
            reopen()
        }
    }

    private fun keyOf(d: UsbDevice) = "${d.vendorId}:${d.productId}"
    private fun memory(d: UsbDevice) = "ok:" + keyOf(d)

    /** Simpan percobaan yang berhasil kalau bukan yang pertama, supaya lain kali langsung dipakai. */
    private fun remember() {
        val t = plan.getOrNull(step) ?: return
        if (step > 0 && _state.value.auto) device?.let { prefs.edit().putString(memory(it), t.key).apply() }
    }

    private fun remembered(): UvcTry? {
        val text = device?.let { prefs.getString(memory(it), null) } ?: return null
        val f = readFormats(all = false).firstOrNull { text.startsWith(it.key + "|") }
        // Sebelum terbuka daftarnya belum ada, tapi bandwidth-nya sudah perlu diketahui.
        return UvcTry(f ?: UvcFormat(0, 0, 0, true), text.endsWith("|true"))
    }

    private fun sizeOf(f: UvcFormat): Size? = rawSizes
        .firstOrNull { it.width == f.width && it.height == f.height && isMjpeg(it) == f.mjpeg && f.fps in fpsOf(it) }
        // Tanpa fps yang disebut, pustaka selalu memakai fps tertinggi.
        ?.clone()?.also { it.fps = f.fps }

    private fun fpsOf(s: Size): List<Int> = s.fpsList.orEmpty().filter { it > 0 }.ifEmpty { listOf(s.fps.coerceAtLeast(1)) }

    /**
     * Pustaka membuka gambar MJPEG di satu thread dengan prioritas biasa. Dinaikkan supaya tidak kalah
     * oleh pekerjaan lain; kalau thread ini tertinggal, gambar mengantre dan telat.
     */
    private fun boostDecoder() {
        listOf(500L, 2_000L).forEach { wait ->
            main.postDelayed({
                Thread {
                    File("/proc/self/task").listFiles().orEmpty().forEach { t ->
                        runCatching {
                            if (File(t, "comm").readText().trim() == "preview_thread") {
                                Process.setThreadPriority(t.name.toInt(), Process.THREAD_PRIORITY_URGENT_DISPLAY)
                            }
                        }
                    }
                }.start()
            }, wait)
        }
    }

    // ---------------------------------------------------------------- Lewat kamera Android

    private val system: SystemUsbCamera = SystemUsbCamera(context, main, object : SystemUsbCamera.Listener {
        override fun onOpened(size: android.util.Size) {
            cameraOpen = true
            opened = true
            settled = false
            step = 0
            plan = emptyList()
            lastFrame = 0L
            startedAt = SystemClock.elapsedRealtime()
            _state.update { it.copy(status = UvcStatus.Ready, selected = UvcFormat(size.width, size.height, 30, true), formats = emptyList(), problem = null) }
            attachSurfaceIfReady()
        }

        override fun onFrame() = arrived()

        override fun onLost() {
            cameraOpen = false
            // Kalau dicabut, onDetach menyusul sebentar lagi.
            later(1_000) { fail(UvcProblem.OpenFailed) }
        }
    })

    private fun openSystem() {
        if (cameraOpen) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _state.update { it.copy(status = UvcStatus.NeedCamera) }
            return later(1_000, ::openSystem)
        }
        val id = system.find()
        if (id == null) {
            // Baru dilepas dari jalur USB: Android mengenalinya lagi setelah dicolok ulang.
            _state.update { it.copy(status = if (attached.isEmpty()) UvcStatus.Idle else UvcStatus.Error, problem = if (attached.isEmpty()) null else UvcProblem.OpenFailed) }
            return
        }
        _state.update { it.copy(status = UvcStatus.Opening, problem = null) }
        system.open(id, shortSide)
    }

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
            system.show(null)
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

    private fun attachSurfaceIfReady() {
        val s = surface ?: return
        if (!cameraOpen) return
        // Permukaan seukuran gambar capture card, supaya tidak diperkecil dulu.
        _state.value.selected?.let { f -> runCatching { surfaceTexture?.setDefaultBufferSize(f.width, f.height) } }
        if (_state.value.options.system) system.show(s) else runCatching { helper?.addSurface(s, false) }
    }

    // ---------------------------------------------------------------- Callback UVC

    private val callback = object : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            val known = attached.put(device.deviceId, device) != null
            _state.update { it.copy(devices = names()) }
            // Pustaka melaporkan capture card yang sama sekali lagi begitu izinnya diberikan.
            if (known) return
            val now = this@UvcVideoSource.device
            if (now == null) {
                use(device)
                _events.tryEmit(UvcEvent.Attached)
            } else if (!opened && keyOf(device) == prefs.getString("device", null)) useDevice(device.deviceId) // pilihan pengguna
        }

        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            if (!isCurrent(device) || closing || cameraOpen) return
            val param = UVCParam(null, if (fixNow) UVCCamera.UVC_QUIRK_FIX_BANDWIDTH else 0)
            runCatching { helper?.openCamera(param) }.onFailure { openFailed(UvcProblem.OpenFailed) }
        }

        override fun onCameraOpen(device: UsbDevice) {
            if (!isCurrent(device) || closing) return
            cameraOpen = true
            rawSizes = runCatching { helper?.supportedSizeList }.getOrNull().orEmpty()
            _state.update { it.copy(formats = readFormats(it.options.allFormats), selected = null) }
            if (plan.isEmpty()) plan = makePlan()
            play()
        }

        override fun onCameraClose(device: UsbDevice) {
            if (isCurrent(device)) cameraOpen = false
        }

        override fun onDeviceClose(device: UsbDevice) {
            if (!isCurrent(device) || closing) return
            // Pustaka menutup sendiri kalau formatnya ditolak. Kalau dicabut, onDetach menyusul sebentar lagi.
            cameraOpen = false
            later(600) { if (plan.isEmpty()) openFailed(UvcProblem.OpenFailed) else next() }
        }

        override fun onDetach(device: UsbDevice) {
            attached.remove(device.deviceId)
            _state.update { it.copy(devices = names()) }
            if (!isCurrent(device)) return
            turn++
            cameraOpen = false
            opened = false
            rawSizes = emptyList()
            this@UvcVideoSource.device = null
            system.close()
            _state.update { UvcState(auto = it.auto, options = it.options, systemSupported = it.systemSupported, devices = names()) }
            _events.tryEmit(UvcEvent.Detached)
            attached.values.firstOrNull()?.let(::use)
        }

        override fun onCancel(device: UsbDevice) {
            if (isCurrent(device) && _state.value.status == UvcStatus.Opening) openFailed(UvcProblem.Denied)
        }

        // Bawaan pustaka hanya menampilkan pesan singkat, lalu layarnya tertinggal di "Membuka".
        override fun onError(device: UsbDevice, e: CameraException) {
            if (isCurrent(device)) openFailed(if (e.code == CameraException.CAMERA_OPEN_ERROR_BUSY) UvcProblem.Busy else UvcProblem.OpenFailed)
        }
    }

    private fun isCurrent(d: UsbDevice) = d.deviceId == device?.deviceId

    private fun nameOf(d: UsbDevice): String = runCatching { d.productName }.getOrNull()?.trim()?.ifEmpty { null } ?: d.deviceName
    private fun names() = attached.values.map { UvcDevice(it.deviceId, nameOf(it)) }

    private fun isMjpeg(size: Size): Boolean =
        size.type == UVCCamera.UVC_VS_FRAME_MJPEG || size.type == UVCCamera.UVC_VS_FORMAT_MJPEG

    /** Keterangan untuk dikirim ke pengembang kalau capture card-nya tidak jalan. Tanpa data pribadi. */
    fun report(): String = buildString {
        val s = _state.value
        appendLine("OPhoneLive ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.HARDWARE}")
        appendLine("USB host: ${context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)}, kamera USB Android: ${s.systemSupported}")
        appendLine("Status: ${s.status}, masalah: ${s.problem ?: "-"}, gambar: ${frames.get()} (${_fps.value} per detik)")
        val camera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        appendLine("Izin kamera: $camera, izin USB: ${device?.let(::permitted) ?: "-"}, diminta: $asks kali, pertanyaannya tampil: $questionSeen")
        appendLine("Setelan: ${s.options}, bandwidth dihitung ulang: $fixNow")
        appendLine("Percobaan: ${plan.mapIndexed { i, t -> (if (i == step) "*" else "") + t.key }}")
        runCatching { usb?.deviceList?.values.orEmpty() }.getOrDefault(emptyList()).forEach { d ->
            appendLine("%04x:%04x %s, kelas %d/%d".format(d.vendorId, d.productId, nameOf(d), d.deviceClass, d.deviceSubclass))
            for (i in 0 until d.interfaceCount) d.getInterface(i).let { f ->
                val ends = (0 until f.endpointCount).joinToString { e -> f.getEndpoint(e).run { "${if (type == UsbConstants.USB_ENDPOINT_XFER_ISOC) "iso" else if (type == UsbConstants.USB_ENDPOINT_XFER_BULK) "bulk" else "lain"} $maxPacketSize" } }
                if (f.interfaceClass == UsbConstants.USB_CLASS_VIDEO) appendLine("  video ${f.id}.${f.alternateSetting}: $ends")
            }
        }
        append("Format: ${s.formats.joinToString { it.key }.ifEmpty { "-" }}")
    }

    private companion object {
        const val ACTION_PERMISSION = "com.yuklive.app.USB_PERMISSION"
        const val WATCH_MS = 1_000L
        const val ATTACH_WAIT_MS = 1_200L
        const val MAX_ASKS = 3
        /** Sebanyak ini tanpa pertanyaan di layar = permintaannya hilang. */
        const val QUESTION_WAIT_MS = 6_000L
        /** Jawabannya biasanya sampai seketika setelah pertanyaannya ditutup. */
        const val ANSWER_WAIT_MS = 1_500L
        const val OPEN_MS = 9_000L
        const val FIRST_FRAME_MS = 5_000L
        const val STALL_MS = 5_000L
    }
}
