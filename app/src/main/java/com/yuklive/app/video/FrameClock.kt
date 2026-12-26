package com.yuklive.app.video

/**
 * Menentukan kapan gambar siaran dibuat saat kamera HP tidak dipakai. Selama input utamanya (capture
 * card, NDI, …) mengirim gambar, siaran mengikuti iramanya supaya tidak ada jeda tambahan. Kalau input
 * itu diam atau tidak ada, waktu berjalan sendiri sesuai fps siaran. Semua waktu dalam nanodetik;
 * dipakai dari satu thread.
 */
class FrameClock {
    var interval = 1_000_000_000L / 30

    private var next = 0L
    private var last = 0L
    private var lastInput = 0L

    /** Rata-rata jarak antar gambar dari input; 0 = belum diketahui atau terlalu jarang. */
    private var period = 0L

    /** Input utama mengirim gambar. @return true = buat gambar siaran sekarang. */
    fun onInput(now: Long): Boolean {
        val d = now - lastInput
        period = if (lastInput == 0L || d > SLOWEST) 0L else if (period == 0L) d else (period * 7 + d) / 8
        lastInput = now
        // Toleransi seperempat jarak: irama input tidak pernah persis.
        if (next != 0L && now < next - interval / 4) return false
        advance(now)
        return true
    }

    /** Sisa waktu sampai gambar berikutnya harus dibuat sendiri; 0 = sekarang. */
    fun wait(now: Long): Long {
        if (last == 0L) return 0L
        // Selama input lancar, gambarnya ditunggu dan tidak disela. Lewat dua kali jaraknya = input diam.
        val expected = lastInput + period * 2
        val due = if (period > 0 && now < expected) expected else next
        return (due - now).coerceAtLeast(0L)
    }

    /** Catat gambar yang dibuat tanpa menunggu input. */
    fun onTimer(now: Long) = advance(now)

    private fun advance(now: Long) {
        last = now
        next = if (next == 0L || now - next > interval) now + interval else next + interval
    }

    private companion object {
        /** Input yang lebih jarang dari ini (halaman web diam, color bar) tidak diikuti. */
        const val SLOWEST = 100_000_000L
    }
}
