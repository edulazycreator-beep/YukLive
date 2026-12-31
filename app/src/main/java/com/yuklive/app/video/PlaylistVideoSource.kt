package com.yuklive.app.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.image.ImageOutput
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.MixerPlayer
import com.yuklive.app.core.common.runHere
import com.yuklive.app.overlay.MediaTrack
import kotlin.math.abs
import kotlin.math.max

/** Input file yang bisa diputar, dijeda, dan digeser dari Studio. */
interface MediaControl {
    /** true = tampil di gambar pertamanya saja, tanpa diputar dan tanpa suara, sampai scene-nya tayang. */
    var held: Boolean

    /** File-nya rusak atau sudah tidak ada: gambarnya tidak perlu ditunggu. */
    val failed: Boolean

    /** null = belum siap, atau bukan video. */
    fun status(): MediaStatus?
    fun togglePlay()
    fun seekTo(ms: Long)

    /** Maju atau mundur ke file lain di daftar. */
    fun step(by: Int) = Unit
    fun jump(index: Int) = Unit
}

/**
 * Input "Playlist": video dan foto diputar bergantian. Satu pemutar mengurus semuanya, jadi video berikutnya
 * disiapkan sebelum gilirannya dan pergantiannya tanpa jeda. Suaranya masuk ke mixer.
 */
class PlaylistVideoSource(
    private val context: Context,
    private val mixer: AudioMixer,
    /** Bentuk gambar yang sedang tampil berubah ([ratio]). Dipanggil di main thread. */
    private val onRatio: () -> Unit,
) : VideoSource(), MediaControl {

    private val main = Handler(Looper.getMainLooper())
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var player: ExoPlayer? = null
    @Volatile private var audio: AudioMixer.MediaInput? = null
    @Volatile private var running = false

    private var tracks: List<MediaTrack> = emptyList()
    private var photoSeconds = 8

    /** Lebar : tinggi gambar yang sedang tampil. */
    @Volatile var ratio = 16f / 9f
        private set

    var volume: Float = 1f
        set(value) {
            field = value
            audio?.gain = value
        }
    var loop = true
        set(value) {
            field = value
            player?.repeatMode = repeat
        }
    var shuffle = false
        set(value) {
            if (field == value) return
            field = value
            player?.shuffleModeEnabled = value
        }
    private val repeat get() = if (loop) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF

    override fun create(width: Int, height: Int, fps: Int, rotation: Int) = true

    override fun start(surfaceTexture: SurfaceTexture) {
        texture = surfaceTexture
        running = true
        if (audio == null) audio = mixer.openMediaInput().also { it.gain = volume }
        main.post { play() }
    }

    override fun stop() {
        running = false
        main.runHere {
            if (running) return@runHere // sudah dinyalakan lagi sebelum sempat berhenti
            release(keepPlace = true)
            audio?.close()
            audio = null
            texture = null
        }
    }

    override fun release() = stop()
    override fun isRunning() = running
    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    // ---------------------------------------------------------------- Daftar

    private fun MediaTrack.item(): MediaItem = MediaItem.Builder().setMediaId(id).setUri(uri).apply { if (!video) setImageDurationMs(photoSeconds * 1000L) }.build()

    /** Isi daftar. Yang sedang diputar tidak terputus selama filenya masih ada di daftar yang baru. */
    fun setItems(list: List<MediaTrack>, seconds: Int) {
        val longer = seconds != photoSeconds
        if (list == tracks && !longer) return
        photoSeconds = seconds
        tracks = list
        val p = player ?: run {
            if (running) play()
            return
        }
        val wanted = list.map { it.id }.toSet()
        for (i in p.mediaItemCount - 1 downTo 0) if (p.getMediaItemAt(i).mediaId !in wanted) p.removeMediaItem(i)
        list.forEachIndexed { i, t ->
            val at = (i until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == t.id }
            when {
                at == null -> p.addMediaItem(i, t.item())
                at != i -> p.moveMediaItem(at, i)
                // Lama tampil foto yang sedang tayang baru berubah di putaran berikutnya.
                longer && !t.video && i != p.currentMediaItemIndex -> p.replaceMediaItem(i, t.item())
            }
        }
        if (list.isEmpty()) release(keepPlace = false)
        else if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) {
            p.prepare()
            p.play()
        }
    }

    // ---------------------------------------------------------------- Pemutar

    /** File dan posisi terakhir, supaya daftarnya berlanjut saat scene-nya dibuka lagi. */
    var place: Pair<String, Long>? = null

    fun currentPlace(): Pair<String, Long>? = player?.let { p -> p.currentMediaItem?.let { it.mediaId to p.currentPosition } } ?: place
    private var paused = false
    private var failures = 0

    override var failed = false
        private set

    override var held: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            player?.playWhenReady = !paused && !value
        }

    private fun play() {
        release(keepPlace = true)
        val tex = texture ?: return
        if (!running || tracks.isEmpty()) return
        val s = Surface(tex)
        surface = s
        val from = place?.let { (id, ms) -> tracks.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { it to ms } } ?: (0 to 0L)
        player = MixerPlayer.build(context) { shorts, count, rate, channels -> audio?.push(shorts, count, rate, channels) }.apply {
            repeatMode = repeat
            shuffleModeEnabled = shuffle
            setVideoSurface(s)
            setImageOutput(photos)
            setMediaItems(tracks.map { it.item() }, from.first, from.second)
            addListener(listener)
            playWhenReady = !paused && !held
            prepare()
        }
    }

    private fun release(keepPlace: Boolean) {
        player?.let { p ->
            if (keepPlace) place = currentPlace()
            p.release()
        }
        player = null
        main.removeCallbacks(retryPhoto)
        photo = null
        audio?.clear()
        runCatching { surface?.release() }
        surface = null
    }

    private val listener = object : Player.Listener {
        override fun onVideoSizeChanged(size: VideoSize) = follow()
        override fun onRenderedFirstFrame() {
            failures = 0
            failed = false
            follow()
        }

        /** File yang rusak atau sudah dihapus dilewati, selama masih ada yang lain. */
        override fun onPlayerError(error: PlaybackException) {
            val p = player ?: return
            if (++failures > tracks.size || p.mediaItemCount < 2 || !p.hasNextMediaItem()) {
                failed = true
                return
            }
            p.seekToNextMediaItem()
            p.prepare()
        }
    }

    /** Video sedang tampil: pakai bentuknya. */
    private fun follow() {
        val size = player?.videoSize ?: return
        if (size.width > 0 && size.height > 0) setRatio(size.width * size.pixelWidthHeightRatio / size.height)
    }

    private fun setRatio(r: Float) {
        if (abs(r - ratio) < 0.005f) return
        ratio = r.coerceIn(0.1f, 10f)
        onRatio()
    }

    // ---------------------------------------------------------------- Foto

    private var photo: Bitmap? = null
    private var tries = 0
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val photos = object : ImageOutput {
        override fun onImageAvailable(presentationTimeUs: Long, bitmap: Bitmap) {
            main.post {
                if (player == null) return@post
                failures = 0
                failed = false
                photo = bitmap
                tries = 0
                retryPhoto.run()
            }
        }
        override fun onDisabled() = Unit
    }

    /** Permukaannya hanya bisa dipakai satu pembuat gambar; kalau dekoder video belum selesai melepasnya, dicoba lagi sebentar kemudian. */
    private val retryPhoto: Runnable = object : Runnable {
        override fun run() {
            val b = photo ?: return
            if (drawPhoto(b)) {
                setRatio(b.width / b.height.toFloat())
                photo = null
            } else if (++tries < 40) main.postDelayed(this, 30)
        }
    }

    private fun drawPhoto(b: Bitmap): Boolean {
        val tex = texture ?: return true
        val scale = minOf(1f, MAX_SIDE / max(b.width, b.height).toFloat())
        val s = Surface(tex)
        return try {
            tex.setDefaultBufferSize((b.width * scale).toInt().coerceAtLeast(2), (b.height * scale).toInt().coerceAtLeast(2))
            val c = s.lockCanvas(null)
            c.drawBitmap(b, null, Rect(0, 0, c.width, c.height), paint)
            s.unlockCanvasAndPost(c)
            true
        } catch (_: Exception) {
            false
        } finally {
            // Dilepas saat itu juga supaya video berikutnya bisa memakai permukaannya. Gambarnya tetap tampil.
            s.release()
        }
    }

    // ---------------------------------------------------------------- Kontrol

    override fun status(): MediaStatus? {
        val p = player ?: return null
        if (p.playbackState == Player.STATE_IDLE || p.mediaItemCount == 0) return null
        val i = p.currentMediaItemIndex
        return MediaStatus(
            p.playWhenReady && p.playbackState != Player.STATE_ENDED, p.currentPosition.coerceAtLeast(0L), p.duration.coerceAtLeast(0L),
            i, p.mediaItemCount, tracks.firstOrNull { it.id == p.currentMediaItem?.mediaId }?.name.orEmpty(),
        )
    }

    override fun togglePlay() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_ENDED) {
            p.seekToDefaultPosition(0)
            p.play()
        } else if (p.playWhenReady) {
            p.pause()
            audio?.clear()
        } else p.play()
        paused = !p.playWhenReady
    }

    override fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
        audio?.clear()
    }

    override fun step(by: Int) {
        val p = player ?: return
        audio?.clear()
        if (by > 0) {
            if (p.hasNextMediaItem()) p.seekToNextMediaItem() else p.seekToDefaultPosition(0)
        } else if (p.currentPosition > 3_000 || !p.hasPreviousMediaItem()) p.seekToDefaultPosition(p.currentMediaItemIndex)
        else p.seekToPreviousMediaItem()
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
    }

    override fun jump(index: Int) {
        val p = player ?: return
        if (index !in 0 until p.mediaItemCount) return
        audio?.clear()
        p.seekToDefaultPosition(index)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.play()
        paused = false
    }

    companion object {
        private const val MAX_SIDE = 1920

        /** Nama file seperti yang dikenal pengguna. */
        fun nameOf(context: Context, uri: Uri): String = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.substringBeforeLast('.') ?: uri.lastPathSegment.orEmpty().substringAfterLast('/').substringBeforeLast('.')
    }
}
