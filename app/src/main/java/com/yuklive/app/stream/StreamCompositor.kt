package com.yuklive.app.stream

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Process
import android.os.SystemClock
import com.yuklive.app.overlay.DirtyRects
import com.yuklive.app.overlay.OverlayFilterRender
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.PatchRect
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.stream.gl.SceneMix
import com.yuklive.app.subtitle.SubtitleFrame
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.SubtitleRenderer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Compositor: menggambar overlay scene aktif + subtitle live ke bitmap transparan ~30 fps, lalu menyerahkannya ke
 * [OverlayFilterRender] di pipeline OpenGL. Yang digambar dan dikirim hanya bagian yang berubah: jam atau teks
 * berjalan tidak membuat seluruh layar 1080p (8 MB) dikirim ulang ke GPU.
 *
 * Tanpa live atau rekaman, overlay digambar langsung di layar HP; di sini tidak ada yang dikerjakan dan bitmap-nya
 * (24 MB) dilepas.
 */
@Singleton
class StreamCompositor @Inject constructor(
    private val overlayRepo: OverlayRepository,
    private val overlayRenderer: OverlayRenderer,
    private val subtitleEngine: SubtitleEngine,
    private val subtitleRenderer: SubtitleRenderer,
) {
    /** Subtitle untuk frame yang sedang digambar. */
    private var subtitleNow = SubtitleFrame()

    init {
        overlayRenderer.subtitles = subtitleRenderer
        overlayRenderer.subtitleFrame = { subtitleNow }
    }

    /** Bitmap yang sedang menganggur. Dibuat saat pertama kali diperlukan. */
    private val pool = ArrayBlockingQueue<Bitmap>(POOL_SIZE)
    private val made = AtomicInteger()

    private fun takeBitmap(w: Int, h: Int): Bitmap? =
        pool.poll() ?: if (made.get() >= POOL_SIZE) null else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { made.incrementAndGet() }

    private fun emptyPool() {
        made.set(0)
        while (true) (pool.poll() ?: return).recycle()
    }

    val filter = OverlayFilterRender(
        onRelease = { bmp -> if (bmp.allocationByteCount == width * height * 4) pool.offer(bmp) },
        onNeedFrame = { forceRedraw = true },
    )

    @Volatile private var width = 1280
    @Volatile private var height = 720
    @Volatile var liveStartedAt: Long? = null
    /** Output vertikal: pakai tata letak 9:16 scene (verticalLayers). */
    @Volatile var vertical = false
    /** Studio Mode: scene Program yang "dibekukan" saat transisi; null = ikut scene aktif. */
    @Volatile var programOverride: Scene? = null

    /** Layer yang sedang digeser di Studio; menggantikan layer tersimpan dengan id yang sama. */
    @Volatile var dragged: OverlayLayer? = null

    /** Video layar penuh sedang menutupi scene: overlay-nya disembunyikan, diganti label kecil ini (kosong = tanpa label). */
    @Volatile var cover: String? = null
        set(value) {
            field = value
            wake()
        }

    /** Kuas untuk label putar ulang. Thread siaran dan layar HP punya sendiri-sendiri. */
    private class Brushes {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.1f
        }
        val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() }
    }
    private val brushes = Brushes()
    private val screenBrushes = Brushes()

    private fun drawBadge(canvas: Canvas, label: String, w: Float, h: Float, b: Brushes) {
        if (label.isEmpty()) return
        val m = min(w, h) * 0.05f
        b.text.textSize = min(w, h) * 0.045f
        val pad = b.text.textSize * 0.6f
        val tw = b.text.measureText(label)
        val fm = b.text.fontMetrics
        canvas.drawRect(m, m, m + tw + pad * 2, m + (fm.descent - fm.ascent) + pad, b.back)
        canvas.drawText(label, m + pad, m + pad / 2 - fm.ascent, b.text)
    }

    /**
     * Perpindahan scene yang sedang diminta. Overlay scene tujuannya digambar utuh satu kali dan dikirim bersama
     * perpindahannya; mencampurnya dengan overlay lama urusan [OverlayFilterRender].
     */
    @Volatile private var mix: SceneMix? = null

    /** Panggil sebelum scene Program diganti. */
    fun move(to: SceneMix) {
        mix = to
    }

    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var forceRedraw = true

    @Synchronized
    fun setOutputSize(outputWidth: Int, outputHeight: Int) {
        // Overlay maks 1080p; GPU men-scale ke resolusi encoder (mis. 4K).
        val scale = min(1f, 1920f / max(outputWidth, outputHeight))
        val w = (outputWidth * scale).toInt().coerceAtLeast(2)
        val h = (outputHeight * scale).toInt().coerceAtLeast(2)
        if (w == width && h == height) return
        width = w
        height = h
        emptyPool()
        forceRedraw = true
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        forceRedraw = true
        thread = Thread({ loop() }, "YukLive-Compositor").apply { start() }
    }

    @Synchronized
    fun stop() {
        running = false
        wake()
        thread?.join(300)
        thread = null
        emptyPool()
    }

    fun invalidate() {
        forceRedraw = true
    }

    @Volatile private var awakeUntil = 0L
    private val lock = Object()

    private fun wake() = synchronized(lock) { lock.notifyAll() }

    /** Live atau rekam segera mulai: siapkan gambar utuh supaya overlay sudah ada sejak gambar pertama. */
    fun warmUp() {
        awakeUntil = SystemClock.elapsedRealtime() + 3_000
        forceRedraw = true
        wake()
    }

    /** Label di atas [cover], yang hanya ada di jalur siaran, untuk layar HP. */
    fun drawCoverLabel(canvas: Canvas, w: Float, h: Float) {
        cover?.let { drawBadge(canvas, it, w, h, screenBrushes) }
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        var lastSubtitle = SubtitleFrame()
        var lastDocHash = 0
        // Kapan gambar berubah dengan sendirinya (jam, teks berjalan, animasi).
        var dueAt = 0L
        var lastFull = 0L
        var lastCover: String? = null
        var shown = emptyList<OverlayRenderer.Extent>()
        var rested = true

        while (running) {
            val frameStart = SystemClock.elapsedRealtime()
            val now = frameStart
            // Hanya preview: overlay digambar langsung di layar HP, jadi di sini tidak ada yang perlu dikerjakan.
            if (!filter.busy && now > awakeUntil) {
                if (!rested) {
                    filter.drop()
                    emptyPool()
                }
                rested = true
                mix?.overlayReady()
                mix = null
                synchronized(lock) { if (running && SystemClock.elapsedRealtime() > awakeUntil) lock.wait(REST_MS) }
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
            val cover = cover
            val stored = if (cover != null) emptyList() else if (vertical) program.verticalLayers else program.layers
            val layers = dragged?.let { d -> stored.map { if (it.id == d.id) d else it } } ?: stored
            val subtitle = subtitleEngine.frame()
            val move = mix?.takeIf { it.arrivedAt(program) }
            subtitleNow = subtitle
            val docHash = layers.hashCode() + cover.hashCode()
            val w = width
            val h = height

            val docChanged = docHash != lastDocHash
            val subtitleChanged = subtitle.version != lastSubtitle.version || subtitle.visible != lastSubtitle.visible
            val force = forceRedraw || move != null
            val dirty = force || docChanged || subtitleChanged || now >= dueAt

            // Potongan yang belum terpakai tidak boleh ditimpa potongan lain; tunggu giliran.
            if (dirty && (force || filter.idle)) {
                // Overlay scene baru ikut bercampur bersama videonya, jadi tidak beranimasi masuk sendiri-sendiri.
                if (move != null) overlayRenderer.forget()
                val extents = overlayRenderer.extents(w.toFloat(), h.toFloat(), layers, liveStartedAt, now)
                // Yang berubah = area lama dan area baru layer yang bergerak (atau semuanya kalau scene diedit).
                val regions = if (force || cover != lastCover || now - lastFull > REFRESH_MS && now >= dueAt) null
                else DirtyRects.merge(
                    (shown + extents).filter { docChanged || it.moving }
                        .mapNotNull { DirtyRects.clip(it.rect.left, it.rect.top, it.rect.right, it.rect.bottom, w, h) },
                    w, h, MAX_PATCHES,
                )
                // Dimatikan sebelum menggambar: permintaan yang datang selama menggambar tidak boleh hilang.
                if (force) forceRedraw = false
                val blank = extents.isEmpty() && cover.isNullOrEmpty()
                if (render(w, h, regions ?: listOf(PatchRect(0, 0, w, h)), regions == null, layers, cover, now, blank, move)) {
                    if (move != null && mix === move) mix = null
                    if (regions == null) lastFull = now
                    val wait = overlayRenderer.nextDelayMs
                    dueAt = if (wait == Long.MAX_VALUE) Long.MAX_VALUE else now + wait
                    shown = extents
                    lastSubtitle = subtitle
                    lastDocHash = docHash
                    lastCover = cover
                } else if (force) forceRedraw = true
            }

            val elapsed = SystemClock.elapsedRealtime() - frameStart
            val sleep = FRAME_MS - elapsed
            if (sleep > 0) Thread.sleep(sleep)
        }
    }

    /** Gambar [regions] ke bitmap dari pool dan kirim. @return false = pool sedang kosong, coba lagi nanti. */
    private fun render(
        w: Int, h: Int, regions: List<PatchRect>, full: Boolean, layers: List<OverlayLayer>,
        cover: String?, now: Long, blank: Boolean, move: SceneMix?,
    ): Boolean {
        val patches = ArrayList<OverlayFilterRender.Patch>(regions.size)
        // Tidak ada yang terlihat berubah: tetap jalankan draw supaya status animasi layer ikut maju.
        if (regions.isEmpty()) {
            overlayRenderer.draw(idleCanvas, w.toFloat(), h.toFloat(), layers, liveStartedAt, now)
            return true
        }
        for (r in regions) {
            val bmp = takeBitmap(w, h)
            if (bmp == null || bmp.allocationByteCount < r.w * r.h * 4) {
                patches.forEach { pool.offer(it.bitmap) }
                if (bmp != null) {
                    bmp.recycle()
                    made.decrementAndGet()
                }
                return false
            }
            bmp.reconfigure(r.w, r.h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bmp)
            canvas.translate(-r.l.toFloat(), -r.t.toFloat())
            overlayRenderer.draw(canvas, w.toFloat(), h.toFloat(), layers, liveStartedAt, now)
            if (cover != null) drawBadge(canvas, cover, w.toFloat(), h.toFloat(), brushes)
            patches += OverlayFilterRender.Patch(bmp, r.l, r.t)
        }
        filter.submit(OverlayFilterRender.Update(w, h, full, patches, blank, move))
        return true
    }

    private val idleCanvas = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))

    private companion object {
        const val POOL_SIZE = 3
        const val MAX_PATCHES = 2

        /** Selama ada yang bergerak, gambar utuh dikirim sesekali sebagai pengaman. */
        const val REFRESH_MS = 10_000L
        const val FRAME_MS = 33L

        /** Jeda menengok selama istirahat. [warmUp] membangunkannya saat itu juga. */
        const val REST_MS = 200L
    }
}
