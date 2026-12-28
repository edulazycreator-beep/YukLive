package com.yuklive.app.stream

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Process
import android.os.SystemClock
import com.yuklive.app.overlay.DirtyRects
import com.yuklive.app.overlay.OverlayFilterRender
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.PatchRect
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.SubtitleRenderer
import java.util.concurrent.ArrayBlockingQueue
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Compositor: menggambar overlay scene aktif + subtitle live + efek transisi (fade)
 * ke bitmap transparan ~30 fps, lalu menyerahkannya ke [OverlayFilterRender] di
 * pipeline OpenGL. Yang digambar dan dikirim hanya bagian yang berubah: jam atau teks berjalan tidak
 * membuat seluruh layar 1080p (8 MB) dikirim ulang ke GPU.
 */
@Singleton
class StreamCompositor @Inject constructor(
    private val overlayRepo: OverlayRepository,
    private val overlayRenderer: OverlayRenderer,
    private val subtitleEngine: SubtitleEngine,
    private val subtitleRenderer: SubtitleRenderer,
) {
    /** Subtitle untuk frame yang sedang digambar. */
    private var subtitleNow = com.yuklive.app.subtitle.SubtitleFrame()

    init {
        overlayRenderer.subtitles = subtitleRenderer
        overlayRenderer.subtitleFrame = { subtitleNow }
    }

    private val pool = ArrayBlockingQueue<Bitmap>(POOL_SIZE)
    val filter = OverlayFilterRender(
        onRelease = { bmp -> if (bmp.allocationByteCount == width * height * 4) pool.offer(bmp) },
        onNeedFrame = { forceRedraw = true },
    )

    @Volatile private var width = 1280
    @Volatile private var height = 720
    @Volatile var overlayEnabled = true
    @Volatile var liveStartedAt: Long? = null
    /** Output vertikal: pakai tata letak 9:16 scene (verticalLayers). */
    @Volatile var vertical = false
    /** Studio Mode: scene Program yang "dibekukan" saat transisi; null = ikut scene aktif. */
    @Volatile var programOverride: com.yuklive.app.overlay.Scene? = null

    /** Layer yang sedang digeser di Studio; menggantikan layer tersimpan dengan id yang sama. */
    @Volatile var dragged: com.yuklive.app.overlay.OverlayLayer? = null

    /** Sedang menayangkan putar ulang: overlay diganti label kecil (rekamannya sudah berisi overlay). */
    @Volatile var replayLabel: String? = null
    /** Kuas untuk label putar ulang dan penutup transisi. Thread siaran dan layar HP punya sendiri-sendiri. */
    private class Brushes {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
            letterSpacing = 0.1f
        }
        val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() }
        val black = Paint().apply { color = Color.BLACK }
    }
    private val brushes = Brushes()
    private val screenBrushes = Brushes()

    private fun drawReplayBadge(canvas: Canvas, label: String, w: Float, h: Float, b: Brushes) {
        val m = min(w, h) * 0.05f
        b.text.textSize = min(w, h) * 0.045f
        val pad = b.text.textSize * 0.6f
        val tw = b.text.measureText(label)
        val fm = b.text.fontMetrics
        canvas.drawRect(m, m, m + tw + pad * 2, m + (fm.descent - fm.ascent) + pad, b.back)
        canvas.drawText(label, m + pad, m + pad / 2 - fm.ascent, b.text)
    }

    // Transisi: 0 = video terlihat, 1 = layar hitam penuh.
    /** Gaya transisi untuk efek penutup (Fade / Slide / Wipe). */
    @Volatile var transitionStyle: com.yuklive.app.core.settings.TransitionType = com.yuklive.app.core.settings.TransitionType.Fade
    @Volatile private var fadeFrom = 0f
    @Volatile private var fadeTo = 0f
    @Volatile private var fadeStart = 0L
    @Volatile private var fadeDuration = 1L

    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var forceRedraw = true

    @Synchronized
    fun setOutputSize(outputWidth: Int, outputHeight: Int) {
        // Overlay maks 1080p; GPU men-scale ke resolusi encoder (mis. 4K).
        val scale = min(1f, 1920f / max(outputWidth, outputHeight))
        val w = (outputWidth * scale).toInt().coerceAtLeast(2)
        val h = (outputHeight * scale).toInt().coerceAtLeast(2)
        if (w == width && h == height && pool.isNotEmpty()) return
        width = w
        height = h
        pool.clear()
        repeat(POOL_SIZE) { pool.offer(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)) }
        forceRedraw = true
    }

    @Synchronized
    fun start() {
        if (running) return
        if (pool.isEmpty()) setOutputSize(width, height)
        running = true
        forceRedraw = true
        thread = Thread({ loop() }, "YukLive-Compositor").apply { start() }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.join(300)
        thread = null
    }

    fun invalidate() {
        forceRedraw = true
    }

    @Volatile private var awakeUntil = 0L

    /** Live atau rekam segera mulai: siapkan gambar utuh supaya overlay sudah ada sejak gambar pertama. */
    fun warmUp() {
        awakeUntil = SystemClock.elapsedRealtime() + 3_000
        forceRedraw = true
    }

    /** Fade ke hitam (target 1f) atau kembali ke video (target 0f). */
    fun fade(target: Float, durationMs: Long) {
        fadeFrom = currentFade(SystemClock.elapsedRealtime())
        fadeTo = target.coerceIn(0f, 1f)
        fadeStart = SystemClock.elapsedRealtime()
        fadeDuration = max(1L, durationMs)
        forceRedraw = true
    }

    private fun currentFade(now: Long): Float {
        val t = ((now - fadeStart) / fadeDuration.toFloat()).coerceIn(0f, 1f)
        return fadeFrom + (fadeTo - fadeFrom) * t
    }

    /**
     * Gambar yang hanya ada di jalur siaran (penutup transisi, label putar ulang) ke layar HP.
     * @return true = masih bergerak, perlu digambar lagi.
     */
    fun drawCover(canvas: Canvas, w: Float, h: Float): Boolean {
        val now = SystemClock.elapsedRealtime()
        replayLabel?.let { drawReplayBadge(canvas, it, w, h, screenBrushes) }
        val fade = currentFade(now)
        if (fade > 0f) drawFade(canvas, w, h, fade, screenBrushes.black)
        return fade != fadeTo
    }

    /** Ada penutup atau label yang harus terlihat di layar HP. */
    val covering: Boolean get() = replayLabel != null || fadeTo > 0f || currentFade(SystemClock.elapsedRealtime()) > 0f

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        var lastSubtitle = com.yuklive.app.subtitle.SubtitleFrame()
        var lastDocHash = 0
        var lastFade = -1f
        // Kapan gambar berubah dengan sendirinya (jam, teks berjalan, animasi).
        var dueAt = 0L
        var lastFull = 0L
        var lastReplay: String? = null
        var shown = emptyList<OverlayRenderer.Extent>()
        var rested = true

        while (running) {
            val frameStart = SystemClock.elapsedRealtime()
            val now = frameStart
            // Hanya preview: overlay digambar langsung di layar HP, jadi di sini tidak ada yang perlu dikerjakan.
            if (now - filter.usedAt > IDLE_MS && now > awakeUntil) {
                rested = true
                Thread.sleep(FRAME_MS)
                continue
            }
            if (rested) {
                // Yang ditampilkan atau disembunyikan selama istirahat tidak boleh beranimasi di awal siaran.
                rested = false
                overlayRenderer.forget()
                shown = emptyList()
                forceRedraw = true
            }
            val doc = overlayRepo.document.value
            val program = programOverride ?: doc.activeScene
            val replay = replayLabel
            val stored = if (!overlayEnabled || replay != null) emptyList() else if (vertical) program.verticalLayers else program.layers
            val layers = dragged?.let { d -> stored.map { if (it.id == d.id) d else it } } ?: stored
            val subtitle = subtitleEngine.frame()
            val fade = currentFade(now)
            subtitleNow = subtitle
            val docHash = layers.hashCode() + (if (overlayEnabled) 1 else 0) + replay.hashCode()
            val w = width
            val h = height

            val docChanged = docHash != lastDocHash
            val subtitleChanged = subtitle.version != lastSubtitle.version || subtitle.visible != lastSubtitle.visible
            val force = forceRedraw
            val dirty = force || docChanged || subtitleChanged || fade != lastFade || now >= dueAt

            // Potongan yang belum terpakai tidak boleh ditimpa potongan lain; tunggu giliran.
            if (dirty && (force || filter.idle)) {
                val extents = overlayRenderer.extents(w.toFloat(), h.toFloat(), layers, liveStartedAt, now)
                // Yang berubah = area lama dan area baru layer yang bergerak (atau semuanya kalau scene diedit).
                val regions = if (force || fade > 0f || lastFade > 0f || replay != lastReplay || now - lastFull > REFRESH_MS && now >= dueAt) null
                else DirtyRects.merge(
                    (shown + extents).filter { docChanged || it.moving }
                        .mapNotNull { DirtyRects.clip(it.rect.left, it.rect.top, it.rect.right, it.rect.bottom, w, h) },
                    w, h, MAX_PATCHES,
                )
                // Dimatikan sebelum menggambar: permintaan yang datang selama menggambar tidak boleh hilang.
                if (force) forceRedraw = false
                val blank = extents.isEmpty() && replay == null && fade == 0f && fadeTo == 0f
                if (render(w, h, regions ?: listOf(PatchRect(0, 0, w, h)), regions == null, layers, replay, fade, now, blank)) {
                    if (regions == null) lastFull = now
                    val wait = if (fade != fadeTo) 0L else overlayRenderer.nextDelayMs
                    dueAt = if (wait == Long.MAX_VALUE) Long.MAX_VALUE else now + wait
                    shown = extents
                    lastSubtitle = subtitle
                    lastDocHash = docHash
                    lastFade = fade
                    lastReplay = replay
                } else if (force) forceRedraw = true
            }

            val elapsed = SystemClock.elapsedRealtime() - frameStart
            val sleep = FRAME_MS - elapsed
            if (sleep > 0) Thread.sleep(sleep)
        }
    }

    /** Gambar [regions] ke bitmap dari pool dan kirim. @return false = pool sedang kosong, coba lagi nanti. */
    private fun render(
        w: Int, h: Int, regions: List<PatchRect>, full: Boolean, layers: List<com.yuklive.app.overlay.OverlayLayer>,
        replay: String?, fade: Float, now: Long, blank: Boolean,
    ): Boolean {
        val patches = ArrayList<OverlayFilterRender.Patch>(regions.size)
        // Tidak ada yang terlihat berubah: tetap jalankan draw supaya status animasi layer ikut maju.
        if (regions.isEmpty()) {
            overlayRenderer.draw(idleCanvas, w.toFloat(), h.toFloat(), layers, liveStartedAt, now)
            return true
        }
        for (r in regions) {
            val bmp = pool.poll()
            if (bmp == null || bmp.allocationByteCount < r.w * r.h * 4) {
                patches.forEach { pool.offer(it.bitmap) }
                return false
            }
            bmp.reconfigure(r.w, r.h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bmp)
            canvas.translate(-r.l.toFloat(), -r.t.toFloat())
            overlayRenderer.draw(canvas, w.toFloat(), h.toFloat(), layers, liveStartedAt, now)
            if (replay != null) drawReplayBadge(canvas, replay, w.toFloat(), h.toFloat(), brushes)
            if (fade > 0f) drawFade(canvas, w.toFloat(), h.toFloat(), fade, brushes.black)
            patches += OverlayFilterRender.Patch(bmp, r.l, r.t)
        }
        filter.submit(OverlayFilterRender.Update(w, h, full, patches, blank))
        return true
    }

    private val idleCanvas = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))

    private fun drawFade(canvas: Canvas, w: Float, h: Float, fade: Float, black: Paint) {
        val covering = fadeTo >= fadeFrom
        when (transitionStyle) {
            com.yuklive.app.core.settings.TransitionType.Slide -> {
                // Panel hitam masuk dari kanan, lalu keluar ke kiri.
                black.alpha = 255
                if (covering) canvas.drawRect(w * (1f - fade), 0f, w, h, black)
                else canvas.drawRect(0f, 0f, w * fade, h, black)
            }
            com.yuklive.app.core.settings.TransitionType.Wipe -> {
                // Sapuan dari atas ke bawah.
                black.alpha = 255
                if (covering) canvas.drawRect(0f, 0f, w, h * fade, black)
                else canvas.drawRect(0f, h * (1f - fade), w, h, black)
            }
            else -> {
                black.alpha = (fade * 255).toInt()
                canvas.drawRect(0f, 0f, w, h, black)
            }
        }
    }

    private companion object {
        const val POOL_SIZE = 3
        const val MAX_PATCHES = 2

        /** Selama ada yang bergerak, gambar utuh dikirim sesekali sebagai pengaman. */
        const val REFRESH_MS = 10_000L
        const val FRAME_MS = 33L
        const val IDLE_MS = 1_000L
    }
}
