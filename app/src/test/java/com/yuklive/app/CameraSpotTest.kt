package com.yuklive.app

import com.yuklive.app.video.phone.spotCenter
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraSpotTest {
    @Test fun `titik fokus mengikuti cermin dan sensor terbalik`() {
        assertEquals(2000 to 1500, spotCenter(0.5f, 0.5f, 4000, 3000, mirrored = false, upsideDown = false))
        // 16:9 di tengah sensor 4:3: tinggi 2250, mulai di 375.
        assertEquals(1000 to 375, spotCenter(0.25f, 0f, 4000, 3000, mirrored = false, upsideDown = false))
        assertEquals(3000 to 375, spotCenter(0.25f, 0f, 4000, 3000, mirrored = true, upsideDown = false))
        assertEquals(3000 to 2625, spotCenter(0.25f, 0f, 4000, 3000, mirrored = false, upsideDown = true))
    }
}
