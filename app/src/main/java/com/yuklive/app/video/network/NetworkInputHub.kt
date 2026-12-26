package com.yuklive.app.video.network

import android.content.Context
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.core.security.CryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Satu pengirim Wi-Fi yang tersimpan. Layer hanya menyimpan [id]-nya. */
data class NetworkSender(val id: String, val config: NetworkInputConfig)

/**
 * Semua pengirim Wi-Fi (SRT, RTSP, RTMP, HTTP-FLV) beserta keadaan sambungannya. Tiap pengirim punya
 * pemutar sendiri, jadi beberapa pengirim bisa tampil bersamaan. Fungsi publik dipanggil di main thread.
 */
@Singleton
class NetworkInputHub @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mixer: AudioMixer,
    private val crypto: CryptoManager,
) {
    private val prefs = context.getSharedPreferences("network_input", Context.MODE_PRIVATE)

    private val _senders = MutableStateFlow(load())
    val senders: StateFlow<List<NetworkSender>> = _senders.asStateFlow()

    private val _states = MutableStateFlow<Map<String, NetworkInputState>>(emptyMap())
    val states: StateFlow<Map<String, NetworkInputState>> = _states.asStateFlow()

    private val active = HashMap<String, NetworkVideoSource>()

    fun source(id: String) = NetworkVideoSource(context, mixer, this, id)

    fun config(id: String): NetworkInputConfig? = _senders.value.firstOrNull { it.id == id }?.config

    fun isPlaying(id: String): Boolean = _states.value[id]?.status == NetworkStatus.Playing

    /** Simpan pengaturan [id]; kalau sedang tampil, langsung disambungkan ulang. */
    fun save(id: String, config: NetworkInputConfig) {
        if (config(id) == config) return
        _senders.update { list ->
            if (list.any { it.id == id }) list.map { if (it.id == id) it.copy(config = config) else it }
            else list + NetworkSender(id, config)
        }
        persist()
        restart(id)
    }

    /** Sambungkan ulang, mis. setelah izin jaringan lokal diberikan. */
    fun restart(id: String) {
        active[id]?.restart()
    }

    /** Pengirim untuk input baru: yang tersimpan tapi belum dipakai, atau pengirim baru dengan port kosong. */
    fun pick(used: Set<String>): String = _senders.value.firstOrNull { it.id !in used }?.id ?: create()

    fun create(): String {
        val sender = NetworkSender(UUID.randomUUID().toString(), NetworkInputConfig(port = freePort(_senders.value)))
        _senders.update { it + sender }
        persist()
        return sender.id
    }

    fun remove(id: String) {
        _senders.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    /** Dua penerima SRT tidak bisa memakai port yang sama. */
    fun portTaken(id: String, port: Int): Boolean =
        _senders.value.any { it.id != id && it.config.type == NetworkInputType.SrtListener && it.config.port == port }

    internal fun opened(source: NetworkVideoSource) {
        active[source.id] = source
    }

    internal fun closed(source: NetworkVideoSource) {
        if (active[source.id] !== source) return
        active.remove(source.id)
        _states.update { it - source.id }
    }

    /** Laporan dari pemutar lama yang sudah diganti diabaikan. */
    internal fun report(source: NetworkVideoSource, change: (NetworkInputState) -> NetworkInputState) {
        if (active[source.id] !== source) return
        _states.update { it + (source.id to change(it[source.id] ?: NetworkInputState())) }
    }

    // ---------------------------------------------------------------- Penyimpanan

    /** Disimpan terenkripsi: alamat RTSP bisa memuat nama pengguna & kata sandi kamera. */
    private fun persist() {
        runCatching {
            val arr = JSONArray()
            _senders.value.forEach { arr.put(encode(it.config).put("id", it.id)) }
            prefs.edit().putString(KEY, crypto.encrypt(arr.toString())).apply()
        }
    }

    private fun load(): List<NetworkSender> {
        val saved = prefs.getString(KEY, null)
        if (saved != null) return runCatching {
            val arr = JSONArray(crypto.decrypt(saved))
            List(arr.length()) { i -> arr.getJSONObject(i).let { NetworkSender(it.getString("id"), decode(it)) } }
        }.getOrDefault(emptyList())
        // Dulu hanya ada satu pengaturan untuk seluruh aplikasi: menjadi pengirim pertama.
        val old = runCatching { decode(JSONObject(crypto.decrypt(prefs.getString("config", null).orEmpty()))) }
        return listOf(NetworkSender(FIRST, old.getOrDefault(NetworkInputConfig())))
    }

    private fun encode(c: NetworkInputConfig) = JSONObject().put("type", c.type.name).put("url", c.url).put("port", c.port)
        .put("latency", c.latencyMs).put("pass", c.passphrase).put("tcp", c.rtspOverTcp)

    private fun decode(o: JSONObject): NetworkInputConfig {
        val d = NetworkInputConfig()
        return NetworkInputConfig(
            type = NetworkInputType.entries.firstOrNull { it.name == o.optString("type") } ?: d.type,
            url = o.optString("url"),
            port = o.optInt("port", d.port),
            latencyMs = o.optInt("latency", d.latencyMs),
            passphrase = o.optString("pass"),
            rtspOverTcp = o.optBoolean("tcp", d.rtspOverTcp),
        )
    }

    companion object {
        private const val KEY = "senders"

        /** Pengirim pertama; dipakai layer Wi-Fi dari versi yang pengaturannya masih satu untuk semua. */
        const val FIRST = "main"

        internal fun freePort(list: List<NetworkSender>): Int {
            val taken = list.filter { it.config.type == NetworkInputType.SrtListener }.map { it.config.port }.toSet()
            return generateSequence(9000) { it + 1 }.first { it !in taken }
        }
    }
}
