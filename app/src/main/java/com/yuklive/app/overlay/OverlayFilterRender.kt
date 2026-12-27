package com.yuklive.app.overlay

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
    class Update(val width: Int, val height: Int, val full: Boolean, val patches: List<Patch>)

    private val pending = AtomicReference<Update?>(null)

    /** Kiriman terakhir sudah dipakai. */
    val idle: Boolean get() = pending.get() == null
    private var textureId = intArrayOf(-1)
    private var texWidth = 0
    private var texHeight = 0

    /** Diisi bila hasil untuk encoder boleh dipakai lagi untuk layar HP di frame yang sama. */
    var reuse: com.yuklive.app.stream.gl.FrameMark.Reuse? = null

    override fun draw() {
        if (reuse?.skip() != true) super.draw()
    }

    /** Dipanggil dari thread compositor. Bitmap tidak boleh diubah sampai dikembalikan. */
    fun submit(update: Update) {
        pending.getAndSet(update)?.release()
    }

    private fun Update.release() = patches.forEach { onRelease(it.bitmap) }

    override fun drawFilter() {
        super.drawFilter() // menyiapkan shader + tekstur video; unit aktif = TEXTURE1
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
            u.release()
        }
        if (textureId[0] == -1) onNeedFrame()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId[0])
        GLES20.glUniform1f(uAlphaHandle, if (textureId[0] == -1) 0f else 1f)
    }

    override fun release() {
        super.release()
        if (textureId[0] != -1) GLES20.glDeleteTextures(1, textureId, 0)
        textureId = intArrayOf(-1)
        texWidth = 0
        texHeight = 0
        pending.getAndSet(null)?.release()
    }
}
