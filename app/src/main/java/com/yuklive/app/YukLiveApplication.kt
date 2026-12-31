package com.yuklive.app

import android.app.Application
import com.yuklive.app.core.diagnostics.CrashReporter
import com.yuklive.app.ui.theme.YukColors
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class YukLiveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        YukColors.load(this)
        // API key penyedia AI dari versi lama tidak dipakai lagi, jadi tidak perlu tetap tersimpan.
        listOf("ai", "elevenlabs").forEach(::deleteSharedPreferences)
    }
}
