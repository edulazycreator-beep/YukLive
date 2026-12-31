package com.yuklive.app.video.ndi

object CekNdi {
    /** Kirim gambar uji sebagai "CEK" selama [seconds] detik. */
    @JvmStatic external fun send(seconds: Int): String
}
