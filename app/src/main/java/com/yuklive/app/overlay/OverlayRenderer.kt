package com.yuklive.app.overlay

import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.LruCache
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.chat.YouTubeChat
import com.yuklive.app.subtitle.SubtitleFrame
import com.yuklive.app.subtitle.SubtitleRenderer
import com.yuklive.app.subtitle.SubtitleStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Menggambar layer overlay ke Canvas Android. Dipakai bersama oleh:
 * - compositor stream (hasilnya "dibakar" ke video lewat pipeline OpenGL), dan
 * - editor overlay di aplikasi (preview yang sama persis).
 * Bukan singleton: tiap pemakai (thread compositor / UI) punya instance sendiri.
 */
class OverlayRenderer @Inject constructor(
    private val fonts: FontRegistry,
    private val chat: YouTubeChat,
) {
    /**
     * Video picture-in-picture digambar oleh pipeline GL (filter), bukan di sini.
     * Editor UI menyalakan ini untuk menggambar kotak penanda sebagai gantinya.
     */
    var drawVideoPlaceholders = false

    /** Penggambar & isi subtitle live, diisi oleh pemakai (compositor / UI). */
    var subtitles: SubtitleRenderer? = null
    var subtitleFrame: () -> SubtitleFrame = { SubtitleFrame() }
    private var subtitleAnimating = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val images = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val clockFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** Status animasi masuk/keluar per layer. */
    private data class Vis(val visible: Boolean, val changedAt: Long)
    private val slots = HashMap<String, HashMap<String, Vis>>()

    /**
     * @param liveStartedAt waktu mulai live (elapsedRealtime) untuk mode Timer; null = belum live.
     * @param slot nama panel yang digambar. Status animasi disimpan per panel, supaya dua panel dengan
     *   scene berbeda tidak saling menghapus. null = gambar diam tanpa animasi (kotak multiview).
     * @return true kalau masih ada animasi (perlu frame berikutnya).
     */
    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        layers: List<OverlayLayer>,
        liveStartedAt: Long?,
        now: Long = SystemClock.elapsedRealtime(),
        slot: String? = "main",
    ): Boolean {
        nextDelayMs = Long.MAX_VALUE
        transitioning = false
        if (slot == null) {
            layers.forEach {
                if (it.visible) {
                    nextDelayMs = minOf(nextDelayMs, waitOf(it, now))
                    drawLayer(canvas, width, height, it, 1f, LayerAnim.None, liveStartedAt, now)
                }
            }
            return false
        }
        val vis = slots.getOrPut(slot) { HashMap() }
        // Pertama kali digambar: yang sudah tampil langsung terlihat, animasi hanya untuk perubahan sesudahnya.
        val fresh = vis.isEmpty()
        subtitleAnimating = false
        val ids = HashSet<String>()
        for (layer in layers) {
            ids += layer.id
            val prev = vis[layer.id]
            val state = when {
                prev == null -> Vis(layer.visible, if (layer.visible && !fresh) now else 0L).also { vis[layer.id] = it }
                prev.visible != layer.visible -> Vis(layer.visible, now).also { vis[layer.id] = it }
                else -> prev
            }
            val t = ((now - state.changedAt) / ANIM_MS.toFloat()).coerceIn(0f, 1f)
            val anim = if (layer.visible) layer.animIn else layer.animOut
            val running = anim != LayerAnim.None && t < 1f
            // Dicatat sebelum yang belum terlihat dilewati: di gambar pertama animasinya masih 0, dan tanpa ini
            // gambar berikutnya tidak pernah diminta, jadi overlay-nya tidak kunjung muncul.
            if (running) {
                nextDelayMs = 0L
                transitioning = true
            }
            val shown = when { // 1 = tampil penuh
                !running -> if (layer.visible) 1f else 0f
                layer.visible -> t
                else -> 1f - t
            }
            if (shown <= 0f) continue
            nextDelayMs = minOf(nextDelayMs, waitOf(layer, now))
            drawLayer(canvas, width, height, layer, shown, if (running) anim else LayerAnim.None, liveStartedAt, now)
        }
        vis.keys.retainAll(ids)
        if (subtitleAnimating) nextDelayMs = 0L
        return nextDelayMs == 0L
    }

    /** Lupakan apa yang sedang tampil di [slot] (null = semua panel): gambar berikutnya dimulai tanpa animasi. */
    fun forget(slot: String? = null) {
        if (slot == null) slots.clear() else slots.remove(slot)
    }

    /** Setelah [draw]: berapa lama lagi gambarnya berubah sendiri. 0 = tiap frame, MAX_VALUE = diam. */
    var nextDelayMs = Long.MAX_VALUE
        private set

    /** Setelah [draw]: ada overlay yang sedang muncul atau menghilang. */
    var transitioning = false
        private set

    /** Jeda sampai layer ini berubah dengan sendirinya (di luar animasi masuk / keluar). */
    private fun waitOf(layer: OverlayLayer, now: Long): Long = if (layer.motion != LayerMotion.None) 0L else when (layer.type) {
        LayerType.Graphic -> layer.parts.minOfOrNull { waitOf(it, now) } ?: Long.MAX_VALUE
        LayerType.Ticker -> 0L
        LayerType.LiveBadge -> 100L
        LayerType.Clock -> 200L
        LayerType.Chat -> 250L
        // Chroma key dihitung di latar: tengok lagi sampai hasilnya siap.
        LayerType.Image -> if (layer.imagePath?.let { OverlayImages.pending(layer, it) } == true) 33L else Long.MAX_VALUE
        LayerType.Slideshow -> when {
            layer.slides.any { OverlayImages.pending(layer, it) } && layer.slides.size < 2 -> 33L
            layer.slides.size < 2 -> Long.MAX_VALUE
            // Dijeda: gambarnya diam, tapi tetap ditengok supaya tombol jeda langsung terasa.
            SlideClocks.paused(layer.id) -> 200L
            slideFading(layer, SlideClocks.time(layer.id, now)) -> 0L
            else -> (layer.slideSeconds * 1000L - SLIDE_FADE_MS - 1100L - SlideClocks.time(layer.id, now) % (layer.slideSeconds * 1000L)).coerceIn(33L, 200L)
        }
        else -> Long.MAX_VALUE
    }

    /** Area yang mungkin tertutup satu layer; [moving] = isinya bisa berubah tanpa pengguna mengubah apa pun. */
    class Extent(val rect: RectF, val moving: Boolean)

    /**
     * Area semua layer yang akan digambar [draw] pada saat yang sama. Sengaja dilebihkan sedikit
     * (garis tepi, efek membesar, geser masuk) supaya tidak ada sisa gambar lama yang tertinggal.
     */
    fun extents(width: Float, height: Float, layers: List<OverlayLayer>, liveStartedAt: Long?, now: Long, slot: String = "main"): List<Extent> {
        val vis = slots[slot]
        return layers.mapNotNull { l ->
            if (l.type == LayerType.Video || l.type.isSound) return@mapNotNull null
            val v = vis?.get(l.id)
            val changing = v == null || v.visible != l.visible || now - v.changedAt < ANIM_MS
            if (!l.visible && !changing) return@mapNotNull null
            if (l.type == LayerType.Subtitle) {
                val frame = subtitleFrame()
                if (!frame.visible) return@mapNotNull null
                val style = subtitleStyle(l, 1f, frame.style)
                val area = subtitles?.area(width, height, style) ?: return@mapNotNull null
                val ts = min(width, height) * style.size
                return@mapNotNull Extent(RectF(0f, area.top - ts * 1.3f, width, area.bottom + ts), moving = true)
            }
            var (cw, ch) = contentSize(l, width, height)
            if (l.type == LayerType.Clock) {
                preparePaint(l, height)
                cw = max(cw, clockText(l, liveStartedAt, now).split('\n').maxOf { paint.measureText(it) } + paint.textSize)
            }
            val margin = l.textSize * height * l.scale * 0.3f + 4f
            // Yang miring ke arah penonton tampak lebih besar dari kotaknya.
            val room = if (l.isSolid || changing && (l.animIn == LayerAnim.Flip || l.animOut == LayerAnim.Flip)) 0.95f else 0.58f
            val hw = cw * l.scale * room + margin
            val hh = ch * l.scale * room + margin
            val a = Math.toRadians(l.rotation.toDouble())
            val c = abs(cos(a)).toFloat()
            val s = abs(sin(a)).toFloat()
            val rw = hw * c + hh * s
            val rh = hw * s + hh * c
            val cx = centerX(l, width, height)
            val cy = l.y * height
            Extent(RectF(cx - rw - (if (changing) width * 0.16f else 0f), cy - rh, cx + rw, cy + rh), moving = changing || waitOf(l, now) != Long.MAX_VALUE)
        }
    }

    /**
     * Titik tengah mendatar layer dalam piksel. Ukuran teks mengikuti tinggi frame, jadi di frame tegak
     * (9:16) teks yang posisinya dibuat untuk 16:9 bisa keluar layar: digeser masuk secukupnya.
     */
    private fun centerX(l: OverlayLayer, w: Float, h: Float): Float = when {
        l.type == LayerType.Ticker -> w / 2
        w >= h || l.type !in KEEP_INSIDE || l.rotation != 0f -> l.x * w
        else -> keepInside(l.x * w, contentSize(l, w, h).first * l.scale / 2, w)
    }

    /** Titik tengah (pecahan lebar) seperti yang terlihat; dipakai sebagai awal saat layer digeser. */
    fun shownX(l: OverlayLayer, ratio: Float): Float = centerX(l, 1000f * ratio, 1000f) / (1000f * ratio)

    /** Kotak batas layer (koordinat piksel) untuk seleksi di editor. */
    fun bounds(layer: OverlayLayer, width: Float, height: Float): RectF {
        if (layer.type == LayerType.Video) {
            return RectF((layer.x - layer.w / 2) * width, (layer.y - layer.h / 2) * height,
                (layer.x + layer.w / 2) * width, (layer.y + layer.h / 2) * height)
        }
        if (layer.type.isSound) return RectF()
        if (layer.type == LayerType.Subtitle) {
            return subtitles?.area(width, height, subtitleStyle(layer, 1f, subtitleFrame().style)) ?: RectF()
        }
        val size = contentSize(layer, width, height)
        val cx = centerX(layer, width, height)
        val cy = layer.y * height
        val hw = size.first * layer.scale / 2
        val hh = size.second * layer.scale / 2
        return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    /** Gaya subtitle global + posisi, ukuran, dan opacity layer ini. */
    private fun subtitleStyle(layer: OverlayLayer, alpha: Float, s: SubtitleStyle) = s.copy(
        offsetX = s.offsetX + layer.x - 0.5f,
        offsetY = s.offsetY + layer.y - 0.5f,
        size = s.size * layer.scale,
        opacity = s.opacity * alpha,
    )

    private fun drawLayer(
        canvas: Canvas, w: Float, h: Float, layer: OverlayLayer,
        progress: Float, anim: LayerAnim, liveStartedAt: Long?, now: Long,
    ) {
        val alpha = (layer.opacity * when (anim) {
            LayerAnim.Fade, LayerAnim.Slide -> progress
            LayerAnim.Pop -> progress.coerceAtMost(1f)
            LayerAnim.Flip -> (progress * 2).coerceAtMost(1f)
            LayerAnim.None -> 1f
        }).coerceIn(0f, 1f)
        if (layer.type == LayerType.Subtitle) {
            val frame = subtitleFrame()
            if (frame.visible) {
                val styled = frame.copy(style = subtitleStyle(layer, alpha, frame.style))
                if (subtitles?.draw(canvas, w, h, styled, now) == true) subtitleAnimating = true
            }
            return
        }
        val cx = centerX(layer, w, h)
        val cy = layer.y * h
        val slide = if (anim == LayerAnim.Slide) -(1f - easeOut(progress)) * w * 0.15f else 0f
        val pop = if (anim == LayerAnim.Pop) popScale(progress) else 1f

        canvas.save()
        canvas.translate(cx + slide, cy)
        if (layer.type != LayerType.Ticker && layer.type != LayerType.Video) {
            canvas.rotate(layer.rotation)
            canvas.scale(layer.scale * pop, layer.scale * pop)
        }
        val a = (alpha * 255).toInt()
        val turn = if (anim == LayerAnim.Flip) (1f - easeOut(progress)) * 88f else 0f
        drawSolid(canvas, layer, w, h, h, a, liveStartedAt, now, turn)
        canvas.restore()
    }

    // ---------------------------------------------------------------- 3D & grafis

    private val lens = Camera()
    private val lensMatrix = Matrix()

    /** Gambar [content] di bidang yang diputar [rx] dan [ry] derajat, mundur [z] piksel. [u] = tinggi frame, supaya perspektifnya sama di semua resolusi. */
    private inline fun turned(canvas: Canvas, rx: Float, ry: Float, z: Float, u: Float, content: () -> Unit) {
        lens.save()
        lens.setLocation(0f, 0f, -u * 2.2f / 72f)
        lens.rotateX(rx)
        lens.rotateY(ry)
        lens.translate(0f, 0f, z)
        lens.getMatrix(lensMatrix)
        lens.restore()
        canvas.save()
        canvas.concat(lensMatrix)
        content()
        canvas.restore()
    }

    /** Satu layer beserta kemiringan, ketebalan, dan gerakannya. Titik (0, 0) kanvas = tengah layer. */
    private fun drawSolid(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, u: Float, a: Int, liveStartedAt: Long?, now: Long, turn: Float = 0f) {
        if (!layer.isSolid && turn == 0f) {
            drawContent(canvas, layer, w, h, u, a, liveStartedAt, now)
            return
        }
        var rx = layer.tiltX
        var ry = layer.tiltY + turn
        canvas.save()
        when (layer.motion) {
            LayerMotion.None -> Unit
            LayerMotion.Swing -> {
                ry += 18f * sin(now / 1300.0).toFloat()
                rx += 5f * sin(now / 2100.0).toFloat()
            }
            LayerMotion.Spin -> {
                // Sisi belakangnya ditulis lagi dari depan, jadi teksnya tidak pernah terbalik.
                val deg = (now % SPIN_MS) * 360f / SPIN_MS
                ry += if (deg > 90f && deg < 270f) deg - 180f else if (deg >= 270f) deg - 360f else deg
            }
            LayerMotion.Float -> canvas.translate(0f, u * 0.012f * sin(now / 900.0).toFloat())
            LayerMotion.Pulse -> (1f + 0.035f * sin(now / 450.0).toFloat()).let { canvas.scale(it, it) }
        }
        val px = if (layer.type.canExtrude) layer.depth * u else 0f
        if (px > 0.5f) {
            val steps = (px / 1.4f).toInt().coerceIn(2, 14)
            val side = flat(layer)
            for (i in steps downTo 1) turned(canvas, rx, ry, px * i / steps, u) { drawContent(canvas, side, w, h, u, a, liveStartedAt, now) }
        }
        if (rx == 0f && ry == 0f) drawContent(canvas, layer, w, h, u, a, liveStartedAt, now)
        else turned(canvas, rx, ry, 0f, u) { drawContent(canvas, layer, w, h, u, a, liveStartedAt, now) }
        canvas.restore()
    }

    private val sides = HashMap<String, Pair<OverlayLayer, OverlayLayer>>()

    /** Salinan satu warna untuk sisi layer yang tebal. */
    private fun flat(l: OverlayLayer): OverlayLayer {
        sides[l.id]?.let { (of, side) -> if (of === l) return side }
        val c = l.depthColor
        val side = l.copy(textColor = c, strokeColor = c, bgColor = c, fillColor = c, fillColor2 = 0, borderColor = c)
        if (sides.size > 64) sides.clear()
        sides[l.id] = l to side
        return side
    }

    /** Bidang gambar isi sebuah grafis: lebar, tinggi, dan tinggi acuan ukuran teksnya. Di frame tegak dikecilkan supaya muat. */
    private class Ground(val w: Float, val h: Float, val u: Float)

    private fun groundOf(l: OverlayLayer, w: Float, h: Float): Ground {
        val frame = if (w > 0f) w else h * 16 / 9
        if (l.w >= 0.99f) return Ground(frame, h, min(h, frame * 9 / 16 * 1.6f))
        val k = min(1f, 0.94f * frame / (l.w.coerceAtLeast(0.05f) * h * 16 / 9))
        return Ground(h * 16 / 9 * k, h * k, h * k)
    }

    private fun drawGraphic(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, a: Int, liveStartedAt: Long?, now: Long) {
        val g = groundOf(layer, w, h)
        for (p in layer.parts) {
            if (!p.visible || p.type == LayerType.Graphic) continue
            canvas.save()
            canvas.translate((p.x - 0.5f) * g.w, (p.y - 0.5f) * g.h)
            if (p.type == LayerType.Text || p.type == LayerType.Clock) {
                val (cw, _) = contentSize(p, g.w, g.u)
                val inner = cw - p.textSize * g.u * 0.7f
                // Teks yang lebih panjang dari tempatnya dikecilkan, bukan keluar dari grafisnya.
                val fit = if (p.w < 1f && inner > p.w * g.w) p.w * g.w / inner else 1f
                canvas.translate(-p.align * inner * fit * p.scale / 2, 0f)
                canvas.scale(fit, fit)
            }
            canvas.rotate(p.rotation)
            canvas.scale(p.scale, p.scale)
            drawSolid(canvas, p, g.w, g.h, g.u, (a * p.opacity).toInt(), liveStartedAt, now)
            canvas.restore()
        }
    }

    private val shapePath = Path()
    private val gradients = HashMap<String, Shader>()

    private fun drawShape(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, u: Float, alpha: Int) {
        val hw = layer.w * w / 2
        val hh = layer.h * h / 2
        val box = RectF(-hw, -hh, hw, hh)
        shapePath.rewind()
        when (layer.shape) {
            ShapeKind.Box -> (layer.corner.coerceIn(0f, 0.5f) * min(box.width(), box.height())).let { r -> shapePath.addRoundRect(box, r, r, Path.Direction.CW) }
            ShapeKind.Oval -> shapePath.addOval(box, Path.Direction.CW)
            ShapeKind.Slant -> min(hh * 0.7f, hw).let { s ->
                shapePath.moveTo(-hw + s, -hh)
                shapePath.lineTo(hw, -hh)
                shapePath.lineTo(hw - s, hh)
                shapePath.lineTo(-hw, hh)
                shapePath.close()
            }
        }
        bgPaint.reset()
        bgPaint.isAntiAlias = true
        if (layer.fillColor2 != 0) {
            val key = "${hw.toInt()}|${hh.toInt()}|${layer.fillColor}|${layer.fillColor2}|${layer.fillDown}"
            if (gradients.size > 64) gradients.clear()
            bgPaint.shader = gradients.getOrPut(key) {
                if (layer.fillDown) LinearGradient(0f, -hh, 0f, hh, layer.fillColor, layer.fillColor2, Shader.TileMode.CLAMP)
                else LinearGradient(-hw, 0f, hw, 0f, layer.fillColor, layer.fillColor2, Shader.TileMode.CLAMP)
            }
            bgPaint.alpha = alpha
        } else {
            bgPaint.color = layer.fillColor
            bgPaint.alpha = Color.alpha(layer.fillColor) * alpha / 255
        }
        canvas.drawPath(shapePath, bgPaint)
        bgPaint.shader = null
        if (layer.borderWidth > 0f) {
            bgPaint.style = Paint.Style.STROKE
            bgPaint.strokeWidth = layer.borderWidth * u
            bgPaint.color = layer.borderColor
            bgPaint.alpha = Color.alpha(layer.borderColor) * alpha / 255
            canvas.drawPath(shapePath, bgPaint)
        }
        bgPaint.reset()
        bgPaint.isAntiAlias = true
    }

    /** @param h tinggi frame. @param u acuan ukuran teks; sama dengan [h] kecuali di dalam grafis. */
    private fun drawContent(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, u: Float, a: Int, liveStartedAt: Long?, now: Long) {
        when (layer.type) {
            LayerType.Text -> drawText(canvas, layer, u, layer.text, a)
            LayerType.Shape -> drawShape(canvas, layer, w, h, u, a)
            LayerType.Graphic -> drawGraphic(canvas, layer, w, h, a, liveStartedAt, now)
            LayerType.Image -> drawImage(canvas, layer, w, h, a)
            LayerType.Slideshow -> drawSlideshow(canvas, layer, w, h, a, now)
            LayerType.QrCode -> drawQr(canvas, layer, w, h, a)
            LayerType.Scoreboard -> drawScoreboard(canvas, layer, u, a)
            LayerType.LowerThird -> drawLowerThird(canvas, layer, u, a)
            LayerType.Clock -> drawText(canvas, layer, u, clockText(layer, liveStartedAt, now), a)
            LayerType.LiveBadge -> drawLiveBadge(canvas, layer, u, a, now)
            LayerType.Ticker -> drawTicker(canvas, layer, w, u, a, now)
            LayerType.Video -> if (drawVideoPlaceholders) drawVideoPlaceholder(canvas, layer, w, h, a)
            LayerType.Music, LayerType.Radio, LayerType.Subtitle -> Unit
            LayerType.Chat -> drawChat(canvas, layer, w, h, a)
        }
    }

    // ---------------------------------------------------------------- Jenis layer

    private fun preparePaint(layer: OverlayLayer, h: Float, sizeFactor: Float = 1f, weight: Int = layer.fontWeight) {
        paint.reset()
        paint.isAntiAlias = true
        paint.typeface = fonts.typeface(layer.fontKey, weight)
        paint.textSize = layer.textSize * h * sizeFactor
    }

    private fun drawText(canvas: Canvas, layer: OverlayLayer, h: Float, text: String, alpha: Int) {
        preparePaint(layer, h)
        val lines = text.ifEmpty { " " }.split('\n')
        val lineH = paint.textSize * 1.2f
        val widths = lines.map { paint.measureText(it) }
        val maxW = widths.maxOrNull() ?: 0f
        val totalH = lineH * lines.size
        val pad = paint.textSize * 0.35f
        if (layer.bgEnabled) {
            bgPaint.color = layer.bgColor
            bgPaint.alpha = Color.alpha(layer.bgColor) * alpha / 255
            canvas.drawRect(-maxW / 2 - pad, -totalH / 2 - pad * 0.6f, maxW / 2 + pad, totalH / 2 + pad * 0.6f, bgPaint)
        }
        val fm = paint.fontMetrics
        lines.forEachIndexed { i, line ->
            val baseline = -totalH / 2 + lineH * i + (lineH - (fm.descent - fm.ascent)) / 2 - fm.ascent
            strokeFill(canvas, line, -widths[i] / 2, baseline, layer, alpha)
        }
    }

    private fun strokeFill(canvas: Canvas, text: String, x: Float, y: Float, layer: OverlayLayer, alpha: Int) {
        if (layer.strokeWidth > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = layer.strokeWidth * paint.textSize
            paint.color = layer.strokeColor
            paint.alpha = Color.alpha(layer.strokeColor) * alpha / 255
            canvas.drawText(text, x, y, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = layer.textColor
        paint.alpha = Color.alpha(layer.textColor) * alpha / 255
        canvas.drawText(text, x, y, paint)
    }

    private val clip = Path()

    /** Gambar isi kotak [box] dengan sudut membulat lalu bingkainya. */
    private inline fun framed(canvas: Canvas, layer: OverlayLayer, box: RectF, h: Float, alpha: Int, content: () -> Unit) {
        val radius = layer.corner.coerceIn(0f, 0.5f) * min(box.width(), box.height())
        canvas.save()
        if (radius > 0f) {
            clip.rewind()
            clip.addRoundRect(box, radius, radius, Path.Direction.CW)
            canvas.clipPath(clip)
        }
        content()
        canvas.restore()
        if (layer.borderWidth <= 0f) return
        // Tebal bingkai tidak ikut membesar saat layer diskalakan.
        val t = layer.borderWidth * h / if (layer.isBox) 1f else layer.scale.coerceAtLeast(0.01f)
        bgPaint.reset()
        bgPaint.isAntiAlias = true
        bgPaint.style = Paint.Style.STROKE
        bgPaint.strokeWidth = t
        bgPaint.color = layer.borderColor
        bgPaint.alpha = Color.alpha(layer.borderColor) * alpha / 255
        val inner = RectF(box).apply { inset(t / 2, t / 2) }
        val r = (radius - t / 2).coerceAtLeast(0f)
        canvas.drawRoundRect(inner, r, r, bgPaint)
        bgPaint.reset()
        bgPaint.isAntiAlias = true
    }

    private fun drawImage(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, alpha: Int) {
        val bmp = layer.imagePath?.let { OverlayImages.of(layer, it) } ?: return
        val targetW = w * BASE_IMAGE_WIDTH
        val targetH = targetW * bmp.height / bmp.width
        drawBitmapBox(canvas, layer, bmp, RectF(-targetW / 2, -targetH / 2, targetW / 2, targetH / 2), h, alpha)
    }

    private fun drawBitmapBox(canvas: Canvas, layer: OverlayLayer, bmp: Bitmap, box: RectF, h: Float, alpha: Int) =
        framed(canvas, layer, box, h, alpha) {
            paint.reset()
            paint.isFilterBitmap = true
            paint.alpha = alpha
            canvas.drawBitmap(bmp, null, box, paint)
        }

    private fun drawQr(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, alpha: Int) {
        if (layer.text.isBlank()) return
        val dark = layer.textColor or 0xFF000000.toInt()
        val light = layer.bgColor or 0xFF000000.toInt()
        val key = "qr|$dark|$light|${layer.text}"
        val bmp = images.get(key) ?: NetworkUtils
            .qrBitmap(layer.text, 512, dark, light, margin = 2)?.also { images.put(key, it) } ?: return
        val half = w * BASE_IMAGE_WIDTH / 2
        drawBitmapBox(canvas, layer, bmp, RectF(-half, -half, half, half), h, alpha)
    }

    /** Slideshow sedang berganti gambar (perlu digambar tiap frame). */
    private fun slideFading(layer: OverlayLayer, now: Long): Boolean =
        layer.type == LayerType.Slideshow && layer.slides.size > 1 &&
            now % (layer.slideSeconds * 1000L) > layer.slideSeconds * 1000L - SLIDE_FADE_MS - 1100L

    private fun drawSlideshow(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, alpha: Int, real: Long) {
        val slides = layer.slides
        val now = SlideClocks.time(layer.id, real)
        if (slides.isEmpty()) return
        val span = layer.slideSeconds * 1000L
        val i = ((now / span) % slides.size).toInt()
        val fade = ((now % span) - (span - SLIDE_FADE_MS)).coerceAtLeast(0L) / SLIDE_FADE_MS.toFloat()
        val box = RectF(-layer.w * w / 2, -layer.h * h / 2, layer.w * w / 2, layer.h * h / 2)
        framed(canvas, layer, box, h, alpha) {
            // Dengan chroma key, gambar lama ikut memudar; kalau tidak, ia terlihat di balik latar yang hilang.
            val next = if (slides.size > 1 && fade > 0f) OverlayImages.of(layer, slides[(i + 1) % slides.size]) else null
            OverlayImages.of(layer, slides[i])?.let { cover(canvas, it, box, if (layer.chromaKey && next != null) (alpha * (1f - fade)).toInt() else alpha) }
            next?.let { cover(canvas, it, box, (alpha * fade).toInt()) }
        }
    }

    /** Gambar memenuhi kotak; bagian yang lebih dipotong rata. */
    private fun cover(canvas: Canvas, bmp: Bitmap, box: RectF, alpha: Int) {
        val (cx, cy) = cropToFill(bmp.width.toFloat() / bmp.height, box.width() / box.height())
        val src = Rect(
            (cx * bmp.width).toInt(), (cy * bmp.height).toInt(), ((1 - cx) * bmp.width).toInt(), ((1 - cy) * bmp.height).toInt(),
        )
        paint.reset()
        paint.isFilterBitmap = true
        paint.alpha = alpha
        canvas.drawBitmap(bmp, src, box, paint)
    }

    /** Lebar nama A, skor A, skor B, nama B. */
    private fun scoreWidths(layer: OverlayLayer, h: Float): List<Float> {
        preparePaint(layer, h)
        val ts = paint.textSize
        // Kedua sisi sama lebar supaya skor selalu di tengah.
        val name = max(max(paint.measureText(layer.text), paint.measureText(layer.subText)) + ts, ts * 3f)
        val score = max(max(paint.measureText("${layer.scoreA}"), paint.measureText("${layer.scoreB}")) + ts * 0.8f, ts * 1.6f)
        return listOf(name, score, score, name)
    }

    private fun drawScoreboard(canvas: Canvas, layer: OverlayLayer, h: Float, alpha: Int) {
        val widths = scoreWidths(layer, h)
        val bh = layer.textSize * h * 1.7f
        val texts = listOf(layer.text, "${layer.scoreA}", "${layer.scoreB}", layer.subText)
        val fm = paint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2
        var x = -widths.sum() / 2
        widths.forEachIndexed { i, cw ->
            val score = i == 1 || i == 2
            if (score || layer.bgEnabled) {
                val c = if (score) layer.textColor else layer.bgColor
                bgPaint.color = c
                bgPaint.alpha = Color.alpha(c) * alpha / 255
                canvas.drawRect(x, -bh / 2, x + cw, bh / 2, bgPaint)
            }
            val tx = x + (cw - paint.measureText(texts[i])) / 2
            if (score) {
                paint.style = Paint.Style.FILL
                paint.color = layer.bgColor or 0xFF000000.toInt()
                paint.alpha = alpha
                canvas.drawText(texts[i], tx, baseline, paint)
            } else strokeFill(canvas, texts[i], tx, baseline, layer, alpha)
            x += cw
        }
        // Garis pemisah tipis di antara kedua skor.
        bgPaint.color = layer.bgColor or 0xFF000000.toInt()
        bgPaint.alpha = alpha
        canvas.drawRect(-h * 0.001f, -bh * 0.3f, h * 0.001f, bh * 0.3f, bgPaint)
    }

    private fun drawLowerThird(canvas: Canvas, layer: OverlayLayer, h: Float, alpha: Int) {
        val (bw, bh) = contentSize(layer, 0f, h)
        val left = -bw / 2
        val top = -bh / 2
        if (layer.bgEnabled) {
            bgPaint.color = layer.bgColor
            bgPaint.alpha = Color.alpha(layer.bgColor) * alpha / 255
            canvas.drawRect(left, top, bw / 2, bh / 2, bgPaint)
        }
        // Garis aksen kiri
        bgPaint.color = layer.textColor
        bgPaint.alpha = alpha
        canvas.drawRect(left, top, left + h * 0.006f, bh / 2, bgPaint)

        val pad = layer.textSize * h * 0.45f
        preparePaint(layer, h)
        val fm1 = paint.fontMetrics
        val y1 = top + pad * 0.7f - fm1.ascent
        strokeFill(canvas, layer.text, left + pad, y1, layer, alpha)
        preparePaint(layer, h, sizeFactor = 0.62f, weight = 400)
        val fm2 = paint.fontMetrics
        val y2 = y1 + fm1.descent + pad * 0.2f - fm2.ascent
        paint.style = Paint.Style.FILL
        paint.color = layer.textColor
        paint.alpha = (alpha * 0.8f).toInt()
        canvas.drawText(layer.subText, left + pad, y2, paint)
    }

    private fun drawLiveBadge(canvas: Canvas, layer: OverlayLayer, h: Float, alpha: Int, now: Long) {
        preparePaint(layer, h)
        val text = layer.text.ifBlank { "LIVE" }
        val tw = paint.measureText(text)
        val dot = paint.textSize * 0.42f
        val pad = paint.textSize * 0.4f
        val bw = tw + dot + pad * 3
        val bh = paint.textSize * 1.5f
        if (layer.bgEnabled) {
            bgPaint.color = layer.bgColor
            bgPaint.alpha = Color.alpha(layer.bgColor) * alpha / 255
            canvas.drawRect(-bw / 2, -bh / 2, bw / 2, bh / 2, bgPaint)
        }
        val blink = 0.55f + 0.45f * ((sin(now / 300.0) + 1) / 2).toFloat()
        bgPaint.color = layer.textColor
        bgPaint.alpha = (alpha * blink).toInt()
        canvas.drawCircle(-bw / 2 + pad + dot / 2, 0f, dot / 2, bgPaint)
        val fm = paint.fontMetrics
        strokeFill(canvas, text, -bw / 2 + pad * 2 + dot, -(fm.ascent + fm.descent) / 2, layer, alpha)
    }

    private fun drawTicker(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, alpha: Int, now: Long) {
        preparePaint(layer, h)
        val bandH = paint.textSize * 1.6f
        if (layer.bgEnabled) {
            bgPaint.color = layer.bgColor
            bgPaint.alpha = Color.alpha(layer.bgColor) * alpha / 255
            canvas.drawRect(-w / 2, -bandH / 2, w / 2, bandH / 2, bgPaint)
        }
        val text = layer.text.ifBlank { " " } + "     •     "
        val tw = paint.measureText(text).coerceAtLeast(1f)
        val speedPx = layer.tickerSpeed * w // piksel per detik
        // Double: dengan Float gerakannya patah-patah kalau HP sudah menyala berhari-hari.
        val offset = ((now / 1000.0 * speedPx) % tw).toFloat()
        val fm = paint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2
        canvas.save()
        canvas.clipRect(-w / 2, -bandH / 2, w / 2, bandH / 2)
        var x = -w / 2 - offset
        while (x < w / 2) {
            strokeFill(canvas, text, x, baseline, layer, alpha)
            x += tw
        }
        canvas.restore()
    }

    private fun clockText(layer: OverlayLayer, liveStartedAt: Long?, now: Long): String {
        val elapsed = layer.timerAccumMs + if (layer.timerPaused) 0L else System.currentTimeMillis() - layer.timerStartedAt
        val time = when (layer.clockMode) {
            ClockMode.Clock -> clockFormat.format(Date())
            ClockMode.Timer -> hms(if (liveStartedAt != null) now - liveStartedAt else 0L)
            ClockMode.Stopwatch -> hms(max(0L, elapsed))
            ClockMode.Countdown -> {
                val left = layer.countdownSeconds * 1000L - elapsed
                if (left <= 0L && layer.timerEndText.isNotBlank()) return layer.timerEndText
                hms(max(0L, left))
            }
        }
        // Teks layer bisa jadi template, mis. "Mulai dalam {t}".
        return if (layer.text.contains("{t}")) layer.text.replace("{t}", time) else time
    }

    // ---------------------------------------------------------------- Ukuran

    private fun contentSize(layer: OverlayLayer, w: Float, h: Float): Pair<Float, Float> {
        return when (layer.type) {
            LayerType.Text, LayerType.Clock -> {
                preparePaint(layer, h)
                val text = if (layer.type == LayerType.Clock) {
                    if (layer.text.contains("{t}")) layer.text.replace("{t}", "00:00:00") else "00:00:00"
                } else layer.text.ifEmpty { " " }
                val lines = text.split('\n')
                val pad = paint.textSize * 0.35f
                val maxW = lines.maxOf { paint.measureText(it) }
                Pair(maxW + pad * 2, paint.textSize * 1.2f * lines.size + pad * 1.2f)
            }
            LayerType.Image -> {
                val bmp = layer.imagePath?.let { OverlayImages.load(it) }
                val tw = (if (w > 0f) w else h * 16 / 9) * BASE_IMAGE_WIDTH
                Pair(tw, if (bmp != null) tw * bmp.height / bmp.width else tw)
            }
            LayerType.LowerThird -> {
                preparePaint(layer, h)
                val w1 = paint.measureText(layer.text)
                val l1 = paint.fontMetrics.let { it.descent - it.ascent }
                preparePaint(layer, h, sizeFactor = 0.62f, weight = 400)
                val w2 = paint.measureText(layer.subText)
                val l2 = paint.fontMetrics.let { it.descent - it.ascent }
                val pad = layer.textSize * h * 0.45f
                Pair(max(w1, w2) + pad * 2.2f, l1 + l2 + pad * 1.6f)
            }
            LayerType.LiveBadge -> {
                preparePaint(layer, h)
                val tw = paint.measureText(layer.text.ifBlank { "LIVE" })
                Pair(tw + paint.textSize * 1.6f, paint.textSize * 1.5f)
            }
            LayerType.Ticker -> {
                preparePaint(layer, h)
                Pair(if (w > 0f) w else h * 16 / 9, paint.textSize * 1.6f)
            }
            LayerType.QrCode -> ((if (w > 0f) w else h * 16 / 9) * BASE_IMAGE_WIDTH).let { Pair(it, it) }
            LayerType.Scoreboard -> Pair(scoreWidths(layer, h).sum(), layer.textSize * h * 1.7f)
            LayerType.Graphic -> groundOf(layer, w, h).let { Pair(layer.w * it.w, layer.h * it.h) }
            LayerType.Video, LayerType.Slideshow, LayerType.Shape -> Pair(layer.w * (if (w > 0f) w else h * 16 / 9), layer.h * h)
            LayerType.Music, LayerType.Radio, LayerType.Subtitle -> Pair(0f, 0f)
            LayerType.Chat -> {
                preparePaint(layer, h)
                val lineH = paint.textSize * 1.35f
                Pair((if (w > 0f) w else h * 16 / 9) * CHAT_WIDTH, lineH * layer.chatLines + paint.textSize * 0.8f)
            }
        }
    }

    private fun drawVideoPlaceholder(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, alpha: Int) {
        val bw = layer.w * w
        val bh = layer.h * h
        bgPaint.reset()
        bgPaint.color = 0xFF1F1F1F.toInt()
        bgPaint.alpha = alpha
        canvas.drawRect(-bw / 2, -bh / 2, bw / 2, bh / 2, bgPaint)
        if (layer.videoSource == SourceKind.ColorBar) {
            val bars = intArrayOf(0xFFBFBFBF.toInt(), 0xFFBFBF00.toInt(), 0xFF00BFBF.toInt(), 0xFF00BF00.toInt(),
                0xFFBF00BF.toInt(), 0xFFBF0000.toInt(), 0xFF0000BF.toInt())
            val step = bw / bars.size
            bars.forEachIndexed { i, c ->
                bgPaint.color = c
                bgPaint.alpha = alpha
                canvas.drawRect(-bw / 2 + i * step, -bh / 2, -bw / 2 + (i + 1) * step + 1f, bh / 2, bgPaint)
            }
            return
        }
        bgPaint.style = Paint.Style.STROKE
        bgPaint.strokeWidth = h * 0.004f
        bgPaint.color = 0xFF8A8A8A.toInt()
        canvas.drawRect(-bw / 2, -bh / 2, bw / 2, bh / 2, bgPaint)
        bgPaint.style = Paint.Style.FILL
        preparePaint(layer, h, sizeFactor = 0.5f)
        paint.color = 0xFFBDBDBD.toInt()
        paint.alpha = alpha
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(layer.name.uppercase(), 0f, paint.textSize * 0.35f, paint)
    }

    private fun drawChat(canvas: Canvas, layer: OverlayLayer, w: Float, h: Float, alpha: Int) {
        val (cw, ch) = contentSize(layer, w, h)
        val msgs = chat.state.value.messages.takeLast(layer.chatLines)
        if (msgs.isEmpty() && !drawVideoPlaceholders) return
        val left = -cw / 2
        val top = -ch / 2
        if (layer.bgEnabled) {
            bgPaint.reset()
            bgPaint.isAntiAlias = true
            bgPaint.color = layer.bgColor
            bgPaint.alpha = Color.alpha(layer.bgColor) * alpha / 255
            canvas.drawRect(left, top, left + cw, top + ch, bgPaint)
        }
        preparePaint(layer, h)
        val lineH = paint.textSize * 1.35f
        val pad = paint.textSize * 0.4f
        val maxW = cw - pad * 2
        // Pesan terbaru di bawah.
        var y = top + ch - pad - (lineH - paint.textSize) / 2 - paint.descent()
        if (msgs.isEmpty()) {
            paint.color = 0x88FFFFFF.toInt()
            canvas.drawText("Chat YouTube", left + pad, y, paint)
            return
        }
        for (m in msgs.asReversed()) {
            if (y < top + paint.textSize) break
            val name = m.author + "  "
            preparePaint(layer, h, weight = max(800, layer.fontWeight))
            paint.color = layer.strokeColor
            paint.alpha = Color.alpha(layer.strokeColor) * alpha / 255
            val nameW = paint.measureText(name).coerceAtMost(maxW * 0.45f)
            val nameFit = paint.breakText(name, true, maxW * 0.45f, null)
            canvas.drawText(name, 0, nameFit, left + pad, y, paint)
            preparePaint(layer, h)
            paint.color = layer.textColor
            paint.alpha = Color.alpha(layer.textColor) * alpha / 255
            val room = maxW - nameW
            var text = m.text
            val fit = paint.breakText(text, true, room, null)
            if (fit < text.length) text = text.take((fit - 1).coerceAtLeast(0)) + "…"
            canvas.drawText(text, left + pad + nameW, y, paint)
            y -= lineH
        }
    }

    private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)

    private fun popScale(t: Float): Float = when {
        t < 0.6f -> 0.6f + 0.55f * (t / 0.6f)          // 0.6 -> 1.15
        else -> 1.15f - 0.15f * ((t - 0.6f) / 0.4f)    // 1.15 -> 1.0
    }

    private fun hms(ms: Long): String {
        val s = (ms + 999) / 1000
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    companion object {
        const val ANIM_MS = 350L
        const val SLIDE_FADE_MS = 500L
        const val SPIN_MS = 6_000L
        const val BASE_IMAGE_WIDTH = 0.25f
        const val CHAT_WIDTH = 0.34f

        /** Overlay kecil yang tidak pernah sengaja dipotong tepi layar. */
        private val KEEP_INSIDE = setOf(
            LayerType.Text, LayerType.Clock, LayerType.LowerThird, LayerType.LiveBadge, LayerType.Scoreboard, LayerType.QrCode, LayerType.Chat, LayerType.Graphic,
        )
    }
}

/** Geser [center] supaya isi selebar 2 x [half] tidak keluar dari 0..[size]; yang lebih lebar dari frame ditaruh di tengah. */
internal fun keepInside(center: Float, half: Float, size: Float): Float =
    if (half * 2 >= size) size / 2 else center.coerceIn(half, size - half)
