package com.yuklive.app.stream

import android.content.Context
import android.view.Surface
import com.pedro.common.ConnectChecker
import com.pedro.common.VideoCodec
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.library.base.recording.RecordController
import com.pedro.library.generic.GenericStream
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.core.device.EncoderSupport
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.VideoCodecOption
import com.yuklive.app.stream.gl.DrawItem
import com.yuklive.app.stream.gl.FrameDropper
import com.yuklive.app.stream.gl.FrameMark
import com.yuklive.app.stream.gl.PipelineGate
import com.yuklive.app.stream.gl.SceneFilter
import com.yuklive.app.stream.gl.VideoInput
import com.yuklive.app.stream.gl.VideoPlacement
import com.yuklive.app.video.ClockSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rekaman bersih: pipeline kedua yang menerima gambar Program TANPA overlay dari pipeline utama
 * (lewat permukaan tambahan) lalu merekamnya ke MP4 dengan bitrate sendiri (biasanya lebih tinggi),
 * supaya enak diedit ulang. Audio = hasil mix yang sama.
 */
@Singleton
class CleanRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mixer: AudioMixer,
    private val store: RecordingStore,
) {
    /** Dihubungkan oleh StreamEngine: daftarkan/lepaskan permukaan umpan di pipeline utama. */
    var onFeedSurface: ((Surface?, Int, Int) -> Unit)? = null

    private var feedSize = 1920 to 1080
    private var feedSurface: Surface? = null
    private val feed = VideoInput { tex ->
        tex.setDefaultBufferSize(feedSize.first, feedSize.second)
        feedSurface?.release()
        val s = Surface(tex)
        feedSurface = s
        onFeedSurface?.invoke(s, feedSize.first, feedSize.second)
    }
    private val mark = FrameMark()
    private val scene = SceneFilter(mark).also { it.inputs = listOf(feed) }

    /** Pipeline ini menggambar tiap kali gambar Program tiba. */
    private val clock = ClockSource().also { c -> feed.onFrame = c::frameArrived }

    private val audio = object : AudioSource() {
        private var cb: GetMicrophoneData? = null
        override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean) = true
        override fun start(getMicrophoneData: GetMicrophoneData) {
            cb = getMicrophoneData
            mixer.extraOutputs.add(getMicrophoneData)
            mixer.acquireMonitor()
        }
        override fun stop() {
            cb?.let { mixer.extraOutputs.remove(it); mixer.releaseMonitor() }
            cb = null
        }
        override fun isRunning() = cb != null
        override fun release() = Unit
    }

    private val checker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) = Unit
        override fun onConnectionSuccess() = Unit
        override fun onConnectionFailed(reason: String) = Unit
        override fun onNewBitrate(bitrate: Long) = Unit
        override fun onDisconnect() = Unit
        override fun onAuthError() = Unit
        override fun onAuthSuccess() = Unit
    }

    private var stream: GenericStream? = null
    private val gate = PipelineGate { stream }
    private var file: File? = null
    private var target: RecordingStore.Target? = null
    private val direct = DirectRecordController()

    val isRecording: Boolean get() = stream?.isRecording == true

    /** @param to tempat akhirnya; null = tulis ke [fallback] dulu. Dibuang kalau rekamannya gagal dimulai. */
    fun start(fallback: File, to: RecordingStore.Target?, st: StreamSettings): Boolean {
        if (isRecording) return true
        if (begin(fallback, to, st)) return true
        to?.let(store::cancel)
        return false
    }

    private fun begin(fallback: File, to: RecordingStore.Target?, st: StreamSettings): Boolean {
        val s = stream ?: GenericStream(context, checker, clock, audio).also {
            it.setRecordController(direct)
            stream = it
        }
        val portrait = st.orientation == StreamOrientation.Portrait
        feedSize = st.outputWidth to st.outputHeight
        s.setVideoCodec(if (st.codec == VideoCodecOption.H265) VideoCodec.H265 else VideoCodec.H264)
        val ok = runCatching {
            val high = if (st.codec == VideoCodecOption.H264) EncoderSupport.highProfile else -1
            listOf(high, -1).distinct().any { profile ->
                s.prepareVideo(
                    width = st.resolution.width, height = st.resolution.height,
                    bitrate = st.cleanBitrateKbps * 1000, fps = st.fps, iFrameInterval = 1,
                    rotation = if (portrait) 90 else 0, profile = profile,
                )
            } && s.prepareAudio(st.sampleRate, st.stereo, 192 * 1000)
        }.getOrDefault(false)
        if (!ok) return false
        return runCatching {
            gate.settle()
            val gl = s.getGlInterface()
            gl.forceFpsLimit(st.fps * 2)
            gl.clearFilters()
            gl.addFilter(mark)
            gl.addFilter(scene)
            scene.dropper = FrameDropper(gl)
            scene.setItems(listOf(DrawItem("feed", feed, VideoPlacement())))
            direct.target = to?.file?.fileDescriptor
            s.startRecord(fallback.absolutePath) { _: RecordController.Status -> }
            target = to
            file = if (to == null) fallback else null
            true
        }.getOrElse {
            release()
            false
        }
    }

    /** @return tempat rekamannya: sudah di tujuan akhir, atau masih di folder aplikasi. */
    fun stop(): Pair<RecordingStore.Target?, File?> {
        val s = stream ?: return null to null
        val done = target to file
        runCatching { if (s.isRecording) gate.closing { s.stopRecord() } }
        release()
        target = null
        file = null
        return done
    }

    private fun release() {
        onFeedSurface?.invoke(null, 0, 0)
        feedSurface?.release()
        feedSurface = null
    }
}
