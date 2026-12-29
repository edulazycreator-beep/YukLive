package com.yuklive.app.subtitle.engine

import android.os.SystemClock
import android.util.Base64
import com.yuklive.app.audio.PcmUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Speech-to-text ElevenLabs (Scribe Realtime) lewat WebSocket, dengan API key pengguna atau lewat server AI bawaan.
 *
 * Biayanya dihitung dari lama audio yang dikirim, jadi sambungan ditutup kalau lama tidak ada suara dan
 * dibuka lagi begitu ada suara. Suara selama menyambung disimpan dulu, supaya kata pertama tidak hilang.
 */
class ElevenLabsEngine(private val access: ElevenAccess, private val listener: TranscriptionListener) : TranscriptionEngine {
    override val usesFeed = true

    /** Semua keadaan di bawah hanya disentuh di thread ini. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ElevenLabs") }
    private var language = ""
    private var stopped = false
    private var socket: WebSocket? = null
    private var ready = false
    private val queue = ArrayDeque<ShortArray>()
    private val chunk = ShortArray(CHUNK)
    private var filled = 0
    private var lastVoice = 0L
    private var floor = 0.004f
    private var failures = 0
    private var retryAt = 0L

    private fun run(task: () -> Unit) {
        runCatching { worker.execute { runCatching(task) } }
    }

    override fun start(language: String) = run {
        this.language = language
        listener.onStatus(true)
    }

    override fun stop() {
        run {
            stopped = true
            drop()
            queue.clear()
        }
        worker.shutdown()
        listener.onStatus(false)
    }

    override fun feed(pcm16kMono: ShortArray, length: Int) {
        val copy = pcm16kMono.copyOf(length)
        run {
            if (stopped) return@run
            var at = 0
            while (at < copy.size) {
                val n = min(CHUNK - filled, copy.size - at)
                System.arraycopy(copy, at, chunk, filled, n)
                filled += n
                at += n
                if (filled == CHUNK) {
                    filled = 0
                    take(chunk.copyOf())
                }
            }
        }
    }

    private fun take(audio: ShortArray) {
        val now = SystemClock.elapsedRealtime()
        if (hasVoice(audio)) lastVoice = now
        val quiet = now - lastVoice
        if (ready) {
            send(audio)
            // Jeda biasa tetap dikirim (dipakai untuk mengakhiri kalimat); hening yang lama tidak.
            if (quiet > IDLE_MS) drop()
            return
        }
        queue.addLast(audio)
        // Belum ada suara: cukup simpan sesaat terakhir. Sedang menyambung: simpan sampai beberapa detik.
        val keep = if (socket == null && quiet > 300) PREROLL else MAX_WAITING
        while (queue.size > keep) queue.removeFirst()
        if (socket == null && quiet < 300 && now >= retryAt) connect()
    }

    /** Suara = jelas lebih keras dari dengung ruangan, yang dipelajari perlahan. */
    private fun hasVoice(audio: ShortArray): Boolean {
        var sum = 0.0
        for (s in audio) sum += s.toDouble() * s
        val level = (sqrt(sum / audio.size) / 32768.0).toFloat()
        floor = min(if (level < floor) level else floor + (level - floor) * 0.01f, 0.02f)
        return level > max(0.006f, floor * 1.8f)
    }

    private fun send(audio: ShortArray) {
        val data = Base64.encodeToString(PcmUtils.toBytes(audio), Base64.NO_WRAP)
        socket?.send(JSONObject().put("message_type", "input_audio_chunk").put("audio_base_64", data).put("commit", false).put("sample_rate", RATE).toString())
    }

    private fun drop() {
        ready = false
        val s = socket ?: return
        socket = null
        s.close(1000, null)
    }

    private fun connect() {
        val request = request(access, language)
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = run { if (webSocket === socket) message(text) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                run { if (webSocket === socket) lost(null) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code
                run { if (webSocket === socket) lost(refusal(code)) }
            }
        })
    }

    private fun message(text: String) {
        val o = JSONObject(text)
        when (val type = o.optString("message_type")) {
            "session_started" -> {
                ready = true
                failures = 0
                listener.onStatus(true)
                while (queue.isNotEmpty()) send(queue.removeFirst())
            }
            "partial_transcript" -> clean(o)?.let(listener::onPartial)
            "committed_transcript" -> clean(o)?.let(listener::onFinal)
            else -> errorOf(type)?.let(::lost)
        }
    }

    /** Keterangan bunyi seperti "(tepuk tangan)" bukan ucapan. */
    private fun clean(o: JSONObject): String? = o.optString("text").replace(NOTES, " ").trim().ifEmpty { null }

    /** Arti penolakan saat menyambung. */
    private fun refusal(code: Int?): String = when {
        code == 401 || code == 403 -> "auth"
        access.builtIn && code == 402 -> "quota"
        access.builtIn && code == 503 -> "service"
        else -> "network"
    }

    private fun lost(error: String?) {
        ready = false
        socket?.cancel()
        socket = null
        if (stopped) return
        if (error in FATAL) {
            stopped = true
            queue.clear()
            listener.onError(error!!)
            return
        }
        if (error != null) {
            failures++
            // Server bawaan yang tidak menjawab terus-menerus: lebih baik pindah mesin daripada subtitle mati.
            if (access.builtIn && failures >= 5) return lost("service")
            retryAt = SystemClock.elapsedRealtime() + min(20_000L, 700L shl min(failures, 5))
            if (failures >= 2) listener.onError("network")
        }
    }

    companion object {
        private const val RATE = 16_000
        /** 100 ms. */
        private const val CHUNK = RATE / 10
        private const val PREROLL = 6
        private const val MAX_WAITING = 80
        private const val IDLE_MS = 12_000L
        private val NOTES = Regex("[(\\[][^)\\]]*[)\\]]")
        private val FATAL = setOf("auth", "quota", "terms", "service")

        private val http by lazy { OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS).build() }

        /** Hanya diganti saat diuji. */
        internal var server = "https://api.elevenlabs.io"

        private fun request(access: ElevenAccess, language: String): Request {
            val code = language.substringBefore('-').lowercase()
            val url = "${access.server}/v1/speech-to-text/realtime?model_id=scribe_v2_realtime&audio_format=pcm_16000" +
                "&commit_strategy=vad&vad_silence_threshold_secs=0.8" + if (code.isEmpty() || code == "auto") "" else "&language_code=$code"
            return Request.Builder().url(url).apply {
                if (access.builtIn) header("Authorization", "Bearer ${access.token}") else header("xi-api-key", access.token)
            }.build()
        }

        /** Arti pesan kesalahan dari server; null = bukan kesalahan. */
        private fun errorOf(type: String): String? = when (type) {
            "auth_error" -> "auth"
            "quota_exceeded" -> "quota"
            "unaccepted_terms" -> "terms"
            "service_unavailable" -> "service"
            "error", "rate_limited", "queue_overflow", "resource_exhausted", "session_time_limit_exceeded", "input_error",
            "invalid_request", "chunk_size_exceeded", "insufficient_audio_activity", "transcriber_error" -> "network"
            else -> null
        }

        /** Coba sambungkan sekali. @return null = berhasil, selain itu kode kesalahannya. */
        suspend fun check(key: String): String? {
            val result = CompletableDeferred<String?>()
            val socket = http.newWebSocket(request(ElevenAccess(server, key, false), "auto"), object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val type = runCatching { JSONObject(text).optString("message_type") }.getOrDefault("")
                    if (type == "session_started") result.complete(null) else errorOf(type)?.let(result::complete)
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    result.complete("network")
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    result.complete(if (response?.code == 401 || response?.code == 403) "auth" else "network")
                }
            })
            try {
                return withTimeoutOrNull(12_000) { result.await() ?: "" }.let { if (it == null) "network" else it.ifEmpty { null } }
            } finally {
                socket.close(1000, null)
            }
        }
    }
}
