package com.yuklive.app.video.phone

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer

/**
 * Input dari satu HP kamera. Menyambung sendiri, menyambung ulang kalau terputus, dan menampilkan
 * setiap frame secepat mungkin (tanpa antrean) supaya jedanya kecil.
 */
class PhoneCameraSource(private val context: Context, private val hub: PhoneCameraHub, private val id: String) : VideoSource() {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    private var thread: Thread? = null
    private var surface: Surface? = null
    private var searching = false

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    /** Main thread. */
    override fun start(surfaceTexture: SurfaceTexture) {
        stopThread()
        surfaceTexture.setDefaultBufferSize(1920, 1080)
        val s = Surface(surfaceTexture)
        surface = s
        running = true
        if (!searching) {
            searching = true
            hub.acquire()
        }
        hub.report(id, PhoneLink())
        thread = Thread({ loop(s, surfaceTexture) }, "PhoneCam").apply { start() }
    }

    override fun stop() {
        running = false
        stopThread()
        surface?.release()
        surface = null
        if (searching) {
            searching = false
            hub.release()
        }
        hub.report(id, null)
    }

    private fun stopThread() {
        val t = thread ?: return
        thread = null
        t.interrupt()
        // Menutup soket termasuk urusan jaringan: tidak boleh di main thread.
        val s = socket
        Thread { runCatching { s?.close() } }.start()
        runCatching { t.join(500) }
    }

    override fun release() = stop()
    override fun isRunning(): Boolean = running
    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    private fun alive() = running && thread === Thread.currentThread()

    private fun loop(target: Surface, texture: SurfaceTexture) {
        while (thread !== Thread.currentThread()) {
            // start() belum selesai menyimpan thread ini.
            if (!running) return
            Thread.yield()
        }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val lock = wifi.createWifiLock(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "OPhoneLive:phone",
        ).apply { setReferenceCounted(false) }
        runCatching { lock.acquire() }
        try {
            while (alive()) {
                val address = hub.resolve(id)
                if (address == null) {
                    Thread.sleep(300)
                    continue
                }
                val denied = runCatching { session(address, target, texture) }.getOrDefault(false)
                if (!alive()) break
                hub.report(id, PhoneLink(if (denied) PhoneStatus.Denied else PhoneStatus.Lost))
                Thread.sleep(if (denied) 5_000 else 1_000)
            }
        } catch (_: InterruptedException) {
            // dihentikan
        } finally {
            runCatching { lock.release() }
        }
    }

    /** @return true = ditolak oleh HP kamera. */
    private fun session(address: Pair<String, Int>, target: Surface, texture: SurfaceTexture): Boolean {
        hub.report(id, PhoneLink(PhoneStatus.Connecting))
        val s = Socket()
        socket = s
        var decoder: Decoder? = null
        var control: Thread? = null
        try {
            s.tcpNoDelay = true
            s.receiveBufferSize = 512 * 1024
            s.connect(InetSocketAddress(address.first, address.second), 3_000)
            s.soTimeout = 5_000
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
            val input = DataInputStream(BufferedInputStream(s.getInputStream(), 256 * 1024))
            out.writeInt(PhoneProtocol.MAGIC)
            val hello = JSONObject().put("id", hub.studioId).put("name", hub.studioName).toString().toByteArray()
            PhoneProtocol.write(out, PhoneMessage(PhoneProtocol.HELLO, 0, 0, hello))
            out.flush()
            control = Thread({ sendControl(s, out) }, "PhoneCamControl").apply { start() }

            var width = 1920
            var height = 1080
            var rotation = 0
            var frames = 0
            var since = SystemClock.elapsedRealtime()
            while (alive()) {
                val m = PhoneProtocol.read(input)
                when (m.type) {
                    PhoneProtocol.WAITING -> hub.report(id, PhoneLink(PhoneStatus.WaitingApproval))
                    PhoneProtocol.DENIED -> return true
                    PhoneProtocol.CONFIG -> {
                        val o = JSONObject(String(m.data))
                        width = o.getInt("w").coerceIn(16, 4096)
                        height = o.getInt("h").coerceIn(16, 4096)
                        rotation = o.optInt("rot")
                    }
                    PhoneProtocol.CODEC -> {
                        // Ukuran atau lensa berubah: pemroses gambar dibuat ulang.
                        decoder?.close()
                        main.post { if (running) runCatching { texture.setDefaultBufferSize(width, height) } }
                        decoder = Decoder(target, width, height, rotation, m.data)
                    }
                    PhoneProtocol.FRAME -> {
                        decoder?.push(m)
                        frames++
                        val now = SystemClock.elapsedRealtime()
                        val first = hub.links.value[id]?.status != PhoneStatus.Playing
                        if (first || now - since >= 1_000) {
                            val fps = if (now - since >= 1_000) Math.round(frames * 1000f / (now - since)) else 0
                            hub.report(id, PhoneLink(PhoneStatus.Playing, width, height, fps))
                            since = now
                            frames = 0
                        }
                    }
                }
            }
            return false
        } finally {
            decoder?.close()
            runCatching { s.close() }
            control?.interrupt()
        }
    }

    /** Tally dan tanda hidup dikirim dari thread sendiri supaya tidak menunggu gambar. */
    private fun sendControl(s: Socket, out: DataOutputStream) {
        var sent: Tally? = null
        var lastPing = 0L
        runCatching {
            while (!s.isClosed) {
                val now = SystemClock.elapsedRealtime()
                val tally = hub.tallyOf(id)
                if (tally != sent || now - lastPing > 1_500) {
                    PhoneProtocol.write(out, PhoneMessage(PhoneProtocol.TALLY, 0, 0, byteArrayOf(tally.ordinal.toByte())))
                    out.flush()
                    sent = tally
                    lastPing = now
                }
                Thread.sleep(80)
            }
        }
    }

    /** H.264 → Surface. Keluaran diambil di thread terpisah supaya frame tampil begitu selesai. */
    private class Decoder(target: Surface, width: Int, height: Int, rotation: Int, csd: ByteArray) {
        private val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        @Volatile private var open = true
        private val drain: Thread

        init {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            if (rotation != 0) format.setInteger(MediaFormat.KEY_ROTATION, rotation)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            try {
                codec.configure(format, target, null, 0)
                codec.start()
            } catch (e: Exception) {
                codec.release()
                throw e
            }
            drain = Thread({
                val info = MediaCodec.BufferInfo()
                runCatching {
                    while (open) {
                        val i = codec.dequeueOutputBuffer(info, 50_000)
                        if (i >= 0) codec.releaseOutputBuffer(i, true)
                    }
                }
            }, "PhoneCamDecoder").apply { start() }
        }

        fun push(m: PhoneMessage) {
            val i = codec.dequeueInputBuffer(200_000)
            if (i < 0) return
            val buf = codec.getInputBuffer(i) ?: return
            buf.clear()
            val size = minOf(buf.capacity(), m.data.size)
            buf.put(m.data, 0, size)
            codec.queueInputBuffer(i, 0, size, m.ptsUs, 0)
        }

        fun close() {
            open = false
            runCatching { drain.join(300) }
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }
}
