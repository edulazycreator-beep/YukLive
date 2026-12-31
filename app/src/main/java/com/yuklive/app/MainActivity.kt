package com.yuklive.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yuklive.app.core.project.ProjectManager
import com.yuklive.app.feature.intro.LogoIntro
import com.yuklive.app.feature.intro.LogoIntroOverlay
import com.yuklive.app.stream.HotkeyController
import com.yuklive.app.ui.navigation.YukLiveRoot
import com.yuklive.app.ui.theme.SystemLook
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukLiveTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Activity tunggal. Pakai AppCompatActivity supaya ganti bahasa aplikasi
 * (Indonesia/English) lewat AppCompatDelegate bekerja di semua versi Android.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var hotkeys: HotkeyController
    @Inject lateinit var projects: ProjectManager

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        hotkeys.onKey(event) || super.dispatchKeyEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openProject(intent)
    }

    /** File .opl yang dibuka dari pengelola file. */
    private fun openProject(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let(projects::open)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val light = YukColors.chosen.light
        if (light) setTheme(R.style.Theme_YukLive_Light)
        val bars = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        SystemLook.applyTheme(this, YukColors.chosen)
        // Bukan saat activity dibuat ulang: file yang sama jangan dibuka dua kali.
        if (savedInstanceState == null) {
            projects.cleanUp()
            openProject(intent)
        }
        setContent {
            YukLiveTheme {
                var intro by remember { mutableStateOf(LogoIntro.shouldShow()) }
                Box {
                    YukLiveRoot()
                    if (intro) LogoIntroOverlay(onFinished = { intro = false })
                }
            }
        }
    }
}
