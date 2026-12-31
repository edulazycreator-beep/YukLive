package com.yuklive.app.stream

import com.yuklive.app.core.Edition
import android.util.Log
import com.yuklive.app.ai.AI_SERVER
import com.yuklive.app.core.device.DeviceStatusMonitor
import com.yuklive.app.core.license.LicenseManager
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

enum class OnlineStatus { Off, Connecting, On, Refused, OldServer }

data class RemoteOnlineState(
    val status: OnlineStatus = OnlineStatus.Off,
    val url: String = "",
    val pin: String = "",
    /** Berapa browser yang sedang membuka remote ini. */
    val viewers: Int = 0,
) {
    val running: Boolean get() = status == OnlineStatus.Connecting || status == OnlineStatus.On
}

/**
 * Remote control lewat internet. HP yang menyambung ke server OPhoneLive, lalu server meneruskan perintah dari browser,
 * jadi jalan juga di data seluler. Yang lewat hanya perintah dan status; siarannya tidak pernah lewat server ini.
 * Tautan dan PIN dibuat baru setiap kali dinyalakan, dan tetap sama selama sambungannya putus-nyambung.
 */
@Singleton
class RemoteOnline @Inject constructor(
    private val remote: RemoteControl,
    private val license: LicenseManager,
    private val device: DeviceStatusMonitor,
) {
    private val _state = MutableStateFlow(RemoteOnlineState())
    val state: StateFlow<RemoteOnlineState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Perintah dijalankan berurutan, di luar thread jaringan. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "RemoteOnline") }
    private val http by lazy { OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).build() }

    private var room = ""
    private var socket: WebSocket? = null
    private var retry: Job? = null
    private var failures = 0

    init {
        if (Edition.PRO) scope.launch {
            device.online.drop(1).collect { on -> if (on && socket == null && _state.value.running) connect() }
        }
    }

    fun start() {
        if (_state.value.running) return
        val random = SecureRandom()
        room = String(CharArray(ROOM_LENGTH) { ROOM_LETTERS[random.nextInt(ROOM_LETTERS.length)] })
        val pin = String.format(java.util.Locale.US, "%06d", random.nextInt(1_000_000))
        failures = 0
        _state.value = RemoteOnlineState(OnlineStatus.Connecting, "$AI_SERVER/r/$room", pin)
        connect()
    }

    fun stop() = end(OnlineStatus.Off)

    /** Putuskan semua yang tersambung: tautan dan PIN lama langsung mati. */
    fun renew() {
        stop()
        start()
    }

    private fun end(status: OnlineStatus) {
        retry?.cancel()
        val s = socket
        socket = null
        s?.close(1000, null)
        _state.value = RemoteOnlineState(status)
    }

    private fun connect() {
        if (!Edition.PRO) return
        retry?.cancel()
        val code = license.code() ?: return end(OnlineStatus.Refused)
        val request = Request.Builder().url("$AI_SERVER/v1/remote?room=$room")
            .header("Authorization", "Bearer $code").header("X-OPL-Device", license.phone).build()
        val pin = _state.value.pin
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val (theme, lang) = remote.look()
                webSocket.send(JSONObject().put("pin", pin).put("lang", lang).put("theme", JSONObject(theme)).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                worker.execute { runCatching { message(webSocket, JSONObject(text)) }.onFailure { Log.w("RemoteOnline", "pesan: ${it.message}") } }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                scope.launch { lost(webSocket, 0) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code ?: 0
                scope.launch { lost(webSocket, status) }
            }
        })
    }

    private fun lost(s: WebSocket, code: Int) {
        if (s !== socket) return
        socket = null
        when (code) {
            // Lisensinya ditolak: mencoba lagi tidak akan membantu.
            401, 403, 409 -> {
                license.verify(now = true)
                return end(OnlineStatus.Refused)
            }
            404 -> return end(OnlineStatus.OldServer)
        }
        _state.update { it.copy(status = OnlineStatus.Connecting, viewers = 0) }
        val wait = (RETRY_MS shl failures.coerceAtMost(3))
        failures++
        retry = scope.launch {
            delay(wait)
            connect()
        }
    }

    private fun message(s: WebSocket, o: JSONObject) {
        if (o.has("ok")) {
            scope.launch {
                if (s !== socket) return@launch
                failures = 0
                _state.update { it.copy(status = OnlineStatus.On) }
            }
            return
        }
        if (o.has("viewers")) {
            val n = o.getInt("viewers")
            scope.launch { if (s === socket) _state.update { it.copy(viewers = n) } }
            return
        }
        val n = o.getInt("n")
        val q = o.optJSONObject("q")?.let { a -> a.keys().asSequence().associateWith { a.getString(it) } }.orEmpty()
        val action = o.getString("do")
        if (action == "slide") {
            val image = remote.slide(q) ?: ByteArray(0)
            s.send(ByteBuffer.allocate(4 + image.size).putInt(n).put(image).array().toByteString())
        } else s.send(JSONObject().put("n", n).put("body", remote.run("/api/$action", q)).toString())
    }

    private companion object {
        const val ROOM_LENGTH = 12
        /** Tanpa 0, 1, dan huruf besar, supaya mudah diketik ulang. */
        const val ROOM_LETTERS = "abcdefghijkmnpqrstuvwxyz23456789"
        const val RETRY_MS = 2_000L
    }
}
