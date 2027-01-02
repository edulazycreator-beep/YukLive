package com.yuklive.app.video

import android.hardware.usb.UsbDevice

/**
 * Jatah jalur USB tiap capture card (cpp/uvc/src/budget.c). Satuannya byte per mikroframe; USB 2.0 mengirim 8000
 * mikroframe per detik. Kartu murah memesan 3072 untuk resolusi apa pun, padahal yang tersedia hanya sekitar 6000
 * untuk semuanya.
 */
internal object UsbShare {
    private val ready: Boolean by lazy {
        // Pustaka native yang gagal dimuat melempar Error, bukan Exception.
        try {
            listOf("jpeg-turbo212", "usb1.0", "uvc").forEach(System::loadLibrary)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Nama perangkat di Android: /dev/bus/usb/<jalur>/<alamat>. */
    private fun address(d: UsbDevice) = d.deviceName.substringAfterLast('/').toIntOrNull() ?: -1

    /**
     * Berlaku mulai kartu [d] diputar berikutnya. [limit] = paling besar yang boleh dipesan (0 = bebas), [floor] = kalau
     * yang tersisa lebih kecil dari ini, lebih baik gagal.
     */
    fun assign(d: UsbDevice, limit: Int, floor: Int) {
        if (ready) runCatching { set(address(d), limit, floor) }
    }

    /** Hasilnya: yang didapat (0 = tidak kebagian) dan yang diminta kartunya. null = belum diputar, atau tidak diketahui. */
    fun result(d: UsbDevice): Pair<Int, Int>? {
        if (!ready) return null
        val v = runCatching { get(address(d)) }.getOrDefault(-1)
        return if (v < 0) null else (v and 0xffff) to (v shr 16)
    }

    @JvmStatic private external fun set(address: Int, limit: Int, floor: Int)
    @JvmStatic private external fun get(address: Int): Int
}

/**
 * Jatah tiap kartu kalau ada [cards] kartu. Dua kartu biasanya muat apa adanya; baru dibagi kalau ternyata ada yang
 * tidak kebagian ([full]). 1300 masih 10 MB per detik, cukup untuk MJPEG 720p 30 fps.
 */
internal fun usbLimit(cards: Int, full: Boolean): Int = when {
    cards >= 4 -> 1_300
    cards == 3 -> 1_800
    cards == 2 && full -> 2_700
    else -> 0
}
