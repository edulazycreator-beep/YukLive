package com.wartamimi.opgdesigner.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.max
import org.json.JSONObject

/** Rancangan di filesDir/designs (satu file JSON per rancangan) dan gambarnya di filesDir/images. */
class DesignStore(private val context: Context) {
    private val dir = File(context.filesDir, "designs").apply { mkdirs() }
    private val imageDir = File(context.filesDir, "images").apply { mkdirs() }

    fun all(): List<Design> = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { f -> runCatching { OpgJson.readDesign(JSONObject(f.readText())) }.getOrNull() }.sortedByDescending { it.updatedAt }

    @Synchronized
    fun save(design: Design) {
        val temp = File(dir, "${design.id}.tmp")
        temp.writeText(OpgJson.write(design).toString())
        temp.renameTo(File(dir, "${design.id}.json"))
    }

    @Synchronized
    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    /** Buang gambar yang tidak dipakai rancangan mana pun. Hanya saat aplikasi dibuka, supaya Undo tidak kehilangan gambar. */
    fun cleanUp(designs: List<Design>) {
        // Ada rancangan yang tidak terbaca: gambarnya belum tentu tidak terpakai.
        if (designs.size != dir.listFiles { f -> f.extension == "json" }.orEmpty().size) return
        val used = designs.flatMap { it.layers }.mapNotNullTo(HashSet()) { it.imagePath }
        imageDir.listFiles().orEmpty().filter { it.absolutePath !in used }.forEach { it.delete() }
    }

    fun importImage(uri: Uri): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) keep(decode(ImageDecoder.createSource(context.contentResolver, uri)))
        else context.contentResolver.openInputStream(uri)!!.use { importImage(it.readBytes()) }
    }.getOrNull()

    fun importImage(data: ByteArray): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) return@runCatching keep(decode(ImageDecoder.createSource(ByteBuffer.wrap(data))))
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, size)
        var sample = 1
        while (max(size.outWidth, size.outHeight) / sample > MAX_IMAGE) sample *= 2
        keep(BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })!!)
    }.getOrNull()

    /** ImageDecoder mengikuti putaran foto dari kamera. */
    @androidx.annotation.RequiresApi(28)
    private fun decode(source: ImageDecoder.Source): Bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = max(info.size.width, info.size.height)
        if (longest > MAX_IMAGE) d.setTargetSize((info.size.width.toLong() * MAX_IMAGE / longest).toInt().coerceAtLeast(1), (info.size.height.toLong() * MAX_IMAGE / longest).toInt().coerceAtLeast(1))
    }

    /** Foto disimpan sebagai JPG supaya file .opg-nya kecil; yang punya bagian transparan tetap PNG. */
    private fun keep(bitmap: Bitmap): String {
        val clear = bitmap.hasAlpha()
        val to = File(imageDir, "${UUID.randomUUID()}.${if (clear) "png" else "jpg"}")
        to.outputStream().use { bitmap.compress(if (clear) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (clear) 100 else 92, it) }
        bitmap.recycle()
        return to.absolutePath
    }

    private companion object {
        const val MAX_IMAGE = 1920
    }
}
