package com.yuklive.app.core.device

import com.yuklive.app.core.Edition
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Izin bekerja di layar belakang tanpa dibatasi penghemat baterai. Tanpa ini sebagian HP (Honor, Xiaomi, Oppo, Vivo)
 * menghentikan siaran beberapa menit setelah aplikasi ditinggalkan.
 */
object BackgroundAccess {
    fun allowed(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

    /** Buka pertanyaan sistem; kalau HP tidak punya, buka setelan aplikasi. */
    @SuppressLint("BatteryLife")
    fun ask(context: Context) {
        val app = Uri.fromParts("package", context.packageName, null)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        // Google Play hanya mengizinkan pertanyaan langsung untuk jenis aplikasi tertentu, jadi di sana dibuka daftarnya.
        val first = if (Edition.PRO) Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app) else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        listOf(first, details).any { intent ->
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }
}
