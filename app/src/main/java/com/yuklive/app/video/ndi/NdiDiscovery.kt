package com.yuklive.app.video.ndi

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap

/**
 * Mencari pengirim NDI (_ndi._tcp) lewat layanan bawaan Android. Pencarian milik pustaka NDI sering
 * tidak jalan di Android 12+, jadi alamat yang ditemukan di sini diberikan langsung ke pustakanya.
 */
internal class NdiDiscovery(context: Context) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val found = ConcurrentHashMap<String, String>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var stopped = false

    fun addresses(): List<String> = found.values.distinct()

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) = Unit
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onServiceFound(info: NsdServiceInfo) {
            synchronized(queue) { queue.addLast(info) }
            next()
        }
        override fun onServiceLost(info: NsdServiceInfo) {
            found.remove(info.serviceName)
        }
    }

    fun start() {
        runCatching { nsd.discoverServices("_ndi._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stop() {
        synchronized(queue) {
            stopped = true
            queue.clear()
        }
        runCatching { nsd.stopServiceDiscovery(listener) }
    }

    /** Android lama hanya bisa memproses satu alamat dalam satu waktu. */
    @Suppress("DEPRECATION")
    private fun next() {
        val info = synchronized(queue) {
            if (resolving || stopped) return
            val i = queue.removeFirstOrNull() ?: return
            resolving = true
            i
        }
        val done = {
            synchronized(queue) { resolving = false }
            next()
        }
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done()
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host
                    if (host is Inet4Address) host.hostAddress?.let { found[info.serviceName] = it }
                    done()
                }
            })
        }.onFailure { done() }
    }
}
