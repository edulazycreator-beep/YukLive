package com.yuklive.app.video

import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Hentikan thread penggambar, lalu lepas permukaannya di thread itu juga, setelah gambar yang sedang ditulis selesai.
 * Permukaan yang dilepas di tengah penulisan tetap terhitung tersambung, sehingga sumber berikutnya di tekstur yang
 * sama ditolak: kamera yang dibuka setelahnya hanya menampilkan hitam.
 */
internal fun HandlerThread.endWith(handler: Handler, surface: Surface?) {
    handler.removeCallbacksAndMessages(null)
    val done = CountDownLatch(1)
    handler.post {
        runCatching { surface?.release() }
        done.countDown()
    }
    quitSafely()
    // Dibatasi, karena penulisnya bisa saja menunggu pembaca yang sudah berhenti.
    if (Thread.currentThread() !== this) runCatching { done.await(300, TimeUnit.MILLISECONDS) }
}
