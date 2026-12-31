package com.yuklive.app.video.phone

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.SystemClock
import com.pedro.common.ConnectChecker
import com.pedro.rtmp.rtmp.RtmpClient
import com.yuklive.app.video.ndi.Ndi
import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

enum class OutputStatus { Off, Connecting, On, Retrying, Failed }

/** Keadaan satu output kamera (RTMP atau NDI). */
data class OutputLink(
    val status: OutputStatus = OutputStatus.Off,
    /** Nama tujuan RTMP, atau nama source NDI. */
    val name: String = "",
    /** Alasan gagal, apa adanya dari jaringan. */
    val detail: String = "",
    /** NDI: berapa penerima yang sedang mengambil gambarnya. */
    val viewers: Int = 0,
) {
    val active: Boolean get() = status != OutputStatus.Off && status != OutputStatus.Failed
}

internal const val MIC_RATE = 48_000
private const val MIC_BLOCK = 1024

/** Mikrofon HP (atau yang dicolok) selama kamera ini mengirim ke RTMP atau NDI. */
internal class CameraMic(private val onSound: (ShortArray, Int, Long) -> Unit) {
    @Volatile var muted = false
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // Layar kameranya hanya terbuka setelah izin mikrofon diberikan.
    fun start() {
        if (running) return
        running = true
        thread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val record = runCatching {
                val min = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                AudioRecord(MediaRecorder.AudioSource.CAMCORDER, MIC_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, MIC_BLOCK * 16))
                    .takeIf { it.state == AudioRecord.STATE_INITIALIZED }?.also { it.startRecording() }
            }.getOrNull()
            val pcm = ShortArray(MIC_BLOCK * 2)
            while (running) {
                val n = record?.read(pcm, 0, pcm.size) ?: 0
                if (n <= 0) {
                    // Tanpa mikrofon tetap dikirim hening: sebagian platform menolak siaran tanpa suara.
                    runCatching { Thread.sleep(MIC_BLOCK * 1000L / MIC_RATE) }
                    pcm.fill(0)
                } else if (muted) pcm.fill(0)
                val count = if (n > 0) n else pcm.size
                onSound(pcm, count, System.nanoTime() / 1000 - count / 2 * 1_000_000L / MIC_RATE)
            }
            runCatching { record?.stop() }
            runCatching { record?.release() }
        }, "PhoneCamMic").also { it.start() }
    }

    fun stop() {
        running = false
        thread = null
    }
}

/** PCM 16-bit stereo → AAC. Semua dipanggil dari satu thread, kecuali [release]. */
private class Aac(private val onFrame: (ByteBuffer, MediaCodec.BufferInfo) -> Unit) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, MIC_RATE, 2).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MIC_BLOCK * 4)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        start()
    }
    private val info = MediaCodec.BufferInfo()

    fun feed(pcm: ShortArray, count: Int, ts: Long) {
        val at = codec.dequeueInputBuffer(10_000)
        if (at >= 0) {
            val b = codec.getInputBuffer(at)!!
            b.clear()
            b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(pcm, 0, count)
            codec.queueInputBuffer(at, 0, count * 2, ts, 0)
        }
        while (true) {
            val out = codec.dequeueOutputBuffer(info, 0)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (out < 0) return
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val data = ByteArray(info.size)
                codec.getOutputBuffer(out)!!.apply { position(info.offset) }.get(data)
                onFrame(ByteBuffer.wrap(data), MediaCodec.BufferInfo().apply { set(0, data.size, info.presentationTimeUs, info.flags) })
            }
            codec.releaseOutputBuffer(out, false)
        }
    }

    fun release() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }
}

/**
 * Kamera ini langsung ke server RTMP / RTMPS. Gambarnya dari encoder yang sama dengan yang dikirim ke studio, jadi tidak
 * dikompres dua kali.
 */
internal class CameraRtmp(
    private val routes: List<String>,
    private val onStatus: (OutputStatus, String) -> Unit,
    private val needKey: () -> Unit,
) : ConnectChecker {
    private val client = RtmpClient(this).apply {
        setReTries(RETRIES)
        setAudioInfo(MIC_RATE, true)
    }
    private val soundLock = Any()
    private var aac: Aac? = runCatching { Aac(::sendSound) }.getOrNull()
    @Volatile private var connected = false
    @Volatile private var closed = false
    @Volatile private var waitingKey = true
    /** Waktu awal siaran (µs); 0 = belum mulai. */
    @Volatile private var base = 0L
    private var route = 0

    fun start() {
        onStatus(OutputStatus.Connecting, "")
        client.connect(routes[0])
    }

    fun stop() {
        closed = true
        connected = false
        synchronized(soundLock) {
            aac?.release()
            aac = null
        }
        runCatching { client.disconnect() }
    }

    /** Pengenal gambar (SPS + PPS) dari encoder; dikirim ulang kalau encodernya diganti. */
    fun config(data: ByteArray, width: Int, height: Int, fps: Int) {
        val (sps, pps) = splitAvcConfig(data) ?: return
        client.setVideoResolution(width, height)
        client.setFps(fps)
        client.setVideoInfo(ByteBuffer.wrap(sps), ByteBuffer.wrap(pps), null)
        waitingKey = true
    }

    /** @param ts waktu gambar diambil (µs), jam yang sama dengan suaranya. */
    fun video(data: ByteArray, key: Boolean, ts: Long) {
        if (!connected || (waitingKey && !key)) return
        waitingKey = false
        if (base == 0L) base = ts
        val info = MediaCodec.BufferInfo().apply { set(0, data.size, (ts - base).coerceAtLeast(0L), if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) }
        client.sendVideo(ByteBuffer.wrap(data), info)
    }

    fun sound(pcm: ShortArray, count: Int, ts: Long) {
        val start = base
        if (!connected || start == 0L || ts < start) return
        synchronized(soundLock) { runCatching { aac?.feed(pcm, count, ts - start) } }
    }

    private fun sendSound(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (connected) client.sendAudio(data, info)
    }

    /** Internet tidak sanggup: antreannya menumpuk. */
    val congested: Boolean get() = connected && runCatching { client.hasCongestion() }.getOrDefault(false)

    override fun onConnectionStarted(url: String) = Unit

    override fun onConnectionSuccess() {
        if (closed) return
        client.setReTries(RETRIES)
        waitingKey = true
        connected = true
        needKey()
        onStatus(OutputStatus.On, "")
    }

    override fun onConnectionFailed(reason: String) {
        if (closed) return
        connected = false
        // Alamat streamnya berisi key, jadi tidak pernah ditampilkan.
        if (client.shouldRetry(reason)) {
            onStatus(OutputStatus.Retrying, reason)
            route = (route + 1) % routes.size
            client.reConnect(RETRY_MS, routes[route])
        } else {
            onStatus(OutputStatus.Failed, reason)
            stop()
        }
    }

    override fun onDisconnect() = Unit

    override fun onAuthError() {
        if (closed) return
        onStatus(OutputStatus.Failed, "auth")
        stop()
    }

    override fun onAuthSuccess() = Unit

    private companion object {
        const val RETRIES = 20
        const val RETRY_MS = 3_000L
    }
}

/** Pisahkan SPS dan PPS (lengkap dengan kode awalnya) dari data pengenal encoder H.264. */
internal fun splitAvcConfig(data: ByteArray): Pair<ByteArray, ByteArray>? {
    val starts = mutableListOf<Pair<Int, Int>>() // awal potongan, awal isinya
    var i = 0
    while (i + 3 < data.size) {
        if (data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte()) {
            starts += (if (i > 0 && data[i - 1] == 0.toByte()) i - 1 else i) to i + 3
            i += 3
        } else i++
    }
    var sps: ByteArray? = null
    var pps: ByteArray? = null
    starts.forEachIndexed { n, (from, body) ->
        val part = data.copyOfRange(from, starts.getOrNull(n + 1)?.first ?: data.size)
        when (data[body].toInt() and 0x1F) {
            7 -> sps = part
            8 -> pps = part
        }
    }
    return (sps ?: return null) to (pps ?: return null)
}

/**
 * Jam kamera tidak selalu sama dengan jam suara: sebagian HP memakai jam yang ikut jalan saat HP tidur.
 * @return selisih yang ditambahkan ke waktu gambar [ptsUs] supaya sama dengan [monoUs].
 */
internal fun clockOffset(ptsUs: Long, monoUs: Long, bootUs: Long): Long = when {
    monoUs - ptsUs in -50_000L..1_000_000L -> 0L
    bootUs - ptsUs in -50_000L..1_000_000L -> monoUs - bootUs
    else -> monoUs - ptsUs
}

internal fun clockOffset(ptsUs: Long): Long = clockOffset(ptsUs, System.nanoTime() / 1000, SystemClock.elapsedRealtimeNanos() / 1000)

/** Kamera ini sebagai source NDI. Gambar utuh dari kamera, dikompres oleh pustaka NDI. */
internal class CameraNdi {
    private val lock = ReentrantReadWriteLock()
    private var sender = 0L

    /** Dipanggil di luar main thread. */
    fun open(name: String): Boolean {
        if (!Ndi.ready) return false
        val s = Ndi.openSender(Ndi.bytes(name))
        lock.write { sender = s }
        return s != 0L
    }

    fun viewers(): Int = lock.read { if (sender != 0L) Ndi.viewers(sender) else 0 }

    /** Yang sedang dipakai penerimanya. */
    fun tally(): Tally = when (lock.read { if (sender != 0L) Ndi.tally(sender) else 0 }) {
        1 -> Tally.Program
        2 -> Tally.Preview
        else -> Tally.Off
    }

    fun video(image: Image, fps: Int, upsideDown: Boolean) = lock.read {
        if (sender == 0L) return@read
        val (y, u, v) = image.planes
        Ndi.sendVideo(sender, y.buffer, u.buffer, v.buffer, y.rowStride, u.rowStride, u.pixelStride, image.width, image.height, fps, upsideDown)
    }

    fun sound(pcm: ShortArray, count: Int) = lock.read {
        if (sender != 0L) Ndi.sendAudio(sender, pcm, count / 2, 2, MIC_RATE)
    }

    fun close() = lock.write {
        if (sender != 0L) Ndi.closeSender(sender)
        sender = 0L
    }
}
