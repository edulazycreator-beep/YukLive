package com.yuklive.app.overlay

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

/**
 * Jam tiap slideshow, dipakai bersama oleh layar dan siaran supaya gambarnya selalu sama. Tombol maju, mundur,
 * dan jeda menggeser jam ini; pengaturan layernya sendiri tidak berubah.
 */
object SlideClocks {
    private class Clock(val offset: Long, val pausedAt: Long?)
    private val clocks = ConcurrentHashMap<String, Clock>()

    /** Naik setiap ada perubahan, supaya tombolnya ikut diperbarui. */
    var version by mutableIntStateOf(0)
        private set

    fun time(id: String, now: Long): Long = clocks[id]?.let { (it.pausedAt ?: now) + it.offset } ?: now
    fun paused(id: String): Boolean = clocks[id]?.pausedAt != null

    fun index(layer: OverlayLayer, now: Long = SystemClock.elapsedRealtime()): Int =
        if (layer.slides.isEmpty()) 0 else ((time(layer.id, now) / span(layer)) % layer.slides.size).toInt()

    /** Pindah ke gambar sebelah; hitungan waktunya mulai lagi dari awal gambar itu. */
    fun step(layer: OverlayLayer, by: Int) {
        if (layer.slides.size < 2) return
        val now = SystemClock.elapsedRealtime()
        val t = time(layer.id, now)
        val round = span(layer) * layer.slides.size
        val target = ((t / span(layer) + by) * span(layer) % round + round) % round + round
        val paused = clocks[layer.id]?.pausedAt
        clocks[layer.id] = Clock(target - (paused ?: now), paused)
        version++
    }

    fun setPaused(layer: OverlayLayer, on: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val old = clocks[layer.id]
        clocks[layer.id] = when {
            // Dijeda di awal gambar, bukan di tengah pergantian.
            on -> (time(layer.id, now) / span(layer) * span(layer)).let { Clock(it - now, now) }
            old?.pausedAt != null -> Clock(old.pausedAt + old.offset - now, null)
            else -> return
        }
        version++
    }

    private fun span(layer: OverlayLayer) = layer.slideSeconds.coerceAtLeast(1) * 1000L
}
