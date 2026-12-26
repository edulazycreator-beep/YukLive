package com.yuklive.app.stream

/**
 * Memilih scene dari suara mikrofon: ada yang bicara → scene [Config.talk], diam lama → scene
 * [Config.quiet]. Murni logika: dipanggil berkala dengan keadaan sekarang.
 *
 * Hanya bekerja selama Program ada di salah satu dari dua scene itu. Scene lain yang dipilih
 * pengguna tidak diganggu, dan perpindahan manual di antara keduanya dihormati sebentar.
 */
class AutoDirector {
    data class Config(val talk: String, val quiet: String, val quietMs: Long)

    private val recent = ArrayDeque<Pair<Long, Boolean>>()
    private var lastSpeech = 0L
    private var program: String? = null
    private var target: String? = null
    private var holdUntil = 0L

    fun reset() {
        recent.clear()
        lastSpeech = 0L
        program = null
        target = null
        holdUntil = 0L
    }

    /** @return scene tujuan, diulang sampai Program benar-benar berpindah. */
    fun tick(now: Long, current: String, speaking: Boolean, c: Config): String? {
        recent.addLast(now to speaking)
        while (recent.first().first < now - WINDOW) recent.removeFirst()
        // Batuk atau ketukan sesaat tidak dihitung bicara.
        val talking = recent.count { it.second } >= maxOf(2, recent.size * 2 / 5)
        if (lastSpeech == 0L || talking) lastSpeech = now

        val before = program
        program = current
        if (before != null && before != current) {
            holdUntil = now + if (current == target) SETTLE else MANUAL
            target = null
            lastSpeech = now
        }
        if (current != c.talk && current != c.quiet || c.talk == c.quiet || now < holdUntil) {
            target = null
            return null
        }
        target = when {
            current == c.quiet && talking -> c.talk
            current == c.talk && now - lastSpeech >= c.quietMs -> c.quiet
            else -> null
        }
        return target
    }

    private companion object {
        const val WINDOW = 1_000L
        const val SETTLE = 1_500L
        const val MANUAL = 10_000L
    }
}
