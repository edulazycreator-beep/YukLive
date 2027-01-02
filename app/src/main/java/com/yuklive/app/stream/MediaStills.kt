package com.yuklive.app.stream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.yuklive.app.stream.gl.StillFrame
import com.yuklive.app.video.MediaVideoSource
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gambar diam untuk source "Gambar / Video" yang tidak sedang tayang. File video tidak diputar di
 * Preview / multiview karena suaranya akan ikut masuk ke siaran.
 */
class MediaStills(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLoaded: () -> Unit,
) {
    private val cache = object : LinkedHashMap<String, StillFrame?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StillFrame?>?) = size > MAX
    }
    private val loading = HashSet<String>()

    /** Dipanggil di main thread. null = belum siap (dimuat di belakang) atau file tidak terbaca. */
    fun get(uri: String): StillFrame? {
        if (cache.containsKey(uri)) return cache[uri]
        if (loading.add(uri)) scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { load(uri) }.getOrNull() }
            loading.remove(uri)
            cache[uri] = bmp?.let { StillFrame(uri, it) }
            if (bmp != null) onLoaded()
        }
        return null
    }

    private fun load(u: String): Bitmap? {
        val uri = Uri.parse(u)
        val video = MediaVideoSource.isVideo(context, u)
        val src = (if (video) videoFrame(uri) else image(uri)) ?: return null
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Foto dibiarkan tembus pandang di bagian yang memang kosong (PNG).
        if (video) canvas.drawColor(Color.BLACK)
        val dst = if (video) {
            RectF(0f, 0f, W.toFloat(), H.toFloat()) // sama seperti pemutar: memenuhi frame
        } else {
            val s = max(W / src.width.toFloat(), H / src.height.toFloat())
            val w = src.width * s
            val h = src.height * s
            RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2)
        }
        canvas.drawBitmap(src, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        return out
    }

    private fun videoFrame(uri: Uri): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.getFrameAtTime(500_000L) ?: r.frameAtTime
        } finally {
            r.release()
        }
    }

    private fun image(uri: Uri): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / (sample * 2) >= W) sample *= 2
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    private companion object {
        const val W = 640
        const val H = 360
        const val MAX = 16
    }
}
