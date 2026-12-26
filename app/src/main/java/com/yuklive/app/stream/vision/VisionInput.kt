package com.yuklive.app.stream.vision

import android.graphics.Bitmap
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.yuklive.app.stream.gl.DrawItem
import com.yuklive.app.stream.gl.ItemPainter
import com.yuklive.app.stream.gl.SourceTexture
import com.yuklive.app.stream.gl.VideoPlacement
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Penglihatan AI untuk satu input: memisahkan orang dari latarnya dan mencari wajah. Semuanya jalan di
 * HP. Gambar kecil diambil dari input beberapa kali per detik, diolah di thread latar, dan hasilnya
 * dipakai semua kotak yang menampilkan input itu (Program, Preview, multiview).
 *
 * Fungsi yang berakhiran Gl hanya boleh dipanggil di thread GL.
 */
class VisionInput(private val source: SourceTexture, portrait: Boolean, private val onError: () -> Unit) {
    /** Keperluan semua kotak yang memakai input ini. */
    @Volatile var needMask = false
    @Volatile var needBlur = false
    @Volatile var needFaces = false

    val faces = FaceTracker()

    private val w = if (portrait) SHORT else LONG
    private val h = if (portrait) LONG else SHORT
    private val blurW = if (portrait) 90 else 160
    private val blurH = if (portrait) 160 else 90
    private val pixels: ByteBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
    private val busy = AtomicBoolean(false)
    private val item = DrawItem("vision", source, VideoPlacement())
    // Dibalik atas-bawah supaya baris pertama yang dibaca adalah baris teratas.
    private val upright = DrawItem("vision", source, VideoPlacement(rotation = 180, mirror = true))

    private class Mask(val data: ByteBuffer, val w: Int, val h: Int)

    @Volatile private var fresh: Mask? = null
    @Volatile private var closed = false

    /** true = AI tidak bisa jalan di HP ini; gambar ditampilkan apa adanya. */
    @Volatile var failed = false
        private set
    private var errors = 0

    // ---- Milik thread GL
    private var small = Target()
    private var blur = Target()
    private var maskTex = 0
    private var maskW = 0
    private var maskH = 0
    private var captured = false
    private var lastCapture = 0L

    /** 0 = belum ada hasil (kotaknya belum digambar, supaya latar asli tidak sempat terlihat). */
    val maskTexture: Int get() = maskTex
    val blurTexture: Int get() = blur.tex

    private class Target {
        var fbo = 0
        var tex = 0
        fun ensure(w: Int, h: Int) {
            if (fbo != 0) return
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            tex = id[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            linear()
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glGenFramebuffers(1, id, 0)
            fbo = id[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
        }
        fun release() {
            if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            fbo = 0
            tex = 0
        }
    }

    /** Konteks GL baru: id lama sudah tidak berlaku. */
    internal fun createGl() {
        small = Target()
        blur = Target()
        maskTex = 0
        maskW = 0
        maskH = 0
        if (captured) busy.set(false)
        captured = false
    }

    /** Dipanggil sekali per gambar, sebelum kotak-kotak digambar. */
    internal fun updateGl(painter: ItemPainter) {
        val now = SystemClock.elapsedRealtime()
        if (needFaces) faces.update(now)
        fresh?.let {
            fresh = null
            uploadMask(it)
        }
        if (failed || !source.ready()) return
        if (needBlur) paint(painter, item, blur, blurW, blurH)
        if (captured) {
            // Gambar yang diminta di frame sebelumnya sudah selesai digambar, jadi tidak perlu menunggu GPU.
            captured = false
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, small.fbo)
            pixels.position(0)
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            worker.post(::analyze)
        } else {
            val every = if (needMask) MASK_MS else FACE_MS
            if ((needMask || needFaces) && now - lastCapture >= (if (slow) every * 2 else every) && busy.compareAndSet(false, true)) {
                lastCapture = now
                paint(painter, upright, small, w, h)
                captured = true
            }
        }
    }

    private fun paint(painter: ItemPainter, what: DrawItem, to: Target, tw: Int, th: Int) {
        to.ensure(tw, th)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, to.fbo)
        GLES20.glViewport(0, 0, tw, th)
        painter.draw(what, tw, th)
    }

    private fun uploadMask(m: Mask) {
        if (maskTex == 0) {
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            maskTex = id[0]
            maskW = 0
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        m.data.position(0)
        if (m.w != maskW || m.h != maskH) {
            linear()
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, m.w, m.h, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, m.data)
            maskW = m.w
            maskH = m.h
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, m.w, m.h, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, m.data)
        }
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
    }

    /** Lepaskan tekstur. [forever] = input sudah tidak dipakai, model AI-nya ikut ditutup. */
    internal fun releaseGl(forever: Boolean) {
        small.release()
        blur.release()
        if (maskTex != 0) GLES20.glDeleteTextures(1, intArrayOf(maskTex), 0)
        maskTex = 0
        maskW = 0
        if (captured) busy.set(false)
        captured = false
        if (forever) {
            closed = true
            worker.post {
                runCatching { segmenter?.close() }
                runCatching { detector?.close() }
                segmenter = null
                detector = null
            }
        }
    }

    // ---- Milik thread worker
    private var segmenter: Segmenter? = null
    private var detector: FaceDetector? = null
    private var lastFaces = 0L

    private fun analyze() {
        try {
            if (closed) return
            // Disalin per giliran: pustaka boleh menyimpan bitmap-nya sebentar.
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            pixels.position(0)
            bmp.copyPixelsFromBuffer(pixels)
            val image = InputImage.fromBitmap(bmp, 0)
            val now = SystemClock.elapsedRealtime()
            if (needMask) segment(image)
            if (needFaces && now - lastFaces >= FACE_MS - 10) {
                lastFaces = now
                detect(image)
            }
            errors = 0
        } catch (_: Throwable) {
            if (++errors >= 5 && !failed) {
                failed = true
                onError()
            }
        } finally {
            busy.set(false)
        }
    }

    private fun segment(image: InputImage) {
        val s = segmenter ?: Segmentation.getClient(
            SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).enableRawSizeMask().build(),
        ).also { segmenter = it }
        val m = Tasks.await(s.process(image), WAIT_MS, TimeUnit.MILLISECONDS)
        val floats = m.buffer.also { it.rewind() }.asFloatBuffer()
        val n = m.width * m.height
        val out = ByteBuffer.allocateDirect(n)
        for (i in 0 until n) out.put((floats.get(i).coerceIn(0f, 1f) * 255f).toInt().toByte())
        fresh = Mask(out, m.width, m.height)
    }

    private fun detect(image: InputImage) {
        val d = detector ?: FaceDetection.getClient(
            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(0.08f).build(),
        ).also { detector = it }
        val found = Tasks.await(d.process(image), WAIT_MS, TimeUnit.MILLISECONDS)
        faces.detected(
            SystemClock.elapsedRealtime(),
            found.map { f ->
                val b = f.boundingBox
                FaceBox(
                    (b.exactCenterX() / w).coerceIn(0f, 1f), (b.exactCenterY() / h).coerceIn(0f, 1f), b.width() / w.toFloat(),
                )
            },
        )
    }

    companion object {
        /** HP sedang panas: kurangi kerja AI. */
        @Volatile var slow = false

        private const val LONG = 512
        private const val SHORT = 288
        private const val MASK_MS = 45L
        private const val FACE_MS = 120L
        private const val WAIT_MS = 2_000L

        private val worker by lazy {
            Handler(HandlerThread("Vision", Process.THREAD_PRIORITY_DEFAULT).also { it.start() }.looper)
        }

        private fun linear() {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
    }
}
