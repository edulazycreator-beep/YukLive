package com.yuklive.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Memanggil penyedia AI langsung dari HP pengguna, dengan API key miliknya sendiri. */
@Singleton
class AiClient @Inject constructor() {

    suspend fun models(t: AiTarget): List<String> {
        t.missing?.let { throw AiException(it) }
        val (code, body) = send(AiProtocol.models(t), 20_000)
        if (code !in 200..299) throw AiProtocol.problem(code, body)
        return AiProtocol.chatModels(t.provider, AiProtocol.parseModels(body))
    }

    suspend fun ask(t: AiTarget, p: Prompt): String {
        t.missing?.let { throw AiException(it) }
        if (t.model.isEmpty()) throw AiException(AiProblem.NoModel)
        var (code, body) = send(AiProtocol.ask(t, p.system, p.user), 120_000)
        if (AiProtocol.rejectsLimit(code, body) && t.provider != AiProvider.Claude) {
            val again = send(AiProtocol.ask(t, p.system, p.user, limited = false), 120_000)
            code = again.first
            body = again.second
        }
        if (code !in 200..299) throw AiProtocol.problem(code, body)
        return AiProtocol.parseAnswer(t.provider, body)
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
            // Jangan bawa API key ke alamat lain.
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
