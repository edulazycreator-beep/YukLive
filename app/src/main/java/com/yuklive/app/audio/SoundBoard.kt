package com.yuklive.app.audio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

data class SoundPad(val uri: String, val title: String)

data class SoundBoardState(val pads: List<SoundPad> = emptyList(), val playing: Int = -1)

/** Soundboard: tombol efek suara sekali tekan, langsung masuk ke stream (kanal Efek suara). */
@Singleton
class SoundBoard @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mixer: AudioMixer,
) {
    private val prefs = context.getSharedPreferences("soundboard", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(SoundBoardState(pads = load()))
    val state: StateFlow<SoundBoardState> = _state.asStateFlow()
    private var player: ExoPlayer? = null

    fun add(uris: List<Uri>) {
        val added = uris.map { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            SoundPad(uri.toString(), titleOf(uri))
        }
        _state.update { it.copy(pads = (it.pads + added).distinctBy { p -> p.uri }.take(MAX)) }
        save()
    }

    /** Ganti semua tombol efek suara (dari file project). */
    fun setPads(pads: List<SoundPad>) {
        _state.update { it.copy(pads = pads.distinctBy { p -> p.uri }.take(MAX), playing = -1) }
        save()
    }

    fun remove(index: Int) {
        _state.update { s -> s.copy(pads = s.pads.filterIndexed { i, _ -> i != index }, playing = -1) }
        save()
    }

    /** Tekan pad: putar dari awal; tekan pad yang sedang bunyi = berhenti. */
    fun play(index: Int) {
        val pad = _state.value.pads.getOrNull(index) ?: return
        val p = player ?: build().also { player = it }
        if (_state.value.playing == index && p.isPlaying) {
            p.stop()
            mixer.clearSfxAudio()
            _state.update { it.copy(playing = -1) }
            return
        }
        p.setMediaItem(MediaItem.fromUri(pad.uri))
        p.prepare()
        p.play()
        _state.update { it.copy(playing = index) }
    }

    private fun build(): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(tap)))
                .build()
        }
        return ExoPlayer.Builder(context, renderers).build().apply {
            volume = 0f
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) {
                        mixer.clearSfxAudio()
                        _state.update { it.copy(playing = -1) }
                    }
                }
            })
        }
    }

    private val tap = object : TeeAudioProcessor.AudioBufferSink {
        private var rate = 44_100
        private var channels = 2
        private var encoding = C.ENCODING_PCM_16BIT
        private var shorts = ShortArray(0)

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            rate = sampleRateHz
            channels = channelCount
            this.encoding = encoding
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val count: Int
            when (encoding) {
                C.ENCODING_PCM_16BIT -> {
                    count = b.remaining() / 2
                    if (shorts.size < count) shorts = ShortArray(count)
                    b.asShortBuffer().get(shorts, 0, count)
                }
                C.ENCODING_PCM_FLOAT -> {
                    count = b.remaining() / 4
                    if (shorts.size < count) shorts = ShortArray(count)
                    val fb = b.asFloatBuffer()
                    for (i in 0 until count) shorts[i] = (fb.get(i).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                }
                else -> return
            }
            if (count > 0) mixer.pushSfxPcm(shorts, count, rate, channels)
        }
    }

    private fun titleOf(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.substringBeforeLast('.')?.take(18) ?: "Efek"

    private fun save() {
        val arr = JSONArray()
        _state.value.pads.forEach { arr.put(JSONObject().put("u", it.uri).put("t", it.title)) }
        prefs.edit().putString("pads", arr.toString()).apply()
    }

    private fun load(): List<SoundPad> = runCatching {
        val arr = JSONArray(prefs.getString("pads", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> SoundPad(o.getString("u"), o.getString("t")) } }
    }.getOrDefault(emptyList())

    private companion object {
        const val MAX = 12
    }
}
