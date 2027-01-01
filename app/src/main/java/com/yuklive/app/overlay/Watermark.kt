package com.yuklive.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.yuklive.app.R
import com.yuklive.app.core.settings.Corner
import kotlin.math.ceil
import kotlin.math.min

/**
 * Watermark kecil di paket Gratis: logo dan nama aplikasi di satu sudut. Siaran, rekaman, dan panggung di layar HP
 * memakai gambar yang sama, jadi yang terlihat di Studio persis yang terlihat penonton.
 */
class Watermark(context: Context, val corner: Corner) {
    private val font = runCatching {
        Typeface.Builder(context.assets, "fonts/HostGrotesk-Variable.ttf").setFontVariationSettings("'wght' 700").build()
    }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val logo: Drawable? = context.getDrawable(R.drawable.ic_logo)?.mutate()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font
        color = 0xE6FFFFFF.toInt()
    }
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x61000000 }

    /** Tempatnya di gambar berukuran [w] x [h]; ukurannya mengikuti sisi terpendek, jadi sama besar di layar tegak. */
    fun place(w: Float, h: Float): RectF {
        val u = min(w, h)
        text.textSize = u * TEXT
        val width = u * (PAD + LOGO + GAP + PAD * 1.4f) + text.measureText(NAME)
        val left = if (corner.right) w - u * MARGIN - width else u * MARGIN
        val top = if (corner.bottom) h - u * (MARGIN + HEIGHT) else u * MARGIN
        return RectF(left, top, left + width, top + u * HEIGHT)
    }

    fun draw(canvas: Canvas, at: RectF) {
        // Semua ukuran diturunkan dari tinggi kotaknya.
        val u = at.height() / HEIGHT
        canvas.drawRoundRect(at, at.height() / 2, at.height() / 2, back)
        val size = u * LOGO
        val x = at.left + u * PAD
        val y = at.centerY() - size / 2
        logo?.run {
            setBounds(x.toInt(), y.toInt(), (x + size).toInt(), (y + size).toInt())
            alpha = 235
            draw(canvas)
        }
        text.textSize = u * TEXT
        val m = text.fontMetrics
        canvas.drawText(NAME, x + size + u * GAP, at.centerY() - (m.ascent + m.descent) / 2, text)
    }

    /** Untuk GPU: hanya kotak watermark-nya, bukan seluruh gambar. */
    fun bitmap(at: RectF): Bitmap {
        val b = Bitmap.createBitmap(ceil(at.width()).toInt().coerceAtLeast(1), ceil(at.height()).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(b), RectF(0f, 0f, at.width(), at.height()))
        return b
    }

    private companion object {
        const val NAME = "OPhoneLive"

        // Pecahan sisi terpendek gambar.
        const val MARGIN = 0.032f
        const val HEIGHT = 0.062f
        const val LOGO = 0.042f
        const val TEXT = 0.033f
        const val GAP = 0.008f
        const val PAD = 0.012f
    }
}
