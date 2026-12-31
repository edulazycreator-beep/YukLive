package com.yuklive.app

import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerDefaults
import com.yuklive.app.overlay.usbSlot
import com.yuklive.app.overlay.videoKey
import com.yuklive.app.video.UvcFormat
import com.yuklive.app.video.UvcSize
import com.yuklive.app.video.findUvcFormat
import com.yuklive.app.video.usefulFps
import com.yuklive.app.video.uvcRateChoices
import com.yuklive.app.video.uvcRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UvcModeTest {
    private val card = listOf(
        UvcFormat(3840, 2160, 30, true), UvcFormat(3840, 2160, 60, true), UvcFormat(1920, 1080, 59, true), UvcFormat(1920, 1080, 30, true),
        UvcFormat(1920, 1080, 30, false), UvcFormat(1280, 720, 50, true), UvcFormat(720, 480, 30, true), UvcFormat(640, 480, 30, true),
    )

    @Test fun fpsDi24Sampai60() {
        assertEquals(listOf(60, 50, 30, 25, 24), usefulFps(listOf(120, 60, 50, 30, 25, 24, 20, 10, 5)))
        assertEquals(listOf(20), usefulFps(listOf(5, 20)))
        assertEquals(listOf(120), usefulFps(listOf(120)))
        assertEquals(listOf(1), usefulFps(emptyList()))
    }

    @Test fun pilihanMengikutiCaptureCard() {
        assertEquals(setOf(30, 60), uvcRates(card, UvcSize.Uhd))
        assertEquals(setOf(30, 60), uvcRates(card, UvcSize.P1080))
        assertEquals(setOf(30), uvcRates(card, UvcSize.P1080, mjpeg = false))
        assertEquals(emptySet<Int>(), uvcRates(card, UvcSize.Dci))
    }

    @Test fun mencariFormat() {
        assertEquals(UvcFormat(3840, 2160, 60, true), findUvcFormat(card, UvcSize.Uhd, 60))
        assertEquals(UvcFormat(1920, 1080, 59, true), findUvcFormat(card, UvcSize.P1080, 60))
        assertEquals(UvcFormat(1920, 1080, 30, true), findUvcFormat(card, UvcSize.P1080, 30))
        assertEquals(UvcFormat(1920, 1080, 30, false), findUvcFormat(card, UvcSize.P1080, 30, mjpeg = false))
        // YUY2 di resolusi besar: fps rendahnya tetap bisa dipilih, tapi tidak muncul untuk MJPEG.
        val raw = card + UvcFormat(1280, 720, 10, false) + UvcFormat(1280, 720, 10, true)
        assertEquals(UvcFormat(1280, 720, 10, false), findUvcFormat(raw, UvcSize.P720, 30, mjpeg = false))
        assertEquals(listOf(10, 24, 25, 30, 50, 60), uvcRateChoices(raw, UvcSize.P720, false))
        assertEquals(listOf(24, 25, 30, 50, 60), uvcRateChoices(raw, UvcSize.P720, true))
        // Fps yang diminta tidak ada: yang terdekat.
        assertEquals(UvcFormat(1280, 720, 50, true), findUvcFormat(card, UvcSize.P720, 30))
        assertEquals(UvcFormat(720, 480, 30, true), findUvcFormat(card, UvcSize.P480, 30))
        assertNull(findUvcFormat(card, UvcSize.P1440, 30))
    }

    /** Layer lama tanpa alamat tetap memakai slot A; slot lain punya inputnya sendiri. */
    @Test fun slotPerLayer() {
        val old = LayerDefaults.video(SourceKind.Usb, null, "x")
        assertEquals(0, old.usbSlot)
        assertEquals(old.videoKey, old.copy(mediaUri = "usb_a").videoKey)
        assertEquals(2, old.copy(mediaUri = "usb_c").usbSlot)
        assertEquals(4, listOf("usb_a", "usb_b", "usb_c", "usb_d").map { old.copy(mediaUri = it).videoKey }.toSet().size)
    }
}
