package com.yuklive.app.subtitle.engine

import com.yuklive.app.ai.AiAccess
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.ProFeature
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Subtitle AI dipakai lewat server OPhoneLive dengan lisensi PRO. */
@Singleton
class SubtitleAccess @Inject constructor(private val license: LicenseManager) {
    val allowed: Boolean get() = license.allows(ProFeature.Assistant)

    /** null = tidak ada lisensi yang aktif. */
    fun current(): AiAccess? = license.code()?.let { AiAccess(it, license.phone) }

    val access: Flow<AiAccess?> = license.state.map { current() }.distinctUntilChanged()

    /** Server menolak lisensinya: tanyakan apakah kodenya masih milik HP ini. */
    fun rejected() = license.verify(now = true)
}
