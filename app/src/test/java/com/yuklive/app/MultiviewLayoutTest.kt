package com.yuklive.app

import com.yuklive.app.feature.studio.MvRect
import com.yuklive.app.feature.studio.multiviewLayout
import com.yuklive.app.feature.studio.withMeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MultiviewLayoutTest {
    private val gap = 12f
    private val label = 40f

    private fun check(w: Float, h: Float, ratio: Float, big: Int, scenes: Int) {
        val name = "$w x $h, rasio $ratio, $big besar, $scenes scene"
        val l = multiviewLayout(w, h, ratio, big, scenes, gap, label)
        assertEquals(name, scenes, l.scenes.size)
        // Gambar scene beserta namanya, dan kotak besar, semuanya di dalam layar.
        val all = l.big + l.scenes.map { MvRect(it.x, it.y, it.w, it.h + label) }
        all.forEach {
            assertTrue("$name: keluar layar $it", it.x >= -0.5f && it.y >= -0.5f && it.x + it.w <= w + 0.5f && it.y + it.h <= h + 0.5f)
        }
        // Tidak ada yang bertumpuk, dan gambarnya tidak gepeng.
        all.forEachIndexed { i, a ->
            all.drop(i + 1).forEach { b ->
                assertTrue("$name: bertumpuk", a.x + a.w <= b.x + 0.5f || b.x + b.w <= a.x + 0.5f || a.y + a.h <= b.y + 0.5f || b.y + b.h <= a.y + 0.5f)
            }
        }
        (l.big + l.scenes).forEach { assertTrue("$name: gepeng", abs(it.w / it.h - ratio) < 0.01f) }
    }

    @Test fun semuaMuat() {
        val screens = listOf(1500f to 900f, 900f to 900f, 1080f to 1300f, 1080f to 700f, 700f to 420f)
        for ((w, h) in screens) for (ratio in listOf(16f / 9f, 9f / 16f)) for (big in 1..2) for (n in 1..8) check(w, h, ratio, big, n)
    }

    @Test fun kotakBesarSelaluLebihBesar() {
        for (n in 1..8) multiviewLayout(1500f, 900f, 16f / 9f, 1, n, gap, label).let { l -> assertTrue(l.big.first().w > l.scenes.first().w) }
    }

    /** Meter suara di kanan Program: tidak menimpa kotak scene dan tidak keluar layar. */
    @Test fun `meter suara punya tempat sendiri`() {
        val room = 40f
        for ((w, h) in listOf(1500f to 900f, 900f to 1700f, 2200f to 700f)) for (ratio in listOf(16f / 9f, 9f / 16f)) for (big in 1..2) for (n in 1..8) {
            val l = multiviewLayout(w - room, h, ratio, big, n, 12f, 50f).withMeter(room)
            val p = l.big.last()
            val right = p.x + p.w + room
            assertTrue(right <= w + 0.5f)
            l.scenes.forEach { s ->
                assertTrue("$w x $h, $big, $n", s.x >= right || s.y >= p.y + p.h)
                assertTrue(s.x + s.w <= w + 0.5f)
            }
        }
    }
}
