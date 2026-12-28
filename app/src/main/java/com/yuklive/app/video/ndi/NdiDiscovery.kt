package com.yuklive.app.video.ndi

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * Mencari pengirim NDI (_ndi._tcp) lewat layanan bawaan Android. Pencarian milik pustaka NDI 5 tidak
 * jalan di Android 14, jadi nama dan alamat dari sini dipakai untuk menyambung langsung.
 */
internal class NdiDiscovery(context: Context) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val found = ConcurrentHashMap<String, String>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private val watchers = HashMap<String, Any>()
    private var resolving = false
    private var stopped = false

    /** Nama pengirim → alamat (ip:port). */
    fun peers(): Map<String, String> = found.toMap()

    private fun remember(name: String, addresses: List<InetAddress?>, port: Int) {
        // IPv4 didahulukan; di Android baru, alamat pertama sering IPv6.
        val ip = addresses.firstOrNull { it is Inet4Address }?.hostAddress ?: return
        if (port > 0) found[name] = "$ip:$port"
    }

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) = Unit
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onServiceFound(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && watch(info)) return
            synchronized(queue) { queue.addLast(info) }
            next()
        }
        override fun onServiceLost(info: NsdServiceInfo) {
            found.remove(info.serviceName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) unwatch(info.serviceName)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            synchronized(watchers) { watchers.keys.toList() }.forEach(::unwatch)
        }
    }

    // ---- Android 14+: alamat dipantau terus, termasuk kalau berubah.

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun watch(info: NsdServiceInfo): Boolean {
        val name = info.serviceName
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                synchronized(watchers) { watchers.remove(name) }
                synchronized(queue) { queue.addLast(info) }
                next()
            }
            override fun onServiceUpdated(updated: NsdServiceInfo) = remember(name, updated.hostAddresses, updated.port)
            override fun onServiceLost() {
                found.remove(name)
            }
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        synchronized(watchers) {
            if (stopped || name in watchers) return true
            watchers[name] = callback
        }
        return runCatching { nsd.registerServiceInfoCallback(info, direct, callback) }.onFailure { synchronized(watchers) { watchers.remove(name) } }.isSuccess
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unwatch(name: String) {
        val callback = synchronized(watchers) { watchers.remove(name) } as? NsdManager.ServiceInfoCallback ?: return
        runCatching { nsd.unregisterServiceInfoCallback(callback) }
    }

    private val direct = Executor { it.run() }

    // ---- Android 13 ke bawah: hanya bisa memproses satu alamat dalam satu waktu.

    @SuppressLint("NewApi")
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
                    remember(info.serviceName, listOf(serviceInfo.host), serviceInfo.port)
                    done()
                }
            })
        }.onFailure { done() }
    }
}
