package com.yuklive.app.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Delay per kanal untuk sinkron audio-video (mis. gambar capture card telat dari suara mic).
 * Ring buffer tetap 1 detik; delay dalam sampel interleaved (kelipatan jumlah kanal).
 */
class DelayLine(private val size: Int) {
    private val data = ShortArray(size)
    private var w = 0
    private var on = false

    fun process(buf: ShortArray, n: Int, delaySamples: Int) {
        val d = delaySamples.coerceIn(0, size - 1)
        if (d == 0) {
            on = false
            return
        }
        // Baru dinyalakan: isi lama jangan sampai terdengar lagi.
        if (!on) clear()
        on = true
        var r = (w - d + size) % size
        for (i in 0 until n) {
            data[w] = buf[i]
            buf[i] = data[r]
            if (++w == size) w = 0
            if (++r == size) r = 0
        }
    }

    fun clear() {
        data.fill(0)
        w = 0
    }
}

/** Satu filter biquad (rumus RBJ Audio EQ Cookbook). */
private class Biquad {
    var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
    private val x1 = DoubleArray(2); private val x2 = DoubleArray(2)
    private val y1 = DoubleArray(2); private val y2 = DoubleArray(2)

    fun lowShelf(rate: Int, f: Double, db: Double) = shelf(rate, f, db, low = true)
    fun highShelf(rate: Int, f: Double, db: Double) = shelf(rate, f, db, low = false)

    private fun shelf(rate: Int, f: Double, db: Double, low: Boolean) {
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * f / rate
        val cs = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0) // S = 1
        val s = 2 * sqrt(a) * alpha
        val sign = if (low) 1 else -1
        val n0 = a * ((a + 1) - sign * (a - 1) * cs + s)
        val n1 = sign * 2 * a * ((a - 1) - sign * (a + 1) * cs)
        val n2 = a * ((a + 1) - sign * (a - 1) * cs - s)
        val d0 = (a + 1) + sign * (a - 1) * cs + s
        val d1 = -sign * 2 * ((a - 1) + sign * (a + 1) * cs)
        val d2 = (a + 1) + sign * (a - 1) * cs - s
        set(n0, n1, n2, d0, d1, d2)
    }

    fun peaking(rate: Int, f: Double, q: Double, db: Double) {
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * f / rate
        val alpha = sin(w0) / (2 * q)
        val cs = cos(w0)
        set(1 + alpha * a, -2 * cs, 1 - alpha * a, 1 + alpha / a, -2 * cs, 1 - alpha / a)
    }

    private fun set(n0: Double, n1: Double, n2: Double, d0: Double, d1: Double, d2: Double) {
        b0 = n0 / d0; b1 = n1 / d0; b2 = n2 / d0; a1 = d1 / d0; a2 = d2 / d0
    }

    fun process(x: Double, side: Int): Double {
        val y = b0 * x + b1 * x1[side] + b2 * x2[side] - a1 * y1[side] - a2 * y2[side]
        x2[side] = x1[side]; x1[side] = x
        y2[side] = y1[side]; y1[side] = y
        return y
    }
}

/** EQ 3 pita (bass 150 Hz, mid 1 kHz, treble 6 kHz), masing-masing ±12 dB. */
class ChannelEq(private val rate: Int, private val channels: Int) {
    private val low = Biquad()
    private val mid = Biquad()
    private val high = Biquad()
    private var last = Triple(Float.NaN, Float.NaN, Float.NaN)

    fun process(buf: ShortArray, n: Int, lowDb: Float, midDb: Float, highDb: Float) {
        if (lowDb == 0f && midDb == 0f && highDb == 0f) return
        val now = Triple(lowDb, midDb, highDb)
        if (now != last) {
            last = now
            low.lowShelf(rate, 150.0, lowDb.toDouble())
            mid.peaking(rate, 1000.0, 0.9, midDb.toDouble())
            high.highShelf(rate, 6000.0, highDb.toDouble())
        }
        for (i in 0 until n) {
            val side = if (channels == 2) i and 1 else 0
            var v = buf[i].toDouble()
            v = low.process(v, side)
            v = mid.process(v, side)
            v = high.process(v, side)
            buf[i] = PcmUtils.clamp(v.toInt())
        }
    }
}

/** Reverb ringan (Schroeder: 4 comb paralel + 2 allpass) untuk efek suara mic. */
class SimpleReverb(rate: Int) {
    private val combs = intArrayOf(1116, 1188, 1277, 1356).map { FloatArray((it * rate / 44_100).coerceAtLeast(16)) }
    private val combPos = IntArray(4)
    private val combStore = FloatArray(4)
    private val allpass = intArrayOf(556, 441).map { FloatArray((it * rate / 44_100).coerceAtLeast(16)) }
    private val apPos = IntArray(2)

    /** [amount] 0..1 = campuran wet. */
    fun process(buf: ShortArray, n: Int, channels: Int, amount: Float) {
        if (amount <= 0f) return
        val feedback = 0.70f + 0.12f * amount
        val damp = 0.3f
        var i = 0
        while (i < n) {
            val dry = if (channels == 2 && i + 1 < n) (buf[i] + buf[i + 1]) * 0.5f else buf[i].toFloat()
            val input = dry * 0.015f
            var out = 0f
            for (c in 0 until 4) {
                val line = combs[c]
                val p = combPos[c]
                val y = line[p]
                combStore[c] = y * (1 - damp) + combStore[c] * damp
                line[p] = input + combStore[c] * feedback
                combPos[c] = (p + 1) % line.size
                out += y
            }
            for (a in 0 until 2) {
                val line = allpass[a]
                val p = apPos[a]
                val bufOut = line[p]
                val y = -out + bufOut
                line[p] = out + bufOut * 0.5f
                apPos[a] = (p + 1) % line.size
                out = y
            }
            val wet = out * amount * 18f
            for (c in 0 until channels) {
                if (i + c < n) buf[i + c] = PcmUtils.clamp((buf[i + c] + wet).toInt())
            }
            i += channels
        }
    }
}
