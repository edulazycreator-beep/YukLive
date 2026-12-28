package com.yuklive.app.ui.theme

import androidx.compose.ui.graphics.toArgb
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.remember
import android.app.Activity
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.yuklive.app.R
import com.yuklive.app.ui.util.findActivity

/** Bagian layar yang digambar sistem: ikon jam dan baterai, serta splash saat aplikasi dibuka. */
object SystemLook {
    /** Ikon hitam di latar terang, putih di latar gelap. */
    @Suppress("DEPRECATION")
    fun applyBars(activity: Activity, light: Boolean) {
        val window = activity.window ?: return
        val decor = window.decorView
        // Sebagian HP hanya membaca tanda lama, sebagian hanya yang baru: keduanya diisi sama.
        val flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val want = if (light) decor.systemUiVisibility or flags else decor.systemUiVisibility and flags.inv()
        if (decor.systemUiVisibility != want) decor.systemUiVisibility = want
        WindowCompat.getInsetsController(window, decor).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    /** Bagian yang digambar sistem di luar layar aplikasi: latar jendela saat berputar, dan splash berikutnya (Android 12+). */
    fun applyTheme(activity: Activity, palette: Palette) {
        activity.window?.setBackgroundDrawable(ColorDrawable(palette.background.toArgb()))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching { activity.splashScreen.setSplashScreenTheme(if (palette.light) R.style.Theme_YukLive_Light else R.style.Theme_YukLive) }
    }

    /**
     * Pasang di akar aplikasi. Sistem bisa mengembalikan warna ikonnya saat layar berputar atau aplikasi dibuka
     * lagi, jadi dipasang ulang setiap kali itu terjadi.
     */
    @Composable
    fun Bars() {
        val view = LocalView.current
        val light = YukColors.palette.light
        val turned = LocalConfiguration.current
        fun put() = view.context.findActivity()?.let { applyBars(it, light) }
        DisposableEffect(view, light) {
            put()
            val onFocus = ViewTreeObserver.OnWindowFocusChangeListener { if (it) put() }
            view.viewTreeObserver.addOnWindowFocusChangeListener(onFocus)
            onDispose { runCatching { view.viewTreeObserver.removeOnWindowFocusChangeListener(onFocus) } }
        }
        LaunchedEffect(turned) {
            put()
            // Putaran layar baru selesai beberapa saat kemudian.
            kotlinx.coroutines.delay(400)
            put()
        }
    }

    /**
     * Selama layar ini terbuka semua warnanya memakai tema gelap, apa pun pilihan pengguna.
     * Panggil hasilnya tepat sebelum pindah layar, supaya layar berikutnya langsung memakai temanya sendiri.
     */
    @Composable
    fun rememberDarkScreen(): () -> Unit {
        val hold = remember { DarkHold() }
        DisposableEffect(hold) {
            hold.take()
            onDispose { hold.release() }
        }
        return hold::release
    }

    private class DarkHold {
        private var held = false

        fun take() {
            if (!held) YukColors.darkScreens++
            held = true
        }

        fun release() {
            if (held) YukColors.darkScreens--
            held = false
        }
    }
}
