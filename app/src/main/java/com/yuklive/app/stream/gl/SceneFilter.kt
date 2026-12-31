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
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.stream.vision.VisionInput
import java.util.concurrent.atomic.AtomicInteger

/** Tekstur 2D milik pipeline ini yang sudah seukuran frame dan tegak. */
open class FrameTexture : SourceTexture {
    @Volatile var id: Int = -1
    override val isExternal = false
    override fun ready() = id > 0
    override fun textureId() = id
    override fun copyMatrix(out: FloatArray) = Matrix.setIdentityM(out, 0)
}

/** Kamera HP: keluaran sumber utama pipeline. */
class CameraTexture : FrameTexture() {
    @Volatile private var fresh = true
    @Volatile private var since = 0L
    private var last = 0L
    private var changes = 0

    override fun ready() = fresh && super.ready()

    /** Pipeline baru dinyalakan dengan kamera: gambar pertamanya pasti dari kamera. */
    fun fromStart() {
        fresh = true
    }

    /** Kamera baru menggantikan sumber lain: sampai gambar pertamanya tiba, isi tekstur ini masih milik sumber lama. */
    fun expect() {
        changes = 0
        since = System.nanoTime()
        fresh = false
    }

    /** Sumber utamanya bukan kamera lagi. */
    fun lost() {
        since = Long.MAX_VALUE
        fresh = false
    }

    /** Gambar dengan waktu [stamp] sedang dipakai (thread GL). */
    internal fun seen(stamp: Long) {
        if (fresh || since == Long.MAX_VALUE) return
        if (stamp != last) {
            last = stamp
            changes++
        }
        // Jam kamera di sebagian HP berbeda sendiri, jadi beberapa gambar baru berturut-turut juga cukup sebagai bukti.
        if (stamp > since || changes > 3) fresh = true
    }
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

    companion object {
        private const val MAX_CATCH_UP = 4
        private val main = Handler(Looper.getMainLooper())

        /** Thread untuk kabar gambar baru dari semua input. */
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

    private class Moving(val mix: SceneMix, val from: List<DrawItem>)

    @Volatile private var items: List<DrawItem> = emptyList()
    @Volatile private var moving: Moving? = null

    /** Susunan yang terakhir digambar; titik awal transisi berikutnya. */
    @Volatile private var shown: List<DrawItem> = emptyList()

    /**
     * Susunan yang tampil di Program, urut dari paling bawah. Dengan [mix], susunan sekarang berganti ke [list]
     * menurut gaya dan jamnya. Perubahan tanpa [mix] selama transisi hanya mengganti tujuannya.
     */
    fun setItems(list: List<DrawItem>, mix: SceneMix? = null) {
        if (mix != null) moving = Moving(mix, shown)
        items = list
    }

    /** Gambar Program yang terakhir jadi, untuk panggung 9:16 dan pencari wajahnya. */
    val program = FrameTexture()

    private val frame = GlTarget()

    /** Scene baru selama transisi pudar; hanya ada selama itu. */
    private val incoming = GlTarget()
    private val incomingTexture = FrameTexture()

    // Rencana satu gambar, ditentukan [plan].
    private var pass = false
    private var base: List<DrawItem> = emptyList()
    private var next: List<DrawItem>? = null
    private var style = TransitionType.Cut
    private var progress = 0f

    /** Ditentukan sekali per gambar, sebelum filter dihubungkan, supaya filter berikutnya memakai tekstur yang tepat. */
    override fun getTexId(): Int {
        if (!reuse.pending) plan()
        return if (pass) previousTexId else frame.texture
    }

    private fun plan() {
        val now = SystemClock.elapsedRealtime()
        val m = moving
        m?.mix?.begin(now)
        next = null
        when {
            m == null -> base = items
            !m.mix.started -> base = m.from
            m.mix.done(now) -> {
                moving = null
                base = items
            }
            m.mix.style == TransitionType.Move -> base = blendScenes(m.from, items, m.mix.progress, { it.key }, { it.placement }, { i, p -> i.at(p) })
            else -> {
                base = m.from
                next = items
                style = m.mix.style
                progress = m.mix.progress
            }
        }
        fun List<DrawItem>.isCamera() = singleOrNull()?.isPlainFrameOf(camera) == true
        pass = camera?.ready() == true && base.isCamera() && next?.isCamera() != false
        shown = next ?: base
    }

    private val live = LinkedHashSet<VideoInput>()
    private val seeing = LinkedHashSet<VisionInput>()
    private val painter = ItemPainter()
    private val reuse = mark.Reuse()

    override fun initGlFilter(context: Context) {
        painter.reset()
        live.clear()
        seeing.clear()
        frame.forget()
        incoming.forget()
    }

    /** Teksturnya harus sudah ada sebelum gambar pertama, karena filter berikutnya dihubungkan lebih dulu. */
    override fun initFBOLink() = frame.ensure(width, height)

    override fun draw() {
        if (reuse.skip()) return
        val lost = dropper?.drop() ?: 0
        perf.begin(System.nanoTime(), dropper?.behind == true, lost)
        camera?.id = previousTexId
        dropper?.let { camera?.seen(it.stamp) }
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

        program.id = if (pass) previousTexId else frame.texture
        val add = next
        if (!pass) {
            painter.begin()
            if (add == null) paint(frame, base) else mixInto(base, add)
            painter.end()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }
        // Satu input yang bermasalah tidak boleh menghentikan siaran.
        clearGlErrors()
        if (add == null) incoming.release()
        painter.trim(if (add == null) base else base + add)
    }

    private fun paint(to: GlTarget, list: List<DrawItem>) {
        to.bind(width, height)
        clear()
        list.forEach { painter.draw(it, width, height) }
    }

    private fun clear() {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    /** Campuran dua scene yang sama-sama utuh; tidak ada saat ketika gambarnya kosong. */
    private fun mixInto(from: List<DrawItem>, to: List<DrawItem>) {
        when (style) {
            TransitionType.Slide -> {
                val x = Math.round(width * ease(progress))
                frame.bind(width, height)
                clear()
                part(-x, 0, 0, width - x, height, from)
                part(width - x, width - x, 0, x, height, to)
            }
            TransitionType.Wipe -> {
                val y = Math.round(height * ease(progress))
                paint(frame, from)
                part(0, 0, height - y, width, y, to)
            }
            else -> {
                paint(incoming, to)
                paint(frame, from)
                incomingTexture.id = incoming.texture
                painter.draw(DrawItem("mix", incomingTexture, VideoPlacement(alpha = progress)), width, height)
            }
        }
    }

    /** Satu scene digeser mendatar sejauh [x], digambar hanya di potongan [w] x [h] mulai ([l], [b]) (kiri bawah = 0). */
    private fun part(x: Int, l: Int, b: Int, w: Int, h: Int, list: List<DrawItem>) {
        if (w <= 0 || h <= 0) return
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(l, b, w, h)
        clear()
        GLES20.glViewport(x, 0, width, height)
        list.forEach { painter.draw(it, width, height) }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    override fun drawFilter() = Unit
    override fun disableResources() = Unit

    override fun release() {
        live.forEach { it.releaseGl() }
        live.clear()
        seeing.forEach { it.releaseGl(forever = it !in visions) }
        seeing.clear()
        painter.release()
        frame.release()
        incoming.release()
        perf.reset()
        camera?.id = -1
        program.id = -1
        pass = false
        base = emptyList()
        next = null
        moving = null
        shown = emptyList()
    }
}
