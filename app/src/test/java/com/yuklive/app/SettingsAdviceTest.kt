package com.yuklive.app

import com.yuklive.app.core.device.DeviceReport
import com.yuklive.app.core.device.SettingsAdvice.Note
import com.yuklive.app.core.device.advice
import com.yuklive.app.core.settings.Resolution
import com.yuklive.app.core.settings.StreamSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAdviceTest {
    private val strong = DeviceReport(hd = 480, fullHd = 240, uhd = 62, camera60 = true, uploadKbps = 40_000, pingMs = 20)
    private val normal = StreamSettings()

    @Test fun hpKuatTetapMemakaiPilihannya() {
        val a = strong.advice(normal, warm = false)
        assertTrue(a.matches(normal))
        assertTrue(a.notes.isEmpty())
        assertEquals(Resolution.UHD4K to 30, a.upTo)
        val smooth = normal.withFormat(Resolution.FHD1080, 60)
        assertTrue(strong.advice(smooth, warm = false).matches(smooth))
    }

    @Test fun hpLemahTurunKe720p() {
        val a = DeviceReport(hd = 95, fullHd = 45, uploadKbps = 30_000).advice(normal, warm = false)
        assertEquals(Resolution.HD720 to 30, a.resolution to a.fps)
        assertEquals(4_000, a.videoKbps)
        assertTrue(Note.WeakPhone in a.notes)
        assertNull(a.upTo)
        val weakest = DeviceReport(hd = 40, fullHd = 18, uploadKbps = 30_000).advice(normal, warm = false)
        assertEquals(Resolution.HD720 to 24, weakest.resolution to weakest.fps)
        // Tidak cukup tenaga untuk dua encoder: rekaman memakai gambar siaran.
        assertEquals(weakest.videoKbps, weakest.recordKbps)
    }

    @Test fun internetLambat() {
        val a = strong.copy(uploadKbps = 3_000).advice(normal, warm = false)
        assertEquals(Resolution.HD720, a.resolution)
        assertEquals(1_800, a.videoKbps)
        assertTrue(Note.SlowInternet in a.notes)
        val middle = strong.copy(uploadKbps = 9_000).advice(normal, warm = false)
        assertEquals(Resolution.FHD1080, middle.resolution)
        assertEquals(5_700, middle.videoKbps)
        assertEquals(600, strong.copy(uploadKbps = 700).advice(normal, warm = false).videoKbps)
    }

    @Test fun hpHangatDibuatRingan() {
        val a = strong.advice(normal.withFormat(Resolution.FHD1080, 60), warm = true)
        assertEquals(Resolution.FHD1080 to 30, a.resolution to a.fps)
        assertTrue(Note.Warm in a.notes)
        val hot4k = strong.advice(normal.withFormat(Resolution.UHD4K, 30), warm = true)
        assertEquals(Resolution.FHD1080 to 30, hot4k.resolution to hot4k.fps)
    }

    @Test fun duaOutputMembagiUpload() {
        val a = strong.copy(uploadKbps = 20_000).advice(normal.copy(dualOutput = true), warm = false)
        assertEquals(6_300, a.videoKbps)
        val weak = DeviceReport(hd = 200, fullHd = 100, uploadKbps = 50_000).advice(normal.copy(dualOutput = true), warm = false)
        assertEquals(Resolution.HD720, weak.resolution)
    }

    @Test fun tesYangGagalTidakMengubahApaPun() {
        val none = DeviceReport().advice(normal, warm = false)
        assertTrue(none.matches(normal))
        assertEquals(setOf(Note.NoInternet), none.notes)
        assertTrue(DeviceReport().advice(normal, warm = false, local = true).notes.isEmpty())
        val custom = normal.copy(videoBitrateKbps = 5_000)
        assertTrue(strong.advice(custom, warm = false).matches(custom))
    }

    @Test fun terapkan() {
        val a = strong.copy(uploadKbps = 9_000).advice(normal.copy(adaptiveBitrate = false), warm = false)
        val s = a.applyTo(normal.copy(adaptiveBitrate = false))
        assertTrue(s.adaptiveBitrate)
        assertTrue(a.matches(s))
        assertFalse(a.matches(normal))
    }
}
