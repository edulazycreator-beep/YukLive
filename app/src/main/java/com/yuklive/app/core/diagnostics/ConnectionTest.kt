package com.yuklive.app.core.diagnostics

import android.os.SystemClock
import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Hasil satu jalur: [ms] terisi kalau server menjawab salam RTMP, selain itu [problem]. */
data class RouteResult(val server: String, val ms: Int?, val problem: String?)

/**
 * Mengetes jalur siaran sampai server menjawab salam pembuka RTMP. Stream key tidak dikirim, jadi aman
 * dipakai kapan saja dan tidak memulai siaran.
 */
@Singleton
class ConnectionTest @Inject constructor() {

    suspend fun run(servers: List<String>): List<RouteResult> = withContext(Dispatchers.IO) {
        coroutineScope { servers.map { s -> async { test(s) } }.awaitAll() }
    }

    private fun test(server: String): RouteResult {
        val start = SystemClock.elapsedRealtime()
        return runCatching { greet(server) }.fold(
            { RouteResult(server, (SystemClock.elapsedRealtime() - start).toInt(), null) },
            { RouteResult(server, null, "${it.javaClass.simpleName}: ${it.message.orEmpty()}") },
        )
    }

    private fun greet(server: String) {
        val secure = server.startsWith("rtmps", ignoreCase = true)
        val address = server.substringAfter("://").substringBefore('/')
        val host = address.substringBefore(':')
        val port = address.substringAfter(':', "").toIntOrNull() ?: if (secure) 443 else 1935
        Socket().use { tcp ->
            tcp.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            tcp.soTimeout = TIMEOUT_MS
            val socket = if (!secure) tcp else {
                ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(tcp, host, port, true) as SSLSocket).apply { startHandshake() }
            }
            // C0 + C1: versi 3 dan 1536 byte. Server RTMP membalas S0 + S1 dengan bentuk yang sama.
            socket.getOutputStream().apply {
                write(ByteArray(1 + 1536).also { it[0] = 3 })
                flush()
            }
            val reply = readFully(socket.getInputStream(), 1 + 1536)
            check(reply[0].toInt() == 3) { "bukan server RTMP" }
        }
    }

    private fun readFully(input: InputStream, size: Int): ByteArray {
        val b = ByteArray(size)
        var at = 0
        while (at < size) {
            val n = input.read(b, at, size - at)
            if (n < 0) throw EOFException("closed")
            at += n
        }
        return b
    }

    private companion object {
        const val TIMEOUT_MS = 8_000
    }
}
