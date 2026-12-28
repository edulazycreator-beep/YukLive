package com.yuklive.app.audio.radio

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.yuklive.app.BuildConfig
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.MixerPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

enum class RadioStatus { Idle, Connecting, Playing, Paused, Error }

/** @param title lagu atau acara yang sedang diputar, kalau stasiunnya mengirimkannya. */
data class RadioState(val status: RadioStatus = RadioStatus.Idle, val title: String = "")

/**
 * Pemutar Radio Online. Tiap stasiun yang scene-nya sedang tayang diputar sekali dan suaranya masuk ke mixer; kalau
 * scene berikutnya memakai stasiun yang sama, suaranya tidak terputus. Dipanggil dari main thread.
 */
@Singleton
class RadioHub @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mixer: AudioMixer,
    private val browser: RadioBrowser,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("radio", Context.MODE_PRIVATE)

    private val _states = MutableStateFlow<Map<String, RadioState>>(emptyMap())
    /** Keadaan tiap stasiun, dicari dengan alamatnya. */
    val states: StateFlow<Map<String, RadioState>> = _states.asStateFlow()

    /** Stasiun yang dijeda pengguna tetap diam sampai ditekan putar lagi. */
    private val paused = HashSet<String>()
    private val running = HashMap<String, Receiver>()

    private fun sources() = DefaultMediaSourceFactory(
        DefaultDataSource.Factory(
            context,
            // Banyak stasiun mengalihkan alamat http ke https atau sebaliknya.
            DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent("OPhoneLive/${BuildConfig.VERSION_NAME}").setConnectTimeoutMs(10_000).setReadTimeoutMs(12_000),
        ),
    )

    private fun item(url: String, hls: Boolean) = MediaItem.Builder().setUri(url).apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()

    private inner class Receiver(val url: String) {
        val input = mixer.openMediaInput()
        private var hls = false
        private var tries = 0
        private var again: Job? = null
        val player: ExoPlayer = MixerPlayer.build(
            context, DefaultLoadControl.Builder().setBufferDurationsMs(12_000, 30_000, 1_500, 3_000).build(), sources(), input::push,
        ).apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        tries = 0
                        note(RadioStatus.Playing)
                    } else if (state == Player.STATE_BUFFERING && playWhenReady) note(RadioStatus.Connecting)
                    else if (state == Player.STATE_ENDED) retry()
                }
                override fun onMediaMetadataChanged(meta: MediaMetadata) = _states.update { it + (url to (it[url] ?: RadioState()).copy(title = meta.title?.toString()?.trim().orEmpty().take(120))) }
                override fun onPlayerError(error: PlaybackException) {
                    // Alamat HLS yang tidak berakhiran .m3u8 baru ketahuan setelah isinya tidak dikenali.
                    when (error.errorCode) {
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> hls = true
                        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> hls = false
                    }
                    note(RadioStatus.Error)
                    retry()
                }
            })
        }

        private fun note(s: RadioStatus) = _states.update { it + (url to (it[url] ?: RadioState()).copy(status = s)) }

        fun play() {
            player.setMediaItem(item(url, hls))
            player.prepare()
            player.play()
            note(RadioStatus.Connecting)
        }

        /** Sambungan putus: dicoba lagi sendiri, makin lama makin jarang. */
        private fun retry() {
            again?.cancel()
            again = scope.launch {
                delay(minOf(30_000L, 1_500L shl minOf(tries++, 5)))
                play()
            }
        }

        fun close() {
            again?.cancel()
            player.release()
            input.close()
        }
    }

    /** Putar tepat stasiun-stasiun ini (alamat ke volume); yang lain dihentikan. */
    fun sync(wanted: Map<String, Float>) {
        running.keys.filter { it !in wanted || it in paused }.forEach { stop(it) }
        wanted.forEach { (url, gain) ->
            if (url in paused) {
                _states.update { it + (url to RadioState(RadioStatus.Paused)) }
                return@forEach
            }
            (running[url] ?: Receiver(url).also {
                running[url] = it
                it.play()
            }).input.gain = gain
        }
        // Yang tidak lagi tayang tidak perlu diingat keadaannya.
        _states.update { all -> all.filterKeys { it in wanted } }
    }

    private fun stop(url: String) {
        running.remove(url)?.close()
        _states.update { it - url }
    }

    val isEmpty: Boolean get() = running.isEmpty() && paused.isEmpty()

    /** Jeda atau putar lagi. Radio adalah siaran langsung, jadi memutar lagi selalu dari saat ini. */
    fun toggle(url: String, gain: Float) {
        if (paused.remove(url)) {
            running[url] = Receiver(url).also {
                it.input.gain = gain
                it.play()
            }
        } else {
            paused += url
            stop(url)
            _states.update { it + (url to RadioState(RadioStatus.Paused)) }
        }
    }

    // ---------------------------------------------------------------- Coba dengar

    private var trial: ExoPlayer? = null
    private val _trying = MutableStateFlow<Pair<String, RadioStatus>?>(null)
    /** Stasiun yang sedang dicoba lewat speaker HP. */
    val trying: StateFlow<Pair<String, RadioStatus>?> = _trying.asStateFlow()

    /** Bunyikan lewat speaker HP sebelum dipilih; null = berhenti. Tidak masuk ke siaran. */
    fun listen(s: RadioStation?) {
        trial?.release()
        trial = null
        _trying.value = null
        if (s == null) return
        _trying.value = s.url to RadioStatus.Connecting
        trial = ExoPlayer.Builder(context).setMediaSourceFactory(sources()).build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) _trying.value = s.url to RadioStatus.Playing
                }
                override fun onPlayerError(error: PlaybackException) {
                    _trying.value = s.url to RadioStatus.Error
                }
            })
            setMediaItem(item(s.url, false))
            prepare()
            play()
        }
    }

    // ---------------------------------------------------------------- Favorit

    private val _favorites = MutableStateFlow(load())
    val favorites: StateFlow<List<RadioStation>> = _favorites.asStateFlow()

    fun toggleFavorite(s: RadioStation) {
        _favorites.update { list -> if (list.any { it.url == s.url }) list.filterNot { it.url == s.url } else (listOf(s) + list).take(MAX_FAVORITES) }
        prefs.edit().putString("favorites", JSONArray(_favorites.value.map { it.toJson() }).toString()).apply()
    }

    fun chosen(s: RadioStation) {
        scope.launch { browser.played(s.id) }
    }

    private fun load(): List<RadioStation> = runCatching {
        val arr = JSONArray(prefs.getString("favorites", "[]"))
        List(arr.length()) { RadioStation.from(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private companion object {
        const val MAX_FAVORITES = 50
    }
}
