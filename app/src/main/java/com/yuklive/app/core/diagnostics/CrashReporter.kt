package com.yuklive.app.core.diagnostics

import android.content.Context
import android.content.Intent
import android.os.Build
import com.yuklive.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Menyimpan laporan crash ke penyimpanan aplikasi supaya bisa dikirim ke developer.
 * Disimpan maksimal 10 laporan terakhir.
 */
object CrashReporter {

    private const val DIR = "crash"
    private const val PREF = "crash"
    private const val KEY_SEEN = "seen"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val time = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val text = buildString {
            appendLine("OPhoneLive ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Waktu: $time")
            appendLine("HP: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(trace)
        }
        File(dir(context), "crash-$time.txt").writeText(text)
        dir(context).listFiles()?.sortedByDescending { it.lastModified() }?.drop(10)?.forEach { it.delete() }
    }

    fun reports(context: Context): List<File> =
        dir(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Ada crash baru yang belum dilihat pengguna. */
    fun hasUnseen(context: Context): Boolean {
        val latest = reports(context).firstOrNull() ?: return false
        val seen = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong(KEY_SEEN, 0L)
        return latest.lastModified() > seen
    }

    fun markSeen(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putLong(KEY_SEEN, System.currentTimeMillis()).apply()
    }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        markSeen(context)
    }

    /** Bagikan laporan terbaru sebagai teks (WhatsApp, email, dll.). */
    fun share(context: Context) {
        val reports = reports(context)
        if (reports.isEmpty()) return
        val text = reports.take(3).joinToString("\n\n==========\n\n") { it.readText() }.take(60_000)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Laporan crash OPhoneLive")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        markSeen(context)
    }
}
