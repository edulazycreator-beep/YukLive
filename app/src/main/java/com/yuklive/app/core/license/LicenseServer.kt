package com.yuklive.app.core.license

import com.yuklive.app.core.Edition
import com.yuklive.app.ai.AI_SERVER
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Percakapan dengan server pengembang yang tidak memerlukan kuota: menukarkan kode dan menanyakan versi terbaru. */
object LicenseServer {
    /** @param problem kode penolakan dari server; null = diterima. */
    data class Answer(val start: Long, val days: Int, val problem: String?, val code: String? = null)

    /** Versi yang bisa diunduh. */
    data class Release(val code: Int, val name: String, val notes: String, val size: Long)

    const val DOWNLOAD_PAGE = "$AI_SERVER/unduh"

    /** @return null = server tidak bisa dihubungi. */
    suspend fun redeem(code: String, device: String, check: Boolean): Answer? {
        if (!Edition.WEB) return null
        val body = JSONObject().put("code", code).put("device", device).put("check", check).toString()
        val (status, text) = call("/v1/redeem", body) ?: return null
        return runCatching { answer(status, text) }.getOrDefault(Answer(0, 0, "server"))
    }

    /** Menukarkan kode promo; [Answer.code] = kode lisensi yang didapat. @return null = server tidak bisa dihubungi. */
    suspend fun promo(name: String, device: String): Answer? {
        if (!Edition.WEB) return null
        val (status, text) = call("/v1/promo", JSONObject().put("promo", name).put("device", device).toString()) ?: return null
        return runCatching { answer(status, text) }.getOrDefault(Answer(0, 0, "server"))
    }

    /** Uji coba PRO. [check] = hanya menanyakan yang sudah berjalan. @return null = server tidak bisa dihubungi. */
    suspend fun trial(device: String, check: Boolean): Answer? {
        if (!Edition.WEB) return null
        val (status, text) = call("/v1/trial", JSONObject().put("device", device).put("check", check).toString()) ?: return null
        return runCatching { answer(status, text) }.getOrDefault(Answer(0, 0, "server"))
    }

    fun answer(status: Int, text: String): Answer {
        val o = JSONObject(text)
        if (status != 200) return Answer(0, 0, o.optJSONObject("error")?.optString("code")?.ifEmpty { null } ?: "server")
        return Answer(o.getLong("start"), o.getInt("days"), null, o.optString("code").ifEmpty { null })
    }

    /** @return versi di server; [Result.failure] = tidak bisa ditanyakan, null = belum ada yang diunggah. */
    suspend fun release(): Result<Release?> {
        val (status, text) = call("/v1/app", null) ?: return Result.failure(IOException())
        if (status == 404) return Result.success(null)
        return runCatching { JSONObject(text).run { Release(getInt("code"), getString("name"), optString("notes"), optLong("size")) } }
    }

    private suspend fun call(path: String, body: String?): Pair<Int, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(AI_SERVER + path).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 15_000
                c.instanceFollowRedirects = false
                if (body != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val status = c.responseCode
                status to (if (status in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }
}
