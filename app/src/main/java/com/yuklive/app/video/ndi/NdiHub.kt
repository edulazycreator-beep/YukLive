package com.yuklive.app.video.ndi

import android.content.Context
import android.net.wifi.WifiManager
import com.yuklive.app.audio.AudioMixer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

enum class NdiStatus { Idle, Searching, Connecting, Playing, Lost, Unsupported }

/** Keadaan sambungan satu source NDI. */
data class NdiLink(val status: NdiStatus = NdiStatus.Searching, val width: Int = 0, val height: Int = 0, val fps: Int = 0)

data class NdiState(
    /** Nama source yang terlihat di jaringan, mis. "LAPTOP (OBS)". */
    val sources: List<String> = emptyList(),
    /** IP pengirim bila tidak ditemukan otomatis (beda subnet, router memblokir pencarian). */
    val manualIp: String = "",
    /** Nama → alamat (ip:port), untuk diperlihatkan di properti. */
    val addresses: Map<String, String> = emptyMap(),
    /** Alasan pustaka NDI tidak bisa dimuat; null = tidak ada masalah. */
    val problem: String? = null,
    /** Versi pustaka NDI; kosong = belum dimuat. */
    val version: String = "",
) {
    val unsupported: Boolean get() = problem != null
}

/**
 * Pencarian source NDI dan keadaan tiap sambungan. Pencarian berjalan di satu thread selama ada input
 * NDI yang menyala atau daftar source sedang dibuka; tiap input menerima gambarnya sendiri di
 * [NdiVideoSource], jadi beberapa pengirim bisa tampil bersamaan.
 */
@Singleton
class NdiHub @Inject constructor(@ApplicationContext private val context: Context, private val mixer: AudioMixer) {
    private val prefs = context.getSharedPreferences("ndi_input", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(NdiState(manualIp = prefs.getString("ip", "").orEmpty()))
    val state: StateFlow<NdiState> = _state.asStateFlow()

    private val _links = MutableStateFlow<Map<String, NdiLink>>(emptyMap())
    val links: StateFlow<Map<String, NdiLink>> = _links.asStateFlow()

    fun source(name: String) = NdiVideoSource(this, mixer, name)

    fun isPlaying(name: String): Boolean = _links.value[name]?.status == NdiStatus.Playing

    fun setManualIp(ip: String) {
        prefs.edit().putString("ip", ip).apply()
        _state.update { it.copy(manualIp = ip) }
    }

    // ---------------------------------------------------------------- Sambungan

    private val owners = HashMap<String, NdiVideoSource>()

    internal fun opened(source: NdiVideoSource) = synchronized(owners) {
        owners[source.name] = source
        _links.update { it + (source.name to NdiLink()) }
    }

    internal fun closed(source: NdiVideoSource) = synchronized(owners) {
        if (owners[source.name] === source) {
            owners.remove(source.name)
            _links.update { it - source.name }
        }
    }

    /** Laporan dari penerima lama yang sudah diganti diabaikan. */
    internal fun report(source: NdiVideoSource, link: NdiLink) = synchronized(owners) {
        if (owners[source.name] === source && _links.value[source.name] != link) _links.update { it + (source.name to link) }
    }

    /** Pustaka NDI bisa dipakai di HP ini. Dipanggil di luar main thread karena memuat pustaka native. */
    internal val supported: Boolean by lazy {
        val ok = Ndi.ready
        _state.update { it.copy(problem = Ndi.problem, version = if (ok) Ndi.version() else "") }
        ok
    }

    // ---------------------------------------------------------------- Pencarian

    private val lock = Any()
    private var users = 0
    private var worker: Thread? = null

    /** Alamat setiap pengirim yang terlihat, dari Android maupun dari pustaka NDI. */
    @Volatile private var known: Map<String, String> = emptyMap()

    /** Cari source selama ada yang membutuhkan; pasangkan dengan [release]. */
    fun acquire() = synchronized(lock) {
        users++
        if (worker == null) worker = Thread({ work() }, "NdiFinder").apply { start() }
    }

    fun release() = synchronized(lock) { users = (users - 1).coerceAtLeast(0) }

    /** Sambungkan ke source [name]. Alamat yang diketik langsung (ip:port) tidak perlu terlihat dulu. @return 0 = belum bisa. */
    internal fun connect(name: String, lowBandwidth: Boolean): Long {
        val address = known[name] ?: name.takeIf { ADDRESS.matches(it) } ?: return 0L
        return Ndi.openReceiver(Ndi.bytes(name.takeIf { it != address }), Ndi.bytes(address), lowBandwidth)
    }

    private fun work() {
        while (true) {
            runCatching { search() }
            synchronized(lock) {
                if (users == 0 || !supported) {
                    worker = null
                    return
                }
            }
            runCatching { Thread.sleep(1_000) }
        }
    }

    private fun search() {
        if (!supported) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val multicast = wifi.createMulticastLock("OPhoneLive:ndi").apply { setReferenceCounted(false) }
        runCatching { multicast.acquire() }
        val discovery = NdiDiscovery(context)
        discovery.start()
        var finder = 0L
        var finderIps = ""
        try {
            while (synchronized(lock) { users > 0 }) {
                val typed = _state.value.manualIp.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
                val (direct, hosts) = typed.partition { ADDRESS.matches(it) }
                val seen = discovery.peers()
                // Pencarian milik pustaka NDI tetap dipakai untuk pengirim di IP yang diketik pengguna.
                val ips = (seen.values.map { it.substringBefore(':') } + hosts).distinct().sorted().joinToString(",")
                if (finder == 0L || ips != finderIps) {
                    Ndi.closeFinder(finder)
                    finder = Ndi.openFinder(Ndi.bytes(ips))
                    finderIps = ips
                }
                val all = Ndi.list(finder).filterValues { it.isNotEmpty() } + seen + direct.associateWith { it }
                known = all
                _state.update { it.copy(sources = all.keys.sorted(), addresses = all) }
                Thread.sleep(700)
            }
        } finally {
            Ndi.closeFinder(finder)
            known = emptyMap()
            discovery.stop()
            runCatching { multicast.release() }
            _state.update { it.copy(sources = emptyList(), addresses = emptyMap()) }
        }
    }

    private companion object {
        /** 192.168.1.20:5961 */
        val ADDRESS = Regex("\\d{1,3}(\\.\\d{1,3}){3}:\\d{2,5}")
    }
}
