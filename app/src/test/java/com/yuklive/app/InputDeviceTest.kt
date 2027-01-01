package com.yuklive.app

import com.yuklive.app.audio.InputDevice
import com.yuklive.app.audio.InputKind
import com.yuklive.app.audio.numberOf
import com.yuklive.app.audio.onePhoneMic
import org.junit.Assert.assertEquals
import org.junit.Test

class InputDeviceTest {
    @Test fun `mikrofon HP tampil sekali dan perangkat kembar diberi nomor`() {
        val all = listOf(
            InputDevice(9, "USB-Audio - A", InputKind.Usb), InputDevice(3, "ALI-NX1", InputKind.Phone), InputDevice(4, "ALI-NX1", InputKind.Phone),
            InputDevice(7, "USB-Audio - B", InputKind.Usb), InputDevice(8, "USB-Audio - HDMI", InputKind.Capture),
        ).onePhoneMic()
        assertEquals(listOf(3, 9, 7, 8), all.map { it.id })
        assertEquals(listOf(0, 1, 2, 0), all.map(all::numberOf))
    }
}
