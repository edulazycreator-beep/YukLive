package com.yuklive.app

import com.yuklive.app.video.FrameClock
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Jam siaran dengan antrean satu gambar: gambar yang belum diambil ditimpa tanpa kabar, seperti SurfaceTexture. */
class FrameClockTest {
    private fun drawn(input: Int, output: Int, jitterMs: Double): Double {
        val clock = FrameClock().apply { interval = 1_000_000_000L / output }
        val random = Random(5)
        val seconds = 30
        val frames = List(input * seconds) { 20_000_000L + it * 1_000_000_000L / input + (random.nextDouble(-jitterMs, jitterMs) * 1e6).toLong() }.sorted()
        var count = 0
        var full = false
        var timer = 0L
        fun later(now: Long) = now + clock.wait(now) / 1_000_000L * 1_000_000L + 1_000_000L
        var i = 0
        while (i < frames.size) {
            if (frames[i] <= timer) {
                val now = frames[i++]
                if (full) continue
                full = true
                if (clock.onInput(now)) {
                    count++
                    full = false
                }
                timer = later(now)
            } else {
                val now = timer
                if (clock.wait(now) == 0L) {
                    clock.onTimer(now)
                    count++
                    full = false
                }
                timer = later(now)
            }
        }
        return count / seconds.toDouble()
    }

    @Test fun captureCardLebihCepatDariSiaran() {
        for (input in listOf(50, 60)) for (jitter in listOf(0.5, 3.0, 6.0)) {
            val fps = drawn(input, 30, jitter)
            assertTrue("$input ke 30, acak $jitter: $fps", fps in 29.0..31.0)
        }
    }

    @Test fun seiramaDenganSiaran() {
        for ((input, output) in listOf(60 to 60, 50 to 60, 30 to 30)) {
            val fps = drawn(input, output, 3.0)
            assertTrue("$input ke $output: $fps", fps in input * 0.95..output * 1.02)
        }
    }

    /** Input lambat tidak menyeret siaran: overlay dan kartu lain tetap mulus. */
    @Test fun inputLambatTidakDiikuti() = assertTrue(drawn(25, 60, 1.0) > 55)
}
