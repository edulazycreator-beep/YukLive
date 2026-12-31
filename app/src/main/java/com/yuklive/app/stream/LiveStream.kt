package com.yuklive.app.stream

import android.os.SystemClock
import android.os.Looper
import android.os.Handler
import android.content.Context
import android.media.MediaCodec
import com.pedro.common.AudioCodec
import com.pedro.common.ConnectChecker
import com.pedro.common.VideoCodec
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.video.VideoEncoder
import com.pedro.library.base.StreamBase
import com.pedro.library.util.streamclient.GenericStreamClient
import com.pedro.library.util.streamclient.RtmpStreamClient
import com.pedro.library.util.streamclient.RtspStreamClient
import com.pedro.library.util.streamclient.SrtStreamClient
import com.pedro.library.util.streamclient.StreamClientListener
import com.pedro.library.util.streamclient.UdpStreamClient
import com.pedro.rtmp.rtmp.RtmpClient
import com.pedro.rtsp.rtsp.RtspClient
import com.pedro.srt.srt.SrtClient
import com.pedro.udp.UdpClient
import java.nio.ByteBuffer

/**
 * Siaran utama. Sama seperti GenericStream milik RootEncoder (Apache 2.0), ditambah rekaman yang punya
 * encoder sendiri: mutu rekaman tidak ikut turun saat bitrate siaran diturunkan.
 *
 * Dua encoder disiapkan sekaligus, tapi hanya yang diperlukan yang diberi gambar ([route]): live saja =
 * encoder siaran, rekam saja = encoder rekaman, live sambil rekam = keduanya.
 */
class LiveStream(
    context: Context,
    private val checker: ConnectChecker,
    videoSource: VideoSource,
    audioSource: AudioSource,
) : StreamBase(context, videoSource, audioSource) {

    private enum class Protocol { None, Rtmp, Rtsp, Srt, Udp }

    private val keyframes = object : StreamClientListener {
        override fun onRequestKeyframe() = requestKeyframe()
    }
    // Bawaannya 5 detik: terlalu singkat untuk sambungan aman di jaringan seluler yang lambat.
    private val rtmp = RtmpClient(checker).apply { socketTimeout = 15_000 }
    private val rtsp = RtspClient(checker)
    private val srt = SrtClient(checker)
    private val udp = UdpClient(checker)
    private val client = GenericStreamClient(
        RtmpStreamClient(rtmp, keyframes), RtspStreamClient(rtsp, keyframes),
        SrtStreamClient(srt, keyframes), UdpStreamClient(udp, keyframes),
    )
    private var protocol = Protocol.None

    /** Rekaman memakai encoder sendiri (disiapkan lewat prepareVideo dengan ukuran rekaman). */
    var splitRecord = false

    /** Data siaran yang sudah terenkode, dan data awal codec-nya (sps, pps, vps). */
    var onStreamVideo: ((ByteBuffer, MediaCodec.BufferInfo) -> Unit)? = null
    var onStreamVideoInfo: ((ByteBuffer, ByteBuffer?, ByteBuffer?) -> Unit)? = null

    // ---------------------------------------------------------------- Beberapa platform sekaligus

    @Volatile private var relays: List<Relay> = emptyList()
    private var audioInfo: Pair<Int, Boolean>? = null

    /** Ikut kirim siaran ini lewat [r]. Panggil setelah startStream. */
    fun attach(r: Relay) {
        audioInfo?.let { (rate, stereo) -> r.audioInfo(rate, stereo) }
        synchronized(this) {
            videoInfo?.let { (sps, pps, vps) -> r.videoInfo(sps.duplicate(), pps?.duplicate(), vps?.duplicate()) }
            relays = relays + r
        }
    }

    fun detachRelays() {
        relays = emptyList()
    }

    /** Lepaskan tujuan utama saja; encoder dan platform lain tetap jalan. */
    fun dropMain() = stopStreamImp()

    // ---------------------------------------------------------------- Pembagian gambar ke encoder

    private var streamFed = true
    private var recordFed = true
    private val streamEncoder by lazy { encoder("videoEncoder") }
    private val recordEncoder by lazy { encoder("videoEncoderRecord") }

    /** Encoder pustaka bersifat privat. Kalau tidak bisa diambil, keduanya dibiarkan selalu jalan. */
    private fun encoder(name: String): VideoEncoder? = runCatching {
        val f = StreamBase::class.java.getDeclaredField("$name\$delegate")
        f.isAccessible = true
        (f.get(this) as Lazy<*>).value as VideoEncoder
    }.getOrNull()

    /** Panggil setiap kali live atau rekam dimulai / berhenti. */
    fun route() {
        if (!isStreaming && !isRecording) {
            // Berikutnya pustaka memasang keduanya lagi.
            streamFed = true
            recordFed = true
            return
        }
        if (!splitRecord) return
        val gl = getGlInterface()
        if (isStreaming != streamFed) {
            if (!isStreaming) {
                // Hanya dilepas kalau nanti bisa dipasang lagi.
                if (streamEncoder != null) {
                    gl.removeMediaCodecSurface()
                    streamFed = false
                }
            } else streamEncoder?.inputSurface?.let {
                gl.addMediaCodecSurface(it)
                streamFed = true
            }
        }
        if (isRecording != recordFed) {
            if (!isRecording) {
                if (recordEncoder != null) {
                    gl.removeMediaCodecRecordSurface()
                    recordFed = false
                }
            } else recordEncoder?.inputSurface?.let {
                gl.addMediaCodecRecordSurface(it)
                recordFed = true
            }
        }
        requestKeyframe()
    }

    // ---------------------------------------------------------------- Isi GenericStream

    override fun getStreamClient(): GenericStreamClient = client

    override fun setVideoCodecImp(codec: VideoCodec) {
        require(codec == VideoCodec.H264 || codec == VideoCodec.H265) { "Unsupported codec: ${codec.name}" }
        rtmp.setVideoCodec(codec)
        rtsp.setVideoCodec(codec)
        srt.setVideoCodec(codec)
        udp.setVideoCodec(codec)
    }

    override fun setAudioCodecImp(codec: AudioCodec) {
        require(codec == AudioCodec.AAC) { "Unsupported codec: ${codec.name}" }
        rtmp.setAudioCodec(codec)
        rtsp.setAudioCodec(codec)
        srt.setAudioCodec(codec)
        udp.setAudioCodec(codec)
    }

    override fun onAudioInfoImp(sampleRate: Int, isStereo: Boolean) {
        audioInfo = sampleRate to isStereo
        relays.forEach { it.audioInfo(sampleRate, isStereo) }
        rtmp.setAudioInfo(sampleRate, isStereo)
        rtsp.setAudioInfo(sampleRate, isStereo)
        srt.setAudioInfo(sampleRate, isStereo)
        udp.setAudioInfo(sampleRate, isStereo)
    }

    override fun startStreamImp(endPoint: String) {
        client.connecting(endPoint)
        val url = endPoint.lowercase()
        when {
            url.startsWith("rtmp") -> {
                protocol = Protocol.Rtmp
                val size = getVideoResolution()
                rtmp.setVideoResolution(size.width, size.height)
                rtmp.setFps(getVideoFps())
                connectWhenFree(endPoint)
            }
            url.startsWith("rtsp") -> {
                protocol = Protocol.Rtsp
                rtsp.connect(endPoint)
            }
            url.startsWith("srt") -> {
                protocol = Protocol.Srt
                srt.connect(endPoint)
            }
            url.startsWith("udp") -> {
                protocol = Protocol.Udp
                udp.connect(endPoint)
            }
            else -> main.post {
                checker.onConnectionFailed("Unsupported protocol. Only support rtmp, rtsp and srt")
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var rtmpStoppedAt = 0L
    private var videoInfo: Triple<ByteBuffer, ByteBuffer?, ByteBuffer?>? = null

    /**
     * Pustaka memutus sambungan lama di belakang layar. Go Live yang ditekan tepat setelah siaran berakhir
     * diabaikan begitu saja olehnya ("Menyambung" selamanya), jadi ditunggu dulu sampai yang lama benar-benar tutup.
     */
    private fun connectWhenFree(endPoint: String, closed: Boolean = false) {
        val since = SystemClock.elapsedRealtime() - rtmpStoppedAt
        if (rtmpStoppedAt == 0L || since > 10_000 || closed) {
            videoInfo?.let { (sps, pps, vps) -> rtmp.setVideoInfo(sps.duplicate(), pps?.duplicate(), vps?.duplicate()) }
            rtmp.connect(endPoint)
            return
        }
        val done = !rtmp.isStreaming
        main.postDelayed({ if (isStreaming && protocol == Protocol.Rtmp) connectWhenFree(endPoint, done) }, if (done) 300L else 50L)
    }

    private fun ByteBuffer.copy(): ByteBuffer = duplicate().let { b -> ByteBuffer.allocateDirect(b.remaining()).put(b).apply { flip() } }

    override fun stopStreamImp() {
        when (protocol) {
            Protocol.Rtmp -> {
                rtmpStoppedAt = SystemClock.elapsedRealtime()
                rtmp.disconnect()
            }
            Protocol.Rtsp -> rtsp.disconnect()
            Protocol.Srt -> srt.disconnect()
            Protocol.Udp -> udp.disconnect()
            Protocol.None -> Unit
        }
        protocol = Protocol.None
    }

    override fun onVideoInfoImp(sps: ByteBuffer, pps: ByteBuffer?, vps: ByteBuffer?) {
        onStreamVideoInfo?.invoke(sps.duplicate(), pps?.duplicate(), vps?.duplicate())
        synchronized(this) {
            videoInfo = Triple(sps.copy(), pps?.copy(), vps?.copy())
            relays.forEach { it.videoInfo(sps.duplicate(), pps?.duplicate(), vps?.duplicate()) }
        }
        rtmp.setVideoInfo(sps, pps, vps)
        rtsp.setVideoInfo(sps, pps, vps)
        srt.setVideoInfo(sps, pps, vps)
        udp.setVideoInfo(sps, pps, vps)
    }

    override fun getVideoDataImp(videoBuffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        onStreamVideo?.invoke(videoBuffer, info)
        relays.forEach { it.video(videoBuffer.duplicate(), info) }
        when (protocol) {
            Protocol.Rtmp -> rtmp.sendVideo(videoBuffer, info)
            Protocol.Rtsp -> rtsp.sendVideo(videoBuffer, info)
            Protocol.Srt -> srt.sendVideo(videoBuffer, info)
            Protocol.Udp -> udp.sendVideo(videoBuffer, info)
            Protocol.None -> Unit
        }
    }

    override fun getAudioDataImp(audioBuffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        relays.forEach { it.audio(audioBuffer.duplicate(), info) }
        when (protocol) {
            Protocol.Rtmp -> rtmp.sendAudio(audioBuffer, info)
            Protocol.Rtsp -> rtsp.sendAudio(audioBuffer, info)
            Protocol.Srt -> srt.sendAudio(audioBuffer, info)
            Protocol.Udp -> udp.sendAudio(audioBuffer, info)
            Protocol.None -> Unit
        }
    }
}
