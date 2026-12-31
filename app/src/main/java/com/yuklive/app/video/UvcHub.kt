package com.yuklive.app.video

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.core.content.ContextCompat
import com.yuklive.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Capture card yang tercolok. [slot] = tempatnya (0 = A), null = belum dapat tempat. */
data class UvcDevice(val id: Int, val name: String, val slot: Int?)

sealed interface UvcEvent {
    val slot: Int

    data class Detached(override val slot: Int) : UvcEvent
    data class Attached(override val slot: Int, val name: String, val alone: Boolean) : UvcEvent
    data class Failed(override val slot: Int, val problem: UvcProblem) : UvcEvent
}

/**
 * Beberapa capture card sekaligus, di slot A sampai D. Tiap slot ([UvcVideoSource]) punya CameraHelper, sambungan USB,
 * format, dan pemulihannya sendiri, jadi gangguan di satu kartu tidak menyentuh kartu lain. Pindah scene hanya
 * mengganti gambar yang dipakai mesin siaran; kartunya tetap terbuka.
 *
 * Yang diurus bersama di sini:
 * - Kartu mana masuk slot mana, dan mengingatnya untuk colokan berikutnya.
 * - Giliran membuka: satu per satu, karena dua pertanyaan izin USB sekaligus saling menutup.
 * - Kartu mana yang perlu menyala: hanya yang dipakai di salah satu scene.
 *
 * Semua fungsi dipanggil di main thread.
 */
@Singleton
class UvcHub @Inject constructor(@ApplicationContext private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    internal val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val prefs = context.getSharedPreferences("uvc_slots", Context.MODE_PRIVATE)
    /** Untuk pekerjaan kecil yang tidak boleh menahan layar. */
    internal val tidy = Executors.newSingleThreadExecutor { Thread(it, "UvcTidy") }

    private val attached = LinkedHashMap<Int, UsbDevice>()

    private val _devices = MutableStateFlow(emptyList<UvcDevice>())
    val devices: StateFlow<List<UvcDevice>> = _devices.asStateFlow()

    private val _ready = MutableStateFlow(emptySet<Int>())
    /** Slot yang kartunya sudah terbuka. */
    val ready: StateFlow<Set<Int>> = _ready.asStateFlow()

    private val _events = MutableSharedFlow<UvcEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UvcEvent> = _events.asSharedFlow()

    val slots: List<UvcVideoSource> = List(SLOTS) { UvcVideoSource(context, this, it) }

    internal fun emit(e: UvcEvent) {
        _events.tryEmit(e)
    }

    internal fun readyChanged() {
        _ready.value = slots.filter { it.isReady }.map { it.index }.toSet()
        slots.forEach { it.prioritize() }
    }

    // ---------------------------------------------------------------- Colokan

    private var started = false

    /**
     * Mulai memantau colokan USB. Aman dipanggil berkali-kali.
     * Tanda "mendukung USB OTG" dari HP tidak dipakai untuk menolak: sebagian HP tidak mencantumkannya padahal bisa.
     */
    fun startMonitoring() {
        if (usb == null) return
        if (started) {
            slots.forEach { it.recheckCamera() }
            return
        }
        started = true
        ContextCompat.registerReceiver(context, permission, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        val plugs = IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
        ContextCompat.registerReceiver(context, plug, plugs, ContextCompat.RECEIVER_EXPORTED)
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(screens)
        slots[0].watchSystem { slots.forEach { it.systemFound() } }
        ticker.run()
    }

    private val plug = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = scan()
    }

    /**
     * Sekali sedetik untuk semua kartu. Pustaka mengecek colokan 6 kali per detik untuk tiap kartu; pengecekan itu
     * dimatikan (lihat [UvcVideoSource]), karena di sini sudah cukup.
     */
    private val ticker = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            scan()
            slots.forEach { it.tick() }
            if (!resting || front) main.postDelayed(this, TICK_MS)
        }
    }

    private fun scan() {
        val now = runCatching { usb?.deviceList?.values }.getOrNull().orEmpty().filter(::isVideo).associateBy { it.deviceId }
        val gone = attached.keys - now.keys
        val fresh = now.values.filter { it.deviceId !in attached }
        if (gone.isEmpty() && fresh.isEmpty()) return
        gone.forEach { id ->
            attached.remove(id)
            slots.firstOrNull { it.device?.deviceId == id }?.let {
                it.remove()
                emit(UvcEvent.Detached(it.index))
            }
        }
        fresh.forEach { attached[it.deviceId] = it }
        // Yang tempatnya diingat didahulukan, supaya tidak direbut kartu baru.
        val (known, new) = fresh.partition { d -> slots.any { it.device == null && key(it.index) == keyOf(d) } }
        known.forEach { d -> place(d, slots.firstOrNull { it.device == null && key(it.index) == keyOf(d) }) }
        new.forEach { d -> place(d, null) }
        publish()
        refresh()
    }

    private fun place(d: UsbDevice, remembered: UvcVideoSource?) {
        // Slot yang dipakai scene tapi kosong didahulukan: kartu pengganti langsung tampil di sana.
        val s = remembered ?: slots.firstOrNull { it.device == null && it.index in used } ?: slots.firstOrNull { it.device == null } ?: return
        put(s, d)
        emit(UvcEvent.Attached(s.index, nameOf(d), attached.size == 1))
    }

    private fun put(s: UvcVideoSource, d: UsbDevice) {
        prefs.edit().putString("slot${s.index}", keyOf(d)).apply()
        s.insert(d)
    }

    /** Versi lama hanya mengingat satu kartu. */
    private fun key(slot: Int): String? = prefs.getString("slot$slot", null)
        ?: if (slot == 0) context.getSharedPreferences("uvc_input", Context.MODE_PRIVATE).getString("device", null) else null

    private fun publish() {
        _devices.value = attached.values.map { d -> UvcDevice(d.deviceId, nameOf(d), slots.firstOrNull { it.device?.deviceId == d.deviceId }?.index) }
    }

    /** Pakai kartu [id] di [slot]. Kalau kartu itu sedang di slot lain, keduanya bertukar tempat. */
    fun assign(slot: Int, id: Int) {
        val target = slots[slot]
        val old = target.device
        if (old?.deviceId == id || id !in attached) return
        val from = slots.firstOrNull { it.device?.deviceId == id }
        target.remove()
        from?.remove()
        publish()
        // Jalur USB lamanya harus benar-benar lepas dulu.
        main.postDelayed({
            attached[id]?.let { if (target.device == null) put(target, it) }
            if (from != null && from.device == null) old?.let { attached[it.deviceId] }?.let { put(from, it) }
            publish()
            refresh()
        }, SWAP_MS)
    }

    /** Slot untuk input baru: kartu tercolok yang belum dipakai scene mana pun, lalu yang belum ada di scene ini. */
    fun pick(anywhere: Set<Int>, here: Set<Int>): Int {
        val plugged = slots.filter { it.device != null }.map { it.index }
        return plugged.firstOrNull { it !in anywhere } ?: plugged.firstOrNull { it !in here } ?: plugged.firstOrNull()
            ?: slots.firstOrNull { it.index !in anywhere }?.index ?: 0
    }

    // ---------------------------------------------------------------- Yang perlu menyala

    private var used = emptySet<Int>()
    private var resting = false
    private var sharing = false
    private var shortSide = 1080
    private var wantedFps = 30

    /** Slot yang dipakai di scene mana pun. Yang lain tidak dibuka, supaya jalur USB dan CPU-nya tidak terbuang. */
    fun want(slots: Set<Int>) {
        if (slots == used) return
        used = slots
        refresh()
    }

    private fun refresh() {
        val on = when {
            resting -> emptySet()
            used.isNotEmpty() -> used
            // Belum dipakai scene mana pun: kartu pertama tetap disiapkan.
            else -> setOfNotNull(slots.firstOrNull { it.device != null }?.index)
        }
        slots.forEach { it.wanted = it.index in on }
        // Tinggal satu kartu: kualitasnya kembali seperti semula, kecuali sedang tayang.
        if (sharing && !shared) slots.forEach { if (!it.onAir) it.preferenceChanged() }
        sharing = shared
    }

    /** Slot yang sedang tayang; membuka gambarnya didahulukan. */
    fun onAir(slots: Set<Int>) = this.slots.forEach { it.onAir = it.index in slots }

    private val sleep = Runnable {
        resting = true
        refresh()
    }

    /** Studio ditutup dan tidak live atau merekam. Kartunya baru dimatikan kalau dibiarkan cukup lama. */
    fun rest() {
        main.removeCallbacks(sleep)
        main.postDelayed(sleep, REST_MS)
    }

    fun wake() {
        main.removeCallbacks(sleep)
        if (!resting) return
        resting = false
        refresh()
        if (started) ticker.run()
    }

    /** Kualitas siaran; menentukan format otomatis. */
    fun prefer(shortSide: Int, fps: Int) {
        if (this.shortSide == shortSide && wantedFps == fps) return
        this.shortSide = shortSide
        wantedFps = fps
        slots.forEach { it.preferenceChanged() }
    }

    /** Lebih dari satu kartu berbagi satu jalur USB dan satu CPU, jadi format otomatisnya diringankan. */
    internal val shared: Boolean get() = slots.count { it.wanted && it.device != null } > 1
    internal val autoSide: Int get() = if (shared) minOf(shortSide, SHARED_SIDE) else shortSide
    internal val autoFps: Int get() = if (shared) minOf(wantedFps, SHARED_FPS) else wantedFps
    internal val side: Int get() = shortSide

    internal fun othersOpen(slot: UvcVideoSource) = slots.any { it !== slot && it.isReady }

    /** Gambar [slot] tidak datang: kartu lain yang formatnya otomatis pindah ke yang lebih ringan. @return ada yang pindah. */
    internal fun makeRoom(slot: UvcVideoSource): Boolean = shared && slots.count { it !== slot && it.lighten() } > 0

    /** Android hanya mengenali satu kamera USB, jadi jalur itu hanya untuk satu slot. */
    internal fun systemTaken(slot: UvcVideoSource) = slots.filter { it !== slot }.forEach { it.leaveSystem() }

    // ---------------------------------------------------------------- Giliran membuka

    private var opening: UvcVideoSource? = null
    private val queue = LinkedHashMap<UvcVideoSource, () -> Unit>()

    /** Jalankan [task] begitu tidak ada kartu lain yang sedang meminta izin atau dibuka. */
    internal fun acquire(slot: UvcVideoSource, task: () -> Unit) {
        if (opening == null || opening === slot) {
            opening = slot
            task()
        } else queue[slot] = task
    }

    internal fun release(slot: UvcVideoSource) {
        queue.remove(slot)
        if (opening !== slot) return
        opening = null
        main.post {
            if (opening != null) return@post
            val (next, task) = queue.entries.firstOrNull() ?: return@post
            queue.remove(next)
            acquire(next, task)
        }
    }

    // ---------------------------------------------------------------- Izin

    internal var front = true
        private set
    private var screen: WeakReference<Activity>? = null
    internal fun focused() = screen?.get()?.hasWindowFocus() ?: true

    private val permission = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            opening?.answered(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
        }
    }

    private val screens = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            screen = WeakReference(activity)
            front = true
            ticker.run()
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

    // ---------------------------------------------------------------- Prioritas

    private val claimed = HashSet<Int>()

    /**
     * Thread pustaka yang membuka gambar MJPEG untuk kartu yang baru menyala. Namanya sama untuk semua kartu, jadi
     * dikenali dari yang belum dimiliki slot lain. Dipanggil di [tidy].
     */
    internal fun findDecoder(): Int? {
        val now = File("/proc/self/task").listFiles().orEmpty()
            .filter { t -> runCatching { File(t, "comm").readText().trim() == "preview_thread" }.getOrDefault(false) }
            .mapNotNull { it.name.toIntOrNull() }
        claimed.retainAll(now.toSet())
        return now.firstOrNull { it !in claimed }?.also { claimed += it }
    }

    /** Yang tayang didahulukan. Kalau semuanya didahulukan, mesin siaran sendiri yang kekurangan CPU. */
    internal fun prioritize(thread: Int, onAir: Boolean) = tidy.execute {
        runCatching { Process.setThreadPriority(thread, if (onAir) Process.THREAD_PRIORITY_URGENT_DISPLAY else Process.THREAD_PRIORITY_DEFAULT) }
    }

    // ---------------------------------------------------------------- Laporan

    /** Keterangan untuk dikirim ke pengembang kalau capture card-nya tidak jalan. Tanpa data pribadi. */
    fun report(): String = buildString {
        appendLine("OPhoneLive ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.HARDWARE}")
        appendLine("USB host: ${context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)}, dipakai scene: ${used.map(::usbLetter)}, berbagi: $shared")
        slots.filter { it.device != null || it.index == 0 }.forEach { append(it.report()) }
        runCatching { usb?.deviceList?.values.orEmpty() }.getOrDefault(emptyList()).forEach { d ->
            appendLine("%04x:%04x %s, kelas %d/%d".format(d.vendorId, d.productId, nameOf(d), d.deviceClass, d.deviceSubclass))
            for (i in 0 until d.interfaceCount) d.getInterface(i).let { f ->
                val ends = (0 until f.endpointCount).joinToString { e ->
                    f.getEndpoint(e).run { "${if (type == UsbConstants.USB_ENDPOINT_XFER_ISOC) "iso" else if (type == UsbConstants.USB_ENDPOINT_XFER_BULK) "bulk" else "lain"} $maxPacketSize" }
                }
                if (f.interfaceClass == UsbConstants.USB_CLASS_VIDEO) appendLine("  video ${f.id}.${f.alternateSetting}: $ends")
            }
        }
    }

    companion object {
        const val SLOTS = 4
        internal const val ACTION_PERMISSION = "com.yuklive.app.USB_PERMISSION"
        private const val TICK_MS = 1_000L
        private const val SWAP_MS = 1_500L
        private const val REST_MS = 60_000L
        private const val SHARED_SIDE = 720
        private const val SHARED_FPS = 30

        /** Nama slot di layar: A, B, C, D. */
        fun usbLetter(slot: Int) = ('A' + slot).toString()

        internal fun keyOf(d: UsbDevice) = "${d.vendorId}:${d.productId}"
        internal fun nameOf(d: UsbDevice): String = runCatching { d.productName }.getOrNull()?.trim()?.ifEmpty { null } ?: d.deviceName

        private fun isVideo(d: UsbDevice) = d.deviceClass == UsbConstants.USB_CLASS_VIDEO ||
            (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_VIDEO }
    }
}
