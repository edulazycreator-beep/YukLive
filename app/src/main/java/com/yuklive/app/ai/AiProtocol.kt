package com.yuklive.app.ai

import org.json.JSONArray
import org.json.JSONObject

enum class AiProblem { NoLicense, Rejected, NoCredit, TooMany, Server, Network, Refused, TooLong, BadAnswer }

class AiException(val problem: AiProblem, val detail: String = "") : Exception(detail)

class HttpCall(val url: String, val headers: Map<String, String>, val body: String?)

/** Lisensi yang dipakai memanggil server: kodenya, dan HP tempat kode itu ditukarkan. */
data class AiAccess(val code: String, val phone: String)

/** Bentuk permintaan dan jawaban server AI OPhoneLive. Tidak menyentuh jaringan, jadi bisa diuji sendiri. */
object AiProtocol {
    fun headers(a: AiAccess): Map<String, String> = mapOf("Authorization" to "Bearer ${a.code}", "X-OPL-Device" to a.phone)

    private fun call(a: AiAccess, path: String, more: Map<String, String> = emptyMap(), body: String? = null) =
        HttpCall("$AI_SERVER/v1$path", headers(a) + mapOf("Content-Type" to "application/json", "Accept" to "application/json") + more, body)

    fun quota(a: AiAccess) = call(a, "/quota")

    /** Model, batas panjang jawaban, dan kreditnya ditentukan server dari nama fiturnya. */
    fun ask(a: AiAccess, p: Prompt): HttpCall {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", p.system))
            .put(JSONObject().put("role", "user").put("content", p.user))
        return call(a, "/chat/completions", mapOf("X-OPL-Task" to p.task), JSONObject().put("messages", messages).toString())
    }

    fun parseAnswer(body: String): String {
        val choice = runCatching { JSONObject(body) }.getOrNull()?.optJSONArray("choices")?.optJSONObject(0) ?: throw AiException(AiProblem.BadAnswer)
        when (choice.optString("finish_reason")) {
            "refusal", "content_filter" -> throw AiException(AiProblem.Refused)
            "max_tokens", "length" -> throw AiException(AiProblem.TooLong)
        }
        return choice.optJSONObject("message")?.optString("content").orEmpty().ifBlank { throw AiException(AiProblem.BadAnswer) }
    }

    /** Penolakan server; kodenya ditulis di server/proxy.go. */
    fun problem(status: Int, body: String): AiException {
        val e = runCatching { JSONObject(body) }.getOrNull()?.optJSONObject("error")
        val p = when (status) {
            402 -> AiProblem.NoCredit
            401, 403, 409 -> AiProblem.Rejected
            429 -> AiProblem.TooMany
            else -> AiProblem.Server
        }
        return AiException(p, e?.optString("message").orEmpty().take(200).ifEmpty { "HTTP $status" })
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
