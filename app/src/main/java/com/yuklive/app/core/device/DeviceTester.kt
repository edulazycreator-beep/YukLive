package com.yuklive.app.core.device

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.util.Size
import com.yuklive.app.core.diagnostics.SpeedTest
import com.yuklive.app.core.settings.Resolution
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Yang perlu dites sekarang. Kemampuan HP cukup diukur sekali; internet berganti-ganti. */
enum class TestNeed(val phone: Boolean, val internet: Boolean) { None(false, false), Internet(false, true), Phone(true, false), Full(true, true) }

/** Kapan tes berjalan sendiri saat GO LIVE ditekan. */
enum class TestMode { Auto, Always, Off }

enum class TestStep { Encoder, Camera, Internet }

/** Tes kemampuan HP sebelum live: encoder, kamera, dan kecepatan upload. */
@Singleton
class DeviceTester @Inject constructor(
    @ApplicationContext private val context: Context,
    private val speed: SpeedTest,
) {
    private val prefs = context.getSharedPreferences("device_test", Context.MODE_PRIVATE)

    private val _report = MutableStateFlow(load())
    /** Hasil tes terakhir; null = belum pernah dites. */
    val report: StateFlow<DeviceReport?> = _report.asStateFlow()

    private val _mode = MutableStateFlow(TestMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: TestMode.Auto)
    val mode: StateFlow<TestMode> = _mode.asStateFlow()

    fun setMode(m: TestMode) {
        _mode.value = m
        prefs.edit().putString("mode", m.name).apply()
    }

    /** Live terakhir tersendat: internetnya diperiksa lagi sebelum live berikutnya. */
    fun noteTrouble() = prefs.edit().putBoolean("trouble", true).apply()

    /**
     * Yang perlu dites sebelum live yang sekarang.
     * @param local tujuannya di jaringan sendiri: kecepatan internet tidak berpengaruh, jadi tidak dites.
     */
    fun due(local: Boolean = false): TestNeed {
        if (_mode.value == TestMode.Off) return TestNeed.None
        val r = _report.value
        val now = System.currentTimeMillis()
        val everything = if (local) TestNeed.Phone else TestNeed.Full
        if (r == null || prefs.getString("system", null) != Build.FINGERPRINT) return everything
        // Encoder yang tidak bisa diukur tidak dicoba lagi setiap kali.
        if (!r.measured && now - r.testedAt !in 0..TimeUnit.DAYS.toMillis(7)) return everything
        if (local) return if (_mode.value == TestMode.Always) TestNeed.Phone else TestNeed.None
        val fresh = now - r.testedAt in 0..TimeUnit.HOURS.toMillis(12) && prefs.getString("network", null) == network() && !prefs.getBoolean("trouble", false)
        return if (_mode.value == TestMode.Always || !fresh) TestNeed.Internet else TestNeed.None
    }

    /** @param onStep bagian yang sedang berjalan, seberapa jauh (0..1), dan hasil sejauh ini. */
    suspend fun run(need: TestNeed, onStep: (TestStep, Float, DeviceReport) -> Unit): DeviceReport {
        var r = _report.value ?: DeviceReport()
        if (need.phone) {
            onStep(TestStep.Encoder, 0f, DeviceReport())
            val full = EncoderBench.measure(1920, 1080, 8_000)
            r = DeviceReport(fullHd = full, hd = full * 2)
            onStep(TestStep.Encoder, 0.5f, r)
            // 720p cukup diperkirakan kalau 1080p-nya sudah longgar, dan 4K hanya dicoba di HP yang mendukungnya.
            if (full < 90) r = r.copy(hd = EncoderBench.measure(1280, 720, 4_000).coerceAtLeast(full))
            if (EncoderSupport.supports(Resolution.UHD4K)) r = r.copy(uhd = EncoderBench.measure(3840, 2160, 20_000))
            onStep(TestStep.Camera, 0f, r)
            r = r.copy(camera60 = camera60())
        }
        r = r.copy(uploadKbps = null, pingMs = null)
        if (need.internet) {
            onStep(TestStep.Internet, 0f, r)
            val net = try {
                speed.run { onStep(TestStep.Internet, it, r) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            r = r.copy(uploadKbps = net?.uploadKbps, pingMs = net?.pingMs?.takeIf { it >= 0 })
        }
        r = r.copy(testedAt = System.currentTimeMillis())
        // Internet yang belum dites ditandai, supaya dites sebelum live pertama ke luar jaringan ini.
        save(r, if (need.internet) network() else "")
        return r
    }

    /** HP sudah hangat, jadi siarannya jangan terlalu berat. */
    fun isWarm(d: DeviceStatus): Boolean {
        if ((d.temperatureC ?: 0f) >= 39f || d.thermalStatus >= PowerManager.THERMAL_STATUS_LIGHT) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val headroom = runCatching { (context.getSystemService(Context.POWER_SERVICE) as PowerManager).getThermalHeadroom(30) }.getOrDefault(Float.NaN)
        return !headroom.isNaN() && headroom >= 0.85f
    }

    private fun camera60(): Boolean = runCatching {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        manager.cameraIdList.any { id ->
            val c = manager.getCameraCharacteristics(id)
            if (c.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return@any false
            val fast = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().any { it.upper >= 60 }
            val frameNs = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputMinFrameDuration(SurfaceTexture::class.java, Size(1920, 1080)) ?: 0L
            fast && frameNs in 1..17_000_000
        }
    }.getOrDefault(false)

    /** Penanda jaringan yang sedang dipakai, supaya pindah Wi-Fi atau ke data seluler dites lagi. */
    private fun network(): String = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val now = cm.activeNetwork ?: return@runCatching "none"
        if (cm.getNetworkCapabilities(now)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return@runCatching "mobile"
        val link = cm.getLinkProperties(now)
        "wifi " + link?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress + " " + link?.domains
    }.getOrDefault("?")

    private fun save(r: DeviceReport, network: String) {
        _report.value = r
        prefs.edit()
            .putInt("hd", r.hd).putInt("fullHd", r.fullHd).putInt("uhd", r.uhd).putBoolean("camera60", r.camera60)
            .putInt("upload", r.uploadKbps ?: -1).putInt("ping", r.pingMs ?: -1).putLong("at", r.testedAt)
            .putString("system", Build.FINGERPRINT).putString("network", network).putBoolean("trouble", false)
            .apply()
    }

    private fun load(): DeviceReport? = if (!prefs.contains("at")) null else DeviceReport(
        prefs.getInt("hd", 0), prefs.getInt("fullHd", 0), prefs.getInt("uhd", 0), prefs.getBoolean("camera60", false),
        prefs.getInt("upload", -1).takeIf { it >= 0 }, prefs.getInt("ping", -1).takeIf { it >= 0 }, prefs.getLong("at", 0L),
    )
}
