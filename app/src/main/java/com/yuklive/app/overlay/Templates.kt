package com.yuklive.app.overlay

import com.yuklive.app.R

enum class TemplateKind(val label: Int) {
    Title(R.string.tpl_kind_title), Name(R.string.tpl_kind_name), Info(R.string.tpl_kind_info), Screen(R.string.tpl_kind_screen), Solid(R.string.tpl_kind_3d),
    Wedding(R.string.tpl_kind_wedding), Islamic(R.string.tpl_kind_islamic), Church(R.string.tpl_kind_church),
}

/** Template siap pakai. Gambar kecilnya di menu dibuat dari isinya sendiri, jadi selalu sama dengan hasilnya. */
class Template(
    val id: String, val kind: TemplateKind, private val name: Words,
    /** Latar bergerak di assets/bumper (tanpa .mp4) yang dipasang di bawah grafisnya. */
    val bumper: String? = null,
    private val make: ((Words) -> String) -> List<OverlayLayer>,
) {
    /** Satu teks dalam dua bahasa. */
    class Words(val id: String, val en: String)

    fun name(indonesian: Boolean): String = if (indonesian) name.id else name.en

    fun build(indonesian: Boolean): List<OverlayLayer> {
        val title = name(indonesian)
        val layers = make { if (indonesian) it.id else it.en }
        return layers.map { l -> if (l.name.isEmpty()) l.copy(name = title) else l }.map { it.fresh() }
    }
}

object Templates {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val DARK = 0xFF14080E.toInt()
    private const val INK = 0xFF0E1420.toInt()
    private const val GREEN = 0xFF519D48.toInt()
    private const val LIME = 0xFF9BD192.toInt()
    private const val RED = 0xFFE0322B.toInt()
    private const val WINE = 0xFF8E1420.toInt()
    private const val YELLOW = 0xFFFFC21A.toInt()
    private const val ORANGE = 0xFFFF7A1A.toInt()
    private const val BLUE = 0xFF1466E0.toInt()
    private const val NAVY = 0xFF0B2A66.toInt()
    private const val CYAN = 0xFF12B5C9.toInt()
    private const val PURPLE = 0xFF6A2BD9.toInt()
    private const val PINK = 0xFFE8368F.toInt()
    private const val GOLD = 0xFFE0A526.toInt()
    private const val GREY = 0xFFB9BDC7.toInt()

    private fun w(id: String, en: String) = Template.Words(id, en)
    private fun clear(c: Int, percent: Int) = (c and 0x00FFFFFF) or ((percent * 255 / 100) shl 24)

    private fun box(
        x: Float, y: Float, w: Float, h: Float, color: Int, to: Int = 0, down: Boolean = false, kind: ShapeKind = ShapeKind.Box, corner: Float = 0f,
        border: Float = 0f, borderColor: Int = WHITE, depth: Float = 0f, side: Int = DARK, tiltX: Float = 0f, tiltY: Float = 0f, motion: LayerMotion = LayerMotion.None,
    ) = OverlayLayer(
        type = LayerType.Shape, name = "", x = x, y = y, w = w, h = h, fillColor = color, fillColor2 = to, fillDown = down, shape = kind, corner = corner,
        borderWidth = border, borderColor = borderColor, depth = depth, depthColor = side, tiltX = tiltX, tiltY = tiltY, motion = motion,
    )

    private fun text(
        text: String, x: Float, y: Float, size: Float, color: Int = WHITE, weight: Int = 800, width: Float = 1f, align: Int = 0, font: String = FontRegistry.KEY_HOST,
        depth: Float = 0f, side: Int = DARK, tiltX: Float = 0f, tiltY: Float = 0f, motion: LayerMotion = LayerMotion.None, stroke: Float = 0f, rotation: Float = 0f,
    ) = OverlayLayer(
        type = LayerType.Text, name = "", text = text, x = x, y = y, textSize = size, textColor = color, fontWeight = weight, w = width, align = align, fontKey = font,
        depth = depth, depthColor = side, tiltX = tiltX, tiltY = tiltY, motion = motion, strokeWidth = stroke, strokeColor = side, rotation = rotation,
    )

    private fun countdown(x: Float, y: Float, size: Float, end: String, color: Int = WHITE, font: String = FontRegistry.KEY_BEBAS, depth: Float = 0f, side: Int = DARK, tiltX: Float = 0f, tiltY: Float = 0f) = OverlayLayer(
        type = LayerType.Clock, name = "", clockMode = ClockMode.Countdown, countdownSeconds = 300, timerEndText = end, x = x, y = y, textSize = size, textColor = color,
        fontKey = font, depth = depth, depthColor = side, tiltX = tiltX, tiltY = tiltY,
    )

    private fun graphic(
        x: Float, y: Float, w: Float, h: Float, vararg parts: OverlayLayer, anim: LayerAnim = LayerAnim.Fade, tiltX: Float = 0f, tiltY: Float = 0f,
        motion: LayerMotion = LayerMotion.None,
    ) = listOf(
        OverlayLayer(
            type = LayerType.Graphic, name = "", x = x, y = y, w = w, h = h, parts = parts.toList(), animIn = anim, animOut = anim, tiltX = tiltX, tiltY = tiltY, motion = motion,
        ),
    )

    private val T = TemplateKind.Title
    private val N = TemplateKind.Name
    private val I = TemplateKind.Info
    private val S = TemplateKind.Screen
    private val D = TemplateKind.Solid
    private val P = TemplateKind.Wedding
    private val M = TemplateKind.Islamic
    private val G = TemplateKind.Church

    private const val FOIL = 0xFFF3D796.toInt()
    private const val CREAM = 0xFFFFF4DC.toInt()
    private const val ROSE = 0xFF8A3A48.toInt()
    private const val MAUVE = 0xFF7A5A5C.toInt()
    private const val PINE = 0xFF0B4A3F.toInt()
    private const val BRONZE = 0xFF8A6320.toInt()
    private const val SKY = 0xFFD5E0FF.toInt()
    private const val VIBES = FontRegistry.KEY_VIBES
    private const val SERIF = FontRegistry.KEY_PLAYFAIR
    private const val CAPS = FontRegistry.KEY_CINZEL

    /** Grafis selebar layar di atas latar bergerak. */
    private fun cover(vararg parts: OverlayLayer) = graphic(0.5f, 0.5f, 1f, 1f, *parts)

    val All: List<Template> = listOf(
        // ---------------------------------------------------------------- Judul
        Template("title_bar", T, w("Judul acara", "Event title")) { t ->
            graphic(0.5f, 0.13f, 0.62f, 0.15f, box(0.5f, 0.5f, 0.62f, 0.15f, clear(DARK, 92)), box(0.5f, 0.57f, 0.62f, 0.012f, GREEN), text(t(w("Judul Acara", "Event Title")), 0.5f, 0.492f, 0.085f, width = 0.56f), anim = LayerAnim.Slide)
        },
        Template("title_two", T, w("Judul dua baris", "Two-line title")) { t ->
            graphic(
                0.5f, 0.17f, 0.66f, 0.22f, box(0.5f, 0.47f, 0.66f, 0.14f, WHITE), box(0.5f, 0.575f, 0.5f, 0.07f, GREEN),
                text(t(w("Kajian Malam Jumat", "Friday Night Talk")), 0.5f, 0.47f, 0.078f, DARK, width = 0.6f), text(t(w("Bersama narasumber pilihan", "With special guests")), 0.5f, 0.575f, 0.038f, width = 0.46f, weight = 600),
            )
        },
        Template("title_slant", T, w("Judul miring", "Slanted title")) { t ->
            graphic(
                0.5f, 0.14f, 0.7f, 0.16f, box(0.505f, 0.515f, 0.68f, 0.13f, DARK, kind = ShapeKind.Slant), box(0.5f, 0.495f, 0.66f, 0.13f, ORANGE, RED, kind = ShapeKind.Slant),
                text(t(w("Babak Final", "Final Round")), 0.5f, 0.495f, 0.1f, font = FontRegistry.KEY_ANTON, width = 0.56f), anim = LayerAnim.Slide,
            )
        },
        Template("title_glow", T, w("Judul gradasi", "Gradient title")) { t ->
            graphic(
                0.5f, 0.14f, 0.6f, 0.15f, box(0.5f, 0.5f, 0.6f, 0.14f, PURPLE, PINK, corner = 0.5f),
                text(t(w("Ngobrol Santai", "Casual Talk")), 0.5f, 0.498f, 0.076f, font = FontRegistry.KEY_POPPINS, weight = 700, width = 0.5f), anim = LayerAnim.Pop,
            )
        },
        Template("title_line", T, w("Judul garis", "Lined title")) { t ->
            graphic(
                0.5f, 0.15f, 0.56f, 0.18f, box(0.5f, 0.42f, 0.56f, 0.005f, WHITE), box(0.5f, 0.58f, 0.56f, 0.005f, WHITE),
                text(t(w("PERNIKAHAN", "THE WEDDING")), 0.5f, 0.478f, 0.088f, font = FontRegistry.KEY_BEBAS, width = 0.54f, side = clear(DARK, 60), stroke = 0.05f),
                text(t(w("1 Januari 2027", "1 January 2027")), 0.5f, 0.55f, 0.034f, weight = 600, width = 0.5f, side = clear(DARK, 60), stroke = 0.08f),
            )
        },
        Template("title_topic", T, w("Topik pembahasan", "Topic")) { t ->
            graphic(
                0.24f, 0.11f, 0.42f, 0.11f, box(0.5f, 0.5f, 0.42f, 0.1f, clear(INK, 92), corner = 0.3f), box(0.36f, 0.5f, 0.12f, 0.066f, GREEN, corner = 0.4f),
                text(t(w("TOPIK", "TOPIC")), 0.36f, 0.499f, 0.034f, width = 0.1f), text(t(w("Tips jualan online", "Selling online")), 0.435f, 0.499f, 0.042f, width = 0.26f, align = -1, weight = 600), anim = LayerAnim.Slide,
            )
        },

        // ---------------------------------------------------------------- Nama
        Template("name_clean", N, w("Nama & jabatan", "Name & role")) { t ->
            graphic(
                0.27f, 0.82f, 0.44f, 0.17f, box(0.5f, 0.5f, 0.44f, 0.16f, clear(DARK, 90)), box(0.283f, 0.5f, 0.007f, 0.16f, GREEN),
                text(t(w("Nama Pembicara", "Speaker Name")), 0.305f, 0.47f, 0.058f, width = 0.39f, align = -1), text(t(w("Jabatan", "Role")), 0.305f, 0.54f, 0.034f, GREY, 500, 0.39f, -1), anim = LayerAnim.Slide,
            )
        },
        Template("name_slant", N, w("Nama miring", "Slanted name")) { t ->
            graphic(
                0.29f, 0.82f, 0.5f, 0.17f, box(0.505f, 0.465f, 0.46f, 0.1f, WHITE, kind = ShapeKind.Slant), box(0.45f, 0.555f, 0.36f, 0.06f, BLUE, NAVY, kind = ShapeKind.Slant),
                text(t(w("Nama Pembicara", "Speaker Name")), 0.325f, 0.465f, 0.06f, INK, width = 0.37f, align = -1), text(t(w("Jabatan", "Role")), 0.31f, 0.554f, 0.034f, width = 0.28f, align = -1, weight = 600), anim = LayerAnim.Slide,
            )
        },
        Template("name_pill", N, w("Nama kapsul", "Name pill")) { t ->
            graphic(
                0.26f, 0.85f, 0.42f, 0.12f, box(0.5f, 0.5f, 0.42f, 0.11f, WHITE, corner = 0.5f), box(0.324f, 0.5f, 0.05f, 0.089f, GREEN, kind = ShapeKind.Oval),
                text("★", 0.324f, 0.497f, 0.045f), text(t(w("Nama Pembicara", "Speaker Name")), 0.364f, 0.48f, 0.042f, DARK, width = 0.31f, align = -1),
                text(t(w("Jabatan", "Role")), 0.364f, 0.527f, 0.026f, 0xFF5B5660.toInt(), 600, 0.31f, -1), anim = LayerAnim.Pop,
            )
        },
        Template("name_line", N, w("Nama garis bawah", "Underlined name")) { t ->
            graphic(
                0.26f, 0.83f, 0.42f, 0.15f, text(t(w("Nama Pembicara", "Speaker Name")), 0.295f, 0.465f, 0.064f, width = 0.4f, align = -1, side = DARK, stroke = 0.08f),
                box(0.5f, 0.512f, 0.41f, 0.007f, YELLOW), text(t(w("Jabatan", "Role")), 0.295f, 0.545f, 0.036f, YELLOW, 700, 0.4f, -1, side = DARK, stroke = 0.1f),
            )
        },
        Template("name_card", N, w("Nama kartu", "Name card")) { t ->
            graphic(
                0.25f, 0.8f, 0.38f, 0.2f, box(0.5f, 0.5f, 0.38f, 0.19f, CYAN, BLUE, down = true, corner = 0.16f), text(t(w("Nama Pembicara", "Speaker Name")), 0.5f, 0.475f, 0.054f, width = 0.33f, font = FontRegistry.KEY_POPPINS, weight = 700),
                text(t(w("Jabatan", "Role")), 0.5f, 0.55f, 0.034f, width = 0.33f, weight = 500, font = FontRegistry.KEY_POPPINS), anim = LayerAnim.Pop,
            )
        },
        Template("name_two", N, w("Dua narasumber", "Two speakers")) { t ->
            graphic(
                0.5f, 0.88f, 0.9f, 0.12f, box(0.27f, 0.5f, 0.42f, 0.11f, clear(DARK, 92)), box(0.73f, 0.5f, 0.42f, 0.11f, clear(DARK, 92)), box(0.27f, 0.557f, 0.42f, 0.008f, GREEN), box(0.73f, 0.557f, 0.42f, 0.008f, ORANGE),
                text(t(w("Narasumber A", "Speaker A")), 0.27f, 0.48f, 0.046f, width = 0.38f), text(t(w("Jabatan A", "Role A")), 0.27f, 0.528f, 0.027f, GREY, 500, 0.38f),
                text(t(w("Narasumber B", "Speaker B")), 0.73f, 0.48f, 0.046f, width = 0.38f), text(t(w("Jabatan B", "Role B")), 0.73f, 0.528f, 0.027f, GREY, 500, 0.38f),
            )
        },

        // ---------------------------------------------------------------- Info
        Template("promo", I, w("Running text promo", "Promo ticker")) { t ->
            listOf(
                LayerDefaults.create(LayerType.Ticker, "").copy(
                    text = t(w("PROMO HARI INI • Diskon spesial selama live • Klik link di deskripsi", "TODAY'S PROMO • Special discount while live • Tap the link in the description")), bgColor = clear(RED, 92),
                ),
            )
        },
        Template("news", I, w("Berita terkini", "Breaking news")) { t ->
            graphic(
                0.5f, 0.9f, 1f, 0.17f, box(0.5f, 0.475f, 1f, 0.1f, WHITE), box(0.11f, 0.475f, 0.22f, 0.1f, RED, WINE), text(t(w("TERKINI", "BREAKING")), 0.11f, 0.475f, 0.056f, font = FontRegistry.KEY_ANTON, width = 0.18f),
                text(t(w("Tulis judul beritanya di sini", "Write the headline here")), 0.24f, 0.473f, 0.05f, INK, width = 0.72f, align = -1),
                OverlayLayer(type = LayerType.Ticker, name = "", text = t(w("Isi berita berjalan di sini • Ganti dengan teksmu sendiri", "Scrolling news goes here • Replace it with your own text")), y = 0.556f, textSize = 0.036f, bgEnabled = true, bgColor = INK, fontWeight = 600),
                anim = LayerAnim.Slide,
            )
        },
        Template("live_clock", I, w("Badge LIVE + jam", "LIVE badge + clock")) { _ ->
            graphic(
                0.12f, 0.08f, 0.2f, 0.08f, box(0.455f, 0.5f, 0.11f, 0.072f, RED, corner = 0.2f), box(0.555f, 0.5f, 0.09f, 0.072f, clear(DARK, 85), corner = 0.2f),
                OverlayLayer(type = LayerType.LiveBadge, name = "", text = "LIVE", x = 0.455f, y = 0.5f, textSize = 0.04f, fontWeight = 800),
                OverlayLayer(type = LayerType.Clock, name = "", x = 0.555f, y = 0.5f, textSize = 0.03f, w = 0.075f), anim = LayerAnim.Pop,
            )
        },
        Template("quote", I, w("Kutipan", "Quote")) { t ->
            graphic(
                0.5f, 0.72f, 0.7f, 0.3f, box(0.5f, 0.5f, 0.7f, 0.29f, clear(DARK, 88), corner = 0.1f), text("“", 0.19f, 0.47f, 0.16f, GREEN, font = FontRegistry.KEY_POPPINS),
                text(t(w("Tulis kutipan atau ayat di sini,\nsampai dua baris.", "Write a quote or verse here,\nup to two lines.")), 0.52f, 0.47f, 0.05f, weight = 600, width = 0.58f), text(t(w("Sumber kutipan", "Source")), 0.52f, 0.59f, 0.034f, LIME, 600, 0.5f),
            )
        },
        Template("follow", I, w("Ajakan ikuti", "Follow us")) { t ->
            graphic(
                0.8f, 0.86f, 0.34f, 0.12f, box(0.5f, 0.5f, 0.34f, 0.1f, WHITE, corner = 0.5f), box(0.59f, 0.5f, 0.14f, 0.078f, RED, corner = 0.5f),
                text(t(w("Suka live ini?", "Enjoying this?")), 0.35f, 0.499f, 0.034f, DARK, 700, 0.15f, -1), text(t(w("IKUTI", "FOLLOW")), 0.59f, 0.499f, 0.036f, width = 0.11f), anim = LayerAnim.Pop, motion = LayerMotion.Pulse,
            )
        },
        Template("social", I, w("Akun media sosial", "Social account")) { t ->
            graphic(
                0.2f, 0.88f, 0.32f, 0.09f, box(0.5f, 0.5f, 0.32f, 0.085f, PINK, ORANGE, corner = 0.5f), box(0.37f, 0.5f, 0.04f, 0.066f, WHITE, kind = ShapeKind.Oval), text("@", 0.37f, 0.497f, 0.042f, PINK),
                text(t(w("akun.kamu", "your.account")), 0.4f, 0.499f, 0.04f, weight = 700, width = 0.23f, align = -1), anim = LayerAnim.Slide,
            )
        },
        Template("contact", I, w("Pesan sekarang", "Order now")) { t ->
            graphic(
                0.5f, 0.9f, 0.56f, 0.11f, box(0.5f, 0.5f, 0.56f, 0.1f, DARK), box(0.33f, 0.5f, 0.22f, 0.1f, GREEN, kind = ShapeKind.Slant), text(t(w("PESAN SEKARANG", "ORDER NOW")), 0.325f, 0.499f, 0.034f, width = 0.17f),
                text("0812-3456-7890", 0.605f, 0.498f, 0.056f, width = 0.3f, font = FontRegistry.KEY_MONTSERRAT), anim = LayerAnim.Slide,
            )
        },
        Template("price", I, w("Harga produk", "Product price")) { t ->
            graphic(
                0.83f, 0.3f, 0.28f, 0.3f, box(0.5f, 0.5f, 0.28f, 0.29f, WHITE, corner = 0.08f), box(0.5f, 0.395f, 0.28f, 0.08f, ORANGE, RED, corner = 0.28f), text(t(w("PROMO LIVE", "LIVE DEAL")), 0.5f, 0.394f, 0.04f, width = 0.24f),
                text(t(w("Nama Produk", "Product Name")), 0.5f, 0.475f, 0.04f, DARK, 700, 0.25f), text("Rp150.000", 0.5f, 0.53f, 0.032f, 0xFF8A8590.toInt(), 500, 0.22f), box(0.5f, 0.531f, 0.1f, 0.003f, RED),
                text("Rp99.000", 0.5f, 0.592f, 0.066f, RED, width = 0.25f), anim = LayerAnim.Pop,
            )
        },
        Template("schedule", I, w("Jadwal acara", "Schedule")) { t ->
            graphic(
                0.77f, 0.42f, 0.38f, 0.5f, box(0.5f, 0.5f, 0.38f, 0.49f, clear(DARK, 90), corner = 0.05f), box(0.5f, 0.3f, 0.38f, 0.09f, GREEN, corner = 0.2f), text(t(w("SUSUNAN ACARA", "SCHEDULE")), 0.5f, 0.299f, 0.042f, width = 0.33f),
                text("19.00", 0.335f, 0.42f, 0.04f, LIME, 800, 0.1f, -1), text(t(w("Pembukaan", "Opening")), 0.425f, 0.42f, 0.04f, WHITE, 600, 0.24f, -1),
                text("19.30", 0.335f, 0.51f, 0.04f, LIME, 800, 0.1f, -1), text(t(w("Materi utama", "Main session")), 0.425f, 0.51f, 0.04f, WHITE, 600, 0.24f, -1),
                text("20.30", 0.335f, 0.6f, 0.04f, LIME, 800, 0.1f, -1), text(t(w("Tanya jawab", "Q & A")), 0.425f, 0.6f, 0.04f, WHITE, 600, 0.24f, -1),
                text("21.00", 0.335f, 0.69f, 0.04f, LIME, 800, 0.1f, -1), text(t(w("Penutup", "Closing")), 0.425f, 0.69f, 0.04f, WHITE, 600, 0.24f, -1),
            )
        },
        Template("frame", I, w("Bingkai kamera", "Camera frame")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 0.965f, 0.938f, 0x01000000, border = 0.012f, borderColor = GREEN), box(0.5f, 0.945f, 0.34f, 0.085f, GREEN, kind = ShapeKind.Slant),
                text(t(w("NAMA ACARA", "SHOW NAME")), 0.5f, 0.944f, 0.044f, width = 0.27f),
            )
        },

        // ---------------------------------------------------------------- Layar penuh
        Template("starting", S, w("Mulai sebentar lagi", "Starting soon")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, DARK, 0xFF1E3A1B.toInt(), down = true), box(0.5f, 0.56f, 0.1f, 0.008f, GREEN), text(t(w("Mulai sebentar lagi", "Starting soon")), 0.5f, 0.42f, 0.1f, width = 0.86f),
                countdown(0.5f, 0.7f, 0.19f, t(w("Segera dimulai!", "Any moment now!")), LIME), text(t(w("Siapkan camilanmu dan ajak temanmu", "Grab a snack and invite a friend")), 0.5f, 0.87f, 0.036f, GREY, 500, 0.8f),
            )
        },
        Template("brb", S, w("Segera kembali", "Be right back")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, NAVY, PURPLE), box(0.3f, 0.5f, 0.5f, 1f, clear(WHITE, 7), kind = ShapeKind.Slant), box(0.62f, 0.5f, 0.24f, 1f, clear(WHITE, 7), kind = ShapeKind.Slant),
                text(t(w("SEGERA KEMBALI", "BE RIGHT BACK")), 0.5f, 0.47f, 0.17f, font = FontRegistry.KEY_ANTON, width = 0.86f), text(t(w("Jangan ke mana-mana, ya", "Don't go anywhere")), 0.5f, 0.63f, 0.045f, weight = 500, width = 0.8f),
            )
        },
        Template("thanks", S, w("Terima kasih", "Thank you")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, WHITE), box(0.5f, 0.06f, 1f, 0.12f, GREEN), box(0.5f, 0.94f, 1f, 0.12f, GREEN), text(t(w("Terima kasih", "Thank you")), 0.5f, 0.44f, 0.15f, DARK, width = 0.86f),
                text(t(w("sudah menonton siaran kami", "for watching our stream")), 0.5f, 0.59f, 0.05f, 0xFF5B5660.toInt(), 600, 0.8f), text(t(w("@akun.kamu", "@your.account")), 0.5f, 0.71f, 0.044f, GREEN, 700, 0.6f),
            )
        },
        Template("break", S, w("Istirahat", "Break time")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, ORANGE, PINK), box(0.5f, 0.5f, 0.56f, 0.6f, clear(WHITE, 94), corner = 0.08f), text(t(w("ISTIRAHAT", "BREAK TIME")), 0.5f, 0.35f, 0.08f, DARK, width = 0.5f, font = FontRegistry.KEY_POPPINS),
                countdown(0.5f, 0.53f, 0.2f, t(w("Kita mulai!", "We're back!")), PINK), text(t(w("Kembali setelah hitung mundur", "Back after the countdown")), 0.5f, 0.7f, 0.034f, 0xFF5B5660.toInt(), 600, 0.48f),
            )
        },
        Template("next", S, w("Live berikutnya", "Next stream")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, INK), box(0.25f, 0.5f, 0.5f, 1f, GREEN), text(t(w("LIVE\nBERIKUTNYA", "NEXT\nSTREAM")), 0.25f, 0.49f, 0.13f, font = FontRegistry.KEY_ANTON, width = 0.42f),
                text(t(w("Sabtu", "Saturday")), 0.56f, 0.38f, 0.085f, width = 0.38f, align = -1), text(t(w("20.00 WIB", "8:00 PM")), 0.56f, 0.5f, 0.085f, LIME, width = 0.38f, align = -1), text(t(w("Tema: tulis di sini", "Topic: write it here")), 0.56f, 0.62f, 0.042f, GREY, 500, 0.38f, -1),
            )
        },
        Template("offline", S, w("Sedang offline", "Offline")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, 0xFF1B1D24.toInt(), INK, down = true), box(0.5f, 0.45f, 0.5f, 0.24f, 0x01000000, border = 0.01f, borderColor = GREY), text("OFFLINE", 0.5f, 0.448f, 0.15f, font = FontRegistry.KEY_BEBAS, width = 0.44f),
                text(t(w("Ikuti akun ini supaya tahu saat kami live lagi", "Follow this account to know when we're live")), 0.5f, 0.68f, 0.038f, GREY, 500, 0.8f),
            )
        },

        // ---------------------------------------------------------------- 3D
        Template("3d_title", D, w("Judul 3D", "3D title")) { t ->
            graphic(
                0.5f, 0.24f, 0.72f, 0.26f, text(t(w("SELAMAT DATANG", "WELCOME")), 0.5f, 0.5f, 0.17f, WHITE, width = 0.7f, font = FontRegistry.KEY_ANTON, depth = 0.05f, side = GREEN, tiltX = 14f, tiltY = -24f), anim = LayerAnim.Flip,
            )
        },
        Template("3d_gold", D, w("Judul emas 3D", "3D gold title")) { t ->
            graphic(
                0.5f, 0.26f, 0.7f, 0.3f, text(t(w("JUARA", "WINNER")), 0.5f, 0.47f, 0.24f, YELLOW, width = 0.66f, font = FontRegistry.KEY_ANTON, depth = 0.06f, side = 0xFF8A5A08.toInt()), box(0.5f, 0.635f, 0.4f, 0.01f, GOLD, depth = 0.03f, side = 0xFF8A5A08.toInt()),
                anim = LayerAnim.Flip, tiltX = 10f, tiltY = 6f, motion = LayerMotion.Swing,
            )
        },
        Template("3d_name", D, w("Nama 3D", "3D name")) { t ->
            graphic(
                0.3f, 0.78f, 0.46f, 0.2f, box(0.5f, 0.5f, 0.44f, 0.17f, BLUE, NAVY, corner = 0.08f, depth = 0.04f, side = 0xFF061A42.toInt()), box(0.3f, 0.5f, 0.012f, 0.12f, YELLOW),
                text(t(w("Nama Pembicara", "Speaker Name")), 0.325f, 0.47f, 0.056f, width = 0.37f, align = -1), text(t(w("Jabatan", "Role")), 0.325f, 0.54f, 0.034f, YELLOW, 600, 0.37f, -1), anim = LayerAnim.Flip, tiltX = 6f, tiltY = 26f,
            )
        },
        Template("3d_card", D, w("Kartu promo 3D", "3D promo card")) { t ->
            graphic(
                0.8f, 0.42f, 0.3f, 0.5f, box(0.5f, 0.5f, 0.28f, 0.46f, ORANGE, RED, down = true, corner = 0.08f, depth = 0.045f, side = 0xFF6B0F14.toInt()), text(t(w("DISKON", "SALE")), 0.5f, 0.38f, 0.07f, width = 0.24f, font = FontRegistry.KEY_ANTON),
                text("50%", 0.5f, 0.51f, 0.16f, YELLOW, width = 0.25f, font = FontRegistry.KEY_ANTON), box(0.5f, 0.645f, 0.22f, 0.075f, WHITE, corner = 0.5f), text(t(w("Khusus live ini", "This live only")), 0.5f, 0.644f, 0.034f, RED, 700, 0.19f),
                anim = LayerAnim.Flip, tiltX = 8f, tiltY = -24f, motion = LayerMotion.Float,
            )
        },
        Template("3d_coin", D, w("Koin berputar", "Spinning coin")) { t ->
            graphic(
                0.87f, 0.2f, 0.18f, 0.32f, box(0.5f, 0.5f, 0.16f, 0.284f, YELLOW, GOLD, down = true, kind = ShapeKind.Oval, depth = 0.03f, side = 0xFF8A5A08.toInt(), border = 0.01f, borderColor = WHITE),
                text(t(w("GRATIS\nONGKIR", "FREE\nSHIPPING")), 0.5f, 0.5f, 0.058f, DARK, width = 0.12f, font = FontRegistry.KEY_ANTON), anim = LayerAnim.Pop, motion = LayerMotion.Spin,
            )
        },
        Template("3d_live", D, w("LIVE 3D", "3D LIVE")) { _ ->
            graphic(
                0.13f, 0.14f, 0.2f, 0.18f, box(0.5f, 0.5f, 0.18f, 0.13f, RED, WINE, down = true, corner = 0.2f, depth = 0.04f, side = 0xFF4D0A10.toInt()),
                OverlayLayer(type = LayerType.LiveBadge, name = "", text = "LIVE", x = 0.5f, y = 0.5f, textSize = 0.07f, fontWeight = 800), anim = LayerAnim.Flip, tiltX = 8f, tiltY = 22f, motion = LayerMotion.Swing,
            )
        },
        Template("3d_count", D, w("Hitung mundur 3D", "3D countdown")) { t ->
            graphic(
                0.5f, 0.5f, 0.7f, 0.46f, text(t(w("DIMULAI DALAM", "STARTING IN")), 0.5f, 0.35f, 0.06f, WHITE, width = 0.5f, side = DARK, stroke = 0.08f),
                countdown(0.5f, 0.53f, 0.3f, t(w("MULAI!", "GO!")), CYAN, FontRegistry.KEY_ANTON, depth = 0.055f, side = NAVY, tiltX = 16f, tiltY = -20f), anim = LayerAnim.Flip,
            )
        },
        Template("3d_versus", D, w("Lawan tanding 3D", "3D versus")) { t ->
            graphic(
                0.5f, 0.5f, 0.92f, 0.4f, box(0.27f, 0.5f, 0.4f, 0.3f, BLUE, NAVY, corner = 0.06f, depth = 0.05f, side = 0xFF061A42.toInt(), tiltY = 26f), box(0.73f, 0.5f, 0.4f, 0.3f, WINE, RED, corner = 0.06f, depth = 0.05f, side = 0xFF4D0A10.toInt(), tiltY = -26f),
                text(t(w("TIM A", "TEAM A")), 0.26f, 0.5f, 0.11f, width = 0.3f, font = FontRegistry.KEY_ANTON, tiltY = 26f), text(t(w("TIM B", "TEAM B")), 0.74f, 0.5f, 0.11f, width = 0.3f, font = FontRegistry.KEY_ANTON, tiltY = -26f),
                text("VS", 0.5f, 0.5f, 0.16f, YELLOW, font = FontRegistry.KEY_ANTON, depth = 0.04f, side = 0xFF8A5A08.toInt(), tiltX = 10f, motion = LayerMotion.Swing), anim = LayerAnim.Pop,
            )
        },
        Template("3d_wall", D, w("Layar pembuka 3D", "3D opening screen")) { t ->
            graphic(
                0.5f, 0.5f, 1f, 1f, box(0.5f, 0.5f, 1f, 1f, INK, 0xFF1E3A1B.toInt(), down = true),
                box(0.33f, 0.43f, 0.26f, 0.36f, clear(WHITE, 16), corner = 0.1f, depth = 0.03f, side = clear(DARK, 40), tiltX = 12f, tiltY = -32f, motion = LayerMotion.Float),
                box(0.67f, 0.43f, 0.26f, 0.36f, GREEN, corner = 0.1f, depth = 0.05f, side = 0xFF234A1E.toInt(), tiltX = 12f, tiltY = 32f, motion = LayerMotion.Float),
                text(t(w("SIARAN LANGSUNG", "LIVE BROADCAST")), 0.5f, 0.45f, 0.17f, width = 0.84f, font = FontRegistry.KEY_ANTON, depth = 0.045f, side = 0xFF5B5660.toInt(), tiltX = 12f), text(t(w("Bersama kami, malam ini", "Join us tonight")), 0.5f, 0.72f, 0.05f, LIME, 600, 0.7f),
            )
        },

        // ---------------------------------------------------------------- Pernikahan (latar bergerak)
        Template("wed_gold", P, w("Emas klasik", "Classic gold"), bumper = "nikah_emas") { t ->
            cover(
                text(t(w("PERNIKAHAN", "THE WEDDING OF")), 0.5f, 0.31f, 0.048f, FOIL, 600, 0.6f, font = CAPS), text("Raka & Sinta", 0.5f, 0.49f, 0.2f, CREAM, 400, 0.74f, font = VIBES),
                box(0.5f, 0.635f, 0.16f, 0.003f, FOIL), text(t(w("Sabtu, 12 Juni 2027", "Saturday, June 12, 2027")), 0.5f, 0.705f, 0.045f, CREAM, 500, 0.6f, font = SERIF),
            )
        },
        Template("wed_petals", P, w("Kelopak bunga (hitung mundur)", "Petals (countdown)"), bumper = "nikah_kelopak") { t ->
            cover(
                text("Raka & Sinta", 0.5f, 0.3f, 0.17f, ROSE, 400, 0.6f, font = VIBES), text(t(w("Acara segera dimulai", "The ceremony starts soon")), 0.5f, 0.46f, 0.045f, MAUVE, 500, 0.6f, font = SERIF),
                countdown(0.5f, 0.61f, 0.17f, t(w("Dimulai!", "It's time!")), ROSE, CAPS), text(t(w("Terima kasih sudah hadir bersama kami", "Thank you for being here with us")), 0.5f, 0.76f, 0.034f, MAUVE, 500, 0.6f, font = SERIF),
            )
        },
        Template("wed_rings", P, w("Cincin", "Rings"), bumper = "nikah_cincin") { t ->
            cover(
                text("Raka & Sinta", 0.5f, 0.57f, 0.18f, CREAM, 400, 0.8f, font = VIBES), text(t(w("LIVE AKAD & RESEPSI", "LIVE CEREMONY & RECEPTION")), 0.5f, 0.73f, 0.046f, FOIL, 600, 0.8f, font = CAPS),
                text(t(w("12 Juni 2027 · 09.00 WIB", "June 12, 2027 · 9:00 AM")), 0.5f, 0.815f, 0.038f, CREAM, 500, 0.7f, font = SERIF),
            )
        },
        Template("wed_batik", P, w("Batik (penutup)", "Batik (closing)"), bumper = "nikah_batik") { t ->
            cover(
                text(t(w("Terima Kasih", "Thank You")), 0.5f, 0.38f, 0.16f, FOIL, 400, 0.54f, font = VIBES), text(t(w("atas doa dan restu Bapak, Ibu,\ndan Saudara sekalian", "for your blessings\nand kind wishes")), 0.5f, 0.55f, 0.044f, CREAM, 500, 0.54f, font = SERIF),
                text("RAKA & SINTA", 0.5f, 0.72f, 0.044f, FOIL, 600, 0.5f, font = CAPS),
            )
        },

        // ---------------------------------------------------------------- Pengajian (latar bergerak)
        Template("isl_pattern", M, w("Kajian rutin", "Weekly study"), bumper = "ngaji_geometri") { t ->
            cover(
                text(t(w("KAJIAN RUTIN", "WEEKLY STUDY")), 0.5f, 0.36f, 0.058f, FOIL, 600, 0.5f, font = CAPS), text(t(w("Tulis tema kajian\ndi sini", "Write the topic\nhere")), 0.5f, 0.52f, 0.085f, CREAM, 700, 0.5f, font = SERIF),
                text(t(w("Bersama Ustaz Nama Pemateri", "With Ustadh Speaker Name")), 0.5f, 0.68f, 0.036f, FOIL, 500, 0.46f, font = SERIF),
            )
        },
        Template("isl_lantern", M, w("Lentera malam (hitung mundur)", "Night lanterns (countdown)"), bumper = "ngaji_lentera") { t ->
            cover(
                text(t(w("PENGAJIAN MALAM", "EVENING GATHERING")), 0.5f, 0.37f, 0.064f, FOIL, 600, 0.5f, font = CAPS), countdown(0.5f, 0.52f, 0.17f, t(w("Dimulai!", "Starting!")), CREAM, CAPS),
                text(t(w("Sebentar lagi dimulai", "Starting shortly")), 0.5f, 0.65f, 0.042f, CREAM, 500, 0.5f, font = SERIF),
            )
        },
        Template("isl_mihrab", M, w("Mihrab", "Mihrab arch"), bumper = "ngaji_mihrab") { t ->
            cover(
                text(t(w("LIVE", "LIVE")), 0.5f, 0.3f, 0.04f, BRONZE, 700, 0.4f, font = CAPS), text(t(w("Majelis Taklim", "Islamic Gathering")), 0.5f, 0.42f, 0.105f, PINE, 700, 0.54f, font = SERIF),
                box(0.5f, 0.515f, 0.12f, 0.004f, BRONZE), text(t(w("Masjid Nama Masjid", "Your Mosque Name")), 0.5f, 0.59f, 0.05f, PINE, 500, 0.52f, font = SERIF),
                text(t(w("Ba'da Isya · 19.30 WIB", "After Isha · 7:30 PM")), 0.5f, 0.68f, 0.042f, BRONZE, 600, 0.52f, font = SERIF),
            )
        },
        Template("isl_dawn", M, w("Kajian subuh", "Dawn study"), bumper = "ngaji_fajar") { t ->
            cover(
                text(t(w("Kajian Subuh", "Dawn Study")), 0.5f, 0.24f, 0.14f, CREAM, 700, 0.62f, font = SERIF), text(t(w("BERSAMA USTAZ NAMA PEMATERI", "WITH USTADH SPEAKER NAME")), 0.5f, 0.37f, 0.04f, CREAM, 600, 0.6f, font = CAPS),
            )
        },

        // ---------------------------------------------------------------- Gereja (latar bergerak)
        Template("chr_light", G, w("Selamat datang", "Welcome"), bumper = "gereja_cahaya") { t ->
            cover(
                text(t(w("Selamat Datang", "Welcome")), 0.5f, 0.45f, 0.16f, WHITE, 700, 0.84f, font = SERIF), text(t(w("IBADAH RAYA MINGGU", "SUNDAY SERVICE")), 0.5f, 0.6f, 0.056f, SKY, 600, 0.8f, font = CAPS),
                text(t(w("Nama Gereja", "Your Church Name")), 0.5f, 0.7f, 0.042f, WHITE, 500, 0.7f, font = SERIF),
            )
        },
        Template("chr_cross", G, w("Salib di bukit", "Cross on the hill"), bumper = "gereja_salib") { t ->
            cover(
                text(t(w("Ibadah", "Sunday")), 0.07f, 0.31f, 0.15f, WHITE, 700, 0.52f, -1, SERIF), text(t(w("Minggu", "Service")), 0.07f, 0.47f, 0.15f, WHITE, 700, 0.52f, -1, SERIF),
                text(t(w("PUKUL 09.00 WIB", "9:00 AM")), 0.07f, 0.63f, 0.05f, 0xFF2A1B3D.toInt(), 700, 0.5f, -1, CAPS),
                text(t(w("Nama Gereja", "Your Church Name")), 0.07f, 0.705f, 0.04f, 0xFF2A1B3D.toInt(), 600, 0.5f, -1, SERIF),
            )
        },
        Template("chr_glass", G, w("Kaca patri (hitung mundur)", "Stained glass (countdown)"), bumper = "gereja_kaca") { t ->
            cover(
                text(t(w("IBADAH SEGERA DIMULAI", "SERVICE STARTS SOON")), 0.5f, 0.34f, 0.056f, CREAM, 600, 0.66f, font = CAPS), countdown(0.5f, 0.52f, 0.24f, t(w("Mari beribadah", "Let's worship")), WHITE, CAPS),
                text(t(w("Silakan mengambil tempat duduk", "Please take your seats")), 0.5f, 0.705f, 0.042f, CREAM, 500, 0.6f, font = SERIF),
            )
        },
        Template("chr_candles", G, w("Lilin (penutup)", "Candles (closing)"), bumper = "gereja_lilin") { t ->
            cover(
                text(t(w("Tuhan Memberkati", "God Bless You")), 0.5f, 0.32f, 0.14f, CREAM, 700, 0.84f, font = SERIF),
                text(t(w("Terima kasih sudah beribadah bersama kami", "Thank you for worshipping with us")), 0.5f, 0.46f, 0.044f, 0xFFFFD79A.toInt(), 500, 0.7f, font = SERIF),
            )
        },
    )
}
