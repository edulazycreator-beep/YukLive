package com.yuklive.app.core.youtube

import com.yuklive.app.core.destination.Ingest
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Yang diperlukan untuk siaran ke kanal ini. [key] rahasia: jangan pernah ditulis ke log. */
class YouTubeStream(val channel: String, val streamId: String, val server: String, val key: String)

enum class YouTubePrivacy(val id: String) { Public("public"), Unlisted("unlisted"), Private("private") }

/** [reason] = kode dari YouTube, mis. liveStreamingNotEnabled. */
class YouTubeError(val reason: String, message: String) : Exception(message)

/** Bagian YouTube Data API yang dipakai: ambil stream key, dan buat siaran untuk key itu. */
@Singleton
class YouTubeApi @Inject constructor() {
    /** Hanya diganti di pengujian. */
    internal var base = "https://www.googleapis.com/youtube/v3"
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    /** Stream key kanal ini. Dibuatkan kalau kanalnya belum punya key yang bisa dipakai berulang. */
    suspend fun stream(token: String): YouTubeStream = withContext(Dispatchers.IO) {
        val channel = call(token, "channels", "part" to "snippet", "mine" to "true").items().firstOrNull()
            ?: throw YouTubeError("youtubeSignupRequired", "no channel")
        val name = channel.getJSONObject("snippet").optString("title")
        val found = call(token, "liveStreams", "part" to "id,snippet,cdn,contentDetails", "mine" to "true", "maxResults" to "50").items()
            .filter { it.optJSONObject("cdn")?.optString("ingestionType") == "rtmp" && it.optJSONObject("contentDetails")?.optBoolean("isReusable", true) != false }
        // Key bawaan kanal lebih dulu: itulah yang dipakai Live Control Room. Yang resolusinya dikunci dihindari.
        val stream = found.sortedWith(
            compareByDescending<JSONObject> { it.optJSONObject("snippet")?.optBoolean("isDefaultStream") == true }
                .thenByDescending { it.getJSONObject("cdn").optString("resolution") == "variable" },
        ).firstOrNull() ?: create(token)
        val info = stream.getJSONObject("cdn").getJSONObject("ingestionInfo")
        YouTubeStream(
            channel = name, streamId = stream.getString("id"),
            server = Ingest.cleanServer(info.optString("rtmpsIngestionAddress").ifEmpty { Ingest.YOUTUBE_SECURE }),
            key = info.getString("streamName"),
        )
    }

    private fun create(token: String): JSONObject = call(
        token, "liveStreams", "part" to "id,snippet,cdn,contentDetails",
        body = JSONObject()
            .put("snippet", JSONObject().put("title", "OPhoneLive"))
            .put("cdn", JSONObject().put("ingestionType", "rtmp").put("resolution", "variable").put("frameRate", "variable"))
            .put("contentDetails", JSONObject().put("isReusable", true)),
    )

    /** Buat siaran yang tayang sendiri begitu gambar masuk. @return tautan tontonannya. */
    suspend fun broadcast(token: String, streamId: String, title: String, privacy: YouTubePrivacy, forKids: Boolean): String = withContext(Dispatchers.IO) {
        val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val id = call(
            token, "liveBroadcasts", "part" to "id,snippet,status,contentDetails",
            body = JSONObject()
                .put("snippet", JSONObject().put("title", cleanTitle(title)).put("scheduledStartTime", now))
                .put("status", JSONObject().put("privacyStatus", privacy.id).put("selfDeclaredMadeForKids", forKids))
                .put(
                    "contentDetails",
                    JSONObject().put("enableAutoStart", true).put("enableAutoStop", true)
                        .put("monitorStream", JSONObject().put("enableMonitorStream", false)),
                ),
        ).getString("id")
        call(token, "liveBroadcasts/bind", "part" to "id,contentDetails", "id" to id, "streamId" to streamId, body = JSONObject())
        "https://youtu.be/$id"
    }

    /** Periksa API key milik pengguna (1 unit kuota). @return null kalau berfungsi, selain itu alasannya. */
    suspend fun checkKey(key: String): String? = withContext(Dispatchers.IO) {
        try {
            val url = "$base/videos".toHttpUrl().newBuilder().addQueryParameter("part", "id").addQueryParameter("id", "jNQXAC9IVRw").addQueryParameter("key", key).build()
            http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) null else errorOf(r.code, r.body?.string().orEmpty()).reason }
        } catch (_: IOException) {
            "network"
        }
    }

    private fun JSONObject.items(): List<JSONObject> = (optJSONArray("items") ?: JSONArray()).let { a -> (0 until a.length()).map(a::getJSONObject) }

    private fun call(token: String, path: String, vararg query: Pair<String, String>, body: JSONObject? = null): JSONObject {
        val url = "$base/$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .apply { if (body != null) post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())) }.build()
        http.newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (r.isSuccessful) return JSONObject(text)
            throw errorOf(r.code, text)
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/youtube"

        fun cleanTitle(raw: String): String = raw.replace("<", "").replace(">", "").trim().take(100).ifEmpty { "OPhoneLive" }

        fun errorOf(code: Int, text: String): YouTubeError {
            val e = runCatching { JSONObject(text).optJSONObject("error") }.getOrNull()
            val reason = e?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
            return YouTubeError(reason.ifEmpty { "http$code" }, e?.optString("message").orEmpty().ifEmpty { "HTTP $code" })
        }
    }
}
