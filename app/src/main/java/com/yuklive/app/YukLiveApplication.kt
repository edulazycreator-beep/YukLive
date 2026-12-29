package com.yuklive.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class YukLiveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.yuklive.app.core.diagnostics.CrashReporter.install(this)
        com.yuklive.app.ui.theme.YukColors.load(this)
        // API key penyedia AI dari versi lama tidak dipakai lagi, jadi tidak perlu tetap tersimpan.
        listOf("ai", "elevenlabs").forEach(::deleteSharedPreferences)
    }
}
