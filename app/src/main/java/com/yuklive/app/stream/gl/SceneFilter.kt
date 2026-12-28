package com.yuklive.app.stream.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.pedro.encoder.input.gl.render.RenderMode
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import com.yuklive.app.stream.vision.VisionInput
import java.util.concurrent.atomic.AtomicInteger

/** Tekstur kamera HP: keluaran sumber utama pipeline (sudah tegak, seukuran frame). */
class CameraTexture : SourceTexture {
    @Volatile var id: Int = -1
    override val isExternal = false
    override fun ready() = id != -1
    override fun textureId() = id
    override fun copyMatrix(out: FloatArray) = Matrix.setIdentityM(out, 0)
}

/**
 * Satu input video dengan SurfaceTexture sendiri (capture card, NDI, file, …). Teksturnya dibuat di
 * thread GL; tiap kali pipeline dibuat ulang, [onSurfaceReady] dipanggil lagi di main thread.
 *
 * @param keep gambar yang boleh menunggu giliran. 0 = selalu pakai yang terbaru (input langsung: jeda
 * sekecil mungkin); 1 = simpan satu cadangan supaya gerakannya rata (file video).
 */
class VideoInput(private val keep: Int = 0, private val onSurfaceReady: (SurfaceTexture) -> Unit) : SourceTexture {
    private val texId = intArrayOf(-1)
    @Volatile private var surfaceTexture: SurfaceTexture? = null
    private val waiting = AtomicInteger()

    /** Dipanggil tiap gambar baru tiba, di thread latar. */
    @Volatile var onFrame: (() -> Unit)? = null

    @Volatile private var hasFrame = false
    private val matrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    override val isExternal = true
    override fun ready() = hasFrame
    override fun textureId() = texId[0]
    override fun copyMatrix(out: FloatArray) = System.arraycopy(matrix, 0, out, 0, 16)

    internal fun createGl() {
        GlUtil.createExternalTextures(1, texId, 0)
        val st = SurfaceTexture(texId[0])
        hasFrame = false
        waiting.set(0)
        surfaceTexture = st
        // Thread sendiri: main thread yang sibuk menggambar layar tidak boleh menunda gambar.
        st.setOnFrameAvailableListener({
            if (surfaceTexture === st) {
                waiting.incrementAndGet()
                hasFrame = true
                onFrame?.invoke()
            }
        }, frames)
        // Main thread yang sibuk bisa baru sampai ke sini setelah pipeline-nya berganti: tekstur itu sudah mati.
        main.post { if (surfaceTexture === st) onSurfaceReady(st) }
    }

    internal fun updateGl() {
        val st = surfaceTexture ?: return
        // Satu updateTexImage hanya mengambil satu gambar tertua. Kalau input lebih cepat dari siaran,
        // antreannya harus dihabiskan; kalau tidak, gambar makin lama makin telat.
        val n = (waiting.get() - keep).coerceIn(1, MAX_CATCH_UP)
        runCatching {
            repeat(n) { st.updateTexImage() }
            st.getTransformMatrix(matrix)
        }
        waiting.updateAndGet { (it - n).coerceAtLeast(0) }
    }

    internal fun releaseGl() {
        surfaceTexture?.release()
        surfaceTexture = null
        if (texId[0] != -1) GLES20.glDeleteTextures(1, texId, 0)
        texId[0] = -1
        hasFrame = false
    }

    private companion object {
        const val MAX_CATCH_UP = 4
        val main = Handler(Looper.getMainLooper())
        val frames by lazy { Handler(HandlerThread("InputFrames", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }.looper) }
    }
}

/**
 * Penanda awal gambar untuk encoder. RootEncoder menjalankan semua filter dua kali per frame saat
 * live atau rekam: sekali untuk encoder, sekali untuk layar HP. Dengan penanda ini hasil yang pertama
 * dipakai lagi untuk yang kedua. Filter ini sendiri tidak menggambar apa pun.
 */
class FrameMark : BaseFilterRender() {
    var frame = 0
        private set

    init {
        renderMode = RenderMode.OUTPUT
    }

    /** Gambar baru untuk encoder sedang disiapkan: pustaka menghubungkan semua filter dulu, baru menggambarnya. */
    var starting = false
        private set

    override fun setPreviousTexId(texId: Int) {
        super.setPreviousTexId(texId)
        starting = true
    }

    override fun draw() {
        frame++
        starting = false
    }

    override fun getTexId(): Int = previousTexId
    override fun initGlFilter(context: Context) = Unit
    override fun initFBOLink() = Unit
    override fun releaseFilter() = Unit
    override fun drawFilter() = Unit
    override fun disableResources() = Unit
    override fun release() = Unit

    /** Satu filter yang boleh memakai ulang gambarnya di frame yang sama. */
    inner class Reuse {
        private var drawn = -1
        private var reused = true

        /** true = [skip] berikutnya akan memakai hasil yang sudah ada. */
        val pending: Boolean get() = !starting && frame == drawn && !reused

        /** true = hasil untuk frame ini sudah ada, tidak perlu digambar lagi. */
        fun skip(): Boolean {
            val fresh = frame != drawn
            if (!fresh && !reused) {
                reused = true
                return true
            }
            drawn = frame
            reused = !fresh
            return false
        }
    }
}

/**
 * Menyusun semua input video satu scene dalam SEKALI jalan: frame dikosongkan, lalu tiap kotak
 * digambar langsung di tempatnya. Biaya hampir tidak bertambah oleh jumlah input, karena yang
 * digambar hanya luas kotaknya.
 *
 * Input yang terdaftar di [inputs] tetap diperbarui walau tidak tampil di Program, supaya PREVIEW dan
 * multiview punya gambarnya.
 *
 * Kalau scene-nya hanya kamera HP selayar penuh tanpa filter, tidak ada yang digambar: gambar kamera diteruskan
 * apa adanya. Itu susunan yang paling sering dipakai, dan menghemat satu kali salin 1080p di setiap gambar.
 */
class SceneFilter(private val mark: FrameMark, private val camera: CameraTexture? = null) : BaseFilterRender() {

    @Volatile var inputs: List<VideoInput> = emptyList()

    /** Penglihatan AI input yang memerlukannya (hapus latar, ikut wajah). */
    @Volatile var visions: List<VisionInput> = emptyList()

    /** Pembuang gambar telat dan pengukur kecepatan (hanya pipeline yang memerlukannya). */
    @Volatile var dropper: FrameDropper? = null
    val perf = PerfMeter()

    private class Move(val from: List<DrawItem>, val start: Long, val duration: Long)

    @Volatile private var items: List<DrawItem> = emptyList()
    @Volatile private var move: Move? = null
    /** Susunan yang terakhir digambar; titik awal transisi berikutnya. */
    @Volatile private var shown: List<DrawItem> = emptyList()

    /**
     * Susunan yang tampil di Program, urut dari paling bawah. [moveMs] > 0 = bergerak dari susunan
     * sekarang. Perubahan tanpa [moveMs] saat sedang bergerak hanya mengganti tujuannya.
     */
    fun setItems(list: List<DrawItem>, moveMs: Long = 0) {
        if (moveMs > 0) move = Move(shown, SystemClock.elapsedRealtime(), moveMs)
        items = list
    }

    /** Gambar Program yang terakhir jadi, untuk panggung 9:16 dan pencari wajahnya. */
    val program = CameraTexture()

    private var pass = false
    private var frameItems: List<DrawItem> = emptyList()

    /** Ditentukan sekali per gambar, sebelum filter dihubungkan, supaya filter berikutnya memakai tekstur yang tepat. */
    override fun getTexId(): Int {
        if (!reuse.pending) {
            frameItems = current()
            pass = frameItems.singleOrNull()?.isPlainFrameOf(camera) == true
        }
        return if (pass) previousTexId else super.getTexId()
    }

    private val live = LinkedHashSet<VideoInput>()
    private val seeing = LinkedHashSet<VisionInput>()
    private val painter = ItemPainter()
    private val reuse = mark.Reuse()

    override fun initGlFilter(context: Context) {
        painter.reset()
        live.clear()
        seeing.clear()
    }

    private fun current(): List<DrawItem> {
        val m = move ?: return items
        val t = (SystemClock.elapsedRealtime() - m.start) / m.duration.toFloat()
        if (t >= 1f) {
            move = null
            return items
        }
        return blendScenes(m.from, items, t, { it.key }, { it.placement }, { i, p -> i.at(p) })
    }

    override fun draw() {
        if (reuse.skip()) return
        val lost = dropper?.drop() ?: 0
        perf.begin(System.nanoTime(), dropper?.behind == true, lost)
        camera?.id = previousTexId
        val wanted = inputs
        live.filter { it !in wanted }.forEach {
            live.remove(it)
            it.releaseGl()
        }
        wanted.forEach { if (live.add(it)) it.createGl() }
        live.forEach { it.updateGl() }
        val eyes = visions
        if (seeing.isNotEmpty() || eyes.isNotEmpty()) {
            seeing.filter { it !in eyes }.forEach {
                seeing.remove(it)
                it.releaseGl(forever = true)
            }
            eyes.forEach {
                if (seeing.add(it)) it.createGl()
                it.updateGl(painter)
            }
        }

        val list = frameItems
        shown = list
        program.id = if (pass) previousTexId else renderHandler.texId[0]
        if (pass) {
            painter.trim(list)
            return
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, renderHandler.fboId[0])
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        painter.begin()
        list.forEach { painter.draw(it, width, height) }
        painter.end()
        painter.trim(list)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        // Filter berikutnya melempar error kalau masih ada sisa galat GL. Satu input yang bermasalah
        // tidak boleh menghentikan siaran.
        repeat(8) { if (GLES20.glGetError() == GLES20.GL_NO_ERROR) return }
    }

    override fun drawFilter() = Unit
    override fun disableResources() = Unit

    override fun release() {
        live.forEach { it.releaseGl() }
        live.clear()
        seeing.forEach { it.releaseGl(forever = it !in visions) }
        seeing.clear()
        painter.release()
        perf.reset()
        camera?.id = -1
        program.id = -1
        pass = false
        frameItems = emptyList()
        move = null
        shown = emptyList()
    }
}
