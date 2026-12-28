package com.yuklive.app.stream.gl

import android.util.Log
import com.pedro.library.base.StreamBase
import com.pedro.library.view.GlStreamInterface
import java.lang.reflect.Field
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * Memastikan thread gambar RootEncoder yang lama sudah selesai sebelum pipeline dinyalakan lagi.
 *
 * Saat dihentikan, pustakanya hanya menunggu thread itu 0,1 detik. Kalau sedang sibuk, penutupannya selesai
 * terlambat dan ikut menghancurkan pipeline yang sudah dinyalakan lagi: layarnya hitam, overlay hilang, atau
 * aplikasi berhenti sendiri.
 */
class PipelineGate(private val stream: () -> StreamBase?) {
    private var worker: ExecutorService? = null

    /** Catat thread yang sedang bekerja. Panggil sebelum ada yang menghentikannya. */
    fun note() {
        val gl = stream()?.getGlInterface() ?: return
        runCatching { WORKER?.get(gl) as? ExecutorService }.getOrNull()?.let { worker = it }
    }

    /** Tunggu thread yang sudah dihentikan sampai selesai. Thread yang masih dipakai tidak ditunggu. */
    fun settle() {
        val old = worker ?: return
        if (!old.isShutdown) return
        worker = null
        val done = runCatching { old.awaitTermination(MAX_WAIT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(true)
        if (!done) Log.w("PipelineGate", "thread gambar lama belum selesai")
    }

    fun <T> closing(stop: () -> T): T {
        note()
        try {
            return stop()
        } finally {
            settle()
        }
    }

    /**
     * Jalankan di thread gambar yang sedang bekerja, lalu tunggu selesai. Dipakai untuk menukar permukaan tanpa
     * menghentikan pipeline: kalau ditukar dari thread lain, gambar yang sedang diproses kehilangan permukaannya.
     */
    fun onWorker(block: () -> Unit) {
        val gl = stream()?.getGlInterface()
        val live = runCatching { WORKER?.get(gl) as? ExecutorService }.getOrNull()?.takeIf { !it.isShutdown }
        if (live == null) {
            block()
            return
        }
        val done = runCatching { live.submit(block).get(SWAP_WAIT_MS, TimeUnit.MILLISECONDS) }
        done.exceptionOrNull()?.let { Log.w("PipelineGate", "permukaan belum tertukar", it) }
    }

    private companion object {
        const val SWAP_WAIT_MS = 1_000L

        /** Jauh di bawah batas "aplikasi tidak merespons" (5 detik). Biasanya hanya beberapa milidetik. */
        const val MAX_WAIT_MS = 2_500L

        /** Pustaka tidak membuka thread-nya. Nama ini dijaga oleh aturan R8 untuk com.pedro. */
        val WORKER: Field? = runCatching {
            GlStreamInterface::class.java.getDeclaredField("executor").apply { isAccessible = true }
        }.getOrNull()
    }
}
