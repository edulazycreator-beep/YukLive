package com.yuklive.app.core.common

import android.os.Handler
import android.os.Looper

/**
 * Jalankan sekarang juga kalau sudah di thread milik handler ini, kalau tidak dititipkan ke sana. Dipakai untuk
 * mematikan pemutar: kalau ditunda, permukaan gambarnya bisa keburu dibuang saat pemutarnya masih menulis.
 */
inline fun Handler.runHere(crossinline block: () -> Unit) {
    if (Looper.myLooper() === looper) block() else post { block() }
}
