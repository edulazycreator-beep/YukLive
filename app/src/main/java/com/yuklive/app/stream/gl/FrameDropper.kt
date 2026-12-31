package com.yuklive.app.stream.gl

import com.pedro.library.view.GlStreamInterface
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * Membuang gambar yang sudah telat. Pustaka siaran mengantrekan satu tugas gambar per gambar masuk tanpa
 * batas; begitu HP kewalahan, semuanya tetap dikerjakan berurutan dan preview makin tertinggal.
 * Di sini yang menunggu dibuang kecuali yang terbaru.
 */
class FrameDropper(private val gl: GlStreamInterface) {
    /** Antrean tugas gambar milik pustaka (privat). null = tidak bisa diambil, tidak ada yang dibuang. */
    private val queue: LinkedBlockingQueue<*>? = runCatching {
        val f = GlStreamInterface::class.java.getDeclaredField("threadQueue")
        f.isAccessible = true
        f.get(gl) as LinkedBlockingQueue<*>
    }.getOrNull()

    /** Gambar kamera yang datang sejak gambar siaran terakhir. Diisi hanya selama irama siarannya bukan dari kamera. */
    val arrived = AtomicInteger()

    /** Panggil di thread GL dengan konteks utama aktif. @return jumlah gambar yang dibuang. */
    fun drop(): Int {
        // Pustaka mengambil satu gambar kamera per gambar siaran. Sisanya dihabiskan supaya kamera tidak makin telat.
        repeat((arrived.getAndSet(0) - 1).coerceIn(0, 3)) { runCatching { gl.surfaceTexture.updateTexImage() } }
        val q = queue ?: return 0
        if (q.size < 2) return 0
        // Tugas lain (pasang encoder, filter, preview) berbentuk Future dan tidak boleh hilang.
        val frames = q.filter { it !is Future<*> }
        val n = frames.dropLast(1).count { q.remove(it) }
        // Gambarnya juga harus dilewati, kalau tidak yang berikutnya tetap menampilkan yang lama.
        repeat(n) { runCatching { gl.surfaceTexture.updateTexImage() } }
        return n
    }

    /** Waktu gambar sumber utama yang sedang dipakai. */
    val stamp: Long get() = runCatching { gl.surfaceTexture.timestamp }.getOrDefault(0L)

    /** Ada gambar lain yang sudah menunggu. */
    val behind: Boolean get() = queue?.isNotEmpty() == true
}

/** Angka performa preview, diperbarui sekali per detik. */
data class PreviewPerf(val fps: Int = 0, val frameMs: Int = 0, val dropped: Int = 0)

/** Mengukur kecepatan dan lama menggambar. Dipakai di thread GL saja; hasilnya boleh dibaca dari mana pun. */
class PerfMeter {
    @Volatile var latest = PreviewPerf()
        private set

    private var windowStart = 0L
    private var frames = 0
    private var dropped = 0
    private var busyNs = 0L
    private var started = 0L
    private var wasBehind = false
    private var measured = false

    /** Mulai satu gambar. [behind] = gambar berikutnya sudah menunggu, jadi thread GL tidak pernah menganggur. */
    fun begin(now: Long, behind: Boolean, lost: Int) {
        // Saat kewalahan, jarak antar gambar = lama kerja sebenarnya (termasuk menunggu encoder dan layar).
        if (started != 0L && wasBehind) busyNs += now - started
        else if (started != 0L && measured) busyNs += pending
        if (windowStart == 0L) windowStart = now
        if (now - windowStart >= WINDOW) {
            val s = (now - windowStart) / 1e9
            latest = PreviewPerf(Math.round(frames / s).toInt(), if (frames == 0) 0 else (busyNs / frames / 1_000_000).toInt(), dropped)
            windowStart = now
            frames = 0
            dropped = 0
            busyNs = 0
        }
        frames++
        dropped += lost
        started = now
        wasBehind = behind
        measured = false
    }

    private var pending = 0L

    /** Semua gambar untuk satu putaran selesai disusun. */
    fun end(now: Long) {
        if (started == 0L) return
        pending = now - started
        measured = true
    }

    /** Pipeline berhenti: angka lama tidak berlaku lagi. */
    fun reset() {
        latest = PreviewPerf()
        windowStart = 0L
        frames = 0
        dropped = 0
        busyNs = 0
        started = 0L
        wasBehind = false
        measured = false
    }

    private companion object {
        const val WINDOW = 1_000_000_000L
    }
}
