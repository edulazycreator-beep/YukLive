package com.yuklive.app.core

import com.yuklive.app.BuildConfig

/**
 * Dua edisi dari kode yang sama: "web" (dibagikan sendiri) dan "play" (Google Play). Fitur PRO ada di keduanya; bedanya,
 * edisi Play hanya menjual lewat Google Play, jadi kode lisensi, tombol penjual, isi ulang, cek pembaruan sendiri, dan
 * NDI (pustakanya belum memenuhi syarat Play) hanya ada di edisi web.
 */
object Edition {
    const val WEB: Boolean = BuildConfig.WEB
    const val PRIVACY = "https://ai.wartamimi.web.id/privasi"
}
