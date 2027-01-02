package com.yuklive.app

import com.yuklive.app.video.UvcFormat
import com.yuklive.app.video.UvcTry
import com.yuklive.app.video.pickUvcFormat
import com.yuklive.app.video.usbLimit
import com.yuklive.app.video.uvcPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UvcPlanTest {
    private val f1080 = UvcFormat(1920, 1080, 30, true)
    private val f1080fast = UvcFormat(1920, 1080, 60, true)
    private val f720 = UvcFormat(1280, 720, 30, true)
    private val f720fast = UvcFormat(1280, 720, 60, true)
    private val f480 = UvcFormat(640, 480, 30, true)
    private val y1080 = UvcFormat(1920, 1080, 5, false)
    private val y480 = UvcFormat(640, 480, 30, false)
    private val card = listOf(f1080fast, f1080, y1080, f720fast, f720, f480, y480)

    /** Semua kartu bersama-sama harus muat di satu jalur USB 2.0. */
    @Test fun jatahJalurUsb() {
        assertEquals(0, usbLimit(1, full = true))
        assertEquals(0, usbLimit(2, full = false))
        for (n in 2..4) assertTrue(n * usbLimit(n, full = true) <= 5_500)
    }

    /** Makin lama makin ringan, tidak ada yang diulang, dan berhenti di jumlah yang wajar. */
    @Test fun daftarPercobaan() {
        val first = pickUvcFormat(card, 1080, 30)!!
        assertEquals(f1080, first)
        val plan = uvcPlan(card, UvcTry(first, false))
        assertEquals(listOf(f1080, f720, f480, y480, y480), plan.map { it.format })
        assertEquals(listOf(false, false, false, false, true), plan.map { it.fix })
        assertEquals(plan.distinct(), plan)
    }

    @Test fun captureCardYangHanyaPunyaSedikitFormat() {
        assertEquals(listOf(UvcTry(y480, true), UvcTry(y480, false)), uvcPlan(listOf(y480), UvcTry(y480, true)))
        assertEquals(listOf(UvcTry(f1080, false)), uvcPlan(listOf(f1080), UvcTry(f1080, false)))
        // Hanya ada yang besar: yang paling ringan tetap dicoba.
        assertEquals(listOf(f1080fast, f1080), uvcPlan(listOf(f1080fast, f1080), UvcTry(f1080fast, false)).map { it.format })
    }
}
