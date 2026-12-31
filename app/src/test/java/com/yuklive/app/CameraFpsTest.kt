package com.yuklive.app

import com.yuklive.app.video.pickFpsRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraFpsTest {
    private val phone = listOf(5 to 15, 15 to 15, 10 to 20, 15 to 30, 24 to 24, 30 to 30)

    /** Siaran 60 fps dengan kamera yang paling cepat 30: tetap 30, bukan pilihan pertama di daftar. */
    @Test fun kameraTanpa60() = assertEquals(30 to 30, pickFpsRange(phone, 60))

    @Test fun yangTersediaDipakai() {
        assertEquals(60 to 60, pickFpsRange(phone + (30 to 60) + (60 to 60), 60))
        assertEquals(30 to 30, pickFpsRange(phone + (60 to 60), 30))
        assertEquals(24 to 24, pickFpsRange(phone, 25))
    }

    @Test fun daftarAneh() {
        assertEquals(30 to 30, pickFpsRange(listOf(15 to 30, 30 to 30), 24))
        assertNull(pickFpsRange(emptyList(), 30))
    }
}
