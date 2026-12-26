package com.yuklive.app.stream.vision

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** Wajah di gambar: titik tengah dan lebarnya, pecahan 0..1 (0,0 = kiri atas). */
data class FaceBox(val x: Float, val y: Float, val size: Float)

/** Potongan tepi gambar (kiri, atas, kanan, bawah). */
data class CropWindow(val l: Float, val t: Float, val r: Float, val b: Float)

/**
 * Mengubah hasil deteksi wajah yang patah-patah menjadi gerakan kamera yang halus. Gerakan kecil
 * diabaikan supaya gambar tidak goyang; kalau wajah hilang, perlahan kembali ke posisi asal.
 */
class FaceTracker {
    private var seenAt = 0L
    private var face: FaceBox? = null
    private var aimX = 0.5f
    private var aimY = 0.5f
    private var chasing = false
    // Dua tahap penghalusan: berangkat dan berhenti pelan.
    private var midX = 0.5f
    private var midY = 0.5f
    private var last = 0L

    var x = 0.5f
        private set
    var y = 0.5f
        private set

    /** 0 = posisi asal, 1 = sepenuhnya mengikuti wajah. */
    var weight = 0f
        private set

    @Synchronized
    fun reset() {
        seenAt = 0L
        face = null
        chasing = false
        weight = 0f
        last = 0L
    }

    /** Hasil deteksi baru. Tetap di orang yang sama kecuali ada wajah lain yang jauh lebih besar. */
    @Synchronized
    fun detected(now: Long, faces: List<FaceBox>) {
        if (faces.isEmpty()) return
        val old = face?.takeIf { now - seenAt < LOST }
        val biggest = faces.maxBy { it.size }
        val same = old?.let { o -> faces.minBy { hypot(it.x - o.x, it.y - o.y) } }?.takeIf { hypot(it.x - old.x, it.y - old.y) < 0.25f }
        val pick = if (same != null && biggest.size < same.size * 1.6f) same else biggest
        if (weight < 0.02f && old == null) {
            // Belum mengikuti siapa pun: mulai langsung dari wajah ini, yang bergerak hanya bobotnya.
            aimX = pick.x; aimY = pick.y
            midX = pick.x; midY = pick.y
            x = pick.x; y = pick.y
        }
        face = pick
        seenAt = now
    }

    /** Dipanggil tiap gambar. */
    @Synchronized
    fun update(now: Long) {
        val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceIn(0f, 0.2f)
        last = now
        val f = face
        if (f != null) {
            val d = maxOf(abs(f.x - aimX), abs(f.y - aimY))
            if (d > DEAD) chasing = true else if (d < DEAD / 4) chasing = false
            if (chasing) {
                aimX = f.x
                aimY = f.y
            }
        }
        val k = 1f - exp(-dt / 0.22f)
        midX += (aimX - midX) * k
        midY += (aimY - midY) * k
        x += (midX - x) * k
        y += (midY - y) * k
        val want = if (f != null && now - seenAt < LOST) 1f else 0f
        weight += (want - weight) * (1f - exp(-dt / 0.6f))
    }

    /** Geser jendela [base] ke wajah tanpa mengubah ukurannya; tidak pernah keluar dari gambar. */
    @Synchronized
    fun window(base: CropWindow): CropWindow {
        val w = (1f - base.l - base.r).coerceIn(0.02f, 1f)
        val h = (1f - base.t - base.b).coerceIn(0.02f, 1f)
        val baseX = base.l + w / 2
        val baseY = base.t + h / 2
        // Wajah sedikit di atas tengah, seperti komposisi kamera biasa.
        val faceY = y + h * 0.08f
        val cx = (baseX + (x - baseX) * weight).coerceIn(w / 2, 1f - w / 2)
        val cy = (baseY + (faceY - baseY) * weight).coerceIn(h / 2, 1f - h / 2)
        return CropWindow(cx - w / 2, cy - h / 2, 1f - cx - w / 2, 1f - cy - h / 2)
    }

    private companion object {
        const val DEAD = 0.05f
        const val LOST = 2_500L
    }
}
