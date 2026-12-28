package com.yuklive.app.core.device

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Mengukur berapa gambar per detik yang sanggup digambar GPU dan dikompres encoder HP ini, lewat jalur yang sama dengan
 * siaran (OpenGL langsung ke encoder). Kurang dari satu detik per ukuran, jadi HP tidak sempat panas.
 */
internal object EncoderBench {

    /** @return gambar per detik; 0 = ukuran ini tidak bisa dipakai. */
    suspend fun measure(width: Int, height: Int, kbps: Int): Int {
        // Encoder yang tidak diberi tahu akan dipakai penuh berjalan santai, jadi hasilnya terlalu kecil.
        for (rate in listOf(if (height > 1080) 120 else 240, 0)) {
            val fps = Run(width, height, kbps, rate).fps()
            if (fps > 0) return fps
        }
        return 0
    }

    private class Run(private val width: Int, private val height: Int, private val kbps: Int, private val rate: Int) {
        private val result = CompletableDeferred<Int>()
        private val done = AtomicInteger()
        @Volatile private var startAt = 0L
        @Volatile private var firstAt = 0L
        @Volatile private var lastAt = 0L
        @Volatile private var codec: MediaCodec? = null

        suspend fun fps(): Int {
            Thread(::work, "EncoderBench").start()
            try {
                val fps = withTimeoutOrNull(MAX_WAIT_MS) { result.await() }
                // Encoder yang macet menahan thread penggambarnya; melepasnya membebaskan keduanya.
                if (fps == null) runCatching { codec?.release() }
                return fps ?: 0
            } finally {
                // Tes dilewati: encodernya segera dilepas, karena siaran akan memakainya.
                result.complete(0)
            }
        }

        private fun format() = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            if (rate > 0) setInteger(MediaFormat.KEY_OPERATING_RATE, rate)
        }

        private fun work() {
            val output = HandlerThread("EncoderBenchOut").apply { start() }
            var surface: Surface? = null
            var pattern: TestPattern? = null
            var fps = 0
            try {
                val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                codec = c
                c.setCallback(counter, Handler(output.looper))
                c.configure(format(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                surface = c.createInputSurface()
                c.start()
                pattern = TestPattern(surface, width, height)
                val began = SystemClock.elapsedRealtime()
                // HP yang sangat lambat diberi waktu lebih, supaya tetap terukur dan tidak dikira gagal.
                fun more() = SystemClock.elapsedRealtime() - began < (if (done.get() >= WARM_UP + MIN_FRAMES) DRAW_MS else SLOW_MS)
                var n = 0
                // Menggambar menunggu sendiri kalau encoder belum sanggup menerima gambar berikutnya.
                while (n < MAX_FRAMES && !result.isCompleted && more()) pattern.draw(n++)
                Thread.sleep(60)
                val all = done.get()
                fps = if (all >= WARM_UP + MIN_FRAMES) rate(all - WARM_UP, lastAt - firstAt) else rate(all - 1, lastAt - startAt)
            } catch (_: Throwable) {
                fps = 0
            } finally {
                runCatching { pattern?.close() }
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { surface?.release() }
                output.quitSafely()
                result.complete(fps)
            }
        }

        private fun rate(frames: Int, ns: Long): Int = if (frames < 1 || ns <= 0) 0 else (frames * 1_000_000_000.0 / ns).roundToInt()

        private val counter = object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit
            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                result.complete(0)
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                val real = info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                runCatching { codec.releaseOutputBuffer(index, false) }
                if (!real) return
                val now = System.nanoTime()
                when (done.incrementAndGet()) {
                    1 -> startAt = now
                    WARM_UP -> firstAt = now
                }
                lastAt = now
            }
        }
    }

    /** Gambar bergerak sepenuh layar, digambar OpenGL ke permukaan encoder. Beratnya kira-kira sama dengan satu scene. */
    private class TestPattern(surface: Surface, private val width: Int, private val height: Int) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var target: EGLSurface = EGL14.EGL_NO_SURFACE
        private val time: Int

        init {
            val v = IntArray(2)
            check(EGL14.eglInitialize(display, v, 0, v, 1))
            val configs = arrayOfNulls<EGLConfig>(1)
            val want = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
            )
            check(EGL14.eglChooseConfig(display, want, 0, configs, 0, 1, v, 0) && v[0] > 0)
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            target = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, target, target, context))
            val program = GLES20.glCreateProgram()
            listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT).forEach { (type, code) ->
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, code)
                GLES20.glCompileShader(shader)
                GLES20.glAttachShader(program, shader)
            }
            GLES20.glLinkProgram(program)
            GLES20.glUseProgram(program)
            time = GLES20.glGetUniformLocation(program, "t")
            val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            corners.position(0)
            val at = GLES20.glGetAttribLocation(program, "a")
            GLES20.glEnableVertexAttribArray(at)
            GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, corners)
            GLES20.glViewport(0, 0, width, height)
        }

        fun draw(n: Int) {
            GLES20.glUniform1f(time, n / 30f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, target, n * 1_000_000_000L / 30)
            check(EGL14.eglSwapBuffers(display, target))
        }

        /** eglTerminate sengaja tidak dipanggil: koneksinya dipakai bersama gambar Studio. */
        fun close() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, target)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }
    }

    private const val WARM_UP = 8
    private const val MIN_FRAMES = 5
    private const val MAX_FRAMES = 150
    private const val DRAW_MS = 800L
    private const val SLOW_MS = 2_500L
    private const val MAX_WAIT_MS = 5_000L

    private const val VERTEX = "attribute vec2 a; varying vec2 p; void main() { p = a; gl_Position = vec4(a, 0.0, 1.0); }"
    private const val FRAGMENT = """
        precision mediump float;
        varying vec2 p;
        uniform float t;
        void main() {
            vec3 c = vec3(0.0);
            for (int i = 1; i < 7; i++) {
                float f = float(i);
                c += 0.5 + 0.5 * sin(vec3(p.x, p.y, p.x + p.y) * f * 9.0 + t * f);
            }
            gl_FragColor = vec4(c / 6.0, 1.0);
        }
    """
}
