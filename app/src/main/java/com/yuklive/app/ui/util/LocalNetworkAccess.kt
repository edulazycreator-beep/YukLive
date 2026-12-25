package com.yuklive.app.ui.util

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Android 17+ memblokir jaringan lokal (kamera IP, HP lain, remote control) sampai pengguna memberi
 * izin. Versi di bawahnya tidak perlu izin apa pun.
 */
private const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
private const val ANDROID_17 = 37

private fun Context.localNetworkAllowed(): Boolean =
    Build.VERSION.SDK_INT < ANDROID_17 ||
        ContextCompat.checkSelfPermission(this, PERMISSION) == PackageManager.PERMISSION_GRANTED

/** Alamat di jaringan yang sama (192.168.x.x, 10.x.x.x, 172.16-31.x.x, nama.local). */
fun isLocalAddress(url: String): Boolean {
    val host = runCatching { Uri.parse(url.trim()).host }.getOrNull()?.lowercase() ?: return false
    if (host.endsWith(".local")) return true
    val p = host.split('.').map { it.toIntOrNull() ?: return false }
    if (p.size != 4) return false
    return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
}

/**
 * Mengembalikan fungsi yang menjalankan aksi setelah izin jaringan lokal ada (diminta bila perlu).
 * [onDenied] dipanggil kalau pengguna menolak.
 */
@Composable
fun rememberLocalNetworkAccess(onDenied: () -> Unit): (action: () -> Unit) -> Unit {
    val context = LocalContext.current
    val denied by rememberUpdatedState(onDenied)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pending
        pending = null
        if (granted) action?.invoke() else denied()
    }
    return { action ->
        if (context.localNetworkAllowed()) action()
        else {
            pending = action
            launcher.launch(PERMISSION)
        }
    }
}
