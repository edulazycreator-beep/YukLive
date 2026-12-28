package com.yuklive.app.audio.radio

import com.yuklive.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Satu stasiun radio internet. */
data class RadioStation(
    val id: String,
    val name: String,
    val url: String,
    /** Kode negara dua huruf, mis. "ID". */
    val country: String = "",
    val tags: List<String> = emptyList(),
    val codec: String = "",
    val bitrate: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url).put("country", country)
        .put("tags", tags.joinToString(",")).put("codec", codec).put("bitrate", bitrate)

    companion object {
        fun from(o: JSONObject) = RadioStation(
            o.optString("id"), o.optString("name"), o.optString("url"), o.optString("country"),
            o.optString("tags").split(',').filter { it.isNotBlank() }, o.optString("codec"), o.optInt("bitrate"),
        )
    }
}

/**
 * Daftar stasiun radio dari seluruh dunia: radio-browser.info, direktori terbuka yang dikumpulkan dan dirawat
 * bersama oleh komunitasnya. Tidak memerlukan akun atau API key.
 */
@Singleton
class RadioBrowser @Inject constructor() {
    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

    /** Server yang terakhir menjawab; dipakai lagi selama masih jalan. */
    @Volatile private var host: String? = null
    private var hosts: List<String> = emptyList()

    /** Dibuka untuk pengujian. */
    internal var testServer: HttpUrl? = null

    /** @param country kode dua huruf, [tag] = genre; kosong = semuanya. Yang paling banyak didengar di depan. */
    suspend fun search(name: String, country: String, tag: String, limit: Int = 60): List<RadioStation> = withContext(Dispatchers.IO) {
        val list = JSONArray(
            get("json/stations/search") {
                if (name.isNotBlank()) addQueryParameter("name", name.trim())
                if (country.isNotBlank()) addQueryParameter("countrycode", country)
                if (tag.isNotBlank()) addQueryParameter("tag", tag)
                addQueryParameter("order", "clickcount").addQueryParameter("reverse", "true").addQueryParameter("hidebroken", "true").addQueryParameter("limit", "$limit")
            },
        )
        parse(list)
    }

    /** Beri tahu direktori bahwa stasiun ini diputar; dari sinilah urutan yang paling populer dihitung. */
    suspend fun played(id: String) {
        if (id.isBlank()) return
        withContext(Dispatchers.IO) { runCatching { get("json/url/$id") {} } }
    }

    private fun servers(): List<String> {
        if (hosts.isEmpty()) {
            val found = runCatching {
                val arr = JSONArray(fetch("https://all.api.radio-browser.info/json/servers".toHttpUrl()))
                List(arr.length()) { arr.getJSONObject(it).optString("name") }.filter { it.endsWith(".radio-browser.info") }.distinct()
            }.getOrDefault(emptyList())
            hosts = (found + KNOWN).distinct().shuffled()
        }
        return listOfNotNull(host) + hosts.filter { it != host }
    }

    private fun get(path: String, query: HttpUrl.Builder.() -> Unit): String {
        testServer?.let { return fetch(it.newBuilder().addPathSegments(path).apply(query).build()) }
        var last: IOException? = null
        for (h in servers().take(4)) {
            try {
                return fetch(HttpUrl.Builder().scheme("https").host(h).addPathSegments(path).apply(query).build()).also { host = h }
            } catch (e: IOException) {
                last = e
                if (host == h) host = null
            }
        }
        throw last ?: IOException()
    }

    private fun fetch(url: HttpUrl): String =
        http.newCall(Request.Builder().url(url).header("User-Agent", "OPhoneLive/${BuildConfig.VERSION_NAME}").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.string().orEmpty()
        }

    companion object {
        private val KNOWN = listOf("de1.api.radio-browser.info", "de2.api.radio-browser.info", "fi1.api.radio-browser.info", "nl1.api.radio-browser.info", "at1.api.radio-browser.info")

        internal fun parse(list: JSONArray): List<RadioStation> = List(list.length()) { list.getJSONObject(it) }.mapNotNull { o ->
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }
            val name = o.optString("name").trim()
            if (name.isEmpty() || !(url.startsWith("http://") || url.startsWith("https://"))) null
            else RadioStation(
                o.optString("stationuuid"), name.take(80), url, o.optString("countrycode").uppercase(),
                o.optString("tags").split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(3), o.optString("codec").takeIf { it != "UNKNOWN" }.orEmpty(), o.optInt("bitrate"),
            )
        }.distinctBy { it.url }
    }
}
