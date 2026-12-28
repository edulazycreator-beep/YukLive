package com.yuklive.app.overlay

import android.os.SystemClock
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import com.pedro.encoder.input.gl.render.filters.`object`.BaseObjectFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import java.util.concurrent.atomic.AtomicReference

/**
 * Filter OpenGL di pipeline RootEncoder yang menempelkan satu bitmap transparan
 * (semua overlay + subtitle + efek transisi) di atas video, menutupi seluruh frame.
 * Karena berada di dalam pipeline, hasilnya ikut ter-encode ke stream & rekaman,
 * bukan hanya tampil di layar.
 *
 * Biasanya hanya potongan yang berubah yang diunggah ([Update.full] = false). Karena potongan menimpa
 * gambar sebelumnya, tidak ada yang boleh terlewat: compositor menunggu [idle] sebelum mengirim lagi.
 * Bitmap dikembalikan ke pool milik compositor lewat [onRelease].
 */
class OverlayFilterRender(
    private val onRelease: (Bitmap) -> Unit,
    /** Dipanggil saat filter belum punya gambar (mis. setelah pipeline GL dibuat ulang). */
    private val onNeedFrame: () -> Unit = {},
) : BaseObjectFilterRender() {

    class Patch(val bitmap: Bitmap, val x: Int, val y: Int)

    /** [width] x [height] = ukuran gambar overlay seutuhnya. */
    class Update(
        val width: Int, val height: Int, val full: Boolean, val patches: List<Patch>,
        /** Setelah kiriman ini tidak ada apa pun yang terlihat di overlay. */
        val empty: Boolean = false,
    )

    private val pending = AtomicReference<Update?>(null)

    /** Kiriman terakhir sudah dipakai. */
    val idle: Boolean get() = pending.get() == null
    private var textureId = intArrayOf(-1)
    private var texWidth = 0
    private var texHeight = 0

    /** Kapan filter ini terakhir ikut menggambar (elapsedRealtime). Tanpa live / rekam filter ini tidak dijalankan. */
    @Volatile var usedAt = 0L
        private set

    /** Gambar di GPU berasal dari sebelum jeda panjang: jangan ditampilkan sampai kiriman utuh yang baru tiba. */
    private var stale = true

    /** Gambar overlay di GPU kosong seluruhnya, jadi menempelkannya tidak mengubah apa pun. */
    private var empty = false
    private var pass = false

    /** Tanpa overlay, gambar sebelumnya diteruskan apa adanya: satu salinan 1080p per gambar dihemat. */
    override fun getTexId(): Int {
        if (reuse?.pending != true) pass = empty && !stale && pending.get() == null
        return if (pass) previousTexId else super.getTexId()
    }

    /** Diisi bila hasil untuk encoder boleh dipakai lagi untuk layar HP di frame yang sama. */
    var reuse: com.yuklive.app.stream.gl.FrameMark.Reuse? = null

    override fun draw() {
        if (reuse?.skip() == true) return
        if (pass) usedAt = SystemClock.elapsedRealtime() else super.draw()
    }

    /** Dipanggil dari thread compositor. Bitmap tidak boleh diubah sampai dikembalikan. */
    fun submit(update: Update) {
        pending.getAndSet(update)?.release()
    }

    private fun Update.release() = patches.forEach { onRelease(it.bitmap) }

    override fun drawFilter() {
        super.drawFilter() // menyiapkan shader + tekstur video; unit aktif = TEXTURE1
        val now = SystemClock.elapsedRealtime()
        if (now - usedAt > STALE_MS) stale = true
        usedAt = now
        pending.getAndSet(null)?.let { u ->
            val fits = textureId[0] != -1 && u.width == texWidth && u.height == texHeight
            when {
                fits -> {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId[0])
                    u.patches.forEach { GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, it.x, it.y, it.bitmap) }
                }
                u.full -> {
                    if (textureId[0] != -1) GLES20.glDeleteTextures(1, textureId, 0)
                    GlUtil.createTextures(1, textureId, 0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId[0])
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, u.patches.first().bitmap, 0)
                    texWidth = u.width
                    texHeight = u.height
                }
                // Potongan untuk gambar yang belum ada: minta gambar utuh.
                else -> onNeedFrame()
            }
            if (u.full) stale = false
            empty = u.empty && !stale
            u.release()
        }
        val hidden = textureId[0] == -1 || stale
        if (hidden) onNeedFrame()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId[0])
        GLES20.glUniform1f(uAlphaHandle, if (hidden) 0f else 1f)
    }

    override fun release() {
        super.release()
        if (textureId[0] != -1) GLES20.glDeleteTextures(1, textureId, 0)
        textureId = intArrayOf(-1)
        texWidth = 0
        texHeight = 0
        empty = false
        pass = false
        stale = true
        pending.getAndSet(null)?.release()
    }

    private companion object {
        const val STALE_MS = 1_000L
    }
}
