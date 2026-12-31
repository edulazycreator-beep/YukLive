package com.yuklive.app.video.deck

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.yuklive.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Satu presentasi yang sudah menjadi gambar, satu file per slide. */
data class Deck(val id: String, val name: String, val pages: Int, val width: Int, val height: Int)

/** Slide yang sedang tampil. [autoSeconds] > 0 = pindah sendiri. */
data class DeckPlace(val page: Int = 0, val autoSeconds: Int = 0)

/** File presentasi yang sedang diubah menjadi gambar. */
data class DeckImport(val name: String, val done: Int = 0, val total: Int = 0)

class DeckException(val reason: Int) : Exception()

/**
 * Presentasi PowerPoint dan PDF. Saat ditambahkan, semua slide diubah menjadi gambar di HP ini (tanpa
 * internet), jadi pindah slide saat siaran langsung terjadi seketika. Slide yang sedang tampil disimpan
 * di sini, bukan di scene: presentasi yang sama di dua scene selalu berada di slide yang sama.
 */
@Singleton
class DeckStore @Inject constructor(@ApplicationContext private val context: Context) {
    val root = File(context.filesDir, "decks")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _decks = MutableStateFlow(load())
    val decks: StateFlow<Map<String, Deck>> = _decks.asStateFlow()

    private val _places = MutableStateFlow<Map<String, DeckPlace>>(emptyMap())
    val places: StateFlow<Map<String, DeckPlace>> = _places.asStateFlow()

    private val _importing = MutableStateFlow<DeckImport?>(null)
    val importing: StateFlow<DeckImport?> = _importing.asStateFlow()

    fun deck(id: String?): Deck? = _decks.value[id]
    fun place(id: String?): DeckPlace = _places.value[id] ?: DeckPlace()
    fun image(id: String, page: Int): File = File(File(root, id), "s${page + 1}.webp")
    fun thumb(id: String, page: Int): File = File(File(root, id), "t${page + 1}.webp")

    // ---------------------------------------------------------------- Pindah slide

    fun go(id: String, page: Int) {
        val d = deck(id) ?: return
        _places.update { it + (id to place(id).copy(page = page.coerceIn(0, d.pages - 1))) }
        restartAuto(id)
    }

    /** @return false kalau sudah di ujung. */
    fun step(id: String, by: Int): Boolean {
        val d = deck(id) ?: return false
        val now = place(id).page
        val next = (now + by).coerceIn(0, d.pages - 1)
        if (next != now) go(id, next)
        return next != now
    }

    fun setAuto(id: String, seconds: Int) {
        _places.update { it + (id to place(id).copy(autoSeconds = seconds.coerceIn(0, 600))) }
        restartAuto(id)
    }

    /** Presentasi yang sedang menyala di panggung; pindah otomatis hanya berjalan selama itu. */
    private val running = HashMap<String, Int>()
    private val auto = HashMap<String, Job>()

    internal fun started(id: String) {
        running[id] = (running[id] ?: 0) + 1
        restartAuto(id)
    }

    internal fun stopped(id: String) {
        val left = (running[id] ?: 1) - 1
        if (left <= 0) running.remove(id) else running[id] = left
        restartAuto(id)
    }

    private fun restartAuto(id: String) {
        auto.remove(id)?.cancel()
        val seconds = place(id).autoSeconds
        if (seconds <= 0 || id !in running) return
        auto[id] = scope.launch {
            while (isActive) {
                delay(seconds * 1000L)
                val d = deck(id) ?: return@launch
                // Sesudah slide terakhir kembali ke awal, supaya bisa ditinggal.
                _places.update { it + (id to place(id).copy(page = (place(id).page + 1) % d.pages)) }
            }
        }
    }

    // ---------------------------------------------------------------- Tambah & hapus

    /** Ubah file [uri] menjadi gambar. @throws DeckException dengan alasan yang bisa ditampilkan. */
    suspend fun import(uri: Uri): Deck {
        val name = withContext(Dispatchers.IO) { displayName(uri) }
        _importing.value = DeckImport(name)
        val id = UUID.randomUUID().toString().take(8)
        val dir = File(root, id)
        try {
            withContext(Dispatchers.IO) { dir.mkdirs() }
            val shape = DeckConverter(context).convert(uri, dir) { done, total -> _importing.value = DeckImport(name, done, total) }
            val deck = Deck(id, name, shape.pages, shape.width, shape.height)
            withContext(Dispatchers.IO) { File(dir, INFO).writeText(toJson(deck).toString()) }
            _decks.update { it + (id to deck) }
            return deck
        } catch (e: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { dir.deleteRecursively() }
            if (e is CancellationException || e is DeckException) throw e
            throw DeckException(R.string.deck_failed)
        } finally {
            _importing.value = null
        }
    }

    /** Baca lagi isi folder (setelah project dibuka). */
    fun reload() {
        _decks.value = load()
    }

    /** Buang presentasi yang tidak dipakai scene mana pun. */
    fun keepOnly(used: Set<String>) {
        val gone = _decks.value.keys - used
        if (gone.isEmpty()) return
        _decks.update { it - gone }
        _places.update { it - gone }
        scope.launch(Dispatchers.IO) { gone.forEach { File(root, it).deleteRecursively() } }
    }

    private fun load(): Map<String, Deck> = root.listFiles().orEmpty().mapNotNull { dir ->
        runCatching { fromJson(JSONObject(File(dir, INFO).readText())).copy(id = dir.name) }.getOrNull()
    }.associateBy { it.id }

    private fun toJson(d: Deck) = JSONObject().put("name", d.name).put("pages", d.pages).put("w", d.width).put("h", d.height)
    private fun fromJson(o: JSONObject) = Deck("", o.getString("name"), o.getInt("pages"), o.getInt("w"), o.getInt("h"))

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.substringBeforeLast('.')?.take(40)?.ifBlank { null } ?: context.getString(R.string.sources_deck)

    private companion object {
        const val INFO = "deck.json"
    }
}
