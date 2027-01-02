package com.yuklive.app

import com.yuklive.app.audio.missingSound
import com.yuklive.app.audio.usbSoundKind
import com.yuklive.app.core.device.carriesSound
import com.yuklive.app.core.device.UsbGear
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

    @Test fun `capture card dan soundcard dibedakan`() {
        val lcore = UsbGear(1, "LCORE 2.0", UsbKind.Capture, mic = true)
        val scarlett = UsbGear(2, "Scarlett Solo USB", UsbKind.Audio, mic = true)
        val both = listOf(lcore, scarlett)
        assertEquals(InputKind.Capture, usbSoundKind("LCORE 2.0", both))
        assertEquals(InputKind.Usb, usbSoundKind("Scarlett Solo USB", both))
        assertEquals(InputKind.Usb, usbSoundKind("Scarlett Solo", both))
        // Nama lain: dilihat dari kata dan dari sisa yang tercolok.
        assertEquals(InputKind.Capture, usbSoundKind("USB3 HDMI", both))
        assertEquals(InputKind.Capture, usbSoundKind("Mic", listOf(lcore)))
        assertEquals(InputKind.Usb, usbSoundKind("Mic", both))

        val card = InputDevice(8, "USB-Audio - LCORE 2.0", InputKind.Capture)
        val sound = InputDevice(9, "USB-Audio - Scarlett Solo USB", InputKind.Usb)
        assertEquals(listOf(scarlett), missingSound(both, listOf(card)))
        assertEquals(emptyList<UsbGear>(), missingSound(both, listOf(card, sound)))
        assertEquals(emptyList<UsbGear>(), missingSound(listOf(scarlett.copy(mic = false)), emptyList()))

        // Keduanya tercolok: soundcard jadi mikrofon, capture card di kanal USB.
        val phone = InputDevice(3, "ALI-NX1", InputKind.Phone)
        val auto = state(listOf(phone, card, sound))
        assertEquals(listOf(sound, card), listOf(auto.micInUse(), auto.usbInUse()))
        val onCard = auto.copy(micDeviceId = 8)
        assertEquals(listOf(card, sound), listOf(onCard.micInUse(), onCard.usbInUse()))
        val onPhone = auto.copy(micDeviceId = 3)
        assertEquals(listOf(phone, card), listOf(onPhone.micInUse(), onPhone.usbInUse()))
    }

    @Test fun `jalur suara USB masuk`() {
        assertEquals(true, carriesSound(0x80, 0x05, 294))
        assertEquals(false, carriesSound(0x80, 0x11, 4))
        assertEquals(false, carriesSound(0x00, 0x05, 294))
        assertEquals(false, carriesSound(0x80, 0x03, 64))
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
