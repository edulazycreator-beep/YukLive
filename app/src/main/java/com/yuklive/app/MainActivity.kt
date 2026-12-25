package com.yuklive.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yuklive.app.feature.intro.LogoIntro
import com.yuklive.app.feature.intro.LogoIntroOverlay
import com.yuklive.app.ui.navigation.YukLiveRoot
import com.yuklive.app.ui.theme.YukLiveTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Activity tunggal. Pakai AppCompatActivity supaya ganti bahasa aplikasi
 * (Indonesia/English) lewat AppCompatDelegate bekerja di semua versi Android.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @javax.inject.Inject lateinit var hotkeys: com.yuklive.app.stream.HotkeyController

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        hotkeys.onKey(event) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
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
