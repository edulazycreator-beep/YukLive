package com.yuklive.app.ui.util

import kotlinx.coroutines.CoroutineScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.LaunchedEffect
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.Locale

fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** Jaga layar tetap menyala selama [enabled] true (dipakai saat live). */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * Kunci orientasi layar selama Studio terbuka supaya gambar kamera selalu tegak
 * dan sesuai bingkai stream (landscape 16:9 / portrait 9:16), tidak gepeng.
 */
@Composable
fun LockOrientation(portrait: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, portrait) {
        val activity = view.context.findActivity()
        activity?.requestedOrientation = if (portrait) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/**
 * Selama layar ini terbuka cukup 60 Hz. Videonya paling cepat 60 gambar per detik, jadi 90 atau 120 Hz hanya menambah
 * kerja GPU dan panas tanpa terlihat bedanya.
 */
@Composable
fun CalmDisplay() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        fun rate(hz: Float) {
            window?.attributes = window?.attributes?.apply { preferredRefreshRate = hz }
        }
        rate(60f)
        onDispose { rate(0f) }
    }
}

/** Seperti LaunchedEffect, tapi berhenti selama aplikasi di layar belakang supaya tidak memakan baterai percuma. */
@Composable
fun VisibleEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, *keys) { owner.repeatOnLifecycle(Lifecycle.State.STARTED, block) }
}

/** Format milidetik menjadi HH:MM:SS. */
fun formatDuration(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}
