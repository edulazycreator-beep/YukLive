package com.yuklive.app

import com.yuklive.app.overlay.timeOfCopy
import com.yuklive.app.core.device.usbKind
import com.yuklive.app.core.device.UsbKind
import com.yuklive.app.audio.usbInUse
import com.yuklive.app.audio.original
import com.yuklive.app.audio.micInUse
import com.yuklive.app.audio.MixerState
import com.yuklive.app.audio.InputDevice
import com.yuklive.app.audio.InputKind
import com.yuklive.app.audio.numberOf
import com.yuklive.app.audio.onePhoneMic
import org.junit.Assert.assertEquals
import org.junit.Test

class InputDeviceTest {
    private fun state(devices: List<InputDevice>) = MixerState(inputDevices = devices, noiseSuppressionAvailable = false)

    @Test fun `mikrofon HP tampil sekali dan hanya nama yang sama diberi nomor`() {
        val all = listOf(
            InputDevice(9, "USB-Audio - A", InputKind.Usb), InputDevice(3, "ALI-NX1", InputKind.Phone), InputDevice(4, "ALI-NX1", InputKind.Phone),
            InputDevice(7, "USB-Audio - B", InputKind.Usb), InputDevice(8, "USB-Audio - HDMI", InputKind.Capture),
        ).onePhoneMic()
        assertEquals(listOf(3, 9, 7, 8), all.map { it.id })
        assertEquals(listOf(0, 0, 0, 0), all.map(all::numberOf))
        assertEquals(listOf("A", "B", "HDMI"), all.drop(1).map { it.original })
        val twins = listOf(InputDevice(1, "USB-Audio - A", InputKind.Usb), InputDevice(2, "USB-Audio - A", InputKind.Usb))
        assertEquals(listOf(1, 2), twins.map(twins::numberOf))
    }

    @Test fun `nama kanal mengikuti masukan yang dipakai`() {
        val phone = InputDevice(3, "ALI-NX1", InputKind.Phone)
        val headset = InputDevice(5, "Headset", InputKind.Headset)
        val card = InputDevice(9, "USB-Audio - Mixer", InputKind.Usb)
        assertEquals(phone, state(listOf(phone)).micInUse())
        assertEquals(headset, state(listOf(phone, headset)).micInUse())
        // Otomatis dengan soundcard: soundcard di kanal USB, mikrofonnya tetap milik HP.
        val auto = state(listOf(phone, headset, card))
        assertEquals(phone, auto.micInUse())
        assertEquals(card, auto.usbInUse())
        val picked = auto.copy(micDeviceId = 9)
        assertEquals(card, picked.micInUse())
        assertEquals(null, picked.usbInUse())
    }

    @Test fun `jenis perangkat USB`() {
        assertEquals(UsbKind.Capture, usbKind(239, listOf(14, 14, 1, 1)))
        assertEquals(UsbKind.Audio, usbKind(0, listOf(1, 1, 3)))
        assertEquals(UsbKind.Other, usbKind(0, listOf(8)))
        assertEquals(null, usbKind(9, listOf(9)))
    }

    @Test fun `nama file cadangan`() {
        assertEquals(1798813233000L, "1798813233000.json".timeOfCopy())
        assertEquals(0L, "1798813233000.json.tmp".timeOfCopy())
    }
}
