package com.yuklive.app.core

import com.yuklive.app.BuildConfig

/**
 * Dua edisi dari kode yang sama: "web" (dibagikan sendiri) dan "play" (Google Play). Edisi Play tidak menjual apa pun,
 * jadi fitur PRO, lisensi, kredit AI, dan cek pembaruan sendiri tidak ada di sana.
 */
object Edition {
    const val PRO: Boolean = BuildConfig.PRO
    const val PRIVACY = "https://ai.wartamimi.web.id/privasi"
}
