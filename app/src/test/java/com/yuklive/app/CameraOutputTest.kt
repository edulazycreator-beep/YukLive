package com.yuklive.app

import com.yuklive.app.video.phone.clockOffset
import com.yuklive.app.video.phone.splitAvcConfig
import com.yuklive.app.video.phone.spotCenter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraOutputTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun `sps dan pps dipisah lengkap dengan kode awalnya`() {
        val (sps, pps) = splitAvcConfig(bytes(0, 0, 0, 1, 0x67, 0x42, 9, 0, 0, 0, 1, 0x68, 0xCE, 7))!!
        assertArrayEquals(bytes(0, 0, 0, 1, 0x67, 0x42, 9), sps)
        assertArrayEquals(bytes(0, 0, 0, 1, 0x68, 0xCE, 7), pps)
    }

    @Test fun `kode awal pendek dan data tanpa pps`() {
        assertArrayEquals(bytes(0, 0, 1, 0x68, 5), splitAvcConfig(bytes(0, 0, 1, 0x67, 4, 0, 0, 1, 0x68, 5))!!.second)
        assertNull(splitAvcConfig(bytes(0, 0, 0, 1, 0x67, 4)))
        assertNull(splitAvcConfig(ByteArray(0)))
    }

    @Test fun `jam kamera disamakan dengan jam suara`() {
        assertEquals(0L, clockOffset(ptsUs = 9_960_000, monoUs = 10_000_000, bootUs = 90_000_000))
        assertEquals(-80_000_000L, clockOffset(ptsUs = 89_960_000, monoUs = 10_000_000, bootUs = 90_000_000))
        assertEquals(9_999_000L, clockOffset(ptsUs = 1_000, monoUs = 10_000_000, bootUs = 90_000_000))
    }

    @Test fun `titik fokus mengikuti cermin dan sensor terbalik`() {
        assertEquals(2000 to 1500, spotCenter(0.5f, 0.5f, 4000, 3000, mirrored = false, upsideDown = false))
        // 16:9 di tengah sensor 4:3: tinggi 2250, mulai di 375.
        assertEquals(1000 to 375, spotCenter(0.25f, 0f, 4000, 3000, mirrored = false, upsideDown = false))
        assertEquals(3000 to 375, spotCenter(0.25f, 0f, 4000, 3000, mirrored = true, upsideDown = false))
        assertEquals(3000 to 2625, spotCenter(0.25f, 0f, 4000, 3000, mirrored = false, upsideDown = true))
    }
}
