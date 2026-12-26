package com.yuklive.app.stream

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Memotong satu bagian rekaman menjadi file baru tanpa mengompres ulang: cepat dan mutunya sama.
 * Potongan selalu dimulai di gambar utuh terdekat sebelumnya, jadi awalnya bisa lebih cepat 1–4 detik.
 */
@Singleton
class ClipCutter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Panjang rekaman (ms), atau null kalau filenya sudah tidak ada. */
    suspend fun length(uri: String): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(context, Uri.parse(uri))
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
            } finally {
                r.release()
            }
        }.getOrNull()
    }

    /** @return false kalau gagal; file yang setengah jadi sudah dibuang. */
    suspend fun cut(uri: String, startMs: Long, endMs: Long, name: String): Boolean = withContext(Dispatchers.IO) {
        val file = "$name.mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val target = runCatching {
                resolver.insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, file)
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/OPhoneLive")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    },
                )
            }.getOrNull() ?: return@withContext false
            val ok = runCatching {
                resolver.openFileDescriptor(target, "rw")!!.use { fd ->
                    copy(Uri.parse(uri), startMs * 1000, endMs * 1000, MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4))
                }
                resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            }.isSuccess
            if (!ok) runCatching { resolver.delete(target, null, null) }
            ok
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "OPhoneLive").apply { mkdirs() }
            val out = File(dir, file)
            val ok = runCatching {
                copy(Uri.parse(uri), startMs * 1000, endMs * 1000, MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4))
            }.isSuccess
            if (!ok) out.delete()
            ok
        }
    }

    private fun copy(source: Uri, startUs: Long, endUs: Long, muxer: MediaMuxer) {
        val ex = MediaExtractor()
        var started = false
        try {
            ex.setDataSource(context, source, null)
            val tracks = HashMap<Int, Int>()
            var video = -1
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                val isVideo = mime.startsWith("video/")
                if (!isVideo && !mime.startsWith("audio/") || isVideo && video >= 0) continue
                if (isVideo) {
                    video = i
                    if (f.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(f.getInteger(MediaFormat.KEY_ROTATION))
                }
                tracks[i] = muxer.addTrack(f)
                ex.selectTrack(i)
            }
            check(video >= 0)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer.start()
            started = true
            val buf = ByteBuffer.allocateDirect(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var base = -1L
            var frames = 0
            while (true) {
                val track = ex.sampleTrackIndex
                val time = ex.sampleTime
                if (track < 0 || time > endUs) break
                val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                if (base < 0 && track == video && key) base = time
                // Suara sebelum gambar pertama tidak dipakai.
                if (base >= 0 && time >= base) {
                    val size = ex.readSampleData(buf, 0)
                    if (size > 0) {
                        info.set(0, size, time - base, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(tracks.getValue(track), buf, info)
                        if (track == video) frames++
                    }
                }
                if (!ex.advance()) break
            }
            check(frames > 0)
            muxer.stop()
            started = false
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            ex.release()
        }
    }
}
