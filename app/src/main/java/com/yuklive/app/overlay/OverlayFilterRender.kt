package com.yuklive.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.SystemClock
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.stream.gl.FrameMark
import com.yuklive.app.stream.gl.GlTarget
import com.yuklive.app.stream.gl.SceneMix
import com.yuklive.app.stream.gl.ease
import com.yuklive.app.stream.gl.smoothTexture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/**
 * Filter OpenGL di pipeline RootEncoder yang menempelkan satu bitmap transparan (semua overlay + subtitle) di atas
 * video, menutupi seluruh frame. Karena berada di dalam pipeline, hasilnya ikut ter-encode ke stream & rekaman,
 * bukan hanya tampil di layar.
 *
 * Biasanya hanya potongan yang berubah yang diunggah ([Update.full] = false). Karena potongan menimpa gambar
 * sebelumnya, tidak ada yang boleh terlewat: compositor menunggu [idle] sebelum mengirim lagi. Bitmap dikembalikan
 * ke pool milik compositor lewat [onRelease].
 *
 * Saat pindah scene, overlay scene lama tetap di GPU dan dicampur dengan yang baru menurut [SceneMix]: compositor
 * cukup menggambar overlay barunya satu kali, dan gerakannya pas dengan videonya.
 */
class OverlayFilterRender(
    private val onRelease: (Bitmap) -> Unit,
    /** Dipanggil saat filter belum punya gambar (mis. setelah pipeline GL dibuat ulang). */
    private val onNeedFrame: () -> Unit = {},
) : BaseFilterRender() {

    class Patch(val bitmap: Bitmap, val x: Int, val y: Int)

    /** [width] x [height] = ukuran gambar overlay seutuhnya. */
    class Update(
        val width: Int, val height: Int, val full: Boolean, val patches: List<Patch>,
        /** Setelah kiriman ini tidak ada apa pun yang terlihat di overlay. */
        val empty: Boolean = false,
        /** Kiriman ini overlay scene baru: dipakai begitu videonya mulai berganti. */
        val mix: SceneMix? = null,
    )

    /** Overlay satu scene di GPU. */
    private class Sheet {
        val tex = IntArray(1)
        var width = 0
        var height = 0

        /** Tidak ada apa pun yang terlihat, jadi menempelkannya tidak mengubah gambar. */
        var empty = true

        fun release() {
            if (tex[0] != 0) GLES20.glDeleteTextures(1, tex, 0)
            tex[0] = 0
            width = 0
            height = 0
            empty = true
        }
    }

    private val pending = AtomicReference<Update?>(null)

    /** Kiriman terakhir sudah dipakai. */
    val idle: Boolean get() = pending.get() == null

    /** Kapan filter ini terakhir ikut menggambar (elapsedRealtime). Tanpa live / rekam filter ini tidak dijalankan. */
    @Volatile var usedAt = 0L
        private set

    /** Filter ini sedang ikut menggambar siaran atau rekaman. */
    val busy: Boolean get() = SystemClock.elapsedRealtime() - usedAt < STALE_MS

    /** Diisi bila hasil untuk encoder boleh dipakai lagi untuk layar HP di frame yang sama. */
    var reuse: FrameMark.Reuse? = null

    /** Watermark paket Gratis; null = tidak ada. Bukan bagian overlay, jadi tidak ikut bergeser saat scene berganti. */
    @Volatile var watermark: Watermark? = null
    private var stamped: Watermark? = null
    private val stamp = IntArray(1)
    private val stampAt = RectF()
    private var stampSize = 0 to 0
    private var stampProgram = 0

    private var sheet = Sheet()
    private var leaving = Sheet()
    private var mix: SceneMix? = null

    /** Gambar di GPU berasal dari sebelum jeda panjang: jangan ditampilkan sampai kiriman utuh yang baru tiba. */
    private var stale = true
    private var pass = false

    /** Tidak ada overlay yang boleh digambar; yang ditempel hanya watermark. */
    private var bare = true

    private val target = GlTarget()
    private var program = 0
    private val clear = IntArray(1)
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))

    /** Dipanggil dari thread compositor. Bitmap tidak boleh diubah sampai dikembalikan. */
    fun submit(update: Update) {
        val old = pending.getAndSet(null)
        // Kiriman yang diganti membawa perpindahan scene yang belum dipakai: diteruskan, supaya overlay-nya tetap bercampur.
        val mix = update.mix ?: old?.mix
        pending.set(if (mix === update.mix) update else Update(update.width, update.height, update.full, update.patches, update.empty, mix))
        old?.release()
        mix?.overlayReady()
    }

    /** Siaran dan rekaman sudah berhenti: kiriman yang tidak akan dipakai dikembalikan. */
    fun drop() {
        pending.getAndSet(null)?.release()
    }

    private fun Update.release() = patches.forEach { onRelease(it.bitmap) }

    /** Tanpa overlay, gambar sebelumnya diteruskan apa adanya: satu salinan 1080p per gambar dihemat. */
    override fun getTexId(): Int {
        if (reuse?.pending != true) plan()
        return if (pass) previousTexId else target.texture
    }

    /** Ditentukan sekali per gambar, sebelum ada yang digambar. */
    private fun plan() {
        val now = SystemClock.elapsedRealtime()
        if (now - usedAt > STALE_MS) stale = true
        usedAt = now
        take(now)
        if (mix?.done(now) == true) {
            mix = null
            leaving.release()
        }
        if (stale) onNeedFrame()
        bare = stale || sheet.empty && (mix == null || leaving.empty)
        pass = bare && watermark == null
        if (!pass) target.ensure(width, height)
    }

    private fun take(now: Long) {
        val u = pending.get() ?: return
        // Video scene lama masih tampil: overlay barunya menunggu sampai keduanya bisa berganti bersamaan.
        if (u.mix != null && !u.mix.started && !u.mix.done(now)) return
        // Baru saja diganti kiriman yang lebih baru: dipakai di gambar berikutnya.
        if (!pending.compareAndSet(u, null)) return
        if (u.mix != null && !u.mix.done(now) && !stale) {
            leaving.release()
            leaving = sheet.also { sheet = leaving }
            mix = u.mix
        }
        val s = sheet
        when {
            s.tex[0] != 0 && u.width == s.width && u.height == s.height -> {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.tex[0])
                u.patches.forEach { GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, it.x, it.y, it.bitmap) }
                if (u.full) stale = false
                s.empty = u.empty
            }
            // Kosong: teksturnya dibuat nanti kalau memang ada isinya.
            u.full && u.empty -> {
                s.release()
                stale = false
            }
            u.full -> {
                s.release()
                GLES20.glGenTextures(1, s.tex, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.tex[0])
                smoothTexture()
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, u.patches.first().bitmap, 0)
                s.width = u.width
                s.height = u.height
                s.empty = false
                stale = false
            }
            // Potongan untuk gambar yang belum ada: minta gambar utuh.
            else -> onNeedFrame()
        }
        u.release()
    }

    override fun draw() {
        if (reuse?.skip() == true || pass) return
        GlUtil.checkGlError("overlay start")
        if (program == 0) program = GlUtil.createProgram(VERTEX, FRAGMENT)
        target.bind(width, height)
        GLES20.glUseProgram(program)
        quad.position(0)
        val pos = GLES20.glGetAttribLocation(program, "aPosition")
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 8, quad)
        GLES20.glEnableVertexAttribArray(pos)
        val m = if (bare) null else mix
        texture(2, "uOld", if (m == null) 0 else leaving.tex[0])
        texture(1, "uNew", if (bare) 0 else sheet.tex[0])
        texture(0, "uVideo", previousTexId)
        val style = when (m?.style) {
            null, TransitionType.Cut -> 0f
            TransitionType.Slide -> 2f
            TransitionType.Wipe -> 3f
            else -> 1f
        }
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uStyle"), style)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uAt"), if (m == null) 1f else if (style > 1.5f) ease(m.progress) else m.progress)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pos)
        watermark?.let(::stamp)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GlUtil.checkGlError("overlay end")
    }

    /** Tempelkan watermark di atas gambar yang sudah jadi. Hanya kotak kecilnya yang digambar. */
    private fun stamp(w: Watermark) {
        if (stamp[0] == 0 || stamped !== w || stampSize != width to height) {
            if (stamp[0] == 0) GLES20.glGenTextures(1, stamp, 0)
            stampAt.set(w.place(width.toFloat(), height.toFloat()))
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stamp[0])
            smoothTexture()
            val b = w.bitmap(stampAt)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
            b.recycle()
            stamped = w
            stampSize = width to height
        }
        if (stampProgram == 0) stampProgram = GlUtil.createProgram(STAMP_VERTEX, STAMP_FRAGMENT)
        GLES20.glUseProgram(stampProgram)
        quad.position(0)
        val pos = GLES20.glGetAttribLocation(stampProgram, "aPosition")
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 8, quad)
        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(stampProgram, "uBox"), stampAt.left / width, stampAt.top / height, stampAt.right / width, stampAt.bottom / height,
        )
        GLES20.glUniform1i(GLES20.glGetUniformLocation(stampProgram, "uStamp"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stamp[0])
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisableVertexAttribArray(pos)
    }

    private fun texture(unit: Int, name: String, id: Int) {
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, name), unit)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (id != 0) id else transparent())
    }

    /** Pengganti overlay yang kosong. Tekstur yang tidak ada dibaca sebagai hitam pekat. */
    private fun transparent(): Int {
        if (clear[0] == 0) {
            GLES20.glGenTextures(1, clear, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, clear[0])
            smoothTexture()
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(4))
        }
        return clear[0]
    }

    override fun initGlFilter(context: Context) = Unit
    override fun initFBOLink() = Unit
    override fun drawFilter() = Unit
    override fun disableResources() = Unit

    override fun release() {
        sheet.release()
        leaving.release()
        target.release()
        if (clear[0] != 0) GLES20.glDeleteTextures(1, clear, 0)
        clear[0] = 0
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
        if (stamp[0] != 0) GLES20.glDeleteTextures(1, stamp, 0)
        stamp[0] = 0
        stamped = null
        if (stampProgram != 0) GLES20.glDeleteProgram(stampProgram)
        stampProgram = 0
        mix = null
        pass = false
        bare = true
        stale = true
        pending.getAndSet(null)?.release()
    }

    private companion object {
        const val STALE_MS = 1_000L

        const val VERTEX = """
attribute vec2 aPosition;
varying vec2 vUv;
void main() { gl_Position = vec4(aPosition, 0.0, 1.0); vUv = aPosition * 0.5 + 0.5; }
"""

        /** uBox = kiri, atas, kanan, bawah; pecahan gambar dengan (0, 0) di kiri atas. */
        const val STAMP_VERTEX = """
attribute vec2 aPosition;
uniform vec4 uBox;
varying vec2 vUv;
void main() {
  vUv = vec2(aPosition.x * 0.5 + 0.5, 0.5 - aPosition.y * 0.5);
  vec2 at = mix(uBox.xy, uBox.zw, vUv);
  gl_Position = vec4(at.x * 2.0 - 1.0, 1.0 - at.y * 2.0, 0.0, 1.0);
}
"""
        const val STAMP_FRAGMENT = """
precision mediump float;
uniform sampler2D uStamp;
varying vec2 vUv;
void main() { gl_FragColor = texture2D(uStamp, vUv); }
"""

        /** Warna bitmap Android sudah dikalikan alpha-nya, jadi tinggal dijumlahkan; kalau dikalikan lagi, bagian tembus pandang jadi gelap. */
        const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uVideo;
uniform sampler2D uNew;
uniform sampler2D uOld;
uniform float uStyle;
uniform float uAt;
varying vec2 vUv;
void main() {
  // Baris pertama bitmap = tepi atas gambar.
  vec2 at = vec2(vUv.x, 1.0 - vUv.y);
  vec4 over;
  if (uStyle < 0.5) over = texture2D(uNew, at);
  else if (uStyle < 1.5) over = mix(texture2D(uOld, at), texture2D(uNew, at), uAt);
  else if (uStyle < 2.5) {
    float x = at.x + uAt;
    over = x < 1.0 ? texture2D(uOld, vec2(x, at.y)) : texture2D(uNew, vec2(x - 1.0, at.y));
  } else over = at.y < uAt ? texture2D(uNew, at) : texture2D(uOld, at);
  gl_FragColor = vec4(texture2D(uVideo, vUv).rgb * (1.0 - over.a) + over.rgb, 1.0);
}
"""
    }
}
