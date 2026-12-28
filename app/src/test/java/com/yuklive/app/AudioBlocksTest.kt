package com.yuklive.app

import com.yuklive.app.audio.DelayLine
import com.yuklive.app.audio.PcmRing
import com.yuklive.app.audio.PcmUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class AudioBlocksTest {
    private fun samples(from: Int, n: Int) = ShortArray(n) { (from + it).toShort() }

    @Test fun ringSamaDenganAntrean() {
        val random = Random(7)
        val ring = PcmRing(100)
        val queue = ArrayDeque<Short>()
        var next = 0
        repeat(5_000) {
            if (random.nextBoolean()) {
                val n = random.nextInt(0, 160)
                val s = samples(next, n)
                next = (next + n) % 30_000
                ring.write(s, n)
                s.forEach { v -> queue.addLast(v) }
                while (queue.size > 100) queue.removeFirst()
            } else {
                val n = random.nextInt(0, 130)
                val out = ShortArray(130) { -1 }
                val got = ring.read(out, n)
                assertEquals(minOf(n, queue.size), got)
                for (i in 0 until got) assertEquals(queue.removeFirst(), out[i])
                for (i in got until n) assertEquals(0.toShort(), out[i])
            }
        }
    }

    @Test fun tundaDanNyalakanLagi() {
        val line = DelayLine(50)
        val a = samples(1, 20)
        line.process(a, 20, 10)
        assertArrayEquals(ShortArray(10) + samples(1, 10), a)
        val b = samples(21, 20)
        line.process(b, 20, 10)
        assertArrayEquals(samples(11, 20), b)
        // Dimatikan lalu dinyalakan lagi: isi lamanya tidak boleh terdengar.
        val c = samples(41, 20)
        line.process(c, 20, 0)
        assertArrayEquals(samples(41, 20), c)
        val d = samples(61, 20)
        line.process(d, 20, 10)
        assertArrayEquals(ShortArray(10) + samples(61, 10), d)
    }

    @Test fun keByte() {
        assertArrayEquals(byteArrayOf(1, 0, 0xFF.toByte(), 0xFF.toByte(), 0, 0x80.toByte()), PcmUtils.toBytes(shortArrayOf(1, -1, Short.MIN_VALUE)))
        assertArrayEquals(shortArrayOf(5, 6), PcmUtils.convert(shortArrayOf(5, 6, 9), 2, 48_000, 2, 48_000, 2))
    }
}
