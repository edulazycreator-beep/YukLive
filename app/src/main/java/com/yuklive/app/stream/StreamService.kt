package com.yuklive.app.stream

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.yuklive.app.MainActivity
import com.yuklive.app.R
import com.yuklive.app.core.live.LiveSessionRepository
import com.yuklive.app.video.ScreenCapture
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Foreground service selama live: siaran tetap jalan saat layar mati / aplikasi di
 * background. Menahan wake lock + Wi-Fi lock dan menampilkan notifikasi dengan tombol "Akhiri".
 */
@AndroidEntryPoint
class StreamService : Service() {

    @Inject lateinit var engine: StreamEngine
    @Inject lateinit var session: LiveSessionRepository
    @Inject lateinit var screen: ScreenCapture

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLocks: List<WifiManager.WifiLock> = emptyList()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val types = captureTypes()
        // Tanpa izin kamera/mikrofon tipenya kosong dan ditolak Android 14+; permintaan rekam layar
        // memanggilnya lagi dengan tipe yang benar di onStartCommand.
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(getString(R.string.notif_connecting)), types)
        }
        acquireLocks()

        scope.launch {
            // Setiap pembaruan menyuruh sistem menyusun ulang notifikasinya, jadi hanya dilakukan kalau ada yang
            // perlu diketahui. Durasinya dihitung sendiri oleh Android.
            combine(engine.state, session.state) { s, live ->
                val since = if (s.phase != StreamPhase.Idle) live.startedAtElapsed else s.recordStartedAt.takeIf { s.recording }
                Shown(s.phase, s.recording, s.destinationName.orEmpty(), since)
            }.distinctUntilChanged().collectLatest { now ->
                do {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(textOf(now), now.since))
                    delay(BITRATE_EVERY_MS)
                } while (now.phase == StreamPhase.Live)
            }
        }
    }

    /** Isi notifikasi yang berubah. */
    private data class Shown(val phase: StreamPhase, val recording: Boolean, val destination: String, val since: Long?)

    private fun textOf(s: Shown): String = when (val p = s.phase) {
        StreamPhase.Live -> getString(R.string.notif_live, s.destination, engine.stats.value.bitrateKbps)
        StreamPhase.Connecting -> getString(R.string.notif_connecting)
        is StreamPhase.Reconnecting -> if (p.waitingNetwork) getString(R.string.notif_waiting_network) else getString(R.string.notif_reconnecting, p.secondsLeft)
        StreamPhase.Idle -> getString(if (s.recording) R.string.notif_recording else R.string.notif_ending)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END) {
            engine.stopAll()
        }
        if (intent?.action == ACTION_PROJECTION) {
            // Android 14+: izin rekam layar hanya boleh dipakai di dalam FGS tipe mediaProjection.
            val types = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                captureTypes() or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else 0
            runCatching {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(getString(R.string.notif_screen)), types)
            }
            val code = intent.getIntExtra(EXTRA_CODE, 0)
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
            if (data == null || !screen.create(code, data)) engine.onScreenCaptureFailed()
        }
        return START_NOT_STICKY
    }

    /** Hanya tipe yang izinnya sudah diberikan; meminta yang lain membuat service ditolak sistem. */
    private fun captureTypes(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        var types = 0
        if (granted(Manifest.permission.CAMERA)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (granted(Manifest.permission.RECORD_AUDIO)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        return types
    }

    override fun onDestroy() {
        scope.cancel()
        releaseLocks()
        super.onDestroy()
    }

    private fun acquireLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YukLive:live").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L)
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        // Yang pertama hanya bekerja selama aplikasi terlihat, yang kedua juga saat layar mati (sampai Android 13).
        @Suppress("DEPRECATION")
        val modes = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else null,
            WifiManager.WIFI_MODE_FULL_HIGH_PERF,
        )
        wifiLocks = modes.mapNotNull { mode ->
            runCatching {
                wm.createWifiLock(mode, "YukLive:wifi$mode").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wifiLocks.forEach { runCatching { if (it.isHeld) it.release() } }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    /** @param since saat siaran atau rekaman dimulai (elapsedRealtime), untuk penghitung durasinya. */
    private fun buildNotification(text: String, since: Long? = null): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val end = PendingIntent.getService(
            this, 1,
            Intent(this, StreamService::class.java).setAction(ACTION_END),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_live)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .apply {
                if (since != null) setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - since))
                else setShowWhen(false)
            }
            .addAction(0, getString(R.string.action_end_live), end)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "live"
        const val NOTIFICATION_ID = 42
        const val ACTION_END = "com.yuklive.app.END_LIVE"
        const val ACTION_PROJECTION = "com.yuklive.app.PROJECTION"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val BITRATE_EVERY_MS = 15_000L
    }
}
