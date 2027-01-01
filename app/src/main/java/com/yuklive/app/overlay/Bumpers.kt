package com.yuklive.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.yuklive.app.core.settings.SourceKind
import java.io.File

/**
 * Latar bergerak bawaan untuk template (video 10 detik yang ujungnya menyambung ke awalnya). Disalin dari assets ke
 * penyimpanan aplikasi saat dipakai, supaya diperlakukan sama dengan video pilihan pengguna: diputar berulang,
 * diwarnai, dan ikut tersimpan di project .opl.
 */
object Bumpers {
    private const val RATIO = 16f / 9f

    fun poster(context: Context, name: String): Bitmap? = runCatching { context.assets.open("bumper/$name.webp").use(BitmapFactory::decodeStream) }.getOrNull()

    /** @return alamat file videonya. Panggil di luar thread utama. */
    fun file(context: Context, name: String): Uri {
        val dir = File(context.filesDir, "bumper").apply { mkdirs() }
        val target = File(dir, "$name.mp4")
        if (target.length() == 0L) {
            // Ditulis ke nama lain dulu; file yang terpotong di tengah jalan tidak boleh dianggap jadi.
            val part = File.createTempFile(name, ".part", dir)
            try {
                context.assets.open("bumper/$name.mp4").use { i -> part.outputStream().use { i.copyTo(it) } }
                if (!part.renameTo(target)) error("bumper")
            } finally {
                part.delete()
            }
        }
        return Uri.fromFile(target)
    }

    /** Layer video yang memenuhi frame berbentuk apa pun tanpa gepeng; kelebihannya terpotong di tepi. */
    fun layer(name: String, uri: Uri, frame: Float): OverlayLayer = LayerDefaults.video(SourceKind.Media, uri.toString(), name).copy(
        mediaRatio = RATIO, loop = true, x = 0.5f, y = 0.5f, w = maxOf(1f, RATIO / frame), h = maxOf(1f, frame / RATIO),
    )
}
