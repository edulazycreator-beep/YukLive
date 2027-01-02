package com.yuklive.app.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.MixerPlayer
import com.yuklive.app.core.common.runHere
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Keadaan pemutar file video, untuk tombol putar di properti. [index] dan [title] hanya berguna untuk playlist. */
data class MediaStatus(
    val playing: Boolean, val positionMs: Long, val durationMs: Long,
    val index: Int = 0, val count: Int = 1, val title: String = "",
)

/**
 * Sumber "Gambar / Video": file dari galeri dipakai sebagai video.
 * - Gambar: digambar (memenuhi frame) ke surface saat dimuat atau kotaknya berubah.
 * - Video: diputar lewat ExoPlayer (berulang kecuali [loop] dimatikan); suaranya masuk kanal Musik & media di mixer.
 * Bukan singleton: sumber utama dan picture-in-picture punya instance masing-masing.
 */
class MediaVideoSource(
    private val context: Context,
    private val mixer: AudioMixer,
    loop: Boolean = true,
    /** Putar ulang gerak lambat: kecepatan, posisi awal, dan tanpa suara. */
    private val speed: Float = 1f,
    private var startMs: Long = 0L,
    private val silent: Boolean = false,
    private val onEnded: () -> Unit = {},
) : VideoSource(), MediaControl {

    private val main = Handler(Looper.getMainLooper())
    private var barW = 1920
    private var barH = 1080
    private var surface: Surface? = null
    private var player: ExoPlayer? = null
    @Volatile private var audio: AudioMixer.MediaInput? = null
    private var bitmap: Bitmap? = null

    /** false = diputar sekali lalu berhenti di gambar terakhir. */
    var loop: Boolean = loop
        set(value) {
            field = value
            player?.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }

    /** Dilanjutkan dari posisi terakhir kalau dinyalakan lagi. */
    var resume = false

    /** Posisi putar sekarang; 0 kalau sudah selesai atau bukan video. */
    val place: Long get() = player?.takeIf { it.playbackState == Player.STATE_READY || it.playbackState == Player.STATE_BUFFERING }?.currentPosition?.coerceAtLeast(0L) ?: 0L

    /** Disiapkan di gambar pertamanya tanpa suara, menunggu scene-nya tayang. */
    override var held: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            player?.playWhenReady = !value
        }

    /** Volume file ini (0..2). */
    var volume: Float = 1f
        set(value) {
            field = value
            audio?.gain = value
        }
    /** Bentuk kotak foto ini di siaran: foto dipotong mengikutinya, tidak digepengkan. Video tidak terpengaruh. */
    var shape: Float = 16f / 9f
        set(value) {
            if (abs(value - field) < 0.01f) return
            field = value.coerceIn(0.1f, 10f)
            if (bitmap != null) main.post { redraw() }
        }
    private var texture: SurfaceTexture? = null
    @Volatile private var running = false
    @Volatile var uri: String? = null
        private set
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Ganti file yang diputar (boleh saat berjalan). */
    fun setUri(value: String?) {
        if (value == uri) return
        // File lain mulai dari awal.
        if (uri != null) startMs = 0L
        uri = value
        if (running) main.post { restartContent() }
    }

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean {
        barW = max(width, height)
        barH = minOf(width, height)
        return true
    }

    override fun start(surfaceTexture: SurfaceTexture) {
        surfaceTexture.setDefaultBufferSize(barW, barH)
        texture = surfaceTexture
        val old = surface
        surface = Surface(surfaceTexture)
        running = true
        if (audio == null && !silent) audio = mixer.openMediaInput().also { it.gain = volume }
        main.post {
            restartContent()
            old?.release()
        }
    }

    /** null = gambar, atau videonya belum siap. */
    override fun status(): MediaStatus? {
        val p = player ?: return null
        if (p.playbackState == Player.STATE_IDLE) return null
        // Bukan isPlaying: itu sempat false selama memuat, padahal tombolnya harus tetap "Jeda".
        return MediaStatus(p.playWhenReady && p.playbackState != Player.STATE_ENDED, p.currentPosition.coerceAtLeast(0L), p.duration.coerceAtLeast(0L))
    }

    override fun togglePlay() {
        val p = player ?: return
        when {
            p.playbackState == Player.STATE_ENDED -> {
                p.seekTo(0)
                p.play()
            }
            p.playWhenReady -> {
                p.pause()
                audio?.clear()
            }
            else -> p.play()
        }
    }

    override fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
        audio?.clear()
    }

    private fun restartContent() {
        if (!running) return
        releasePlayer()
        main.removeCallbacks(drawImage)
        bitmap?.recycle()
        bitmap = null
        val u = uri
        when {
            u == null -> redraw()
            isVideo(context, u) -> playVideo(u)
            else -> {
                bitmap = decode(u)
                redraw()
            }
        }
    }

    private var drawn = 0

    private fun redraw() {
        main.removeCallbacks(drawImage)
        drawn = 0
        drawImage.run()
    }

    private val drawImage: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val s = surface ?: return
            if (shape >= 1f) texture?.setDefaultBufferSize(barW, (barW / shape).roundToInt()) else texture?.setDefaultBufferSize((barW * shape).roundToInt(), barW)
            val canvas = runCatching { s.lockCanvas(null) }.getOrNull() ?: return
            try {
                // PNG tembus pandang: yang ada di belakangnya harus terlihat, bukan hitam.
                if (bitmap == null) canvas.drawColor(Color.BLACK) else canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                bitmap?.let { b ->
                    // "Cover": isi seluruh frame, potong sisi yang berlebih.
                    val scale = max(canvas.width / b.width.toFloat(), canvas.height / b.height.toFloat())
                    val w = b.width * scale
                    val h = b.height * scale
                    val l = (canvas.width - w) / 2
                    val t = (canvas.height - h) / 2
                    canvas.drawBitmap(b, null, RectF(l, t, l + w, t + h), paint)
                }
            } finally {
                runCatching { s.unlockCanvasAndPost(canvas) }
            }
            // Foto tidak berubah, jadi tidak perlu dikirim terus. Sesekali saja, kalau-kalau gambar pertamanya terlewat.
            if (++drawn < 3) main.postDelayed(this, 400)
        }
    }

    /** Foto dari kamera HP sering disimpan miring, dengan catatan cara memutarnya. */
    private fun decode(u: String): Bitmap? = decodeRaw(u)?.let { b ->
        val turn = turnOf(context, u)
        if (turn == 0) b
        else runCatching { Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true) }.getOrDefault(b)
    }

    private fun decodeRaw(u: String): Bitmap? = runCatching {
        val r = context.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(Uri.parse(u))!!.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / sample > 2560) sample *= 2
        r.openInputStream(Uri.parse(u))!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()

    override var failed = false
        private set

    private fun playVideo(u: String) {
        failed = false
        player = MixerPlayer.build(context) { shorts, count, rate, channels -> audio?.push(shorts, count, rate, channels) }.apply {
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            setVideoSurface(surface)
            setMediaItem(MediaItem.fromUri(u), startMs)
            if (speed != 1f) setPlaybackSpeed(speed)
            if (silent) {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            }
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) onEnded()
                }
                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                    onEnded()
                }
            })
            playWhenReady = !held
            prepare()
        }
    }

    private fun releasePlayer() {
        player?.release()
        player = null
        audio?.clear()
    }

    override fun stop() {
        running = false
        main.runHere {
            main.removeCallbacks(drawImage)
            if (running) return@runHere // sudah dinyalakan lagi sebelum sempat berhenti
            if (resume) startMs = place
            releasePlayer()
            audio?.close()
            audio = null
            runCatching { surface?.release() }
            surface = null
            bitmap?.recycle()
            bitmap = null
        }
    }

    override fun release() = stop()

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    companion object {
        private val VIDEO_FILES = setOf("mp4", "mov", "m4v", "mkv", "webm", "3gp", "ts", "avi")
        private val IMAGE_FILES = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

        /** Bentuk foto atau video (lebar : tinggi) seperti yang terlihat; 0 = tidak bisa dibaca. */
        fun ratioOf(context: Context, u: String): Float = runCatching {
            val (w, h, turn) = if (isVideo(context, u)) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, Uri.parse(u))
                    fun read(key: Int) = r.extractMetadata(key)?.toIntOrNull() ?: 0
                    Triple(
                        read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                        read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                    )
                } finally {
                    r.release()
                }
            } else {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(Uri.parse(u))!!.use { BitmapFactory.decodeStream(it, null, o) }
                Triple(o.outWidth, o.outHeight, turnOf(context, u))
            }
            if (w <= 0 || h <= 0) 0f else if (turn % 180 == 0) w / h.toFloat() else h / w.toFloat()
        }.getOrDefault(0f)

        /** Putaran (derajat) supaya foto tampil tegak. */
        private fun turnOf(context: Context, u: String): Int {
            val tag = runCatching {
                context.contentResolver.openInputStream(Uri.parse(u))!!.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
            }.getOrDefault(1)
            return when (tag) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }

        private val kinds = ConcurrentHashMap<String, Boolean>()

        /** Sudah dikenali sebagai foto. Tidak membaca file, jadi boleh dipanggil di thread gambar. */
        fun isPhoto(u: String): Boolean = kinds[u] == false

        fun isVideo(context: Context, u: String): Boolean = kindOf(context, u) == true

        /**
         * true = video, false = foto, null = belum bisa dibaca (coba lagi nanti). Aplikasi galeri kadang tidak
         * menjawab jenis filenya; dulu jawaban kosong itu dianggap foto, sehingga videonya hitam dan tombol
         * kontrolnya tidak muncul.
         */
        fun kindOf(context: Context, u: String): Boolean? = kinds[u] ?: detect(context, u)?.also { kinds[u] = it }

        private fun detect(context: Context, u: String): Boolean? {
            val uri = Uri.parse(u)
            val type = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            if (type.startsWith("video/")) return true
            if (type.startsWith("image/")) return false
            fun byName(name: String?): Boolean? = when (name?.substringAfterLast('.', "")?.lowercase()) {
                in VIDEO_FILES -> true
                in IMAGE_FILES -> false
                else -> null
            }
            byName(uri.lastPathSegment)?.let { return it }
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            byName(name)?.let { return it }
            // Nama dan jenisnya tidak membantu: lihat isinya.
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } }
            if (o.outWidth > 0) return false
            val r = MediaMetadataRetriever()
            return try {
                r.setDataSource(context, uri)
                if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") true else null
            } catch (_: Exception) {
                null
            } finally {
                runCatching { r.release() }
            }
        }
    }
}
