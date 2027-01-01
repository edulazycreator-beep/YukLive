package com.wartamimi.opgdesigner.core

import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Kotak satu bagian di kanvas: titik tengah dan setengah ukurannya dalam piksel, diputar [rotation] derajat. */
data class Placement(val cx: Float, val cy: Float, val hw: Float, val hh: Float, val rotation: Float)

/**
 * Menggambar grafis ke Canvas Android.
 *
 * Bagian di bawah "3D & grafis" disalin apa adanya dari OverlayRenderer.kt milik OPhoneLive, supaya yang terlihat di sini
 * sama persis dengan yang tayang di siaran. Kalau penggambar di sana berubah, salin lagi ke sini.
 */
class Renderer(private val fonts: FontRegistry) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val images = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val clockFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    /**
     * Gambar [layer] di frame [width] x [height].
     * @param shown 1 = tampil penuh, 0 = belum terlihat; dipakai bersama [anim].
     * @param liveStartedAt awal siaran untuk jam "Durasi live", dalam satuan [now].
     */
    fun draw(
        canvas: Canvas, width: Float, height: Float, layer: OverlayLayer, now: Long,
        shown: Float = 1f, anim: LayerAnim = LayerAnim.None, liveStartedAt: Long? = null,
    ) {
        if (shown <= 0f) return
        val alpha = (layer.opacity * when (anim) {
            LayerAnim.Fade, LayerAnim.Slide -> shown
            LayerAnim.Pop -> shown.coerceAtMost(1f)
            LayerAnim.Flip -> (shown * 2).coerceAtMost(1f)
            LayerAnim.None -> 1f
        }).coerceIn(0f, 1f)
        val slide = if (anim == LayerAnim.Slide) -(1f - easeOut(shown)) * width * 0.15f else 0f
        val pop = if (anim == LayerAnim.Pop) popScale(shown) else 1f
        canvas.save()
        canvas.translate(layer.x * width + slide, layer.y * height)
        canvas.rotate(layer.rotation)
        canvas.scale(layer.scale * pop, layer.scale * pop)
        val turn = if (anim == LayerAnim.Flip) (1f - easeOut(shown)) * 88f else 0f
        drawSolid(canvas, layer, width, height, height, (alpha * 255).toInt(), liveStartedAt, now, turn)
        canvas.restore()
    }

    /** Tempat bagian [p] (posisi pecahan frame) di kanvas [width] x [height], tanpa kemiringan 3D. */
    fun place(p: OverlayLayer, width: Float, height: Float): Placement {
        val (cw, ch) = contentSize(p, width, height)
        var fit = 1f
        var shift = 0f
        if (p.type == LayerType.Text || p.type == LayerType.Clock) {
            val inner = cw - p.textSize * height * 0.7f
            fit = if (p.w < 1f && inner > p.w * width) p.w * width / inner else 1f
            shift = -p.align * inner * fit * p.scale / 2
        }
        return Placement(p.x * width + shift, p.y * height, cw * fit * p.scale / 2, ch * fit * p.scale / 2, p.rotation)
    }

    /** Setengah lebar tulisannya saja; itu yang digeser oleh perataan kiri dan kanan. */
    fun textHalf(p: OverlayLayer, width: Float, height: Float): Float {
        val inner = contentSize(p, width, height).first - p.textSize * height * 0.7f
        return (if (p.w < 1f && inner > p.w * width) p.w * width else inner) * p.scale / 2
    }

    /** Area (kiri, atas, kanan, bawah; pecahan frame) yang ditempati semua bagian yang tampil. */
    fun boxOf(layers: List<OverlayLayer>): FloatArray {
        val w = 1600f
        val h = 900f
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (p in layers) {
            if (!p.visible) continue
            val at = place(p, w, h)
            var hw = at.hw
            // Teks penutup hitung mundur bisa lebih lebar dari angkanya.
            if (p.type == LayerType.Clock && p.timerEndText.isNotBlank() && p.w >= 1f) hw = max(hw, place(p.copy(type = LayerType.Text, text = p.timerEndText), w, h).hw)
            val extra = p.borderWidth * h / 2 + if (p.isSolid) p.depth * h + max(at.hw, at.hh) * 0.16f else 0f
            val a = Math.toRadians(at.rotation.toDouble())
            val c = abs(cos(a)).toFloat()
            val s = abs(sin(a)).toFloat()
            val rw = hw * c + at.hh * s + extra
            val rh = hw * s + at.hh * c + extra
            l = min(l, at.cx - rw)
            r = max(r, at.cx + rw)
            t = min(t, at.cy - rh)
            b = max(b, at.cy + rh)
        }
        return if (l > r) floatArrayOf(0f, 0f, 1f, 1f) else tidyBox(l / w, t / h, r / w, b / h)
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
            LayerType.QrCode -> drawQr(canvas, layer, w, h, a)
            LayerType.LowerThird -> drawLowerThird(canvas, layer, u, a)
            LayerType.Clock -> drawText(canvas, layer, u, clockText(layer, liveStartedAt, now), a)
            LayerType.LiveBadge -> drawLiveBadge(canvas, layer, u, a, now)
            LayerType.Ticker -> drawTicker(canvas, layer, w, u, a, now)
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
        val bmp = layer.imagePath?.let { Images.of(layer, it) } ?: return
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
        val bmp = images.get(key) ?: QrCode
            .bitmap(layer.text, 512, dark, light, margin = 2)?.also { images.put(key, it) } ?: return
        val half = w * BASE_IMAGE_WIDTH / 2
        drawBitmapBox(canvas, layer, bmp, RectF(-half, -half, half, half), h, alpha)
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
                val bmp = layer.imagePath?.let { Images.load(it) }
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
            LayerType.Graphic -> groundOf(layer, w, h).let { Pair(layer.w * it.w, layer.h * it.h) }
            LayerType.Shape -> Pair(layer.w * (if (w > 0f) w else h * 16 / 9), layer.h * h)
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
        const val SPIN_MS = 6_000L
        const val BASE_IMAGE_WIDTH = 0.25f
    }
}
