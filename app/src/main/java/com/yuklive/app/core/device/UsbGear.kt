package com.yuklive.app.core.device

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

enum class UsbKind { Capture, Audio, Other }

data class UsbGear(val id: Int, val name: String, val kind: UsbKind)

/** Jenis perangkat dari kelas USB-nya; null = hub, yang tidak perlu ditampilkan. Kartu yang punya gambar dan suara = capture card. */
internal fun usbKind(deviceClass: Int, interfaces: Collection<Int>): UsbKind? = when {
    deviceClass == UsbConstants.USB_CLASS_HUB || UsbConstants.USB_CLASS_HUB in interfaces -> null
    deviceClass == UsbConstants.USB_CLASS_VIDEO || UsbConstants.USB_CLASS_VIDEO in interfaces -> UsbKind.Capture
    deviceClass == UsbConstants.USB_CLASS_AUDIO || UsbConstants.USB_CLASS_AUDIO in interfaces -> UsbKind.Audio
    else -> UsbKind.Other
}

/**
 * Perangkat USB yang dikenali HP, untuk daftar Kesiapan. Hanya melihat daftar colokan, tanpa membuka perangkatnya,
 * jadi tetap terlihat walau izinnya belum diberikan. Diperiksa berkala karena sebagian HP tidak mengabarkan colokan.
 */
@Singleton
class UsbGearMonitor @Inject constructor(@ApplicationContext context: Context) {
    private val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    val gear: Flow<List<UsbGear>> = flow {
        while (true) {
            emit(runCatching { usb?.deviceList?.values.orEmpty().mapNotNull(::read).sortedWith(compareBy({ it.kind }, { it.id })) }.getOrDefault(emptyList()))
            delay(EVERY_MS)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private fun read(d: UsbDevice): UsbGear? {
        val kind = usbKind(d.deviceClass, (0 until d.interfaceCount).map { d.getInterface(it).interfaceClass }) ?: return null
        return UsbGear(d.deviceId, runCatching { d.productName }.getOrNull()?.trim()?.ifEmpty { null } ?: "USB ${d.vendorId}:${d.productId}", kind)
    }

    private companion object {
        const val EVERY_MS = 1_500L
    }
}
