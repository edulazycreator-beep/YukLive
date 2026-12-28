package com.yuklive.app.core.diagnostics

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

data class SpeedResult(
    val uploadKbps: Int,
    val pingMs: Int,
) {
    /** Bitrate video aman: ±65% upload dikurangi audio, dibulatkan ke 100 kbps. */
    fun suggestedVideoKbps(audioKbps: Int, min: Int, max: Int): Int =
        (((uploadKbps * 0.65) - audioKbps) / 100).toInt().times(100).coerceIn(min, max)
}

/**
 * Tes upload sederhana ke server speed test Cloudflare.
 * Mengirim data selama ±6 detik lalu mengukur kecepatan rata-rata (detik pertama diabaikan).
 */
@Singleton
class SpeedTest @Inject constructor() {

    suspend fun run(onProgress: (Float) -> Unit = {}): SpeedResult = withContext(Dispatchers.IO) {
        val ping = measurePing()
        val upload = measureUpload(onProgress)
        SpeedResult(uploadKbps = upload, pingMs = ping)
    }

    private fun measurePing(): Int {
        val samples = (0 until 3).mapNotNull {
            runCatching {
                val t0 = SystemClock.elapsedRealtime()
                val c = URL("$BASE/__down?bytes=0").openConnection() as HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 5000
                c.inputStream.use { it.readBytes() }
                c.disconnect()
                (SystemClock.elapsedRealtime() - t0).toInt()
            }.getOrNull()
        }
        return samples.minOrNull() ?: -1
    }

    private suspend fun measureUpload(onProgress: (Float) -> Unit): Int {
        val chunk = ByteArray(64 * 1024) { (it * 31).toByte() }
        val totalBytes = 40L * 1024 * 1024
        val c = URL("$BASE/__up").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setFixedLengthStreamingMode(totalBytes)
        c.setRequestProperty("Content-Type", "application/octet-stream")
        var sent = 0L
        var shown = -1f
        var warmBytes = 0L
        var warmAt = 0L
        val start = SystemClock.elapsedRealtime()
        try {
            c.outputStream.use { out ->
                while (sent < totalBytes) {
                    coroutineContext.ensureActive()
                    out.write(chunk)
                    sent += chunk.size
                    val elapsed = SystemClock.elapsedRealtime() - start
                    if (warmAt == 0L && elapsed >= 1000) {
                        warmAt = SystemClock.elapsedRealtime()
                        warmBytes = sent
                    }
                    // Layar tidak perlu disusun ulang untuk setiap potongan yang terkirim.
                    val part = (elapsed / DURATION_MS.toFloat()).coerceIn(0f, 1f)
                    if (part - shown >= 0.01f) {
                        shown = part
                        onProgress(part)
                    }
                    if (elapsed >= DURATION_MS) break
                }
            }
        } catch (_: Exception) {
            // Koneksi diputus setelah cukup data → tetap hitung.
        } finally {
            runCatching { c.disconnect() }
        }
        val end = SystemClock.elapsedRealtime()
        val bytes = if (warmAt > 0) sent - warmBytes else sent
        val ms = if (warmAt > 0) end - warmAt else end - start
        if (ms <= 0 || bytes <= 0) error("upload gagal")
        return (bytes * 8 / ms).toInt() // bit per ms = kbps
    }

    private companion object {
        const val BASE = "https://speed.cloudflare.com"
        const val DURATION_MS = 6000L
    }
}
