package com.yuklive.app.video.ndi

import android.content.Context
import android.net.wifi.WifiManager
import com.yuklive.app.audio.AudioMixer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.walkerknapp.devolay.Devolay
import me.walkerknapp.devolay.DevolayFinder
import me.walkerknapp.devolay.DevolayReceiver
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
    val unsupported: Boolean = false,
)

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
        // runCatching: pustaka native yang gagal dimuat melempar Error, bukan Exception.
        val ok = runCatching { Devolay.loadLibraries() == 0 && Devolay.isSupportedCpu() }.getOrDefault(false)
        if (!ok) _state.update { it.copy(unsupported = true) }
        ok
    }

    // ---------------------------------------------------------------- Pencarian

    private val lock = Any()
    private var users = 0
    private var worker: Thread? = null

    private val finderLock = Any()
    private var finder: DevolayFinder? = null

    /** Cari source selama ada yang membutuhkan; pasangkan dengan [release]. */
    fun acquire() = synchronized(lock) {
        users++
        if (worker == null) worker = Thread({ work() }, "NdiFinder").apply { start() }
    }

    fun release() = synchronized(lock) { users = (users - 1).coerceAtLeast(0) }

    /** Sambungkan ke source [name] kalau terlihat di jaringan. */
    internal fun connect(name: String, lowBandwidth: Boolean): DevolayReceiver? = synchronized(finderLock) {
        // Daftar source hanya berlaku sampai pemanggilan berikutnya, jadi dipakai selagi terkunci.
        val match = finder?.currentSources?.firstOrNull { it.sourceName == name } ?: return null
        DevolayReceiver(
            match, DevolayReceiver.ColorFormat.RGBX_RGBA,
            if (lowBandwidth) DevolayReceiver.RECEIVE_BANDWIDTH_LOWEST else DevolayReceiver.RECEIVE_BANDWIDTH_HIGHEST,
            false, "OPhoneLive",
        )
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
        var finderIps = ""
        try {
            while (synchronized(lock) { users > 0 }) {
                // IP yang ditemukan Android + IP manual diberikan langsung ke NDI.
                val ips = (discovery.addresses() + _state.value.manualIp.split(',', ' ')).map { it.trim() }
                    .filter { it.isNotEmpty() }.distinct().sorted().joinToString(",")
                val names = synchronized(finderLock) {
                    if (finder == null || ips != finderIps) {
                        finder?.close()
                        finder = null
                        finder = DevolayFinder(true, null, ips.ifEmpty { null })
                        finderIps = ips
                    }
                    finder?.currentSources.orEmpty().map { it.sourceName }.sorted()
                }
                _state.update { it.copy(sources = names) }
                Thread.sleep(700)
            }
        } finally {
            synchronized(finderLock) {
                finder?.close()
                finder = null
            }
            discovery.stop()
            runCatching { multicast.release() }
            _state.update { it.copy(sources = emptyList()) }
        }
    }
}
