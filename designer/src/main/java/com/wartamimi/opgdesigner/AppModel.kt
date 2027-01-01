package com.wartamimi.opgdesigner

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.wartamimi.opgdesigner.core.Design
import com.wartamimi.opgdesigner.core.DesignStore
import com.wartamimi.opgdesigner.core.EditHistory
import com.wartamimi.opgdesigner.core.FontRegistry
import com.wartamimi.opgdesigner.core.Images
import com.wartamimi.opgdesigner.core.LayerType
import com.wartamimi.opgdesigner.core.OpgException
import com.wartamimi.opgdesigner.core.OpgFile
import com.wartamimi.opgdesigner.core.OpgProblem
import com.wartamimi.opgdesigner.core.OverlayLayer
import com.wartamimi.opgdesigner.core.Renderer
import com.wartamimi.opgdesigner.core.Template
import com.wartamimi.opgdesigner.core.fresh
import com.wartamimi.opgdesigner.ui.Backdrop
import com.wartamimi.opgdesigner.ui.PropTab
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Kabar singkat di bawah layar. [good] = berhasil. */
class Notice(val text: Int, val good: Boolean)

/** Keadaan seluruh aplikasi: daftar rancangan, rancangan yang sedang dibuka, pilihan, dan Undo. */
class AppModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()
    val fonts = FontRegistry(app)
    private val store = DesignStore(app)
    private val files = OpgFile(app, store, fonts)
    val renderer = Renderer(fonts)
    private val history = EditHistory()
    private val prefs = app.getSharedPreferences("ui", Context.MODE_PRIVATE)

    /** null = belum dibaca. */
    var designs by mutableStateOf<List<Design>?>(null)
        private set
    /** Yang sedang dibuka di editor; null = beranda. */
    var design by mutableStateOf<Design?>(null)
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var tab by mutableStateOf(PropTab.Layers)
    var previewing by mutableStateOf(false)
    var notice by mutableStateOf<Notice?>(null)
    var busy by mutableStateOf(false)
        private set
    var undoState by mutableStateOf(false to false)
        private set
    var backdrop by mutableStateOf(Backdrop.entries.getOrElse(prefs.getInt("backdrop", 0)) { Backdrop.Camera })
        private set
    var snapping by mutableStateOf(prefs.getBoolean("snap", true))
        private set

    val layer: OverlayLayer? get() = design?.layer(selected)

    private var saving: Job? = null

    init {
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { store.all().also(store::cleanUp) }
            designs = all
            // Sistem menutup aplikasi saat di belakang: kembali ke rancangan yang tadi dibuka.
            if (design == null) state.get<String>(OPEN)?.let { id -> all.firstOrNull { it.id == id }?.let(::show) }
        }
    }

    // ---------------------------------------------------------------- Daftar

    private fun show(d: Design) {
        history.clear()
        undoState = false to false
        selected = null
        tab = PropTab.Layers
        previewing = false
        design = d
        state[OPEN] = d.id
    }

    fun open(id: String) {
        designs?.firstOrNull { it.id == id }?.let(::show)
    }

    fun close() {
        flush()
        design = null
        selected = null
        previewing = false
        state[OPEN] = null
    }

    private fun put(d: Design) {
        designs = (listOf(d) + designs.orEmpty().filter { it.id != d.id }).sortedByDescending { it.updatedAt }
    }

    private fun add(d: Design) {
        put(d)
        viewModelScope.launch(Dispatchers.IO) { store.save(d) }
    }

    /** Nama yang belum dipakai: "Grafis 1", "Grafis 2", … */
    private fun freeName(): String {
        val used = designs.orEmpty().mapTo(HashSet()) { it.name }
        var n = 1
        while (context.getString(R.string.design_name, n) in used) n++
        return context.getString(R.string.design_name, n)
    }

    fun createEmpty() {
        val d = Design(name = freeName())
        add(d)
        show(d)
    }

    fun create(template: Template, indonesian: Boolean) {
        val d = designOf(template, indonesian)
        add(d)
        show(d)
    }

    /** Template yang berisi satu layer biasa (running text) tetap menjadi rancangan dengan satu bagian. */
    fun designOf(template: Template, indonesian: Boolean): Design {
        val name = template.name(indonesian)
        val made = template.build(indonesian)
        val whole = made.singleOrNull { it.type == LayerType.Graphic }
        return if (whole != null) Design.from(whole, name) else Design(name = name, layers = made)
    }

    fun duplicate(id: String) {
        val d = designs?.firstOrNull { it.id == id } ?: return
        add(Design(name = context.getString(R.string.copy_of, d.name).take(Design.MAX_NAME)).let { c -> d.copy(id = c.id, name = c.name, updatedAt = c.updatedAt, layers = d.layers.map { it.fresh() }) })
    }

    fun rename(id: String, name: String) {
        val clean = name.trim().take(Design.MAX_NAME).ifBlank { return }
        if (design?.id == id) edit { it.copy(name = clean) }
        else designs?.firstOrNull { it.id == id }?.let { add(it.copy(name = clean)) }
    }

    fun delete(id: String) {
        designs = designs?.filter { it.id != id }
        viewModelScope.launch(Dispatchers.IO) { store.delete(id) }
    }

    /** Buka file .opg sebagai rancangan baru. */
    fun import(uri: Uri) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { files.read(uri) } }
            busy = false
            result.onSuccess { d ->
                flush()
                add(d)
                show(d)
            }.onFailure { e ->
                notice = Notice(
                    when ((e as? OpgException)?.problem) {
                        OpgProblem.NotOpg -> R.string.opg_not
                        OpgProblem.TooNew -> R.string.opg_new
                        OpgProblem.TooBig -> R.string.opg_big
                        OpgProblem.Empty -> R.string.opg_empty
                        OpgProblem.Failed, null -> R.string.opg_failed
                    },
                    false,
                )
            }
        }
    }

    // ---------------------------------------------------------------- Edit

    /** @param key perubahan beruntun dengan kunci yang sama menjadi satu langkah Undo; null = selalu langkah sendiri. */
    fun edit(key: Any? = null, change: (Design) -> Design) {
        val before = design ?: return
        val after = change(before)
        if (after == before) return
        history.record(before, key, SystemClock.elapsedRealtime())
        apply(after)
    }

    private fun apply(d: Design) {
        val now = d.copy(updatedAt = System.currentTimeMillis())
        design = now
        undoState = history.canUndo to history.canRedo
        saving?.cancel()
        saving = viewModelScope.launch {
            delay(500)
            put(now)
            withContext(Dispatchers.IO) { store.save(now) }
        }
    }

    /** Simpan sekarang juga: aplikasi ditinggalkan atau rancangan ditutup. */
    fun flush() {
        val d = design ?: return
        if (saving?.isActive != true) return
        saving?.cancel()
        put(d)
        // Sengaja menunggu: setelah ini prosesnya bisa dimatikan sistem. Isinya hanya satu file JSON kecil.
        store.save(d)
    }

    fun editLayer(id: String? = selected, key: Any? = null, change: (OverlayLayer) -> OverlayLayer) {
        if (id == null) return
        edit(key?.let { "$id|$it" }) { d -> d.edit(id, change) }
    }

    fun undo() = design?.let { now -> history.undo(now)?.let(::stepTo) }
    fun redo() = design?.let { now -> history.redo(now)?.let(::stepTo) }

    private fun stepTo(d: Design) {
        apply(d)
        if (d.layer(selected) == null) pick(null)
    }

    /** Pilih satu bagian. Di kanvas dan daftar sama: properti isinya langsung terbuka. */
    fun pick(id: String?) {
        if (id == selected) return
        selected = id
        tab = when {
            id == null -> if (tab == PropTab.Graphic) tab else PropTab.Layers
            tab.needsLayer -> tab
            else -> PropTab.Content
        }
    }

    fun addLayer(l: OverlayLayer) = addLayers(listOf(l))

    fun addLayers(list: List<OverlayLayer>) {
        val room = Design.MAX_LAYERS - (design?.layers?.size ?: return)
        if (list.size > room) {
            notice = Notice(R.string.too_many, false)
            return
        }
        edit { it.copy(layers = it.layers + list) }
        list.lastOrNull()?.let {
            pick(it.id)
            tab = PropTab.Content
        }
    }

    fun duplicateLayer() {
        val l = layer ?: return
        if (design!!.layers.size >= Design.MAX_LAYERS) {
            notice = Notice(R.string.too_many, false)
            return
        }
        val copy = l.fresh().copy(x = if (l.type == LayerType.Ticker) l.x else l.x + 0.02f, y = l.y + 0.03f, locked = false)
        edit { d -> d.copy(layers = d.layers.flatMap { if (it.id == l.id) listOf(it, copy) else listOf(it) }) }
        pick(copy.id)
    }

    fun deleteLayer(id: String? = selected) {
        if (id == null) return
        edit { d -> d.copy(layers = d.layers.filter { it.id != id }) }
        if (selected == id) pick(null)
    }

    /** Satu tingkat ke depan atau ke belakang. */
    fun shiftLayer(front: Boolean) {
        val id = selected ?: return
        edit { d -> d.move(id, d.layers.indexOfFirst { it.id == id } + if (front) 1 else -1) }
    }

    fun addImage(uri: Uri, name: String) = withImage(uri) { path -> addLayer(OverlayLayer(type = LayerType.Image, name = name, imagePath = path)) }

    fun replaceImage(uri: Uri) {
        val id = selected ?: return
        withImage(uri) { path -> editLayer(id) { it.copy(imagePath = path) } }
    }

    private fun withImage(uri: Uri, then: (String) -> Unit) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { store.importImage(uri) }
            if (path != null) then(path) else notice = Notice(R.string.image_failed, false)
        }
    }

    fun importFont(uri: Uri) {
        val id = selected ?: return
        viewModelScope.launch {
            val key = withContext(Dispatchers.IO) { fonts.importFont(uri) }
            if (key != null) editLayer(id) { it.copy(fontKey = key) } else notice = Notice(R.string.font_failed, false)
        }
    }

    fun nextBackdrop() {
        backdrop = Backdrop.entries[(backdrop.ordinal + 1) % Backdrop.entries.size]
        prefs.edit().putInt("backdrop", backdrop.ordinal).apply()
    }

    fun toggleSnap() {
        snapping = !snapping
        prefs.edit().putBoolean("snap", snapping).apply()
    }

    // ---------------------------------------------------------------- Simpan & bagikan

    /** Grafis jadi, persis seperti yang akan dibuka OPhoneLive. */
    fun graphicOf(d: Design): OverlayLayer = d.packed(renderer.boxOf(d.layers))

    fun saveOpg(uri: Uri, d: Design) = export(R.string.opg_saved) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        files.write(out, graphicOf(d, Renderer(fonts)))
    }

    /** Gambar diam 1920 x 1080 dengan latar transparan. */
    fun savePng(uri: Uri, d: Design) = export(R.string.png_saved) {
        val bitmap = picture(d)
        (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    /** Tulis ke folder sementara untuk dibagikan ke aplikasi lain. */
    fun shareOpg(d: Design, then: (File) -> Unit) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "bagikan").apply {
                        deleteRecursively()
                        mkdirs()
                    }
                    File(dir, OpgFile.fileName(d.name, OpgFile.EXTENSION)).also { f -> files.write(f.outputStream(), graphicOf(d, Renderer(fonts))) }
                }.getOrNull()
            }
            if (file != null) then(file) else notice = Notice(R.string.save_failed, false)
        }
    }

    private fun graphicOf(d: Design, with: Renderer) = d.packed(with.boxOf(d.layers))

    private suspend fun picture(d: Design): Bitmap {
        // Hapus latar gambar dihitung di latar belakang: ditunggu sampai siap.
        repeat(100) {
            val waiting = d.layers.filter { l -> l.visible && l.imagePath?.let { Images.pending(l, it) } == true }
            if (waiting.isEmpty()) return@repeat
            waiting.forEach { Images.of(it, it.imagePath!!) }
            delay(50)
        }
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        val drawer = Renderer(fonts)
        drawer.draw(Canvas(bitmap), 1920f, 1080f, graphicOf(d.copy(layers = d.layers.map { it.still() }), drawer), 0L)
        return bitmap
    }

    private fun export(done: Int, work: suspend () -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { work() }.isSuccess }
            notice = Notice(if (ok) done else R.string.save_failed, ok)
        }
    }

    private companion object {
        const val OPEN = "open"
    }
}

/** Untuk gambar diam: hitung mundur di angka awalnya. */
fun OverlayLayer.still(): OverlayLayer = copy(timerStartedAt = System.currentTimeMillis(), timerPaused = true, timerAccumMs = 0L)
