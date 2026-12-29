package com.yuklive.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** Penyedia AI. Claude memakai format aslinya sendiri, yang lain format OpenAI. */
enum class AiProvider(val label: String, val baseUrl: String, val defaultModel: String) {
    /** AI bawaan lewat server pengembang; key-nya adalah kode lisensi, dan modelnya ditentukan server. */
    OPhoneLive("OPhoneLive", "$AI_SERVER/v1", "opl"),
    DeepSeek("DeepSeek", "https://api.deepseek.com", "deepseek-flash"),
    OpenAi("ChatGPT", "https://api.openai.com/v1", ""),
    Claude("Claude", "https://api.anthropic.com/v1", "claude-haiku-5-5"),
    Custom("Custom", "", "");

    companion object {
        /** Yang bisa dipilih pemilik lisensi PRO; paket Gratis tidak mendapat AI. */
        val shown: List<AiProvider> = entries.filter { it != OPhoneLive || BuiltInAi.offered }
    }
}

/** Isian pengguna untuk satu penyedia. */
data class AiProfile(val key: String = "", val model: String = "", val baseUrl: String = "")

/** Penyedia yang siap dipanggil. */
data class AiTarget(val provider: AiProvider, val profile: AiProfile) {
    val model: String get() = profile.model.trim().ifEmpty { provider.defaultModel }
    val base: String get() = if (provider == AiProvider.Custom) AiProtocol.cleanBase(profile.baseUrl) else provider.baseUrl

    /** Yang masih kurang sebelum bisa dipakai. */
    val missing: AiProblem? get() = when {
        provider == AiProvider.OPhoneLive && profile.key.isBlank() -> AiProblem.NoLicense
        provider == AiProvider.Custom && base.isEmpty() -> AiProblem.NoAddress
        provider == AiProvider.Custom && !base.startsWith("https://") -> AiProblem.NotHttps
        // Server custom ada yang tidak memakai key.
        provider != AiProvider.Custom && profile.key.isBlank() -> AiProblem.NoKey
        else -> null
    }
}

enum class AiProblem { NoLicense, NoKey, NoAddress, NotHttps, NoModel, BadKey, NoCredit, TooMany, NotFound, Server, Network, Refused, TooLong, BadAnswer, NoBuiltInCredit, Rejected }

class AiException(val problem: AiProblem, val detail: String = "") : Exception(detail)

class HttpCall(val url: String, val headers: Map<String, String>, val body: String?)

/** Bentuk permintaan dan jawaban tiap penyedia. Tidak menyentuh jaringan, jadi bisa diuji sendiri. */
object AiProtocol {
    private const val MAX_OUTPUT = 8_000
    private const val CLAUDE_VERSION = "2026-10-21"

    fun cleanBase(input: String): String {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) return ""
        if ("://" !in s) s = "https://$s"
        return s.removeSuffix("/chat/completions").removeSuffix("/models").trimEnd('/')
    }

    private fun headers(t: AiTarget): Map<String, String> {
        val key = t.profile.key.trim()
        val json = mapOf("Content-Type" to "application/json", "Accept" to "application/json")
        return json + when {
            t.provider == AiProvider.Claude -> mapOf("x-api-key" to key, "anthropic-version" to CLAUDE_VERSION)
            key.isEmpty() -> emptyMap()
            else -> mapOf("Authorization" to "Bearer $key")
        }
    }

    fun quota(code: String) = HttpCall(AiProvider.OPhoneLive.baseUrl + "/quota", headers(AiTarget(AiProvider.OPhoneLive, AiProfile(code))), null)

    fun models(t: AiTarget) = HttpCall(t.base + "/models" + if (t.provider == AiProvider.Claude) "?limit=100" else "", headers(t), null)

    /**
     * @param limited false = tanpa batas panjang jawaban, untuk server yang menolak parameternya.
     * @param task nama fitur, dipakai AI bawaan untuk menghitung kreditnya.
     */
    fun ask(t: AiTarget, system: String, user: String, limited: Boolean = true, task: String = ""): HttpCall {
        val body = JSONObject().put("model", t.model)
        val messages = JSONArray()
        if (t.provider == AiProvider.Claude) {
            body.put("max_tokens", MAX_OUTPUT).put("system", system)
        } else {
            messages.put(JSONObject().put("role", "system").put("content", system))
            if (limited) body.put(if (t.provider == AiProvider.OpenAi) "max_completion_tokens" else "max_tokens", MAX_OUTPUT)
        }
        messages.put(JSONObject().put("role", "user").put("content", user))
        body.put("messages", messages)
        // Tugasnya ringan: tanpa mode berpikir jawabannya jauh lebih cepat.
        if (t.provider == AiProvider.DeepSeek) body.put("thinking", JSONObject().put("type", "disabled"))
        return HttpCall(t.base + if (t.provider == AiProvider.Claude) "/messages" else "/chat/completions",
            if (t.provider == AiProvider.OPhoneLive) headers(t) + ("X-OPL-Task" to task) else headers(t), body.toString())
    }

    /** Server menolak batas panjang jawaban? Coba lagi tanpa itu. */
    fun rejectsLimit(code: Int, body: String) = code == 400 && ("max_tokens" in body || "max_completion_tokens" in body)

    fun parseModels(body: String): List<String> {
        val o = runCatching { JSONObject(body) }.getOrElse { throw AiException(AiProblem.BadAnswer) }
        val arr = o.optJSONArray("data") ?: o.optJSONArray("models") ?: throw AiException(AiProblem.BadAnswer)
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { m -> m.optString("id").ifEmpty { m.optString("name") } }?.ifEmpty { null }
        }.distinct()
    }

    /** Model yang bisa mengobrol; sisanya (gambar, suara, embedding, …) hanya membuat daftar panjang. */
    fun chatModels(provider: AiProvider, all: List<String>): List<String> {
        if (provider != AiProvider.OpenAi) return all
        val other = listOf("embedding", "tts", "whisper", "dall-e", "image", "audio", "realtime", "transcribe", "moderation", "sora", "davinci", "babbage", "instruct", "video")
        return all.filter { m -> other.none { it in m } }.sortedDescending()
    }

    fun parseAnswer(provider: AiProvider, body: String): String {
        val o = runCatching { JSONObject(body) }.getOrElse { throw AiException(AiProblem.BadAnswer) }
        val text: String
        val stop: String
        if (provider == AiProvider.Claude) {
            text = joinText(o.optJSONArray("content"))
            stop = o.optString("stop_reason")
        } else {
            val choice = o.optJSONArray("choices")?.optJSONObject(0) ?: throw AiException(AiProblem.BadAnswer)
            val message = choice.optJSONObject("message")
            val content = message?.opt("content")
            text = if (content is JSONArray) joinText(content) else (content as? String).orEmpty()
            stop = choice.optString("finish_reason")
            if (text.isBlank() && message?.optString("refusal").orEmpty().let { it.isNotBlank() && it != "null" }) throw AiException(AiProblem.Refused)
        }
        when (stop) {
            "refusal", "content_filter" -> throw AiException(AiProblem.Refused)
            "max_tokens", "length" -> throw AiException(AiProblem.TooLong)
        }
        if (text.isBlank()) throw AiException(AiProblem.BadAnswer)
        return text
    }

    private fun joinText(arr: JSONArray?): String = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
        arr!!.optJSONObject(i)?.takeIf { it.optString("type", "text") == "text" }?.optString("text")
    }.joinToString("")

    fun problem(code: Int, body: String): AiException {
        val e = runCatching { JSONObject(body) }.getOrNull()?.opt("error")
        val detail = when (e) {
            is JSONObject -> e.optString("message")
            is String -> e
            else -> ""
        }.take(200)
        val low = body.lowercase()
        val p = when {
            code == 402 || "insufficient" in low || "credit balance" in low || "quota" in low -> AiProblem.NoCredit
            code == 401 || code == 403 -> AiProblem.BadKey
            code == 429 || code == 529 -> AiProblem.TooMany
            code == 404 || (code == 400 && "model" in low && ("not exist" in low || "not found" in low)) -> AiProblem.NotFound
            else -> AiProblem.Server
        }
        return AiException(p, detail.ifEmpty { "HTTP $code" })
    }

    /** Ambil objek JSON dari jawaban, walau dibungkus kalimat atau blok kode. */
    fun json(answer: String): JSONObject {
        var at = answer.indexOf('{')
        while (at >= 0) {
            val end = closing(answer, at)
            if (end > at) runCatching { JSONObject(answer.substring(at, end + 1)) }.getOrNull()?.let { if (it.length() > 0) return it }
            at = answer.indexOf('{', at + 1)
        }
        throw AiException(AiProblem.BadAnswer)
    }

    private fun closing(s: String, from: Int): Int {
        var depth = 0
        var quoted = false
        var i = from
        while (i < s.length) {
            when (val c = s[i]) {
                '\\' -> if (quoted) i++
                '"' -> quoted = !quoted
                '{', '}' -> if (!quoted) {
                    depth += if (c == '{') 1 else -1
                    if (depth == 0) return i
                }
                else -> Unit
            }
            i++
        }
        return -1
    }
}
