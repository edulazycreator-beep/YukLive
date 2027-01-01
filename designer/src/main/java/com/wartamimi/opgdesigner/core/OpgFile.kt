package com.wartamimi.opgdesigner.core

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONObject

enum class OpgProblem { NotOpg, TooNew, TooBig, Empty, Failed }

class OpgException(val problem: OpgProblem) : Exception(problem.name)

/** Baca dan tulis file .opg: ZIP berisi manifest.json, graphic.json, assets/, dan fonts/. */
class OpgFile(private val context: Context, private val store: DesignStore, private val fonts: FontRegistry) {

    fun write(out: OutputStream, graphic: OverlayLayer) = ZipOutputStream(out.buffered()).use { zip ->
        fun put(name: String, data: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
        put("manifest.json", JSONObject().put("format", FORMAT).put("version", VERSION).put("name", graphic.name).toString().encodeToByteArray())
        val names = HashMap<String, String>()
        graphic.parts.mapNotNull { it.imagePath }.distinct().forEachIndexed { i, path ->
            val f = File(path)
            if (!f.exists()) return@forEachIndexed
            names[path] = "assets/${i + 1}.${f.extension.lowercase().ifBlank { "png" }}"
            put(names.getValue(path), f.readBytes())
        }
        graphic.parts.map { it.fontKey }.filter { it.startsWith(FontRegistry.CUSTOM_PREFIX) }.distinct().forEach { key ->
            val name = key.removePrefix(FontRegistry.CUSTOM_PREFIX)
            fonts.file(name).takeIf { it.exists() }?.let { put("fonts/$name", it.readBytes()) }
        }
        val packed = graphic.copy(parts = graphic.parts.map { p -> p.copy(imagePath = p.imagePath?.let { names[it] }) })
        put("graphic.json", JSONObject().put("graphic", OpgJson.write(packed)).toString().encodeToByteArray())
    }

    /** Salin dulu file dari [uri], lalu buka isinya menjadi rancangan baru. */
    fun read(uri: Uri): Design {
        val file = File(context.cacheDir, "buka-${UUID.randomUUID()}.opg")
        try {
            val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: throw OpgException(OpgProblem.Failed)
            input.use { i ->
                file.outputStream().use { o ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = i.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FILE) throw OpgException(OpgProblem.TooBig)
                        o.write(buffer, 0, n)
                    }
                }
            }
            return try {
                ZipFile(file).use { read(it, displayName(uri)) }
            } catch (e: OpgException) {
                throw e
            } catch (e: Exception) {
                throw OpgException(OpgProblem.NotOpg)
            }
        } finally {
            file.delete()
        }
    }

    private fun read(zip: ZipFile, fallback: String): Design {
        fun json(name: String) = JSONObject((zip.bytes(name, MAX_TEXT) ?: throw OpgException(OpgProblem.NotOpg)).decodeToString())
        val manifest = json("manifest.json")
        if (manifest.optString("format") != FORMAT) throw OpgException(OpgProblem.NotOpg)
        if (manifest.optInt("version", 1) > VERSION) throw OpgException(OpgProblem.TooNew)
        val design = OpgJson.readGraphic(json("graphic.json"), manifest.optString("name").ifBlank { fallback }.ifBlank { "Grafis" })
        if (design.layers.isEmpty()) throw OpgException(OpgProblem.Empty)

        design.layers.map { it.fontKey }.filter { it.startsWith(FontRegistry.CUSTOM_PREFIX) }.distinct().forEach { key ->
            val name = key.removePrefix(FontRegistry.CUSTOM_PREFIX)
            if (!SAFE.matches("fonts/$name") || fonts.file(name).exists()) return@forEach
            val data = zip.bytes("fonts/$name", MAX_ASSET) ?: return@forEach
            val to = fonts.file(name)
            to.writeBytes(data)
            if (runCatching { Typeface.createFromFile(to) }.isFailure) to.delete()
            fonts.refresh()
        }
        val images = HashMap<String, String?>()
        fun image(address: String): String? = images.getOrPut(address) {
            if (SAFE.matches(address)) zip.bytes(address, MAX_ASSET)?.let { store.importImage(it) } else null
        }
        return design.copy(layers = design.layers.map { p -> p.copy(imagePath = p.imagePath?.let(::image)) })
    }

    private fun ZipFile.bytes(name: String, max: Int): ByteArray? {
        val entry = getEntry(name)?.takeIf { !it.isDirectory } ?: return null
        // Ukuran yang tertulis di ZIP tidak dipercaya: dibaca paling banyak [max].
        val out = ByteArrayOutputStream()
        getInputStream(entry).use { i ->
            val buffer = ByteArray(64 * 1024)
            while (out.size() <= max) {
                val n = i.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
        }
        if (out.size() > max) throw OpgException(OpgProblem.TooBig)
        return out.toByteArray()
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.substringBeforeLast('.').orEmpty()

    companion object {
        const val EXTENSION = "opg"
        const val FORMAT = "OPhoneLive Graphics"
        const val VERSION = 1
        const val MAX_ASSET = 20 * 1024 * 1024
        private const val MAX_FILE = 60L * 1024 * 1024
        private const val MAX_TEXT = 2 * 1024 * 1024

        /** Hanya nama file biasa di dalam foldernya sendiri. */
        private val SAFE = Regex("(assets|fonts)/[A-Za-z0-9_-][A-Za-z0-9._ -]{0,100}")

        /** Nama file dari nama rancangan. */
        fun fileName(name: String, extension: String) = "${name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "Grafis" }}.$extension"
    }
}
