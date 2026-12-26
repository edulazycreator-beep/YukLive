package com.yuklive.app.overlay

/** Kotak satu kamera di template split, pecahan frame (0,0 = kiri atas). */
data class SplitBox(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * Template split layar: 1 sampai 9 kamera. Susunan ditulis untuk layar mendatar; untuk stream
 * tegak baris dan kolom ditukar supaya kotaknya tidak terlalu sempit.
 */
enum class SplitLayout(val count: Int) {
    Full(1), SideBySide(2), Interview(2), PictureInPicture(2),
    BigAndTwo(3), Columns(3), Grid4(4), BigAndThree(4), TwoOverThree(5), Grid6(6), BigAndFive(6), Grid8(8), Grid9(9);

    /** @param ratio lebar / tinggi frame stream. */
    fun boxes(ratio: Float): List<SplitBox> {
        val portrait = ratio < 1f
        val long = if (portrait) 1f / ratio else ratio
        val list = when (this) {
            Full -> return listOf(SplitBox(0f, 0f, 1f, 1f))
            SideBySide -> grid(2, 1)
            Interview -> {
                // Dua kotak 16:9 utuh di tengah, tanpa memotong gambar.
                val w = 0.485f
                if (portrait) {
                    val h = (ratio / (16f / 9f)).coerceAtMost(0.485f)
                    return listOf(SplitBox(0f, 0.49f - h, 1f, h), SplitBox(0f, 0.51f, 1f, h))
                }
                val h = w * ratio / (16f / 9f)
                return listOf(SplitBox(0.01f, (1 - h) / 2, w, h), SplitBox(0.505f, (1 - h) / 2, w, h))
            }
            PictureInPicture -> {
                val w = if (portrait) 0.42f else 0.28f
                val h = w * ratio / (16f / 9f)
                val mx = 0.03f
                val my = mx * ratio
                return listOf(SplitBox(0f, 0f, 1f, 1f), SplitBox(1 - mx - w, 1 - my - h, w, h))
            }
            BigAndTwo -> listOf(SplitBox(0f, 0f, 2 / 3f, 1f), SplitBox(2 / 3f, 0f, 1 / 3f, 0.5f), SplitBox(2 / 3f, 0.5f, 1 / 3f, 0.5f))
            Columns -> grid(3, 1)
            Grid4 -> grid(2, 2)
            BigAndThree -> listOf(SplitBox(0f, 0f, 0.75f, 1f)) + List(3) { SplitBox(0.75f, it / 3f, 0.25f, 1 / 3f) }
            TwoOverThree -> List(2) { SplitBox(it / 2f, 0f, 0.5f, 0.5f) } + List(3) { SplitBox(it / 3f, 0.5f, 1 / 3f, 0.5f) }
            Grid6 -> grid(3, 2)
            BigAndFive -> listOf(SplitBox(0f, 0f, 2 / 3f, 2 / 3f), SplitBox(2 / 3f, 0f, 1 / 3f, 1 / 3f), SplitBox(2 / 3f, 1 / 3f, 1 / 3f, 1 / 3f)) +
                List(3) { SplitBox(it / 3f, 2 / 3f, 1 / 3f, 1 / 3f) }
            Grid8 -> grid(4, 2)
            Grid9 -> grid(3, 3)
        }
        // Celah tipis yang sama lebar di arah mendatar dan tegak.
        val gx = GAP / long
        return list.map { b ->
            val l = if (b.x < EPS) 0f else gx / 2
            val r = if (b.x + b.w > 1 - EPS) 0f else gx / 2
            val t = if (b.y < EPS) 0f else GAP / 2
            val d = if (b.y + b.h > 1 - EPS) 0f else GAP / 2
            val s = SplitBox(b.x + l, b.y + t, b.w - l - r, b.h - t - d)
            if (portrait) SplitBox(s.y, s.x, s.h, s.w) else s
        }
    }

    private fun grid(cols: Int, rows: Int) =
        List(cols * rows) { SplitBox((it % cols) / cols.toFloat(), (it / cols) / rows.toFloat(), 1f / cols, 1f / rows) }

    private companion object {
        const val GAP = 0.012f
        const val EPS = 0.001f
    }
}

/**
 * Potongan tepi supaya gambar berasio [source] memenuhi kotak berasio [box] tanpa gepeng.
 * @return potongan tiap sisi (kiri/kanan, atas/bawah).
 */
fun cropToFill(source: Float, box: Float): Pair<Float, Float> = when {
    source > box * 1.01f -> ((1 - box / source) / 2).coerceAtMost(0.45f) to 0f
    source < box * 0.99f -> 0f to ((1 - source / box) / 2).coerceAtMost(0.45f)
    else -> 0f to 0f
}

/** Bagian gambar yang terlihat: perbesaran dan titik tengahnya (pecahan gambar asli). */
data class ImageZoom(val zoom: Float, val centerX: Float, val centerY: Float) {
    companion object {
        const val MAX = 4f
        /** Bagian terkecil yang boleh tersisa di tiap arah. */
        private const val MIN_VISIBLE = 0.1f

        /** Baca perbesaran dari potongan tepi sebuah kotak video. */
        fun of(l: OverlayLayer, source: Float, box: Float): ImageZoom {
            val (cx, _) = cropToFill(source, box)
            val visW = (1 - l.cropL - l.cropR).coerceAtLeast(MIN_VISIBLE)
            val visH = (1 - l.cropT - l.cropB).coerceAtLeast(MIN_VISIBLE)
            return ImageZoom(((1 - 2 * cx) / visW).coerceIn(1f, MAX), l.cropL + visW / 2, l.cropT + visH / 2)
        }
    }

    /** Terapkan ke [l]: gambar tetap memenuhi kotaknya tanpa gepeng. */
    fun applyTo(l: OverlayLayer, source: Float, box: Float): OverlayLayer {
        val (cx, cy) = cropToFill(source, box)
        val baseW = 1 - 2 * cx
        val baseH = 1 - 2 * cy
        val z = zoom.coerceIn(1f, MAX).coerceAtMost(minOf(baseW, baseH) / MIN_VISIBLE)
        val w = baseW / z
        val h = baseH / z
        val x = centerX.coerceIn(w / 2, 1 - w / 2)
        val y = centerY.coerceIn(h / 2, 1 - h / 2)
        fun edge(v: Float) = v.coerceIn(0f, 1f)
        return l.copy(cropL = edge(x - w / 2), cropR = edge(1 - x - w / 2), cropT = edge(y - h / 2), cropB = edge(1 - y - h / 2))
    }
}
