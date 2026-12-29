package com.yuklive.app

import com.yuklive.app.ai.AI_SERVER
import com.yuklive.app.ai.AiPack
import com.yuklive.app.ai.AiProblem
import com.yuklive.app.ai.AiProfile
import com.yuklive.app.ai.AiProtocol
import com.yuklive.app.ai.AiProvider
import com.yuklive.app.ai.AiQuota
import com.yuklive.app.ai.AiTarget
import com.yuklive.app.ai.AiTasks
import com.yuklive.app.core.license.Plan
import com.yuklive.app.core.license.Price
import com.yuklive.app.core.license.PriceList
import com.yuklive.app.subtitle.TranscriptEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInAiTest {
    private val said = listOf(TranscriptEntry(0, 1_000, "halo"))

    @Test fun kuotaDariServer() {
        val q = AiQuota.parse(
            """{"left":{"credits":159,"creditsTotal":60,"seconds":7199.6,"secondsTotal":7200,"renews":20846},"cost":{"titles":3,"chat":1},
               "packs":[{"credits":100,"minutes":0,"rupiah":20000},{"credits":0,"minutes":600,"rupiah":60000}],"ai":true}""",
        )
        assertEquals(159, q.credits)
        assertEquals(7199, q.seconds)
        assertEquals(20_846L, q.renews)
        assertEquals(3, q.cost["titles"])
        assertEquals(listOf(AiPack(100, 0, 20_000), AiPack(0, 600, 60_000)), q.packs)
        assertNull(AiQuota.parse("""{"left":{"credits":0,"creditsTotal":0,"seconds":0,"secondsTotal":0,"renews":0},"packs":null}""").renews)
    }

    /** Nama fiturnya harus sama dengan daftar biaya di server/store.go. */
    @Test fun namaFiturUntukKredit() {
        assertEquals("titles", AiTasks.titles("", said).task)
        assertEquals("clips", AiTasks.clips(said).task)
        assertEquals("chat", AiTasks.chat(emptyList(), said).task)
        assertEquals("overlay", AiTasks.overlay("x", 1f, emptyList()).task)
        val t = AiTarget(AiProvider.OPhoneLive, AiProfile("OPL1-ABC"))
        val call = AiProtocol.ask(t, "s", "u", task = "chat")
        assertEquals("chat", call.headers["X-OPL-Task"])
        assertEquals("Bearer OPL1-ABC", call.headers["Authorization"])
        assertFalse("X-OPL-Task" in AiProtocol.ask(AiTarget(AiProvider.DeepSeek, AiProfile("k")), "s", "u", task = "chat").headers)
        assertEquals(AiProblem.NoLicense, AiTarget(AiProvider.OPhoneLive, AiProfile()).missing)
    }

    /** Server menolak teks di atas 62.000 huruf dan perintah di atas 6.000 huruf. */
    @Test fun teksTidakMelebihiBatasServer() {
        val long = List(3_000) { TranscriptEntry(it * 4_000L, it * 4_000L + 3_000, "kata ".repeat(12)) }
        val chat = List(200) { "penonton".repeat(5) to "pesan yang panjang ".repeat(20) }
        val all = AiTasks.clipParts(long).map(AiTasks::clips) + AiTasks.titles("t".repeat(5_000), long) + AiTasks.chat(chat, long) + AiTasks.overlay("x".repeat(3_000), 1f, List(20) { "Text at x=0.50, y=0.50" })
        all.forEach { assertTrue("${it.task} ${it.system.length} ${it.user.length}", it.system.length <= 6_000 && it.user.length <= 62_000) }
        // Chat terbaru yang dipertahankan.
        val busy = List(200) { "a" to "%03d ".format(it) + "x".repeat(290) }
        assertTrue("199 " in AiTasks.chat(busy, emptyList()).user)
        assertFalse("000 " in AiTasks.chat(busy, emptyList()).user)
    }

    /** Selama servernya belum ada, pilihannya tidak tampil. */
    @Test fun tersembunyiTanpaServer() {
        assertEquals(AI_SERVER.isNotEmpty(), AiProvider.OPhoneLive in AiProvider.shown)
        assertTrue(AiProvider.DeepSeek in AiProvider.shown)
    }

    @Test fun hargaDariServer() {
        val good = """{"prices":{"1":{"bnd":2.5,"rupiah":25000,"was":29000},"2":{"bnd":16,"rupiah":199000},"3":{"bnd":32,"rupiah":399000}}}"""
        val p = PriceList.parse(good)!!
        assertEquals(Price(25_000, "2,50", 29_000), p[Plan.Month])
        assertEquals(Price(199_000, "16"), p[Plan.Year])
        assertEquals(Price(Plan.Lifetime.rupiah, Plan.Lifetime.ringgitBrunei), p[Plan.Lifetime])
        listOf("", "<html>", "{}", good.replace("399000", "3"), good.replace("\"3\"", "\"4\""), good.replace("199000", "\"gratis\"")).forEach { assertNull(it, PriceList.parse(it)) }
        assertNull(PriceList.parse(good.replace("29000", "20000"))!!.getValue(Plan.Month).was)
        assertEquals(Plan.Month.rupiah, PriceList.builtIn.getValue(Plan.Month).rupiah)
    }
}
