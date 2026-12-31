package com.yuklive.app.video

/**
 * Menentukan kapan gambar siaran dibuat saat kamera HP tidak dipakai. Selama input utamanya (capture card, NDI, …)
 * seirama dengan siaran, gambarnya ditunggu supaya tidak ada jeda tambahan; selain itu waktu berjalan sendiri sesuai
 * fps siaran. Semua waktu dalam nanodetik; dipakai dari satu thread.
 *
 * Antrean gambar tiap input hanya memuat satu gambar. Selama gambar itu belum diambil, yang baru menimpanya TANPA
 * memberi kabar. Jadi setiap kabar harus berujung satu gambar siaran ([pending]); kalau yang datang terlalu cepat
 * diabaikan begitu saja, kabar berikutnya tidak pernah datang dan siaran jatuh ke belasan fps.
 */
class FrameClock {
    var interval = 1_000_000_000L / 30

    private var next = 0L
    private var last = 0L
    private var lastInput = 0L

    /** Gambar dari input sudah datang, tapi belum waktunya dipakai. */
    private var pending = false

    /** Rata-rata jarak antar kabar dari input; 0 = belum diketahui atau terlalu jarang. */
    private var period = 0L

    /** Input utama mengirim gambar. @return true = buat gambar siaran sekarang. */
    fun onInput(now: Long): Boolean {
        val d = now - lastInput
        period = if (lastInput == 0L || d > SLOWEST) 0L else if (period == 0L) d else (period * 7 + d) / 8
        lastInput = now
        // Toleransi seperempat jarak: irama input tidak pernah persis.
        if (next != 0L && now < next - interval / 4) {
            pending = true
            return false
        }
        advance(now)
        return true
    }

    /** Sisa waktu sampai gambar berikutnya harus dibuat sendiri; 0 = sekarang. */
    fun wait(now: Long): Long {
        if (last == 0L) return 0L
        val expected = lastInput + period * 3 / 2
        // Input yang jauh lebih lambat dari siaran tidak ditunggu, supaya overlay dan input lain tetap mulus.
        val follow = !pending && period > 0 && period <= interval * 3 / 2 && now < expected
        return ((if (follow) maxOf(next, expected) else next) - now).coerceAtLeast(0L)
    }

    /** Catat gambar yang dibuat tanpa menunggu input. */
    fun onTimer(now: Long) = advance(now)

    private fun advance(now: Long) {
        last = now
        pending = false
        next = if (next == 0L || now - next > interval) now + interval else next + interval
    }

    private companion object {
        /** Input yang lebih jarang dari ini (halaman web diam, color bar) tidak diikuti. */
        const val SLOWEST = 100_000_000L
    }
}
