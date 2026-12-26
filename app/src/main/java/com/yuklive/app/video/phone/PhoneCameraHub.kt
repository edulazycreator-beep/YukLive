package com.yuklive.app.video.phone

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** HP kamera yang terlihat di jaringan. */
data class PhonePeer(val id: String, val name: String, val host: String, val port: Int)

enum class PhoneStatus { Searching, Connecting, WaitingApproval, Denied, Playing, Lost }

data class PhoneLink(val status: PhoneStatus = PhoneStatus.Searching, val width: Int = 0, val height: Int = 0, val fps: Int = 0)

/**
 * Sisi studio untuk "HP lain jadi kamera": mencari HP kamera di Wi-Fi yang sama, menyimpan keadaan
 * tiap sambungan, dan meneruskan tally.
 */
@Singleton
class PhoneCameraHub @Inject constructor(@ApplicationContext private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val prefs = context.getSharedPreferences("phone_camera", Context.MODE_PRIVATE)

    /** Tanda pengenal studio ini, supaya HP kamera cukup mengizinkan sekali. */
    val studioId: String = prefs.getString("studio_id", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("studio_id", it).apply()
    }
    val studioName: String = Build.MODEL ?: "Studio"

    private val _peers = MutableStateFlow<List<PhonePeer>>(emptyList())
    val peers: StateFlow<List<PhonePeer>> = _peers.asStateFlow()

    private val _links = MutableStateFlow<Map<String, PhoneLink>>(emptyMap())
    val links: StateFlow<Map<String, PhoneLink>> = _links.asStateFlow()

    private val tallies = ConcurrentHashMap<String, Tally>()

    fun setTally(map: Map<String, Tally>) {
        tallies.keys.filter { it !in map }.forEach { tallies.remove(it) }
        tallies.putAll(map)
    }

    internal fun tallyOf(id: String): Tally = tallies[id] ?: Tally.Off

    fun isPlaying(id: String): Boolean = _links.value[id]?.status == PhoneStatus.Playing

    internal fun report(id: String, link: PhoneLink?) = _links.update { if (link == null) it - id else it + (id to link) }

    /** Alamat HP kamera [id]; "ip:192.168.1.5" = alamat yang diketik pengguna. */
    internal fun resolve(id: String): Pair<String, Int>? {
        if (id.startsWith(MANUAL)) return id.removePrefix(MANUAL).trim().ifEmpty { null }?.let { it to PhoneProtocol.PORT }
        return _peers.value.firstOrNull { it.id == id }?.let { it.host to it.port }
    }

    fun source(id: String) = PhoneCameraSource(context, this, id)

    // ---------------------------------------------------------------- Pencarian

    private var users = 0
    private var listener: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    /** Cari HP kamera selama ada yang membutuhkan; pasangkan dengan [release]. Main thread. */
    fun acquire() {
        if (users++ > 0) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicast = wifi.createMulticastLock("OPhoneLive:phone").apply { setReferenceCounted(false) }
            .also { runCatching { it.acquire() } }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                main.post {
                    queue.addLast(info)
                    resolveNext()
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post { _peers.update { list -> list.filterNot { serviceNames[it.id] == info.serviceName } } }
            }
        }
        listener = l
        runCatching { nsd.discoverServices(PhoneProtocol.SERVICE, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        runCatching { multicast?.release() }
        multicast = null
        queue.clear()
        _peers.value = emptyList()
    }

    private val serviceNames = HashMap<String, String>()

    /** Android lama hanya bisa memproses satu alamat dalam satu waktu. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = true
        fun done(found: NsdServiceInfo?) {
            main.post {
                resolving = false
                val host = found?.host
                if (found != null && host is Inet4Address && users > 0) {
                    val id = found.attributes["id"]?.let { String(it) } ?: info.serviceName
                    val name = found.attributes["name"]?.let { String(it) } ?: info.serviceName
                    serviceNames[id] = info.serviceName
                    val peer = PhonePeer(id, name, host.hostAddress.orEmpty(), found.port)
                    _peers.update { list -> (list.filterNot { it.id == id } + peer).sortedBy { it.name } }
                }
                resolveNext()
            }
        }
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done(null)
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) = done(serviceInfo)
            })
        }.onFailure { done(null) }
    }

    companion object {
        const val MANUAL = "ip:"
    }
}
