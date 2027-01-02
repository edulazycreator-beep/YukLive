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

/** @param mic perangkatnya mengirim suara ke HP (bukan hanya pengeras suara). */
data class UsbGear(val id: Int, val name: String, val kind: UsbKind, val mic: Boolean = false)

/**
 * Jalur data USB ini membawa suara ke HP. Jalur isokron masuk yang hanya dipakai pengeras suara untuk
 * menyamakan tempo (jenis "feedback", atau cuma beberapa byte) tidak dihitung.
 */
internal fun carriesSound(direction: Int, attributes: Int, maxPacket: Int): Boolean =
    direction == UsbConstants.USB_DIR_IN && attributes and 0x03 == UsbConstants.USB_ENDPOINT_XFER_ISOC &&
        attributes shr 4 and 0x03 != 1 && maxPacket > 4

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
            emit(now())
            delay(EVERY_MS)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Yang tercolok saat ini. */
    fun now(): List<UsbGear> =
        runCatching { usb?.deviceList?.values.orEmpty().mapNotNull(::read).sortedWith(compareBy({ it.kind }, { it.id })) }.getOrDefault(emptyList())

    private fun read(d: UsbDevice): UsbGear? {
        val kind = usbKind(d.deviceClass, (0 until d.interfaceCount).map { d.getInterface(it).interfaceClass }) ?: return null
        return UsbGear(d.deviceId, runCatching { d.productName }.getOrNull()?.trim()?.ifEmpty { null } ?: "USB ${d.vendorId}:${d.productId}", kind, hasMic(d))
    }

    private fun hasMic(d: UsbDevice): Boolean = (0 until d.interfaceCount).map(d::getInterface).any { i ->
        i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && (0 until i.endpointCount).map(i::getEndpoint)
            .any { carriesSound(it.direction, it.attributes, it.maxPacketSize) }
    }

    private companion object {
        const val EVERY_MS = 1_500L
    }
}
