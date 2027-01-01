package com.yuklive.app.core.graphics

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.yuklive.app.overlay.FontRegistry
import com.yuklive.app.overlay.GraphicParts
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.grouped
import com.yuklive.app.overlay.withParts
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Grafis yang pernah diimpor, tampil di tab Template > Punyaku. */
data class SavedGraphic(val id: String, val layer: OverlayLayer)

enum class GraphicProblem { NotOpg, TooNew, TooBig, Empty, Failed }

class GraphicException(val problem: GraphicProblem) : Exception(problem.name)

/**
 * File grafis OPhoneLive (.opg): satu grafis siap pakai beserta gambar dan fontnya, dalam sebuah ZIP. Susunannya ditulis di
 * docs/format-opg.md, supaya bisa juga dibuat oleh aplikasi lain.
 */
@Singleton
class GraphicFiles @Inject constructor(
    @ApplicationContext private val context: Context, private val overlay: OverlayRepository, private val fonts: FontRegistry,
) {
    private val dir = File(context.filesDir, "graphics")
    private val _saved = MutableStateFlow<List<SavedGraphic>?>(null)

    /** null = belum dibaca. */
    val saved: StateFlow<List<SavedGraphic>?> = _saved.asStateFlow()

    suspend fun load() {
        if (_saved.value == null) _saved.value = withContext(Dispatchers.IO) { readAll() }
    }

    private fun readAll(): List<SavedGraphic> = dir.listFiles { f -> f.extension == "json" }.orEmpty().sortedByDescending { it.lastModified() }.mapNotNull { f ->
        runCatching { SavedGraphic(f.nameWithoutExtension, overlay.layersFrom(JSONArray(f.readText())).first()) }.getOrNull()
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val gone = _saved.value?.firstOrNull { it.id == id }
        File(dir, "$id.json").delete()
        _saved.value = readAll()
        // Gambarnya dibuang kalau tidak ada scene atau grafis lain yang memakainya.
        val used = (overlay.document.value.scenes.flatMap { it.layers + it.verticalLayers } + _saved.value.orEmpty().map { it.layer })
            .flatMap { it.withParts }.mapNotNullTo(HashSet()) { it.imagePath }
        gone?.layer?.withParts?.mapNotNull { it.imagePath }?.filter { it !in used }?.forEach { File(it).delete() }
    }

    // ---------------------------------------------------------------- Buka

    suspend fun import(uri: Uri): OverlayLayer = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "import-${UUID.randomUUID()}.opg")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw GraphicException(GraphicProblem.Failed)
            input.use { i ->
                file.outputStream().use { o ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = i.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FILE) throw GraphicException(GraphicProblem.TooBig)
                        o.write(buffer, 0, n)
                    }
                }
            }
            val layer = try {
                ZipFile(file).use { read(it, displayName(uri)) }
            } catch (e: GraphicException) {
                throw e
            } catch (e: Exception) {
                throw GraphicException(GraphicProblem.NotOpg)
            }
            dir.mkdirs()
            File(dir, "${UUID.randomUUID()}.json").writeText(overlay.layersTo(listOf(layer)).toString())
            _saved.value = readAll()
            layer
        } finally {
            file.delete()
        }
    }

    private fun ZipFile.bytes(name: String, max: Int): ByteArray? {
        val e = getEntry(name)?.takeIf { !it.isDirectory } ?: return null
        // Ukuran yang tertulis di ZIP tidak dipercaya: dibaca paling banyak [max].
        val data = getInputStream(e).use { i ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() <= max) {
                val n = i.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        if (data.size > max) throw GraphicException(GraphicProblem.TooBig)
        return data
    }

    private fun read(zip: ZipFile, fallback: String): OverlayLayer {
        val manifest = JSONObject((zip.bytes("manifest.json", MAX_TEXT) ?: throw GraphicException(GraphicProblem.NotOpg)).decodeToString())
        if (manifest.optString("format") != FORMAT) throw GraphicException(GraphicProblem.NotOpg)
        if (manifest.optInt("version", 1) > VERSION) throw GraphicException(GraphicProblem.TooNew)
        val name = manifest.optString("name").ifBlank { fallback }.take(32).ifBlank { "Grafis" }
        val root = JSONObject((zip.bytes("graphic.json", MAX_TEXT) ?: throw GraphicException(GraphicProblem.NotOpg)).decodeToString())
        val graphic = root.optJSONObject("graphic")?.let { overlay.layersFrom(JSONArray().put(it)).first() }?.takeIf { it.type == LayerType.Graphic }
            ?: grouped(
                name, overlay.layersFrom(root.optJSONArray("layers") ?: JSONArray()),
                root.optJSONArray("box")?.takeIf { it.length() == 4 }?.let { b -> FloatArray(4) { b.getDouble(it).toFloat() } } ?: floatArrayOf(0f, 0f, 1f, 1f),
            )
        val parts = graphic.parts.filter { it.type in GraphicParts }.take(MAX_PARTS)
        if (parts.isEmpty()) throw GraphicException(GraphicProblem.Empty)
        val files = HashMap<String, String?>()
        fun image(address: String): String? = files.getOrPut(address) {
            if (!SAFE.matches(address)) return@getOrPut null
            val data = zip.bytes(address, MAX_ASSET) ?: return@getOrPut null
            val temp = File(context.cacheDir, "opg-${UUID.randomUUID()}")
            try {
                temp.writeBytes(data)
                overlay.importImage(Uri.fromFile(temp))
            } finally {
                temp.delete()
            }
        }
        parts.map { it.fontKey }.filter { it.startsWith(FontRegistry.CUSTOM_PREFIX) }.distinct().forEach { font(zip, it.removePrefix(FontRegistry.CUSTOM_PREFIX)) }
        return clean(graphic).copy(name = name, parts = parts.map { p -> clean(p).copy(imagePath = p.imagePath?.let(::image)) })
    }

    private fun font(zip: ZipFile, name: String) {
        if (!SAFE.matches("fonts/$name") || fonts.file(name).exists()) return
        val data = zip.bytes("fonts/$name", MAX_ASSET) ?: return
        val to = fonts.file(name)
        to.writeBytes(data)
        if (runCatching { Typeface.createFromFile(to) }.isFailure) to.delete()
        fonts.refresh()
    }

    // ---------------------------------------------------------------- Simpan

    suspend fun export(uri: Uri, graphic: OverlayLayer) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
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
            put("graphic.json", JSONObject().put("graphic", overlay.layersTo(listOf(packed)).getJSONObject(0)).toString().encodeToByteArray())
            put("manifest.json", JSONObject().put("format", FORMAT).put("version", VERSION).put("name", graphic.name).toString().encodeToByteArray())
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.substringBeforeLast('.').orEmpty()

    companion object {
        const val EXTENSION = "opg"
        const val FORMAT = "OPhoneLive Graphics"
        const val VERSION = 1
        private const val MAX_FILE = 60L * 1024 * 1024
        private const val MAX_ASSET = 20 * 1024 * 1024
        private const val MAX_TEXT = 2 * 1024 * 1024
        private const val MAX_PARTS = 80

        /** Hanya nama file biasa di dalam foldernya sendiri. */
        private val SAFE = Regex("(assets|fonts)/[A-Za-z0-9_-][A-Za-z0-9._ -]{0,100}")

        private fun Float.within(from: Float, to: Float, or: Float) = if (isNaN() || isInfinite()) or else coerceIn(from, to)

        /** Angka dari file buatan aplikasi lain dipaksa ke rentang yang bisa digambar. */
        internal fun clean(l: OverlayLayer): OverlayLayer = l.copy(
            x = l.x.within(-1f, 2f, 0.5f), y = l.y.within(-1f, 2f, 0.5f), w = l.w.within(0f, 2f, 1f), h = l.h.within(0f, 2f, 1f),
            scale = l.scale.within(0.02f, 8f, 1f), rotation = l.rotation.within(-360f, 360f, 0f), opacity = l.opacity.within(0f, 1f, 1f),
            textSize = l.textSize.within(0.005f, 0.6f, 0.06f), strokeWidth = l.strokeWidth.within(0f, 0.5f, 0f), corner = l.corner.within(0f, 0.5f, 0f),
            borderWidth = l.borderWidth.within(0f, 0.2f, 0f), tiltX = l.tiltX.within(-80f, 80f, 0f), tiltY = l.tiltY.within(-80f, 80f, 0f),
            depth = l.depth.within(0f, 0.2f, 0f), tickerSpeed = l.tickerSpeed.within(0.02f, 1f, 0.12f), text = l.text.take(1_000), subText = l.subText.take(300),
            name = l.name.take(32), mediaUri = null, slides = emptyList(), tracks = emptyList(),
        )
    }
}
