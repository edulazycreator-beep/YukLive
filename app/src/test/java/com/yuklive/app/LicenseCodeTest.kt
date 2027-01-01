package com.yuklive.app

import com.yuklive.app.core.license.DeviceCode
import com.yuklive.app.core.license.LicenseCode
import com.yuklive.app.core.license.Plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class LicenseCodeTest {
    private val keys = pair()
    private val phone = DeviceCode.of("9774d56d682e549c")
    private val today = 20_816L // 29 Desember 2026

    private fun pair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    /** Cara kerja pembuat kode: tanda tangan mentah r lalu s, masing-masing 32 byte. */
    private fun make(code: LicenseCode, by: KeyPair = keys): String {
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(by.private)
            update(code.payload())
            sign()
        }
        fun number(at: Int): Pair<ByteArray, Int> {
            val size = der[at + 1].toInt()
            val v = BigInteger(1, der.copyOfRange(at + 2, at + 2 + size)).toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            return ByteArray(32 - v.size) + v to at + 2 + size
        }
        val (r, next) = number(2)
        val (s, _) = number(next)
        return LicenseCode.write(code.payload(), r + s)
    }

    private fun code(plan: Plan = Plan.Year, days: Int = plan.days) = LicenseCode(plan, DeviceCode.parse(phone)!!, today, days)

    @Test fun kodeSahTerbaca() {
        repeat(50) {
            Plan.Paid.forEach { p -> assertEquals(code(p), LicenseCode.read(make(code(p)), keys.public)) }
        }
        assertEquals(today + 365, code().endDay)
        assertNull(code(Plan.Lifetime).endDay)
    }

    @Test fun ditempelBersamaPesannya() {
        val text = make(code())
        val chat = "Terima kasih! ID HP: $phone\nIni kodenya:\n${text.lowercase().replace("-", " - ")}\n\nSelamat live."
        assertEquals(code(), LicenseCode.read(chat.replace("opl1 - ", "opl1-"), keys.public))
        assertEquals(code(), LicenseCode.read(text.chunked(40).joinToString("\n"), keys.public))
    }

    @Test fun kodePalsuDitolak() {
        val good = make(code())
        assertNull(LicenseCode.read(make(code(), pair()), keys.public))
        // Satu huruf diganti di mana pun membuat kodenya tidak sah. Huruf terakhir hanya berisi satu bit yang tidak dipakai penuh.
        for (i in listOf(5, 9, 20, 60, 100, 130)) {
            val c = good[i].let { if (it == '-') return@let null else if (it == '7') '8' else '7' } ?: continue
            assertNull("$i", LicenseCode.read(good.replaceRange(i, i + 1, "$c"), keys.public))
        }
        assertNull(LicenseCode.read(good.dropLast(6), keys.public))
        assertNull(LicenseCode.read("OPL1-", keys.public))
        assertNull(LicenseCode.read(phone, keys.public))
        assertNull(LicenseCode.read("", keys.public))
    }

    @Test fun idHp() {
        assertTrue(phone, Regex("OPL(-[0-9A-HJKMNP-TV-Z]{4}){3}").matches(phone))
        assertEquals(phone, DeviceCode.format(DeviceCode.parse(phone)!!))
        assertEquals(DeviceCode.parse(phone), DeviceCode.parse(" " + phone.lowercase().replace("-", "") + "\n"))
        assertNotEquals(phone, DeviceCode.of("9774d56d682e549d"))
        assertEquals(DeviceCode.parse("OPL-0000-1111-0000"), DeviceCode.parse("OPL-OOOO-ILil-oooo"))
        assertNull(DeviceCode.parse("OPL-1234"))
        assertNull(DeviceCode.parse("OPL-UUUU-UUUU-UUUU"))
    }

    @Test fun kunciPublikDibaca() {
        val text = Base64.getMimeEncoder().encodeToString(keys.public.encoded)
        assertEquals(keys.public, LicenseCode.publicKey(text))
    }

    /** Balasan yang benar-benar dibuat oleh alat pembuat kode (halaman web), dengan kunci sekali pakai untuk pengujian. */
    @Test fun kodeDariAlatPembuatKode() {
        val key = LicenseCode.publicKey("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAExiNtm/8IMCaOtpESt8qgEKA2VJ1mFmLqYehJ5ffti/i4+2FgJk61QdEtCe3Ypd2jFA5c+3Ks4wEsBjNW2NoGjw==")
        val month = "Terima kasih sudah membeli OPhoneLive!\n\nPaket: 1 Bulan, berlaku sampai 27 Januari 2027\nHP: OPL-7K2M-9XQ4-1PRD\n\nCara memakai:\n1. Salin seluruh pesan ini.\n2. Buka OPhoneLive > Pengaturan > Lisensi > Tukarkan lisensi.\n3. Tempel, lalu tukarkan.\n\nKode ini hanya berlaku untuk HP di atas.\n\nOPL1-040G7-K2M9X-Q41PR-D05N0-07QG0-GPRCH-J35VD-P911F-PRG6G-90CR4-5FRY1-95ZJZ-NQKYK-9MTDH-FGVKH-437ZM-ZDRN5-N9DZR-H1EQD-4S2MD-RRZAJ-Q1EF1-ND3M1-M8HMQ-WG7CY"
        val year = "OPL1-04107-K2M9X-Q41PR-D05N0-32ZYM-RJR41-QZ7Y5-KKY4G-DDFJA-GTTQX-J7EB2-PSHD0-RKPFG-164HN-RN3WZ-RQN57-PCD2Z-QX5B4-K45HK-4T519-P1GTQ-BMM84-0NS8S-EC847-ZMTR0"
        val lifetime = "OPL1-041GZ-ZZZ00-00ABC-D05N0-0040G-GWH8G-11FQT-J64BQ-XYRA7-FJ5CB-SS188-96796-6G9WZ-9CRE2-RSYW5-QAE7W-9FP6B-VA69J-RK5TV-G8AP9-FBZ15-2ZWM9-0S127-PQVRA-R37E6"
        val first = DeviceCode.parse("OPL-7K2M-9XQ4-1PRD")!!
        assertEquals(LicenseCode(Plan.Month, first, today, 30), LicenseCode.read(month, key))
        assertEquals(LicenseCode(Plan.Year, first, today, 395), LicenseCode.read(year, key))
        assertEquals(LicenseCode(Plan.Lifetime, DeviceCode.parse("OPL-ZZZZ-0000-ABCD")!!, today, 0), LicenseCode.read(lifetime, key))
        assertNull(LicenseCode.read(month, keys.public))
    }

    /** Kode tanpa ID HP, dibuat halaman pengaturan server dengan kunci sekali pakai. */
    @Test fun kodeTanpaIdHp() {
        val free = LicenseCode(Plan.Month, DeviceCode.parse(phone)!!, today, 30, voucher = true)
        assertEquals(free, LicenseCode.read(make(free), keys.public))
        assertNotEquals(LicenseCode.read(make(code(Plan.Month)), keys.public), LicenseCode.read(make(free), keys.public))
        val made = LicenseCode.read("OPL1-080RB-YG6ZK-A1WS6-X05N0-07K21-E0KE3-G27MP-6G5JT-7K4DR-X1GEJ-AZ82E-53D5Y-73E7K-BYB36-1PT9W-ARVA1-2D8NR-HVG0M-BG39C-VG14M-X014F-2HHM8-84E71-WHNJD-JZG8G", LicenseCode.publicKey("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE3EBb3X4dA/MhvHKoPS06Ts4rXKAhOk7Xg23rJA9gv7cEJKYoa6CxMTe3kad27Fr/Hr8Y5wxa3XCANR6/ri9krA=="))!!
        assertTrue(made.voucher)
        assertEquals(Plan.Month to 30, made.plan to made.days)
    }

    @Test fun kodePromo() {
        assertEquals("2027_baru", com.yuklive.app.core.license.PromoCode.clean(" 2027_baru\n"))
        assertEquals("VIP-1", com.yuklive.app.core.license.PromoCode.clean("VIP-1"))
        listOf("", "ab", "_awal", "a".repeat(25), "halo!", "kode.promo").forEach { assertNull(it, com.yuklive.app.core.license.PromoCode.clean(it)) }
        // Jawaban server yang sebenarnya, dengan kunci sekali pakai.
        val code = "OPL1-080TX-2KFP6-7AHAW-V05N0-01VTT-JFBAS-75DFJ-8MS64-55HSD-YBFP0-K0SBE-AZ9HW-07R47-2BZKS-CG26N-EXGXE-0E6AJ-893QR-BSJR2-8ZSWH-GNNAG-ZVN6S-2J63K-40ER4-A55JR"
        val a = com.yuklive.app.core.license.LicenseServer.answer(200, """{"code":"$code","days":7,"start":20816}""")
        assertEquals(20816L to 7, a.start to a.days)
        val read = LicenseCode.read(a.code!!, LicenseCode.publicKey("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE6QHVO4htCkUDtdj5322wNmsI3OMW2SUSbzEli2rLgFofcqZ3wzvM6JMyqZK0Pgu9zY6YvCer9OpcT0TYFI4Q6g=="))!!
        assertTrue(read.voucher)
        assertEquals(Plan.Month to 7, read.plan to read.days)
        assertEquals("promoFull", com.yuklive.app.core.license.LicenseServer.answer(409, """{"error":{"code":"promoFull","message":"x"}}""").problem)
    }

    /** Kunci yang salah ketik akan membuka semua fitur PRO tanpa ada yang tahu. */
    @Test fun kunciPenjualTerbaca() {
        val key = LicenseCode.publicKey(com.yuklive.app.core.license.LICENSE_PUBLIC_KEY)
        assertEquals("EC", key.algorithm)
        assertNull(LicenseCode.read(make(code()), key))
    }

    @Test fun `uji coba hanya ditawarkan kalau servernya menyebut`() {
        assertEquals(7, com.yuklive.app.core.license.PriceList.trialOf("""{"prices":{},"trial":7}"""))
        assertEquals(0, com.yuklive.app.core.license.PriceList.trialOf("""{"prices":{}}"""))
        assertEquals(0, com.yuklive.app.core.license.PriceList.trialOf("""{"trial":900}"""))
        assertEquals(0, com.yuklive.app.core.license.PriceList.trialOf("rusak"))
    }

    @Test fun `watermark hanya di paket Gratis`() {
        val free = com.yuklive.app.core.license.LicenseState("OPL-0000-0000-0001")
        assertTrue(free.marked)
        assertFalse(free.copy(plan = Plan.Month, trial = true).marked)
        assertFalse(free.copy(plan = Plan.Lifetime).marked)
        assertFalse(free.copy(open = true).marked)
        assertTrue(free.copy(trialEnded = true).marked)
    }

    @Test fun `daftar paket hilang setelah membeli dan muncul lagi menjelang habis`() {
        val free = com.yuklive.app.core.license.LicenseState("OPL-0000-0000-0001")
        assertTrue(free.showsPlans(100))
        assertTrue(free.copy(plan = Plan.Month, trial = true, lastDay = 200).showsPlans(100))
        assertTrue(free.copy(plan = Plan.Month, promo = true, lastDay = 200).showsPlans(100))
        assertFalse(free.copy(plan = Plan.Year, lastDay = 200).showsPlans(100))
        assertTrue(free.copy(plan = Plan.Year, lastDay = 106).showsPlans(100))
        assertFalse(free.copy(plan = Plan.Lifetime).showsPlans(100))
    }

    @Test fun `kredit AI tiap paket dibaca dari server`() {
        val q = com.yuklive.app.core.license.PriceList.quotasOf("""{"quota":{"1":{"credits":60,"minutes":120},"2":{"credits":0,"minutes":0}}}""")
        assertEquals(mapOf(Plan.Month to com.yuklive.app.core.license.PlanQuota(60, 120)), q)
        assertTrue(com.yuklive.app.core.license.PriceList.quotasOf("{}").isEmpty())
    }
}
