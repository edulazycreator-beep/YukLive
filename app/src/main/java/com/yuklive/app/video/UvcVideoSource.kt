package com.yuklive.app.video

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import com.yuklive.app.core.settings.enumOr
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Standby = tercolok, tapi belum dipakai scene mana pun, jadi belum dibuka. */
enum class UvcStatus { NoOtg, Idle, Standby, NeedCamera, WaitingPermission, Opening, Ready, Error }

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
    /** Sama, selagi capture card lain menyala: jalur USB-nya kemungkinan penuh. */
    Crowded,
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
    val options: UvcOptions = UvcOptions(),
    /** HP ini mengenali kamera USB sendiri, jadi jalur sistem bisa dipilih. */
    val systemSupported: Boolean = false,
    /** Izin sudah diminta beberapa kali, tapi Android tidak menampilkan pertanyaannya. */
    val unasked: Boolean = false,
)

/**
 * Satu slot capture card USB (UVC), memakai UVCAndroid (libuvc). Slotnya diatur [UvcHub].
 * - Tiap kali dibuka memakai CameraHelper baru ([Session]) miliknya sendiri. Ganti format atau pulih dari gangguan
 *   berarti menutup sesi lama sampai jalur USB-nya lepas, lalu membuka yang baru; slot lain tidak tersentuh.
 * - Pilih resolusi/format (MJPEG / YUYV), otomatis atau oleh pengguna.
 * - Memastikan gambarnya benar-benar datang. Banyak HP menerima sebuah format lalu tidak mengirim apa pun; format
 *   lain dicoba satu per satu, dan yang berhasil diingat untuk capture card itu.
 *
 * Semua keadaan hanya disentuh di main thread, kecuali penghitung gambar.
 *
 * @param index 0 = slot A.
 */
class UvcVideoSource internal constructor(private val context: Context, private val hub: UvcHub, val index: Int) : VideoSource() {

    private val main = Handler(Looper.getMainLooper())
    /** Slot A meneruskan setelan versi lama, yang hanya mengenal satu capture card. */
    private val prefs = context.getSharedPreferences(if (index == 0) "uvc_input" else "uvc_input_${UvcHub.usbLetter(index).lowercase()}", Context.MODE_PRIVATE)
    private var session: Session? = null
    /** Sesi yang masih melepas jalur USB-nya; yang baru menunggu sampai selesai. */
    private var shutting: Session? = null
    private var surface: Surface? = null
    private var running = false
    private var cameraOpen = false
    private var rawSizes: List<Size> = emptyList()

    /** Capture card di slot ini. */
    var device: UsbDevice? = null
        private set
    /** Sudah mulai dibuka (atau gagal dibuka) sejak dicolok. */
    private var begun = false
    /** Bertambah setiap kali mulai lagi; pekerjaan tertunda dari sebelumnya diabaikan. */
    private var turn = 0
    private var plan: List<UvcTry> = emptyList()
    private var step = 0
    /** Semua percobaan sudah habis: tunggu saja, tanpa membuka ulang terus-menerus. */
    private var settled = false
    private var openFailures = 0
    private var stalls = 0
    /** Kartu lain sudah pernah diminta memakai format yang lebih ringan. */
    private var roomAsked = false
    /** Bandwidth yang dipakai saat capture card ini dibuka; hanya bisa diganti dengan membukanya lagi. */
    private var fixNow = false
    private var startedAt = 0L

    private val frames = AtomicInteger()
    @Volatile private var lastFrame = 0L
    private var counted = 0
    private var countedAt = 0L

    private val _state = MutableStateFlow(
        UvcState(
            status = if (hub.usb == null) UvcStatus.NoOtg else UvcStatus.Idle, auto = prefs.getString("format", null) == null,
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

    /** Pernah terbuka sejak dicolok. Tetap true selagi format lain dicoba, supaya kotaknya tidak bongkar pasang. */
    private var opened = false
        set(value) {
            if (field == value) return
            field = value
            hub.readyChanged()
        }
    val isReady: Boolean get() = opened

    // ---------------------------------------------------------------- Dari pengatur slot

    /** Beri tahu begitu Android sendiri mengenali kamera USB. */
    internal fun watchSystem(found: () -> Unit) {
        if (context.packageManager.hasSystemFeature("android.hardware.camera.external") || system.find() != null) found()
        system.watch(found)
    }

    internal fun systemFound() {
        _state.update { it.copy(systemSupported = true) }
        if (_state.value.options.system && begun) openSystem()
    }

    internal fun recheckCamera() {
        if (_state.value.status == UvcStatus.NeedCamera && begun) begin()
    }

    /** Capture card [d] dicolok dan mendapat slot ini. */
    internal fun insert(d: UsbDevice) {
        device = d
        begun = false
        rawSizes = emptyList()
        if (wanted) begin() else _state.update { blank(it, UvcStatus.Standby) }
    }

    /** Dicabut, atau pindah ke slot lain. */
    internal fun remove() {
        main.removeCallbacks(idle)
        device = null
        end(UvcStatus.Idle)
        rawSizes = emptyList()
    }

    /** Dipakai di salah satu scene. */
    internal var wanted = false
        set(value) {
            if (field == value) return
            field = value
            main.removeCallbacks(idle)
            // Ditunggu sebentar: input yang dihapus sering dikembalikan lagi lewat Undo.
            if (value) { if (device != null && !begun) begin() } else if (begun) main.postDelayed(idle, LINGER_MS)
        }
    private val idle = Runnable { if (device != null) end(UvcStatus.Standby) }

    internal var onAir = false
        set(value) {
            if (field == value) return
            field = value
            prioritize()
        }
    internal fun prioritize() = decoder?.let { hub.prioritize(it, prior) }
    private val prior get() = onAir || !hub.othersOpen(this)

    private fun end(status: UvcStatus) {
        begun = false
        close {}
        hub.release(this)
        opened = false
        _state.update { blank(it, status) }
    }

    private fun blank(old: UvcState, status: UvcStatus) =
        UvcState(status, device?.let(UvcHub::nameOf), auto = old.auto, options = old.options, systemSupported = old.systemSupported)

    // ---------------------------------------------------------------- Pilihan pengguna

    /** null = otomatis. Pilihan diingat untuk sesi berikutnya. */
    fun selectFormat(format: UvcFormat?) {
        prefs.edit().putString("format", format?.key).apply()
        device?.let { prefs.edit().remove(memory(it)).apply() }
        _state.update { it.copy(auto = format == null, selected = format ?: it.selected, problem = null) }
        if (rawSizes.isNotEmpty() && cameraOpen) replan() else retry()
    }

    fun setOptions(next: UvcOptions) {
        val old = _state.value.options
        if (next == old) return
        prefs.edit().putBoolean("rescue", next.rescue).putString("bandwidth", next.bandwidth.name).putBoolean("system", next.system).putBoolean("all", next.allFormats).apply()
        _state.update { it.copy(options = next, formats = if (cameraOpen && !old.system) readFormats(next.allFormats) else it.formats) }
        if (next.system && !old.system) hub.systemTaken(this)
        if (next.copy(allFormats = old.allFormats) != old) retry()
    }

    internal fun leaveSystem() = setOptions(_state.value.options.copy(system = false))

    /** Mulai lagi dari awal, seperti dicabut lalu dicolok. */
    fun retry() {
        val d = device ?: return
        prefs.edit().remove(memory(d)).apply()
        if (begun) close(::begin) else if (wanted) begin()
    }

    /** Minta izin USB dari awal, atas permintaan pengguna. */
    fun askAgain() {
        val d = device ?: return
        if (opened || permitted(d)) retry() else begin()
    }

    /** Kualitas siaran atau jumlah kartu berubah. Format otomatis ikut hanya kalau hasilnya memang berbeda. */
    internal fun preferenceChanged() {
        if (settled || step != 0) return
        val next = automatic() ?: return
        if (next != _state.value.selected) replan()
    }

    /** Pindah ke format otomatis yang lebih ringan. @return false = tidak ada yang lebih ringan. */
    internal fun lighten(): Boolean {
        val next = automatic() ?: return false
        val now = _state.value.selected ?: return false
        fun load(f: UvcFormat) = f.width.toLong() * f.height * f.fps * if (f.mjpeg) 1 else 8
        if (load(next) >= load(now)) return false
        replan()
        return true
    }

    /** Format yang sekarang dipilih aplikasi; null = pengguna yang memilih, atau belum terbuka. */
    private fun automatic(): UvcFormat? =
        if (!cameraOpen || !_state.value.auto || _state.value.options.system || plan.isEmpty()) null else makePlan().firstOrNull()?.format

    // ---------------------------------------------------------------- Izin

    private fun begin() {
        val d = device ?: return
        turn++
        begun = true
        plan = emptyList()
        step = 0
        settled = false
        openFailures = 0
        stalls = 0
        roomAsked = false
        asks = 0
        val allowed = permitted(d)
        _state.update { blank(it, if (allowed) UvcStatus.Opening else UvcStatus.WaitingPermission) }
        // Saat dicolok, Android bisa menampilkan "Buka OPhoneLive?" lebih dulu. Dua pertanyaan sekaligus saling menutup,
        // jadi ditunggu sebentar; menjawabnya juga memberi izin.
        if (!_state.value.options.system) return request(d, if (allowed) 0 else ATTACH_WAIT_MS)
        // Android perlu waktu sebentar untuk mengenali kamera yang baru dicolok.
        hub.release(this)
        _state.update { it.copy(status = UvcStatus.Opening) }
        later(2_500) { if (!cameraOpen) openSystem() }
    }

    /** Kerjakan setelah kartu lain selesai membuka. */
    private fun inTurn(task: () -> Unit) {
        val mine = turn
        hub.acquire(this) { if (mine == turn) task() else hub.release(this) }
    }

    private fun request(d: UsbDevice, wait: Long) = inTurn { later(wait) { ask(d) } }

    /**
     * Izinnya diminta sendiri, bukan lewat pustaka: pustaka berhenti bekerja sampai ada jawaban, dan di sebagian HP
     * jawabannya tidak pernah sampai. Karena itu izinnya juga diperiksa berkala.
     */
    private fun ask(d: UsbDevice) {
        val manager = hub.usb ?: return
        // Tanpa izin kamera, Android menolak izin USB untuk kamera tanpa menampilkan pertanyaan apa pun.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _state.update { it.copy(status = UvcStatus.NeedCamera) }
            hub.release(this)
            return later(1_000) { request(d, 0) }
        }
        if (permitted(d)) return select()
        _state.update { it.copy(status = UvcStatus.WaitingPermission) }
        // Pertanyaan yang diminta saat aplikasi tertutup jendela lain bisa hilang tanpa jawaban.
        if (!hub.front) return later(400) { ask(d) }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val answer = PendingIntent.getBroadcast(context, 0, Intent(UvcHub.ACTION_PERMISSION).setPackage(context.packageName), flags)
        asks++
        askedAt = SystemClock.elapsedRealtime()
        questionSeen = false
        if (runCatching { manager.requestPermission(d, answer) }.isFailure) return fail(UvcProblem.Denied)
        val hadFocus = hub.focused()
        var backAt = 0L
        fun wait() {
            if (_state.value.status != UvcStatus.WaitingPermission) return
            if (permitted(d)) return select()
            val now = SystemClock.elapsedRealtime()
            if (!hub.front || hadFocus && !hub.focused()) { // pertanyaannya sedang tampil di atas aplikasi
                questionSeen = true
                backAt = 0L
            } else {
                if (backAt == 0L) backAt = now
                val lost = if (questionSeen) now - backAt > ANSWER_WAIT_MS else now - askedAt > QUESTION_WAIT_MS
                if (lost && asks < MAX_ASKS) return ask(d)
                if (lost && !_state.value.unasked) {
                    _state.update { it.copy(unasked = true) }
                    hub.release(this)
                }
            }
            later(500, ::wait)
        }
        later(500, ::wait)
    }

    private fun permitted(d: UsbDevice) = runCatching { hub.usb?.hasPermission(d) }.getOrNull() == true

    private var asks = 0
    private var askedAt = 0L
    /** Pertanyaan izin terakhir sempat tampil di layar. */
    private var questionSeen = false

    /** Jawaban atas pertanyaan izin USB. */
    internal fun answered(granted: Boolean) {
        val d = device ?: return
        if (_state.value.status != UvcStatus.WaitingPermission) return
        if (permitted(d)) return select()
        if (granted) return
        // Ditolak seketika tanpa ada yang sempat menjawab: itu penolakan dari sistem HP, bukan dari pengguna.
        if (!questionSeen && SystemClock.elapsedRealtime() - askedAt < 1_000 && asks < MAX_ASKS) {
            turn++
            later(ATTACH_WAIT_MS) { ask(d) }
        } else {
            fail(UvcProblem.Denied)
        }
    }

    // ---------------------------------------------------------------- Membuka

    private fun defaultFix(): Boolean = when (_state.value.options.bandwidth) {
        UvcBandwidth.On -> true
        UvcBandwidth.Off -> false
        UvcBandwidth.Auto -> remembered()?.fix ?: (UVCCamera.getRecommendedPlatformQuirks() and UVCCamera.UVC_QUIRK_FIX_BANDWIDTH != 0)
    }

    private fun select() {
        turn++
        _state.update { it.copy(status = UvcStatus.Opening, receiving = false, unasked = false) }
        inTurn { whenFree(::open) }
    }

    private fun open() {
        val d = device ?: return
        fixNow = plan.getOrNull(step)?.fix ?: defaultFix()
        session = runCatching { Session(d) }.getOrNull() ?: return fail(UvcProblem.OpenFailed)
        later(OPEN_MS) { if (!cameraOpen) openFailed(UvcProblem.OpenFailed) }
    }

    private fun openFailed(problem: UvcProblem) {
        if (++openFailures < 3) reopen(1_500) else fail(problem)
    }

    private fun fail(problem: UvcProblem) {
        close {}
        hub.release(this)
        opened = false
        _state.update { it.copy(status = UvcStatus.Error, problem = problem, receiving = false) }
        hub.emit(UvcEvent.Failed(index, problem))
    }

    /** Tutup lalu buka lagi, supaya jalur USB-nya benar-benar dilepas. */
    private fun reopen(wait: Long = 0) {
        hub.release(this)
        close { later(wait, ::select) }
    }

    private fun close(then: () -> Unit) {
        turn++
        cameraOpen = false
        decoder = null
        system.close()
        _fps.value = 0
        session?.let {
            shutting = it
            it.close()
        }
        session = null
        whenFree(then)
    }

    /** Jalankan [task] setelah sesi sebelumnya selesai melepas capture card-nya. */
    private fun whenFree(task: () -> Unit) {
        val mine = turn
        val old = shutting ?: return task()
        old.waiting += { if (mine == turn) task() }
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
        val known = remembered()?.takeIf { t -> formats.any { it == t.format } && min(t.format.width, t.format.height) <= hub.autoSide }
        val chosen = readFormats(all = true).firstOrNull { it.key == saved } ?: known?.format ?: pickUvcFormat(formats, hub.autoSide, hub.autoFps) ?: return emptyList()
        val first = UvcTry(chosen, if (fixed) defaultFix() else known?.takeIf { it.format == chosen }?.fix ?: fixNow)
        return if (_state.value.options.rescue) uvcPlan(formats, first, !fixed) else listOf(first)
    }

    private fun replan() {
        plan = makePlan()
        step = 0
        settled = false
        openFailures = 0
        reopen()
    }

    /** Putar percobaan yang sekarang di sesi yang baru terbuka. */
    private fun play() {
        val s = session ?: return
        val t = plan.getOrNull(step) ?: return fail(UvcProblem.NoFormat)
        if (t.fix != fixNow) return reopen()
        val size = sizeOf(t.format) ?: return fail(UvcProblem.NoFormat)
        s.play(size) { ok -> if (ok) playing(t) else if (step + 1 < plan.size) next() else openFailed(UvcProblem.OpenFailed) }
    }

    private fun playing(t: UvcTry) {
        lastFrame = 0L
        startedAt = SystemClock.elapsedRealtime()
        opened = true
        _state.update {
            it.copy(
                status = UvcStatus.Ready, selected = t.format, auto = prefs.getString("format", null) == null, receiving = false,
                attempt = if (step > 0) step + 1 else 0, attempts = plan.size,
            )
        }
        attachSurfaceIfReady()
        // Giliran berikutnya begitu gambarnya datang (lihat [tick]), atau setelah ditunggu cukup lama.
        later(TURN_MS) { hub.release(this) }
        findDecoder()
    }

    private fun arrived() {
        frames.incrementAndGet()
        lastFrame = SystemClock.elapsedRealtime()
    }

    /** Sekali sedetik: hitung gambarnya, dan bertindak kalau tidak ada yang datang. */
    internal fun tick() {
        val total = frames.get()
        val now = SystemClock.elapsedRealtime()
        val span = (now - countedAt).coerceAtLeast(1)
        // Dipanggil dua kali berdekatan: tunggu detik berikutnya.
        if (span < 500) return
        _fps.value = if (cameraOpen) ((total - counted) * 1000L / span).toInt() else 0
        counted = total
        countedAt = now
        if (!cameraOpen || _state.value.status != UvcStatus.Ready) return
        val last = lastFrame
        val flowing = last != 0L && now - last < STALL_MS
        if (flowing != _state.value.receiving) {
            _state.update { it.copy(receiving = flowing, problem = if (flowing) null else it.problem) }
            if (flowing) {
                hub.release(this)
                remember()
            }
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
        // Jalur USB dipakai bersama: kartu lain yang formatnya otomatis diringankan dulu, sekali saja.
        if (!roomAsked && hub.makeRoom(this)) {
            roomAsked = true
            return reopen(ROOM_MS)
        }
        if (step + 1 < plan.size) {
            step++
            reopen()
        } else giveUp()
    }

    /** Tidak ada yang berhasil: kembali ke percobaan pertama dan biarkan menyala, siapa tahu sumbernya baru dinyalakan. */
    private fun giveUp() {
        settled = true
        val problem = if (hub.othersOpen(this)) UvcProblem.Crowded else UvcProblem.NoPicture
        _state.update { it.copy(problem = problem, attempt = 0) }
        hub.emit(UvcEvent.Failed(index, problem))
        if (step != 0) {
            step = 0
            reopen()
        }
    }

    private fun memory(d: UsbDevice) = "ok:" + UvcHub.keyOf(d)

    /** Simpan percobaan yang berhasil kalau bukan yang pertama, supaya lain kali langsung dipakai. */
    private fun remember() {
        val t = plan.getOrNull(step) ?: return
        // Saat berbagi jalur USB, yang berhasil bisa jauh lebih ringan daripada yang sanggup dipakai sendirian.
        if (step > 0 && _state.value.auto && !hub.shared) device?.let { prefs.edit().putString(memory(it), t.key).apply() }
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

    private fun isMjpeg(size: Size): Boolean =
        size.type == UVCCamera.UVC_VS_FRAME_MJPEG || size.type == UVCCamera.UVC_VS_FORMAT_MJPEG

    private var decoder: Int? = null

    /**
     * Pustaka membuka gambar MJPEG di satu thread dengan prioritas biasa. Untuk kartu yang tayang dinaikkan supaya
     * tidak kalah oleh pekerjaan lain; kalau thread ini tertinggal, gambar mengantre dan telat.
     */
    private fun findDecoder() = listOf(500L, 2_000L).forEach { wait ->
        later(wait) {
            val mine = turn
            if (decoder == null) hub.tidy.execute {
                val found = hub.findDecoder() ?: return@execute
                main.post {
                    if (mine != turn) return@post
                    decoder = found
                    prioritize()
                }
            }
        }
    }

    // ---------------------------------------------------------------- Lewat kamera Android

    private val system: SystemUsbCamera = SystemUsbCamera(context, main, object : SystemUsbCamera.Listener {
        override fun onOpened(size: android.util.Size) {
            cameraOpen = true
            settled = false
            step = 0
            plan = emptyList()
            lastFrame = 0L
            startedAt = SystemClock.elapsedRealtime()
            opened = true
            _state.update { it.copy(status = UvcStatus.Ready, selected = UvcFormat(size.width, size.height, 30, true), formats = emptyList(), problem = null) }
            attachSurfaceIfReady()
        }

        override fun onFrame() = arrived()

        override fun onLost() {
            cameraOpen = false
            // Kalau dicabut, laporannya menyusul sebentar lagi.
            later(1_500) { fail(UvcProblem.OpenFailed) }
        }
    })

    private fun openSystem() {
        if (cameraOpen || device == null) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _state.update { it.copy(status = UvcStatus.NeedCamera) }
            return later(1_000, ::openSystem)
        }
        // Baru dilepas dari jalur USB: Android mengenalinya lagi setelah dicolok ulang.
        val id = system.find() ?: return _state.update { it.copy(status = UvcStatus.Error, problem = UvcProblem.OpenFailed) }
        _state.update { it.copy(status = UvcStatus.Opening, problem = null) }
        system.open(id, hub.side)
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

    /** Hanya gambarnya yang dilepas. Capture card-nya tetap terbuka, jadi kembali ke scene ini tidak perlu menunggu. */
    override fun stop() {
        running = false
        val s = surface ?: return
        surface = null
        main.post {
            system.show(null)
            (session ?: shutting)?.detach(s) ?: s.release()
        }
    }

    override fun release() {
        // Sumber dipakai ulang; tidak dilepas saat ganti sumber.
    }

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    private fun attachSurfaceIfReady() {
        val s = surface ?: return
        if (!cameraOpen || _state.value.status != UvcStatus.Ready) return
        // Permukaan seukuran gambar capture card, supaya tidak diperkecil dulu.
        _state.value.selected?.let { f -> runCatching { surfaceTexture?.setDefaultBufferSize(f.width, f.height) } }
        if (_state.value.options.system) system.show(s) else session?.attach(s)
    }

    // ---------------------------------------------------------------- Satu kali buka

    /**
     * Satu CameraHelper, dari dibuka sampai jalur USB-nya dilepas. Laporan yang datang setelah [close] diabaikan, jadi
     * sisa sesi lama tidak pernah mengacaukan sesi baru.
     *
     * Dua pemborosan pustaka dimatikan lewat isinya: pengecekan colokan 6 kali per detik, dan encoder H.264 beserta
     * thread-nya yang disiapkan untuk tiap kartu padahal rekaman dikerjakan mesin siaran. Kalau bagian itu tidak
     * ditemukan, pustaka berjalan seperti biasa.
     */
    private inner class Session(private val device: UsbDevice) : ICameraHelper.StateCallback {
        private val helper = CameraHelper()
        private val worker = helper.part("mAsyncHandler") as? Handler
        private var live = true
        private var closed = false
        private var target: Surface? = null
        val waiting = ArrayList<() -> Unit>()

        init {
            runCatching { helper.setVideoCaptureConfig(helper.videoCaptureConfig.setAudioCaptureEnable(false)) }
            helper.setStateCallback(this)
            quiet()
            helper.selectDevice(device)
        }

        private fun quiet() {
            val monitor = helper.part("mService")?.part("mUSBMonitor") ?: return
            val poll = monitor.part("mDeviceCheckRunnable") as? Runnable ?: return
            val handler = monitor.part("mAsyncHandler") as? Handler ?: return
            handler.post { handler.removeCallbacks(poll) }
        }

        /** Dipanggil di [worker]. */
        private fun camera(): Any? = (helper.part("mService")?.part("mCameras") as? Map<*, *>)?.values?.firstOrNull()

        private fun trim(camera: Any) {
            val spare = camera.part("mVideoCapture") ?: return
            runCatching { spare.javaClass.getDeclaredMethod("release").apply { isAccessible = true }.invoke(spare) }
            // Kalau encoder-nya gagal disiapkan (mis. 4K), pustaka lupa melepasnya.
            runCatching { (spare.part("mVideoEncoder") as? android.media.MediaCodec)?.release() }
        }

        /** Mulai memutar ukuran [size]. [then] dipanggil di main thread; false = formatnya ditolak. */
        fun play(size: Size, then: (Boolean) -> Unit) {
            fun result(ok: Boolean) {
                if (!live) return
                if (ok) {
                    // Format RGBX diteruskan apa adanya, jadi menghitung gambar tidak menambah beban.
                    helper.setFrameCallback(IFrameCallback { if (live) arrived() }, UVCCamera.PIXEL_FORMAT_RGBX)
                    helper.startPreview()
                }
                then(ok)
            }
            val posted = worker?.post {
                val camera = camera()
                val direct = camera?.part("mUVCCamera") as? UVCCamera
                val ok = if (camera != null && direct != null) {
                    trim(camera)
                    runCatching { direct.setPreviewSize(size) }.isSuccess
                } else {
                    helper.setPreviewSize(size)
                    true
                }
                main.post { result(ok) }
            }
            if (posted != true) {
                helper.setPreviewSize(size)
                result(true)
            }
        }

        fun attach(s: Surface) {
            target?.takeIf { it !== s }?.let(helper::removeSurface)
            target = s
            helper.addSurface(s, false)
        }

        /** Lepas [s], lalu buang setelah pustaka benar-benar berhenti menggambar ke sana. */
        fun detach(s: Surface) {
            if (target === s) target = null
            if (closed) return s.release()
            helper.removeSurface(s)
            if (worker?.post { s.release() } != true) s.release()
        }

        fun close() {
            if (!live) return
            live = false
            target?.let(helper::removeSurface)
            target = null
            helper.closeCamera()
            helper.release()
            worker?.post { main.postDelayed(::finish, SETTLE_MS) }
            // Pustaka bisa macet menunggu capture card yang tidak pernah menjawab.
            main.postDelayed({ if (!closed) worker?.looper?.thread?.interrupt() }, 1_500)
            main.postDelayed(::finish, 3_000)
        }

        private fun finish() {
            if (closed) return
            closed = true
            if (shutting === this) shutting = null
            waiting.toList().forEach { it() }
            waiting.clear()
        }

        private fun mine(d: UsbDevice) = live && d.deviceId == device.deviceId

        override fun onDeviceOpen(d: UsbDevice, isFirstOpen: Boolean) {
            if (!mine(d) || cameraOpen) return
            // Dibuka dengan ukuran kecil dulu; ukuran sebenarnya dipasang di [play].
            val small = rawSizes.filter(::isMjpeg).minByOrNull { it.width * it.height }?.clone()
            helper.openCamera(UVCParam(small, if (fixNow) UVCCamera.UVC_QUIRK_FIX_BANDWIDTH else 0))
        }

        override fun onCameraOpen(d: UsbDevice) {
            if (!mine(d)) return
            // Membaca daftarnya bisa menunggu pustaka, jadi tidak di main thread.
            // Harus di urutan [worker]: setelah helper-nya dilepas, pustaka menunggu selamanya.
            val read = Runnable {
                val sizes = runCatching { helper.supportedSizeList }.getOrNull().orEmpty().toList()
                main.post { if (live) ready(sizes) }
            }
            if (worker?.post(read) != true) read.run()
        }

        private fun ready(sizes: List<Size>) {
            cameraOpen = true
            if (sizes.isNotEmpty()) rawSizes = sizes
            _state.update { it.copy(formats = readFormats(it.options.allFormats)) }
            if (plan.isEmpty()) plan = makePlan()
            play()
        }

        override fun onCameraClose(d: UsbDevice) {
            if (mine(d)) cameraOpen = false
        }

        override fun onDeviceClose(d: UsbDevice) {
            if (!mine(d)) return
            // Pustaka menutup sendiri kalau formatnya ditolak. Kalau dicabut, laporannya menyusul sebentar lagi.
            cameraOpen = false
            later(1_200) { if (plan.isEmpty()) openFailed(UvcProblem.OpenFailed) else next() }
        }

        override fun onCancel(d: UsbDevice) {
            if (mine(d) && _state.value.status == UvcStatus.Opening) openFailed(UvcProblem.Denied)
        }

        // Bawaan pustaka hanya menampilkan pesan singkat, lalu layarnya tertinggal di "Membuka".
        override fun onError(d: UsbDevice, e: CameraException) {
            if (mine(d)) openFailed(if (e.code == CameraException.CAMERA_OPEN_ERROR_BUSY) UvcProblem.Busy else UvcProblem.OpenFailed)
        }

        // Colokan diurus [UvcHub].
        override fun onAttach(d: UsbDevice) = Unit
        override fun onDetach(d: UsbDevice) = Unit
    }

    /** Keadaan slot ini untuk laporan. */
    internal fun report(): String = buildString {
        val s = _state.value
        appendLine("Slot ${UvcHub.usbLetter(index)}: ${s.deviceName ?: "kosong"}, ${s.status}, masalah: ${s.problem ?: "-"}, gambar: ${frames.get()} (${_fps.value} per detik)")
        val camera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        appendLine("  Izin kamera: $camera, izin USB: ${device?.let(::permitted) ?: "-"}, diminta: $asks kali, pertanyaannya tampil: $questionSeen")
        appendLine("  Setelan: ${s.options}, bandwidth dihitung ulang: $fixNow, kamera USB Android: ${s.systemSupported}")
        appendLine("  Percobaan: ${plan.mapIndexed { i, t -> (if (i == step) "*" else "") + t.key }}")
        appendLine("  Format: ${s.formats.joinToString { it.key }.ifEmpty { "-" }}")
    }

    private companion object {
        const val ATTACH_WAIT_MS = 1_200L
        const val MAX_ASKS = 3
        /** Sebanyak ini tanpa pertanyaan di layar = permintaannya hilang. */
        const val QUESTION_WAIT_MS = 6_000L
        /** Jawabannya biasanya sampai seketika setelah pertanyaannya ditutup. */
        const val ANSWER_WAIT_MS = 1_500L
        const val OPEN_MS = 9_000L
        const val FIRST_FRAME_MS = 5_000L
        const val STALL_MS = 5_000L
        /** Jeda setelah pustaka selesai menutup, sampai jalur USB-nya boleh dipakai lagi. */
        const val SETTLE_MS = 300L
        const val TURN_MS = 3_000L
        /** Waktu untuk kartu lain pindah ke format yang lebih ringan. */
        const val ROOM_MS = 4_000L
        const val LINGER_MS = 10_000L

        /** Bagian dalam pustaka; null = tidak ada, mis. karena pustakanya berganti versi. */
        fun Any.part(name: String): Any? {
            var type: Class<*>? = javaClass
            while (type != null) {
                type.declaredFields.firstOrNull { it.name == name }?.let { f -> return runCatching { f.isAccessible = true; f.get(this) }.getOrNull() }
                type = type.superclass
            }
            return null
        }
    }
}
