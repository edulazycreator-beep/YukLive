package com.yuklive.app.audio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

data class MusicTrack(val uri: String, val title: String)

data class MusicState(
    val tracks: List<MusicTrack> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    /** Volume musik latar (0..2), terpisah dari file video di kanal yang sama. */
    val volume: Float = 1f,
) {
    val current: MusicTrack? get() = tracks.getOrNull(index)
}

/**
 * Musik latar: memutar playlist audio (MP3, M4A, dll.) ke kanal "Musik" di mixer.
 * Tidak berbunyi dari speaker HP; hanya masuk ke stream & rekaman.
 */
@Singleton
class MusicPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mixer: AudioMixer,
) {
    private val prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(MusicState(tracks = load(), volume = prefs.getFloat("volume", 1f).coerceIn(0f, 2f)))
    val state: StateFlow<MusicState> = _state.asStateFlow()
    private var player: ExoPlayer? = null

    /** Tambah lagu dari pemilih file (izin baca dipertahankan). */
    fun addTracks(uris: List<Uri>) {
        val added = uris.mapNotNull { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            MusicTrack(uri.toString(), titleOf(uri))
        }
        _state.update { it.copy(tracks = (it.tracks + added).distinctBy { t -> t.uri }) }
        save()
        rebuildPlaylist()
    }

    /** Ganti seluruh daftar lagu (dari file project). */
    fun setTracks(tracks: List<MusicTrack>) {
        _state.update { it.copy(tracks = tracks.distinctBy { t -> t.uri }, index = 0) }
        save()
        rebuildPlaylist()
    }

    fun removeTrack(index: Int) {
        _state.update { s ->
            val list = s.tracks.toMutableList().apply { if (index in indices) removeAt(index) }
            s.copy(tracks = list, index = s.index.coerceAtMost((list.size - 1).coerceAtLeast(0)))
        }
        save()
        rebuildPlaylist()
    }

    fun toggle() {
        if (_state.value.playing) pause() else play()
    }

    fun play() {
        if (_state.value.tracks.isEmpty()) return
        val p = player ?: build().also { player = it; rebuildPlaylist() }
        p.play()
        _state.update { it.copy(playing = true) }
    }

    fun pause() {
        player?.pause()
        mixer.clearMusicAudio()
        _state.update { it.copy(playing = false) }
    }

    fun setVolume(v: Float) {
        _state.update { it.copy(volume = v.coerceIn(0f, 2f)) }
        prefs.edit().putFloat("volume", _state.value.volume).apply()
    }

    fun next() {
        player?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() else it.seekTo(0, 0) }
    }

    fun previous() {
        player?.seekToPreviousMediaItem()
    }

    fun stop() {
        player?.release()
        player = null
        mixer.clearMusicAudio()
        _state.update { it.copy(playing = false) }
    }

    private fun rebuildPlaylist() {
        val p = player ?: return
        val tracks = _state.value.tracks
        if (tracks.isEmpty()) {
            stop()
            return
        }
        val start = _state.value.index.coerceIn(0, tracks.lastIndex)
        p.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) }, start, 0)
        p.prepare()
    }

    private fun build(): ExoPlayer {
        return MixerPlayer.build(context) { shorts, count, rate, channels ->
            val g = _state.value.volume
            if (g != 1f) for (i in 0 until count) shorts[i] = PcmUtils.clamp((shorts[i] * g).toInt())
            mixer.pushMusicPcm(shorts, count, rate, channels)
        }.apply {
            repeatMode = Player.REPEAT_MODE_ALL
            addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    _state.update { it.copy(index = currentMediaItemIndex) }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying && !playWhenReady) mixer.clearMusicAudio()
                }
            })
        }
    }

    private fun titleOf(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.substringBeforeLast('.') ?: uri.lastPathSegment.orEmpty()

    private fun save() {
        val arr = JSONArray()
        _state.value.tracks.forEach { arr.put(org.json.JSONObject().put("u", it.uri).put("t", it.title)) }
        prefs.edit().putString("tracks", arr.toString()).apply()
    }

    private fun load(): List<MusicTrack> = runCatching {
        val arr = JSONArray(prefs.getString("tracks", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> MusicTrack(o.getString("u"), o.getString("t")) } }
    }.getOrDefault(emptyList())
}
