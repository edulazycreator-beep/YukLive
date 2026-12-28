package com.yuklive.app.ui.theme

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.yuklive.app.R
import com.yuklive.app.ui.util.findActivity

/** Bagian layar yang digambar sistem: ikon jam dan baterai, serta splash saat aplikasi dibuka. */
object SystemLook {
    /** Layar yang selalu gelap (mis. mode kamera) sedang terbuka, apa pun temanya. */
    private var darkScreens by mutableIntStateOf(0)

    val lightBars: Boolean get() = YukColors.palette.light && darkScreens == 0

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

    /** Splash bawaan Android 12+ berikutnya memakai warna tema ini. */
    fun applySplash(activity: Activity, light: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching { activity.splashScreen.setSplashScreenTheme(if (light) R.style.Theme_YukLive_Light else R.style.Theme_YukLive) }
    }

    /**
     * Pasang di akar aplikasi. Sistem bisa mengembalikan warna ikonnya saat layar berputar atau aplikasi dibuka
     * lagi, jadi dipasang ulang setiap kali itu terjadi.
     */
    @Composable
    fun Bars() {
        val view = LocalView.current
        val light = lightBars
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

    /** Selama layar ini terbuka latarnya gelap, jadi ikon sistemnya putih. */
    @Composable
    fun DarkScreen() = DisposableEffect(Unit) {
        darkScreens++
        onDispose { darkScreens-- }
    }
}
