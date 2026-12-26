package com.yuklive.app.overlay.chat

import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class ChatMessage(val id: String, val author: String, val text: String)

enum class ChatStatus { Idle, NoKey, Connecting, Connected, NotLive, Error }

data class ChatState(
    val status: ChatStatus = ChatStatus.Idle,
    val messages: List<ChatMessage> = emptyList(),
    val videoId: String? = null,
    /** Pesan yang lebih panjang ke belakang, untuk dirangkum AI. */
    val log: List<ChatMessage> = emptyList(),
)

/**
 * Mengambil chat live YouTube (YouTube Data API v3, pakai API key dari Pengaturan)
 * untuk layer overlay "Chat". Hanya berjalan kalau ada layer Chat dengan link video.
 */
@Singleton
class YouTubeChat @Inject constructor(
    overlayRepo: OverlayRepository,
    settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        scope.launch {
            combine(overlayRepo.document, settings.settings) { doc, st ->
                val video = doc.scenes.asSequence().flatMap { it.layers + it.verticalLayers }
                    .firstOrNull { it.type == LayerType.Chat && it.chatVideo.isNotBlank() }?.chatVideo
                (video?.let(::extractVideoId)) to st.youtubeApiKey.trim()
            }.distinctUntilChanged().collect { (videoId, key) -> restart(videoId, key) }
        }
    }

    /** Ambil ulang sekarang (tombol "Sambungkan ulang"). */
    fun reconnect() {
        val v = _state.value.videoId ?: return
        job?.cancel()
        job = scope.launch { poll(v, lastKey) }
    }

    private var lastKey = ""

    private fun restart(videoId: String?, key: String) {
        job?.cancel()
        lastKey = key
        if (videoId == null) {
            _state.value = ChatState()
            return
        }
        if (key.isBlank()) {
            _state.value = ChatState(ChatStatus.NoKey, videoId = videoId)
            return
        }
        job = scope.launch { poll(videoId, key) }
    }

    /** Cari chat live-nya lalu ambil pesan terus-menerus. Belum live / gagal → dicoba lagi sendiri. */
    private suspend fun poll(videoId: String, key: String) {
        _state.value = ChatState(ChatStatus.Connecting, videoId = videoId)
        var errors = 0
        while (true) {
            val chatId = try {
                liveChatId(videoId, key).also { errors = 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                errors++
                setStatus(ChatStatus.Error)
                delay(backoff(errors))
                continue
            }
            if (chatId == null) {
                // Overlay sering dipasang sebelum live dimulai (1 unit kuota per pengecekan).
                setStatus(ChatStatus.NotLive)
                delay(NOT_LIVE_RETRY_MS)
                continue
            }
            readMessages(chatId, key)
        }
    }

    /** Berhenti setelah beberapa kali gagal berturut-turut (mis. live berakhir) → chat dicari ulang. */
    private suspend fun readMessages(chatId: String, key: String) {
        var pageToken: String? = null
        var errors = 0
        while (errors < 3) {
            val wait = try {
                val res = fetch(
                    "https://www.googleapis.com/youtube/v3/liveChat/messages?part=snippet,authorDetails&maxResults=200" +
                        "&liveChatId=${enc(chatId)}&key=${enc(key)}" + (pageToken?.let { "&pageToken=${enc(it)}" } ?: ""),
                )
                pageToken = res.optString("nextPageToken").ifBlank { null }
                val items = res.optJSONArray("items")
                val fresh = (0 until (items?.length() ?: 0)).mapNotNull { i ->
                    val o = items!!.getJSONObject(i)
                    val text = o.optJSONObject("snippet")?.optString("displayMessage").orEmpty()
                    val author = o.optJSONObject("authorDetails")?.optString("displayName").orEmpty()
                    if (text.isBlank()) null else ChatMessage(o.optString("id"), author, text)
                }
                _state.value = _state.value.copy(
                    status = ChatStatus.Connected,
                    messages = (_state.value.messages + fresh).distinctBy { it.id }.takeLast(30),
                    log = (_state.value.log + fresh).distinctBy { it.id }.takeLast(300),
                )
                errors = 0
                // Hemat kuota API: minimal 6 detik.
                res.optLong("pollingIntervalMillis", 6000L).coerceAtLeast(6000L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                errors++
                setStatus(ChatStatus.Error)
                backoff(errors)
            }
            delay(wait)
        }
    }

    private fun setStatus(status: ChatStatus) {
        _state.value = _state.value.copy(status = status)
    }

    private fun backoff(errors: Int): Long = (5000L * errors).coerceAtMost(60_000L)

    private suspend fun liveChatId(videoId: String, key: String): String? {
        val res = fetch("https://www.googleapis.com/youtube/v3/videos?part=liveStreamingDetails&id=${enc(videoId)}&key=${enc(key)}")
        val item = res.optJSONArray("items")?.optJSONObject(0) ?: return null
        return item.optJSONObject("liveStreamingDetails")?.optString("activeLiveChatId")?.ifBlank { null }
    }

    private suspend fun fetch(url: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        try {
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP $code")
            JSONObject(body)
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val NOT_LIVE_RETRY_MS = 30_000L

        /** Terima ID langsung atau link youtube.com/watch?v=, youtu.be/, /live/, /shorts/. */
        fun extractVideoId(input: String): String? {
            val s = input.trim()
            if (s.isEmpty()) return null
            Regex("""(?:v=|youtu\.be/|/live/|/shorts/|/embed/)([A-Za-z0-9_-]{11})""").find(s)?.let { return it.groupValues[1] }
            return if (Regex("""^[A-Za-z0-9_-]{11}$""").matches(s)) s else null
        }
    }
}
