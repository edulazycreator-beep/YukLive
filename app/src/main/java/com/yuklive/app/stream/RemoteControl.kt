package com.yuklive.app.stream

import com.yuklive.app.core.Edition
import com.yuklive.app.overlay.isFile
import com.yuklive.app.R
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.MusicPlayer
import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.core.live.LiveSessionRepository
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.feature.studio.SceneEditorViewModel
import com.yuklive.app.feature.studio.channelLabel
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.SlideClocks
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.video.CameraController
import com.yuklive.app.video.deck.DeckStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class RemoteState(val running: Boolean = false, val url: String? = null, val pin: String = "")

/**
 * Remote control lewat Wi-Fi: server HTTP kecil di port 8080. Buka alamatnya di browser HP/laptop
 * lain dalam jaringan yang sama untuk ganti scene, tampilkan overlay, mulai/akhiri live, rekam, atur suara,
 * pindah slide, dan memutar media. Tampilannya ada di assets/remote dan mengikuti tema aplikasi.
 * Setiap permintaan wajib membawa PIN 4 digit yang tampil di aplikasi.
 */
@Singleton
class RemoteControl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: StreamEngine,
    private val overlay: OverlayRepository,
    private val destinations: DestinationRepository,
    private val mixer: AudioMixer,
    private val music: MusicPlayer,
    private val decks: DeckStore,
    private val camera: CameraController,
    private val session: LiveSessionRepository,
) {
    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()
    private var server: ServerSocket? = null
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var targets: List<Destination> = emptyList()
    private val guess = Any()

    init {
        scope.launch { destinations.state.collect { targets = it.targets } }
    }

    fun start() {
        if (server != null) return
        val pin = String.format("%04d", Random.nextInt(0, 10000))
        val socket = runCatching { ServerSocket(PORT) }.getOrElse { runCatching { ServerSocket(PORT + 1) }.getOrNull() } ?: return
        server = socket
        val ip = NetworkUtils.localIpv4()
        _state.value = RemoteState(true, ip?.let { "http://$it:${socket.localPort}" }, pin)
        thread = Thread({
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                // Browser sering membuka koneksi cadangan tanpa mengirim apa pun, atau menutupnya di
                // tengah jalan. Itu wajar dan tidak boleh menutup aplikasi.
                Thread({ runCatching { handle(client) } }, "RemoteClient").start()
            }
        }, "RemoteServer").also { it.start() }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        thread = null
        _state.value = RemoteState()
    }

    private fun handle(client: Socket) = client.use { sock ->
        sock.soTimeout = 5000
        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
        val request = reader.readLine() ?: return@use
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
        }
        val parts = request.split(" ")
        if (parts.size < 2) return@use
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val out = sock.getOutputStream()
        fun respond(status: String, type: String, body: ByteArray, cache: String = "no-store") {
            out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: $cache\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(body)
            out.flush()
        }
        fun json(status: String, body: JSONObject) = respond(status, "application/json; charset=utf-8", body.toString().toByteArray())
        when {
            path == "/" || path == "/index.html" -> return@use respond("200 OK", "text/html; charset=utf-8", page().toByteArray())
            path == "/font.ttf" -> return@use respond("200 OK", "font/ttf", context.assets.open("fonts/HostGrotesk-Variable.ttf").use { it.readBytes() }, "max-age=86400")
            !path.startsWith("/api/") -> return@use respond("404 Not Found", "text/plain", ByteArray(0))
        }
        if (query["pin"] != _state.value.pin) {
            // Satu per satu: PIN tidak bisa ditebak cepat dengan banyak sambungan sekaligus.
            if (!query["pin"].isNullOrEmpty()) synchronized(guess) { Thread.sleep(500) }
            return@use json("403 Forbidden", JSONObject().put("error", "PIN"))
        }
        if (path == "/api/slide") {
            val image = slide(query) ?: return@use respond("404 Not Found", "text/plain", ByteArray(0))
            return@use respond("200 OK", "image/webp", image, "private, max-age=3600")
        }
        json("200 OK", run(path, query))
    }

    /** Jalankan satu perintah dan jawab dengan keadaan terbaru. Dipakai remote Wi-Fi dan online. */
    fun run(path: String, query: Map<String, String>): JSONObject =
        runCatching { onMain { api(path, query) } }.getOrElse { JSONObject().put("error", it.message) }

    /** Gambar satu halaman presentasi; null = tidak ada. */
    fun slide(query: Map<String, String>): ByteArray? {
        val deck = decks.deck(query["id"]) ?: return null
        val page = query["page"]?.toIntOrNull() ?: 0
        return if (page in 0 until deck.pages) runCatching { decks.image(deck.id, page).readBytes() }.getOrNull() else null
    }

    /** Warna tema dan bahasa aplikasi untuk halaman remote. */
    fun look(): Pair<Map<String, String>, String> {
        val p = YukColors.palette
        fun hex(c: Color) = String.format(Locale.US, "#%06X", c.toArgb() and 0xFFFFFF)
        return mapOf(
            "bg" to hex(p.background), "card" to hex(p.surface), "line" to hex(p.border), "line2" to hex(p.borderStrong),
            "text" to hex(p.textPrimary), "dim" to hex(p.textSecondary), "accent" to hex(p.accent), "onAccent" to hex(p.onAccent),
            "live" to hex(p.live), "ok" to hex(p.success), "warn" to hex(p.warning),
        ) to strings().getString(R.string.language_code)
    }

    /** Halaman remote dengan warna tema dan bahasa aplikasi. */
    private fun page(): String {
        val (theme, lang) = look()
        val values = theme + mapOf("lang" to lang, "base" to "", "digits" to "4", "font" to "/font.ttf")
        val html = context.assets.open("remote/index.html").use { it.readBytes().decodeToString() }
        return values.entries.fold(html) { t, (k, v) -> t.replace("{{$k}}", v) }
    }

    private fun locale(): Locale = AppCompatDelegate.getApplicationLocales()[0] ?: Locale.getDefault()
    private fun strings(): Context = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(locale()) })

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var result: Result<T>? = null
        val lock = Object()
        main.post {
            synchronized(lock) {
                result = runCatching(block)
                lock.notifyAll()
            }
        }
        synchronized(lock) { while (result == null) lock.wait(3000) }
        return result!!.getOrThrow()
    }

    private fun api(path: String, q: Map<String, String>): JSONObject {
        val id = q["id"].orEmpty()
        when (path) {
            "/api/scene" -> engine.transitionToScene(id)
            "/api/overlay" -> engine.setLayerVisible(id, q["on"] == "1")
            "/api/live" -> {
                val active = engine.state.value.isActive
                val on = q["on"]?.let { it == "1" } ?: !active
                if (on && !active) engine.goLive(targets) else if (!on && active) engine.endLive()
            }
            "/api/rec" -> engine.toggleRecording()
            "/api/mute" -> mixer.setMasterMuted(!mixer.state.value.masterMuted)
            "/api/channel" -> AudioChannel.entries.firstOrNull { it.name == id }?.let { mixer.setMuted(it, q["muted"] == "1") }
            "/api/marker" -> engine.addMarker()
            "/api/replay" -> engine.playReplay()
            "/api/score" -> engine.changeScore(id, q["team"] == "b", if (q["d"] == "-1") -1 else 1)
            "/api/deck" -> decks.step(id, if (q["by"] == "-1") -1 else 1)
            "/api/media" -> q["to"]?.toLongOrNull()?.let { engine.seekMedia(id, it) } ?: engine.toggleMedia(id)
            "/api/slideshow" -> layersOnAir().firstOrNull { it.id == id }?.let { SlideClocks.step(it, if (q["by"] == "-1") -1 else 1) }
            "/api/music" -> when (q["do"]) {
                "prev" -> music.previous()
                "next" -> music.next()
                else -> music.toggle()
            }
            "/api/zoom" -> q["to"]?.toFloatOrNull()?.let(camera::zoomTo)
        }
        return snapshot()
    }

    private fun layersOnAir(): List<OverlayLayer> = engine.programScene.value.layers

    private fun snapshot(): JSONObject {
        val st = engine.state.value
        val stats = engine.stats.value
        val sound = mixer.state.value
        val layers = layersOnAir().asReversed()
        val videos = layers.filter { it.type == LayerType.Video && it.visible }
        val text = strings()
        val now = SystemClock.elapsedRealtime()
        fun <T> list(items: Iterable<T>, build: JSONObject.(T) -> Unit) = JSONArray().apply { items.forEach { x -> put(JSONObject().apply { build(x) }) } }
        fun kind(l: OverlayLayer) = text.getString(if (l.type == LayerType.Video) SceneEditorViewModel.sourceName(l.videoSource) else SceneEditorViewModel.layerTypeName(l.type))
        return JSONObject()
            .put("onAir", st.phase == StreamPhase.Live).put("live", st.isActive).put("recording", st.recording).put("ready", targets.isNotEmpty())
            .put("elapsed", session.state.value.startedAtElapsed?.let { now - it } ?: 0L).put("recElapsed", st.recordStartedAt?.let { now - it } ?: 0L)
            .put("bitrate", stats.bitrateKbps).put("quality", stats.quality.name)
            .put("muted", sound.masterMuted).put("markers", if (st.isActive || st.recording) engine.markers.value.size else 0)
            .put("program", engine.programScene.value.id).put("replaying", st.replaying).put("canReplay", Edition.PRO)
            .put("scenes", list(overlay.document.value.scenes) { put("id", it.id).put("name", it.name) })
            .put("overlays", list(layers) { l -> put("id", l.id).put("name", l.name).put("on", l.visible).put("kind", kind(l).takeIf { !l.name.startsWith(it) }.orEmpty()) })
            .put("channels", list(sound.channels.filter { it.value.active || it.key == AudioChannel.Mic }.entries) { (ch, s) -> put("id", ch.name).put("name", text.getString(channelLabel(ch))).put("muted", s.muted) })
            .put("scores", list((layersOnAir() + overlay.document.value.scenes.flatMap { it.layers }).filter { it.type == LayerType.Scoreboard }.distinctBy { it.text to it.subText }) {
                put("id", it.id).put("a", it.text).put("b", it.subText).put("sa", it.scoreA).put("sb", it.scoreB)
            })
            .put("media", list(videos.filter { it.videoSource.isFile }.mapNotNull { l -> engine.mediaStatus(l.id)?.takeIf { it.durationMs > 0 }?.let { l to it } }) { (l, m) ->
                put("id", l.id).put("name", m.title.ifBlank { l.name }).put("playing", m.playing).put("at", m.positionMs).put("length", m.durationMs)
            })
            .put("slideshows", list(layers.filter { it.type == LayerType.Slideshow && it.visible && it.slides.size > 1 }) { put("id", it.id).put("name", it.name).put("page", SlideClocks.index(it)).put("pages", it.slides.size) })
            .put("music", music.state.value.takeIf { it.tracks.isNotEmpty() && layers.any { l -> l.type == LayerType.Music } }?.let { m -> JSONObject().put("name", m.current?.title.orEmpty()).put("playing", m.playing) })
            .put("deck", videos.firstOrNull { it.videoSource == SourceKind.Deck }?.let { decks.deck(it.mediaUri) }?.let { d ->
                JSONObject().put("id", d.id).put("name", d.name).put("page", decks.place(d.id).page).put("pages", d.pages)
            })
            .put("zoom", camera.state.value.takeIf { videos.any { l -> l.videoSource == SourceKind.Camera } }?.let { c ->
                JSONObject().put("at", c.zoom.toDouble()).put("steps", JSONArray(CameraController.ZOOM_PRESETS.filter { it in c.zoomRange }.map { it.toString().toDouble() }))
            })
    }

    companion object {
        const val PORT = 8080
    }
}
