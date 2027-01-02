package com.yuklive.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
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
import androidx.lifecycle.lifecycleScope
import com.yuklive.app.stream.HotkeyController
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.ui.navigation.YukLiveRoot
import com.yuklive.app.ui.theme.SystemLook
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukLiveTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Activity tunggal. Pakai AppCompatActivity supaya ganti bahasa aplikasi
 * (Indonesia/English) lewat AppCompatDelegate bekerja di semua versi Android.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var hotkeys: HotkeyController
    @Inject lateinit var projects: ProjectManager
    @Inject lateinit var engine: StreamEngine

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
        Thread {
            val r = try {
                val c = com.serenegiant.usb.UVCCamera(com.serenegiant.usb.UVCParam())
                val get = com.yuklive.app.video.UsbShare::class.java.getDeclaredMethod("get", Int::class.java).apply { isAccessible = true }
                val set = com.yuklive.app.video.UsbShare::class.java.getDeclaredMethod("set", Int::class.java, Int::class.java, Int::class.java).apply { isAccessible = true }
                set.invoke(null, 5, 1800, 500)
                val v = get.invoke(null, 5)
                val open = com.serenegiant.usb.UVCCamera::class.java.getDeclaredMethod("nativeConnect", Long::class.java, Int::class.java, Int::class.java).apply { isAccessible = true }
                val ptr = com.serenegiant.usb.UVCCamera::class.java.declaredFields.first { it.name == "mNativePtr" }.apply { isAccessible = true }.getLong(c)
                val fd = android.os.ParcelFileDescriptor.open(java.io.File("/dev/null"), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                "OK jatah=" + v + " sambung=" + open.invoke(c, ptr, fd.fd, 0)
            } catch (t: Throwable) { "GAGAL " + android.util.Log.getStackTraceString(t) }
            android.util.Log.i("USBLIB", r)
        }.start()
        SystemLook.applyTheme(this, YukColors.chosen)
        // Bukan saat activity dibuat ulang: file yang sama jangan dibuka dua kali.
        if (savedInstanceState == null) {
            projects.cleanUp()
            openProject(intent)
        }
        // Selama live atau merekam layarnya tidak boleh padam, di halaman mana pun.
        lifecycleScope.launch {
            engine.state.map { it.isActive || it.recording }.distinctUntilChanged().collect { on ->
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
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
