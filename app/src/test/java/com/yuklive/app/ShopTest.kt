package com.yuklive.app

import com.yuklive.app.core.license.Offer
import com.yuklive.app.core.license.Owned
import com.yuklive.app.core.license.OwnedNote
import com.yuklive.app.core.license.Plan
import com.yuklive.app.core.license.PlayIds
import com.yuklive.app.feature.license.savedPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShopTest {
    private val day = 86_400_000L
    private val now = 20_500 * day
    private val sub = Owned(lifetime = false, plan = Plan.Quarter, token = "abc.DEF-1|x", renews = true, doubled = false)

    @Test fun `catatan pembelian kembali utuh`() {
        assertEquals(sub, OwnedNote.read(OwnedNote.write(sub, now), now + day))
        val unknown = sub.copy(plan = null, renews = false)
        assertEquals(unknown, OwnedNote.read(OwnedNote.write(unknown, now), now))
        assertEquals("GP1.s.abc.DEF-1|x", sub.pass)
    }

    @Test fun `langganan yang lama tidak diperiksa berakhir, Selamanya tidak`() {
        assertNull(OwnedNote.read(OwnedNote.write(sub, now), now + 15 * day))
        assertNull(OwnedNote.read(OwnedNote.write(sub, now), now - 2 * day))
        val forever = sub.copy(lifetime = true, plan = Plan.Lifetime)
        assertEquals(forever, OwnedNote.read(OwnedNote.write(forever, now), now + 900 * day))
        assertNull(OwnedNote.read(null, now))
        assertNull(OwnedNote.read("rusak", now))
    }

    @Test fun `ID paket dasar`() {
        assertEquals(Plan.Quarter, PlayIds.planOf("3-bulan"))
        assertNull(PlayIds.planOf(null))
        assertEquals(setOf(Plan.Month, Plan.Quarter, Plan.Year), PlayIds.BasePlans.keys)
    }

    @Test fun `hemat dibanding bulanan`() {
        val o = mapOf(Plan.Month to Offer("Rp49.000", 49_000_000_000, "IDR"), Plan.Quarter to Offer("Rp129.000", 129_000_000_000, "IDR"), Plan.Year to Offer("US$22.99", 22_990_000, "USD"))
        assertEquals(12, savedPercent(Plan.Quarter, o))
        assertEquals(0, savedPercent(Plan.Year, o)) // mata uang berbeda
        assertEquals(0, savedPercent(Plan.Month, o))
    }
}
