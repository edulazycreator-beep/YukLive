package com.yuklive.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Memanggil server AI OPhoneLive dengan lisensi pengguna. */
@Singleton
class AiClient @Inject constructor() {

    /** Sisa jatah AI untuk lisensi ini. */
    suspend fun quota(a: AiAccess): AiQuota {
        val (status, body) = send(AiProtocol.quota(a), 15_000)
        if (status !in 200..299) throw AiProtocol.problem(status, body)
        return runCatching { AiQuota.parse(body) }.getOrElse { throw AiException(AiProblem.BadAnswer) }
    }

    suspend fun ask(a: AiAccess, p: Prompt): String {
        val (status, body) = send(AiProtocol.ask(a, p), 120_000)
        if (status !in 200..299) throw AiProtocol.problem(status, body)
        return AiProtocol.parseAnswer(body)
    }

    private suspend fun send(call: HttpCall, timeout: Int): Pair<Int, String> = withContext(Dispatchers.IO) {
        try {
            runInterruptible { request(call, timeout) }
        } catch (e: IOException) {
            throw AiException(AiProblem.Network, e.message.orEmpty())
        }
    }

    private fun request(call: HttpCall, timeout: Int): Pair<Int, String> {
        val c = URL(call.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = timeout
            // Jangan bawa kode lisensi ke alamat lain.
            c.instanceFollowRedirects = false
            call.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (call.body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.outputStream.use { it.write(call.body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            return code to stream?.use { it.readBytes().decodeToString() }.orEmpty()
        } finally {
            c.disconnect()
        }
    }
}
