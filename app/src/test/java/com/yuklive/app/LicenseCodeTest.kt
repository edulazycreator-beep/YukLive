package com.yuklive.app

import com.yuklive.app.core.license.DeviceCode
import com.yuklive.app.core.license.LicenseCode
import com.yuklive.app.core.license.Plan
import org.junit.Assert.assertEquals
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
}
