package com.yuklive.app.audio

/** Jembatan ke RNNoise (src/main/cpp). */
internal object RnNoise {
    /** false kalau pustaka native tidak bisa dimuat di HP ini. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("ophone_denoise") }.isSuccess }

    external fun open(): Long
    external fun close(handle: Long)
    external fun process(handle: Long, data: FloatArray): Float
}

/**
 * Peredam bising AI untuk mikrofon (RNNoise, jalan di HP). Bekerja di 48 kHz mono per 10 ms, jadi mic
 * stereo digabung dan 44,1 kHz diubah bolak-balik. Dipakai dari satu thread; wajib [close].
 */
class NoiseRemover(private val rate: Int, private val channels: Int) {
    private val handle = RnNoise.open()
    private val block = FloatArray(BLOCK)

    /** Antrean keluaran, supaya jumlah sampel yang keluar selalu sama dengan yang masuk. */
    private val mono = ShortArray(BLOCK * 8)
    private val done = ShortArray(BLOCK * 8)
    private var monoCount = 0
    private var doneCount = 0

    init {
        // 44,1 kHz tidak selalu pas kelipatan 10 ms: beri cadangan satu blok.
        if (rate != RATE) doneCount = BLOCK
    }

    /**
     * Proses [length] sampel (gabungan kanal) di [buf].
     * @param clean false = suara dibiarkan, hanya dipakai untuk mengetahui ada yang bicara atau tidak.
     * @return peluang ada suara orang, 0..1.
     */
    fun process(buf: ShortArray, length: Int, clean: Boolean): Float {
        val src = PcmUtils.convert(buf, length, rate, channels, RATE, 1)
        val n = src.size.coerceAtMost(mono.size - monoCount)
        System.arraycopy(src, 0, mono, monoCount, n)
        monoCount += n
        var voice = 0f
        var at = 0
        while (monoCount - at >= BLOCK) {
            for (i in 0 until BLOCK) block[i] = mono[at + i].toFloat()
            voice = maxOf(voice, RnNoise.process(handle, block))
            if (doneCount + BLOCK <= done.size) {
                for (i in 0 until BLOCK) done[doneCount + i] = PcmUtils.clamp(block[i].toInt())
                doneCount += BLOCK
            }
            at += BLOCK
        }
        monoCount -= at
        System.arraycopy(mono, at, mono, 0, monoCount)

        val want = src.size.coerceAtMost(doneCount)
        if (clean && want > 0) {
            val out = PcmUtils.convert(done.copyOf(want), want, RATE, 1, rate, channels)
            for (i in 0 until length) buf[i] = if (i < out.size) out[i] else 0
        }
        doneCount -= want
        System.arraycopy(done, want, done, 0, doneCount)
        return voice
    }

    fun close() = RnNoise.close(handle)

    private companion object {
        const val RATE = 48_000
        const val BLOCK = 480
    }
}
