package com.yuklive.app.stream

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import com.pedro.library.base.recording.RecordController
import com.pedro.library.util.AndroidMuxerRecordController
import java.io.File
import java.nio.ByteBuffer

/**
 * Record controller RootEncoder yang sekaligus menyimpan N detik terakhir data terenkode
 * (video + audio) di memori. Rekaman biasa tetap ditangani [AndroidMuxerRecordController].
 * Data hanya mengalir saat encoder jalan (live atau rekam).
 */
class ReplayRecordController(
    private val inner: RecordController = AndroidMuxerRecordController(),
) : RecordController by inner {

    private class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int, val video: Boolean)

    private val lock = Any()
    private val samples = ArrayDeque<Sample>()
    private var bytes = 0L
    @Volatile private var videoFormat: MediaFormat? = null
    @Volatile private var audioFormat: MediaFormat? = null

    /** Panjang buffer (detik). 0 = mati. */
    @Volatile var seconds: Int = 30
        set(value) {
            field = value
            if (value <= 0) clear()
        }

    val hasData: Boolean get() = synchronized(lock) { samples.any { it.video } }

    fun clear() = synchronized(lock) {
        samples.clear()
        bytes = 0
    }

    override fun recordVideo(videoBuffer: ByteBuffer, videoInfo: MediaCodec.BufferInfo) {
        keep(videoBuffer, videoInfo, video = true)
        inner.recordVideo(videoBuffer, videoInfo)
    }

    override fun recordAudio(audioBuffer: ByteBuffer, audioInfo: MediaCodec.BufferInfo) {
        keep(audioBuffer, audioInfo, video = false)
        inner.recordAudio(audioBuffer, audioInfo)
    }

    override fun setVideoFormat(videoFormat: MediaFormat) {
        this.videoFormat = videoFormat
        clear()
        inner.setVideoFormat(videoFormat)
    }

    override fun setAudioFormat(audioFormat: MediaFormat) {
        this.audioFormat = audioFormat
        inner.setAudioFormat(audioFormat)
    }

    private fun keep(buf: ByteBuffer, info: MediaCodec.BufferInfo, video: Boolean) {
        val limitS = seconds
        if (limitS <= 0 || info.size <= 0 || (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) return
        val dup = buf.duplicate()
        runCatching {
            dup.limit(info.offset + info.size)
            dup.position(info.offset)
        }.onFailure { return }
        val arr = ByteArray(info.size)
        dup.get(arr)
        synchronized(lock) {
            samples.addLast(Sample(arr, info.presentationTimeUs, info.flags, video))
            bytes += arr.size
            val cutoff = info.presentationTimeUs - limitS * 1_000_000L
            // Buang yang lebih tua dari batas, juga batasi memori (~120 MB).
            while (samples.isNotEmpty() && (samples.first().ptsUs < cutoff || bytes > MAX_BYTES)) {
                bytes -= samples.removeFirst().data.size
            }
        }
    }

    /**
     * Tulis isi buffer ke MP4. Dimulai dari keyframe video pertama.
     * @return false kalau buffer kosong / gagal.
     */
    fun save(file: File): Boolean {
        val vf = videoFormat ?: return false
        val snapshot = synchronized(lock) { samples.toList() }
        val start = snapshot.indexOfFirst { it.video && (it.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0 }
        if (start < 0) return false
        val list = snapshot.subList(start, snapshot.size)
        val t0 = list.first().ptsUs
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        return try {
            val vt = muxer.addTrack(vf)
            val af = audioFormat
            val at = if (af != null) muxer.addTrack(af) else -1
            muxer.start()
            val info = MediaCodec.BufferInfo()
            var lastV = -1L
            var lastA = -1L
            for (s in list) {
                if (!s.video && at < 0) continue
                val pts = (s.ptsUs - t0).coerceAtLeast(0)
                if (s.video) { if (pts <= lastV) continue; lastV = pts } else { if (pts <= lastA) continue; lastA = pts }
                info.set(0, s.data.size, pts, s.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(if (s.video) vt else at, ByteBuffer.wrap(s.data), info)
            }
            muxer.stop()
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { muxer.release() }
        }
    }

    private companion object {
        const val MAX_BYTES = 120L * 1024 * 1024
    }
}
