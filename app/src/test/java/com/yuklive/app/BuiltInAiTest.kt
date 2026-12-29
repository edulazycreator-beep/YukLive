package com.yuklive.app

import com.yuklive.app.ai.AI_SERVER
import com.yuklive.app.ai.AiAccess
import com.yuklive.app.ai.AiCustom
import com.yuklive.app.ai.AiException
import com.yuklive.app.ai.AiPack
import com.yuklive.app.ai.AiProblem
import com.yuklive.app.ai.AiProtocol
import com.yuklive.app.ai.AiQuota
import com.yuklive.app.ai.AiTasks
import com.yuklive.app.core.license.LicenseServer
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
               "packs":[{"credits":100,"minutes":0,"rupiah":20000,"usd":1.29},{"credits":0,"minutes":600,"rupiah":60000}],
               "custom":{"creditRupiah":20000,"creditUsd":1.29,"hourRupiah":6000,"hourUsd":0.39},"ai":true}""",
        )
        assertEquals(159, q.credits)
        assertEquals(7199, q.seconds)
        assertEquals(20_846L, q.renews)
        assertEquals(3, q.cost["titles"])
        assertEquals(listOf(AiPack(100, 0, 20_000, 1.29), AiPack(0, 600, 60_000)), q.packs)
        assertEquals(AiPack(150, 120, 42_000, 2.72), q.custom!!.pack(150, 2))
        assertNull(AiQuota.parse("""{"left":{"credits":0,"creditsTotal":0,"seconds":0,"secondsTotal":0},"custom":{"creditRupiah":0,"hourRupiah":0}}""").custom)
        assertNull(AiQuota.parse("""{"left":{"credits":0,"creditsTotal":0,"seconds":0,"secondsTotal":0,"renews":0},"packs":null}""").renews)
    }

    /** Nama fiturnya harus sama dengan daftar biaya di server/store.go. */
    @Test fun namaFiturUntukKredit() {
        assertEquals("titles", AiTasks.titles("", said).task)
        assertEquals("clips", AiTasks.clips(said).task)
        assertEquals("chat", AiTasks.chat(emptyList(), said).task)
        assertEquals("overlay", AiTasks.overlay("x", 1f, emptyList()).task)
        val call = AiProtocol.ask(AiAccess("OPL1-ABC", "OPL-1"), AiTasks.chat(emptyList(), said))
        assertEquals("chat", call.headers["X-OPL-Task"])
        assertEquals("Bearer OPL1-ABC", call.headers["Authorization"])
        assertEquals("OPL-1", call.headers["X-OPL-Device"])
        assertEquals("$AI_SERVER/v1/chat/completions", call.url)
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

    /** Dibulatkan ke atas, dan sama dengan hitungan di halaman penjual (server/admin.html). */
    @Test fun hargaJumlahBebas() {
        val c = AiCustom(20_000, 1.29, 6_000, 0.39)
        assertEquals(20_000, c.pack(100, 0).rupiah)
        assertEquals(500, c.pack(1, 0).rupiah)
        assertEquals(6_500, c.pack(1, 1).rupiah)
        assertEquals(0.02, c.pack(1, 0).dollars, 1e-9)
        assertEquals(20_000_000, c.pack(99_999, 0).rupiah)
    }

    @Test fun jawabanDanPenolakanServer() {
        fun ask(finish: String, text: String) = AiProtocol.parseAnswer("""{"choices":[{"message":{"role":"assistant","content":"$text"},"finish_reason":"$finish"}]}""")
        assertEquals("ok", ask("stop", "ok"))
        fun problem(block: () -> Unit) = try { block(); null } catch (e: AiException) { e.problem }
        assertEquals(AiProblem.TooLong, problem { ask("length", "sepa") })
        assertEquals(AiProblem.BadAnswer, problem { ask("stop", "") })
        assertEquals(AiProblem.BadAnswer, problem { AiProtocol.parseAnswer("<html>") })
        val said = """{"error":{"code":"used","message":"kode ini sudah dipakai di HP lain"}}"""
        assertEquals(AiProblem.Rejected, AiProtocol.problem(409, said).problem)
        assertEquals("kode ini sudah dipakai di HP lain", AiProtocol.problem(409, said).detail)
        assertEquals(AiProblem.NoCredit, AiProtocol.problem(402, "").problem)
        assertEquals(AiProblem.Server, AiProtocol.problem(503, "<html>").problem)
    }

    @Test fun jawabanPenukaranKode() {
        assertEquals(LicenseServer.Answer(20_816, 30, null), LicenseServer.answer(200, """{"days":30,"start":20816}"""))
        assertEquals("used", LicenseServer.answer(409, """{"error":{"code":"used","message":"x"}}""").problem)
        assertEquals("server", LicenseServer.answer(502, "{}").problem)
    }

    @Test fun hargaDariServer() {
        val good = """{"prices":{"1":{"usd":1.79,"rupiah":25000,"was":29000},"2":{"usd":12.99,"rupiah":199000},"3":{"usd":24.99,"rupiah":399000}}}"""
        val p = PriceList.parse(good)!!
        assertEquals(Price(25_000, 1.79, 29_000), p[Plan.Month])
        assertEquals(Price(199_000, 12.99), p[Plan.Year])
        assertEquals(Price(Plan.Lifetime.rupiah, Plan.Lifetime.dollars), p[Plan.Lifetime])
        listOf("", "<html>", "{}", good.replace("399000", "3"), good.replace("\"3\"", "\"4\""), good.replace("199000", "\"gratis\"")).forEach { assertNull(it, PriceList.parse(it)) }
        assertNull(PriceList.parse(good.replace("29000", "20000"))!!.getValue(Plan.Month).was)
        assertEquals(Plan.Month.rupiah, PriceList.builtIn.getValue(Plan.Month).rupiah)
    }
}
