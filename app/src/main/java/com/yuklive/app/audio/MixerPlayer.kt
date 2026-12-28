package com.yuklive.app.audio

import androidx.media3.exoplayer.source.MediaSource
import android.content.Context
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Pemutar yang suaranya hanya masuk ke mixer, tidak keluar dari speaker HP. */
object MixerPlayer {
    /** @param onPcm suara yang sudah didekode: sampel, panjang, rate, kanal. Dipanggil di thread pemutar. */
    fun build(context: Context, load: LoadControl? = null, sources: MediaSource.Factory? = null, onPcm: (ShortArray, Int, Int, Int) -> Unit): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(PcmTap(onPcm))))
                .build()
        }
        return ExoPlayer.Builder(context, renderers).apply {
            if (load != null) setLoadControl(load)
            if (sources != null) setMediaSourceFactory(sources)
        }.build().apply { volume = 0f }
    }
}

/** Menyadap suara pemutar sebagai PCM 16 bit. */
private class PcmTap(private val onPcm: (ShortArray, Int, Int, Int) -> Unit) : TeeAudioProcessor.AudioBufferSink {
    private var rate = 48_000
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
        if (count > 0) onPcm(shorts, count, rate, channels)
    }
}
