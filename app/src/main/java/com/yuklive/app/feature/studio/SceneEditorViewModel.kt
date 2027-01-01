package com.yuklive.app.feature.studio

import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuklive.app.R
import com.yuklive.app.audio.radio.RadioStation
import com.yuklive.app.core.live.LiveSessionRepository
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.FontOption
import com.yuklive.app.overlay.FontRegistry
import com.yuklive.app.overlay.ImageZoom
import com.yuklive.app.overlay.LayerDefaults
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.MediaTrack
import com.yuklive.app.overlay.OverlayDocument
import com.yuklive.app.overlay.Bumpers
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.Template
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.SplitLayout
import com.yuklive.app.overlay.GraphicParts
import com.yuklive.app.overlay.editPart
import com.yuklive.app.overlay.fresh
import com.yuklive.app.overlay.grouped
import com.yuklive.app.overlay.isSolid
import com.yuklive.app.overlay.ungrouped
import com.yuklive.app.core.graphics.GraphicException
import com.yuklive.app.core.graphics.GraphicFiles
import com.yuklive.app.core.graphics.GraphicProblem
import com.yuklive.app.core.graphics.SavedGraphic
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import com.yuklive.app.overlay.UsbSlots
import com.yuklive.app.overlay.chat.YouTubeChat
import com.yuklive.app.overlay.cropToFill
import com.yuklive.app.overlay.fittedTo
import com.yuklive.app.overlay.guarded
import com.yuklive.app.overlay.isBox
import com.yuklive.app.overlay.isEmptySlot
import com.yuklive.app.overlay.isPattern
import com.yuklive.app.overlay.normalized
import com.yuklive.app.overlay.pictureRatio
import com.yuklive.app.overlay.reboxedFor
import com.yuklive.app.overlay.usbSlot
import com.yuklive.app.overlay.videoKey
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.stream.gl.LutLibrary
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.SubtitleRenderer
import com.yuklive.app.video.MediaVideoSource
import com.yuklive.app.video.PlaylistVideoSource
import com.yuklive.app.video.UvcHub
import com.yuklive.app.video.call.CallHub
import com.yuklive.app.video.deck.Deck
import com.yuklive.app.video.network.NetworkInputHub
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Item di dock Sources: overlay atau sumber video scene. */
sealed interface SourceItem {
    val key: String

    data class Layer(val layer: OverlayLayer) : SourceItem {
        override val key = layer.id
    }

}

/**
 * Scene & Sources ala OBS.
 * - Mode biasa: scene yang dipilih langsung tayang (PROGRAM) dan itulah yang diedit.
 * - Studio Mode: scene dipilih ke PREVIEW untuk disiapkan, lalu tombol Transisi
 *   memindahkannya ke PROGRAM.
 */
@HiltViewModel
class SceneEditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: OverlayRepository,
    private val fonts: FontRegistry,
    private val engine: StreamEngine,
    val renderer: OverlayRenderer,
    private val graphics: GraphicFiles,
    liveSession: LiveSessionRepository,
    chat: YouTubeChat,
    private val luts: LutLibrary,
    private val network: NetworkInputHub,
    private val subtitles: SubtitleEngine,
    subtitleRenderer: SubtitleRenderer,
    private val calls: CallHub,
    private val uvc: UvcHub,
) : ViewModel() {
    val lutFiles = luts.files

    /** Impor .cube lalu langsung pakai di layer [id]. */
    fun importLut(id: String, uri: Uri) {
        val key = luts.import(uri) ?: return
        update(id) { it.copy(lut = key, lutMix = 1f) }
    }

    fun deleteLut(name: String) {
        luts.delete(name)
        repo.document.value.scenes.forEach { s ->
            s.layers.filter { it.lut == "file:$name" }.forEach { l -> repo.updateLayerIn(s.id, l.id) { it.copy(lut = "") } }
        }
    }
    val chatState = chat.state

    init {
        renderer.drawVideoPlaceholders = true
        renderer.subtitles = subtitleRenderer
        renderer.subtitleFrame = subtitles::frame
        // Subtitle sekarang overlay biasa: tanpa overlay-nya, pengenal suara tidak perlu jalan.
        stopSubtitleIfUnused()
    }

    private fun stopSubtitleIfUnused() {
        val used = repo.document.value.scenes.any { s -> (s.layers + s.verticalLayers).any { it.type == LayerType.Subtitle } }
        if (!used) subtitles.setEnabled(false)
    }

    val document: StateFlow<OverlayDocument> = repo.document
    val fontOptions: StateFlow<List<FontOption>> = fonts.options

    val liveStartedAt: StateFlow<Long?> = liveSession.state.map { it.startedAtElapsed }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val studioMode: StateFlow<Boolean> = engine.studioMode

    private val _previewSceneId = MutableStateFlow<String?>(repo.document.value.activeScene.id)

    init {
        // Mesin perlu tahu scene Preview supaya panelnya menampilkan video scene itu.
        viewModelScope.launch { _previewSceneId.collect { engine.setPreviewScene(it) } }
        // Scene yang sedang disiapkan bisa hilang karena project lain dibuka.
        viewModelScope.launch {
            repo.document.collect { doc -> if (doc.scenes.none { it.id == _previewSceneId.value }) _previewSceneId.value = doc.activeScene.id }
        }
    }

    init {
        // Bentuk foto dan video dari versi lama belum tercatat; "Pas layar" memerlukannya.
        viewModelScope.launch {
            val shapes = withContext(Dispatchers.IO) {
                repo.document.value.scenes.flatMap { it.layers }.filter { it.videoSource == SourceKind.Media && it.mediaRatio == 0f && it.mediaUri != null }
                    .associate { it.id to MediaVideoSource.ratioOf(context, it.mediaUri!!) }.filterValues { it > 0f }
            }
            if (shapes.isNotEmpty()) repo.update(track = false) { doc ->
                doc.copy(scenes = doc.scenes.map { s -> s.copy(layers = s.layers.map { l -> shapes[l.id]?.let { l.copy(mediaRatio = it) } ?: l }) })
            }
        }
    }

    /** Scene yang sedang tayang (di Studio Mode: hasil transisi terakhir). */
    val programScene: StateFlow<Scene> = engine.programScene

    /** Scene yang sedang diedit (Preview di Studio Mode, Program di mode biasa). */
    private val _verticalEdit = MutableStateFlow(repo.editVertical)
    /** Sedang mengedit tata letak vertikal (9:16) untuk output "Keduanya". */
    val verticalEdit: StateFlow<Boolean> = _verticalEdit.asStateFlow()

    fun setVerticalEdit(on: Boolean) {
        if (_verticalEdit.value == on) return
        // Geseran di tata letak lama diselesaikan dulu, supaya tidak tersimpan ke tata letak yang salah.
        if (dragging != null) finishDrag()
        repo.editVertical = on
        _verticalEdit.value = on
        _selected.value = null
        _cropping.value = null
    }

    /** Scene yang sedang diedit; di mode vertikal, layers = tata letak 9:16. */
    val editingScene: StateFlow<Scene> = combine(repo.document, studioMode, _previewSceneId, _verticalEdit, ::pickScene)
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.document.value.activeScene)

    private fun pickScene(doc: OverlayDocument, studio: Boolean, preview: String?, vertical: Boolean): Scene =
        if (vertical) doc.activeScene.portrait else if (studio) doc.scenes.firstOrNull { it.id == preview } ?: doc.activeScene else doc.activeScene

    private val Scene.portrait: Scene get() = copy(layers = verticalLayers)

    /** Sama dengan [editingScene], tapi sudah ikut perubahan yang baru dibuat di giliran yang sama. */
    private val current: Scene get() = pickScene(repo.document.value, studioMode.value, _previewSceneId.value, _verticalEdit.value)

    /** Scene di panel PREVIEW, apa pun tata letak yang sedang diedit. */
    val previewScene: StateFlow<Scene> = combine(repo.document, studioMode, _previewSceneId) { doc, studio, id -> pickScene(doc, studio, id, false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.document.value.activeScene)

    /** Tata letak 9:16 scene yang tayang, untuk panggung kedua di output Keduanya. */
    val portraitScene: StateFlow<Scene> = repo.document.map { it.activeScene.portrait }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.document.value.activeScene.portrait)

    private val _selected = MutableStateFlow<String?>(null)
    /** Key [SourceItem] yang dipilih. */
    val selected: StateFlow<String?> = _selected.asStateFlow()

    fun select(key: String?) {
        _selected.value = key
    }

    // ---------------------------------------------------------------- Studio Mode & scene

    fun setStudioMode(on: Boolean) {
        if (on) _previewSceneId.value = repo.document.value.activeScene.id
        engine.setStudioMode(on)
        _selected.value = null
    }

    fun selectScene(id: String) {
        _selected.value = null
        if (studioMode.value) _previewSceneId.value = id else engine.transitionToScene(id)
    }

    /** Tombol TRANSISI: Preview → Program, lalu Program lama pindah ke Preview (seperti OBS). */
    fun transition() {
        val pvw = _previewSceneId.value ?: return
        val pgm = engine.programScene.value.id
        engine.transitionToScene(pvw)
        if (pgm != pvw) _previewSceneId.value = pgm
        _selected.value = null
    }

    /** T-Bar: campur Preview ke Program sejauh [at]; di ujungnya keduanya bertukar, sama seperti tombol TRANSISI. */
    fun pullTbar(at: Float) {
        val pvw = _previewSceneId.value ?: return
        engine.pullTbar(pvw, at) { old -> if (_previewSceneId.value == pvw && old != pvw) _previewSceneId.value = old }
    }

    val tbar: StateFlow<Float> = engine.tbar
    fun releaseTbar() = engine.releaseTbar()

    fun addScene() {
        val doc = repo.document.value
        val name = context.getString(R.string.overlay_scene_default_name, doc.scenes.size + 1)
        val base = current
        // Scene baru kosong (seperti OBS): overlay tidak ikut tersalin.
        val id = repo.addScene(name, SourceKind.None, copyFrom = null) ?: return
        selectScene(id)
    }

    /** Salin scene yang sedang diedit beserta semua overlay-nya. */
    fun duplicateScene() {
        // Ambil scene asli: di tab 9:16, layers milik editingScene berisi tata letak vertikal.
        val id0 = current.id
        val base = repo.document.value.scenes.firstOrNull { it.id == id0 } ?: return
        val name = context.getString(R.string.scene_copy_name, base.name).take(24)
        val id = repo.addScene(name, base.source, copyFrom = base) ?: return
        selectScene(id)
    }

    fun renameScene(id: String, name: String) = repo.updateScene(id) { it.copy(name = name.ifBlank { it.name }) }

    fun deleteScene(id: String) {
        repo.deleteScene(id)
        stopSubtitleIfUnused()
        if (_previewSceneId.value == id) _previewSceneId.value = repo.document.value.activeScene.id
    }

    fun moveScene(id: String, up: Boolean) = repo.moveScene(id, up)

    // ---------------------------------------------------------------- Sources

    fun sourceItems(scene: Scene): List<SourceItem> =
        scene.layers.reversed().map { SourceItem.Layer(it) }

    /** Tambah source video (kamera, capture card, Wi-Fi, file, color bar) layar penuh di atas video lain. */
    fun addVideoLayer(kind: SourceKind, uri: Uri? = null) {
        if (uri == null) return firstAddress(kind).let { putVideo(LayerDefaults.video(kind, it, newName(kind, it))) }
        keepPermission(uri)
        viewModelScope.launch { putVideo(LayerDefaults.video(kind, uri.toString(), displayName(uri)).copy(mediaRatio = ratioOf(uri))) }
    }

    /** Input baru: sebesar mungkin tanpa gepeng. */
    private fun putVideo(l: OverlayLayer) {
        val layer = inherit(l).fittedTo(frameRatio)
        repo.updateSceneLayers(current.id) { it + layer }
        _selected.value = layer.id
    }

    private suspend fun ratioOf(uri: Uri): Float = withContext(Dispatchers.IO) { MediaVideoSource.ratioOf(context, uri.toString()) }

    /** Pengirim Wi-Fi yang dipakai layer mana pun, di scene mana pun. */
    fun usedSenders(except: String? = null): Set<String> = repo.document.value.scenes.flatMap { it.layers }
        .filter { it.type == LayerType.Video && it.videoSource == SourceKind.Wifi && it.id != except }.mapNotNull { it.mediaUri }.toSet()

    /** Input Wi-Fi baru langsung punya pengirimnya sendiri, dan OPLCall baru langsung punya tautan tamunya. */
    private fun firstAddress(kind: SourceKind): String? = when (kind) {
        SourceKind.Wifi -> network.pick(usedSenders())
        SourceKind.Usb -> UsbSlots[freeUsbSlot()]
        SourceKind.Call -> calls.newId()
        SourceKind.Playlist -> UUID.randomUUID().toString().take(8)
        else -> null
    }

    private fun usbSlotsOf(layers: List<OverlayLayer>) =
        layers.filter { it.type == LayerType.Video && it.videoSource == SourceKind.Usb }.map { it.usbSlot }.toSet()

    /** Capture card untuk input baru: yang tercolok dan belum dipakai. */
    private fun freeUsbSlot(): Int = uvc.pick(usbSlotsOf(repo.document.value.scenes.flatMap { it.layers }), usbSlotsOf(current.layers))

    private fun newName(kind: SourceKind, address: String?): String =
        if (kind == SourceKind.Usb) usbName(UsbSlots.indexOf(address)) else context.getString(sourceName(kind))

    private fun usbName(slot: Int) = context.getString(sourceName(SourceKind.Usb)).let { if (slot <= 0) it else "$it ${UvcHub.usbLetter(slot)}" }

    /** Ganti capture card di layer [id]. Nama layer ikut berganti selama belum diberi nama sendiri. */
    fun setUsbSlot(id: String, slot: Int) = update(id) { l ->
        inherit(l.copy(mediaUri = UsbSlots[slot], name = if (l.name == usbName(l.usbSlot)) usbName(slot) else l.name))
    }

    /** Kotak baru untuk input yang sudah dipakai mengikuti volume & setelan input itu. */
    private fun inherit(l: OverlayLayer): OverlayLayer {
        val same = repo.document.value.scenes.flatMap { it.layers }
            .firstOrNull { it.id != l.id && it.type == LayerType.Video && it.videoKey == l.videoKey } ?: return l
        return l.copy(volume = same.volume, muted = same.muted, loop = same.loop, resume = same.resume, ndiLow = same.ndiLow, tracks = same.tracks, shuffle = same.shuffle, slideSeconds = same.slideSeconds)
    }

    /** Grafis dari file .opg: kabar berhasil (true) atau gagal untuk Studio. */
    private val _notice = MutableSharedFlow<Pair<Int, Boolean>>(extraBufferCapacity = 4)
    val notice: SharedFlow<Pair<Int, Boolean>> = _notice
    val savedGraphics: StateFlow<List<SavedGraphic>?> = graphics.saved

    fun loadGraphics() {
        viewModelScope.launch { graphics.load() }
    }

    fun deleteGraphic(id: String) {
        viewModelScope.launch { graphics.delete(id) }
    }

    /** Buka file .opg, simpan di Punyaku, dan pasang di scene ini. */
    fun importGraphic(uri: Uri) {
        viewModelScope.launch {
            runCatching { graphics.import(uri) }.onSuccess {
                addLayers(listOf(it))
                _notice.tryEmit(R.string.opg_imported to true)
            }.onFailure { e ->
                _notice.tryEmit(
                    when ((e as? GraphicException)?.problem) {
                        GraphicProblem.NotOpg -> R.string.opg_not
                        GraphicProblem.TooNew -> R.string.opg_new
                        GraphicProblem.TooBig -> R.string.opg_big
                        GraphicProblem.Empty -> R.string.opg_empty
                        GraphicProblem.Failed, null -> R.string.opg_failed
                    } to false,
                )
            }
        }
    }

    /** Yang bisa disimpan sebagai satu grafis: layer [id], atau semua overlay yang tampil di scene ini (null). */
    fun graphicOf(id: String?): OverlayLayer? {
        val layers = if (id != null) current.layers.filter { it.id == id } else current.layers.filter { it.visible }
        layers.singleOrNull()?.takeIf { it.type == LayerType.Graphic }?.let { return it }
        val parts = layers.filter { it.type in GraphicParts || it.type == LayerType.Graphic }
        if (parts.isEmpty()) return null
        var box: RectF? = null
        parts.forEach { l ->
            val b = renderer.bounds(l, 1600f, 900f)
            if (l.isSolid) b.inset(-b.width() * 0.08f, -b.height() * 0.08f)
            box = box?.apply { union(b) } ?: RectF(b)
        }
        val b = box ?: return null
        val name = if (id != null) parts.first().name else current.name
        return grouped(
            name, parts.flatMap { if (it.type == LayerType.Graphic) it.ungrouped() else listOf(it) },
            floatArrayOf((b.left / 1600f).coerceAtLeast(0f), (b.top / 900f).coerceAtLeast(0f), (b.right / 1600f).coerceAtMost(1f), (b.bottom / 900f).coerceAtMost(1f)),
        )
    }

    fun exportGraphic(uri: Uri, graphic: OverlayLayer) {
        viewModelScope.launch {
            val ok = runCatching { graphics.export(uri, graphic) }.isSuccess
            _notice.tryEmit((if (ok) R.string.opg_saved else R.string.opg_save_failed) to ok)
        }
    }

    /** Pecah grafis menjadi layer biasa yang bisa diatur satu per satu. */
    fun ungroup(id: String) {
        val layer = current.layers.firstOrNull { it.id == id && !it.locked } ?: return
        val fresh = layer.ungrouped().map { p -> if (p.name.isBlank()) p.copy(name = p.text.lineSequence().first().take(24).ifBlank { context.getString(layerTypeName(p.type)) }) else p }
        repo.updateSceneLayers(current.id) { list -> list.flatMap { if (it.id == id) fresh else listOf(it) } }
        _selected.value = fresh.lastOrNull()?.id
    }

    fun importPartImage(id: String, part: String, uri: Uri) {
        val sceneId = current.id
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { repo.importImage(uri) } ?: return@launch
            repo.updateLayerIn(sceneId, id) { l -> l.editPart(part) { it.copy(imagePath = path) } }
        }
    }

    /** Pasang layer siap pakai (dari Asisten AI). Satu langkah Undo untuk semuanya. */
    fun addLayers(layers: List<OverlayLayer>) {
        if (layers.isEmpty()) return
        val fresh = layers.map { it.fresh() }
        repo.updateSceneLayers(current.id) { it + fresh }
        _selected.value = fresh.last().id
    }

    /** Template dengan latar bergerak: videonya di bawah, teksnya grafis biasa yang bisa diubah. */
    fun addTemplate(t: Template, name: String, layers: List<OverlayLayer>) {
        val bumper = t.bumper
        // Tata letak vertikal hanya berisi gambar Program, jadi di sana cukup grafisnya.
        if (bumper == null || repo.editVertical) return addLayers(layers)
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { runCatching { Bumpers.file(context, bumper) }.getOrNull() }
            if (uri == null) _notice.tryEmit(R.string.bumper_failed to false)
            addLayers(if (uri == null) layers else listOf(inherit(Bumpers.layer(name, uri, frameRatio))) + layers)
        }
    }

    suspend fun poster(name: String): android.graphics.Bitmap? = withContext(Dispatchers.IO) { Bumpers.poster(context, name) }

    /** Ikut wajah butuh ruang untuk bergeser, jadi gambar yang masih utuh diperbesar sedikit. */
    fun setFollowFace(id: String, on: Boolean, verticalFeed: Boolean) {
        update(id) { it.copy(followFace = on) }
        if (!on || verticalFeed) return
        val l = current.layers.firstOrNull { it.id == id } ?: return
        if (zoomOf(l).zoom < 1.2f) setZoom(id) { it.copy(zoom = 1.5f) }
    }

    /** Input ini sudah tampil di scene; boleh dipakai lagi di kotak lain (mis. diperbesar ke wajah). */
    fun hasVideo(kind: SourceKind): Boolean = if (kind == SourceKind.Usb) freeUsbSlot() in usbSlotsOf(current.layers) else
        kind !in listOf(SourceKind.Media, SourceKind.ColorBar, SourceKind.Color, SourceKind.Web, SourceKind.Phone, SourceKind.Ndi, SourceKind.Wifi, SourceKind.Deck, SourceKind.Call, SourceKind.Playlist) && current.layers.any { it.type == LayerType.Video && it.videoSource == kind }

    fun setLayerMedia(id: String, uri: Uri) {
        keepPermission(uri)
        viewModelScope.launch {
            val ratio = ratioOf(uri)
            update(id) {
                val l = inherit(it.copy(videoSource = SourceKind.Media, mediaUri = uri.toString(), mediaRatio = ratio, name = displayName(uri)))
                if (it.isEmptySlot) filled(l) else l.reboxedFor(frameRatio)
            }
        }
    }

    // ---------------------------------------------------------------- Playlist & radio

    /** Tambah file ke playlist: [id] = playlist yang sudah ada, null = input baru. */
    fun addTracks(id: String?, uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach(::keepPermission)
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                uris.map { u ->
                    MediaTrack(
                        uri = u.toString(), name = PlaylistVideoSource.nameOf(context, u).take(60),
                        video = MediaVideoSource.kindOf(context, u.toString()) != false,
                    )
                }
            }
            val target = id?.let { key -> current.layers.firstOrNull { it.id == key } }
            when {
                target == null -> putVideo(LayerDefaults.video(SourceKind.Playlist, firstAddress(SourceKind.Playlist), context.getString(R.string.sources_playlist)).copy(tracks = tracks.take(MAX_TRACKS)))
                // Kotak kosong dari template split diisi playlist baru.
                target.videoSource != SourceKind.Playlist -> update(target.id) {
                    it.copy(videoSource = SourceKind.Playlist, mediaUri = firstAddress(SourceKind.Playlist), name = context.getString(R.string.sources_playlist), tracks = tracks.take(MAX_TRACKS), cropL = 0f, cropT = 0f, cropR = 0f, cropB = 0f)
                }
                else -> engine.editInput(target.id) { it.copy(tracks = (it.tracks + tracks).take(MAX_TRACKS)) }
            }
        }
    }

    /** Pasang stasiun radio: [id] = layer radio yang diganti stasiunnya, null = layer baru. */
    fun setRadio(id: String?, station: RadioStation) {
        fun tuned(l: OverlayLayer) = l.copy(name = station.name.take(40), mediaUri = station.url, text = station.name, subText = listOf(station.country, station.tags.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "))
        if (id != null) engine.editLayer(id, ::tuned)
        else {
            val layer = tuned(LayerDefaults.create(LayerType.Radio, station.name))
            repo.updateSceneLayers(current.id) { it + layer }
            _selected.value = layer.id
        }
    }

    /** Pasang presentasi: [id] = kotak yang diisi, null = kotak baru. Slide 4:3 dipotong supaya tanpa pita hitam. */
    fun setDeck(id: String?, deck: Deck) {
        val ratio = deck.width / deck.height.toFloat()
        val (cx, cy) = cropToFill(16f / 9f, ratio)
        fun shaped(l: OverlayLayer): OverlayLayer {
            val named = l.copy(videoSource = SourceKind.Deck, mediaUri = deck.id, name = deck.name, cropL = cx, cropR = cx, cropT = cy, cropB = cy)
            if (id != null) return named
            val (w, h) = if (ratio >= frameRatio) 1f to (frameRatio / ratio) else (ratio / frameRatio) to 1f
            return named.copy(x = 0.5f, y = 0.5f, w = w, h = h)
        }
        if (id != null) {
            update(id, ::shaped)
            return
        }
        val layer = shaped(LayerDefaults.video(SourceKind.Deck, deck.id, deck.name))
        repo.updateSceneLayers(current.id) { it + layer }
        _selected.value = layer.id
    }

    /** Ganti input satu kotak. Input yang sama boleh tampil di beberapa kotak sekaligus. */
    fun setLayerSource(id: String, kind: SourceKind) {
        if (current.layers.firstOrNull { it.id == id }?.videoSource == kind) return
        val address = firstAddress(kind)
        update(id) { l ->
            val c = inherit(l.copy(videoSource = kind, mediaUri = address, name = newName(kind, address)))
            if (l.isEmptySlot) filled(c) else c
        }
    }

    /** Pilih HP kamera untuk layer [id]. */
    fun setPhone(id: String, phoneId: String, name: String) = update(id) {
        it.copy(videoSource = SourceKind.Phone, mediaUri = phoneId, name = name.ifBlank { it.name })
    }

    /** Pilih source NDI. Nama layer ikut berganti selama belum diberi nama sendiri. */
    fun setNdi(id: String, source: String) = update(id) { l ->
        val auto = l.name == l.mediaUri || l.name == context.getString(sourceName(SourceKind.Ndi))
        inherit(l.copy(mediaUri = source, name = if (auto) source else l.name))
    }

    fun setSender(id: String, sender: String) = update(id) { inherit(it.copy(mediaUri = sender)) }

    private fun boxRatio(l: OverlayLayer) = l.w * frameRatio / l.h.coerceAtLeast(0.01f)

    /** Perbesaran gambar di dalam kotaknya. */
    fun zoomOf(l: OverlayLayer) = ImageZoom.of(l, pictureOf(l), boxRatio(l))
    fun setZoom(id: String, change: (ImageZoom) -> ImageZoom) =
        update(id) { l -> change(zoomOf(l)).applyTo(l, pictureOf(l), boxRatio(l)) }

    // ---------------------------------------------------------------- Undo / skor

    val undoState = repo.undoState
    fun undo() {
        repo.undo()
        afterHistory()
    }
    fun redo() {
        repo.redo()
        afterHistory()
    }

    /** Scene atau layer yang tadinya dipilih bisa saja sudah tidak ada. */
    private fun afterHistory() {
        val doc = repo.document.value
        if (doc.scenes.none { it.id == _previewSceneId.value }) _previewSceneId.value = doc.activeScene.id
        if (current.layers.none { it.id == _selected.value }) _selected.value = null
        _cropping.value = null
    }

    fun changeScore(id: String, teamB: Boolean, delta: Int) = engine.changeScore(id, teamB, delta)
    fun resetScore(id: String) = engine.resetScore(id)

    /** Bentuk siaran utama. */
    private val mainRatio: Float get() = engine.state.value.settings.let { it.outputWidth.toFloat() / it.outputHeight }

    /** Bentuk panggung yang sedang diedit. */
    private val frameRatio: Float get() = if (_verticalEdit.value) 9f / 16f else mainRatio

    /** Bentuk gambar layer ini. Di tata letak 9:16 kotak videonya selalu berisi gambar Program. */
    private fun pictureOf(l: OverlayLayer): Float = if (_verticalEdit.value) mainRatio else l.pictureRatio(frameRatio)

    /** Potong tepi supaya gambar memenuhi kotaknya tanpa gepeng. */
    private fun filled(l: OverlayLayer): OverlayLayer {
        val (cx, cy) = if (l.videoSource.isPattern) 0f to 0f
        else cropToFill(pictureOf(l), boxRatio(l))
        return l.copy(cropL = cx, cropR = cx, cropT = cy, cropB = cy)
    }

    /** Penuhi kotak (potong tepi yang lebih). */
    fun fillBox(id: String) = update(id) { if (it.type == LayerType.Video) filled(it) else it }

    /**
     * Terapkan template split. Input yang sudah ada mengisi kotak lebih dulu, sisanya jadi "NO INPUT".
     * Input yang tidak kebagian kotak disembunyikan, bukan dihapus.
     */
    fun applySplit(layout: SplitLayout) {
        val boxes = layout.boxes(frameRatio)
        val pip = layout == SplitLayout.PictureInPicture
        repo.updateSceneLayers(current.id) { list ->
            val inputs = list.filter { it.type == LayerType.Video && !it.isEmptySlot }.sortedByDescending { it.visible }
            val placed = boxes.mapIndexed { i, b ->
                val base = inputs.getOrNull(i)
                    ?: LayerDefaults.video(SourceKind.None, null, context.getString(R.string.split_slot_name, i + 1))
                val small = pip && i > 0
                filled(
                    base.copy(
                        x = b.x + b.w / 2, y = b.y + b.h / 2, w = b.w, h = b.h, rotation = 0f, visible = true,
                        borderWidth = if (small && base.borderWidth == 0f) 0.005f else base.borderWidth,
                        corner = if (small && base.corner == 0f) 0.08f else base.corner,
                    ),
                )
            }
            placed + inputs.drop(boxes.size).map { it.copy(visible = false) } + list.filter { it.type != LayerType.Video }
        }
        _selected.value = null
        _cropping.value = null
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.substringBeforeLast('.')?.take(24) ?: context.getString(R.string.sources_media)

    private fun keepPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // ---------------------------------------------------------------- Transform (ala OBS)

    private val _cropping = MutableStateFlow<String?>(null)
    /** Layer video yang sedang di-crop (handle memotong tepi, bukan mengubah ukuran). */
    val cropping: StateFlow<String?> = _cropping.asStateFlow()

    fun setCropping(id: String?) {
        _cropping.value = id
        if (id != null) _selected.value = id
    }

    /** Pas layar: ukuran terbesar yang muat tanpa gepeng, di tengah. */
    fun fitToScreen(id: String) = update(id) { l ->
        if (l.type == LayerType.Video) l.fittedTo(frameRatio, pictureOf(l)) else l.copy(x = 0.5f, y = 0.5f, scale = 1f, rotation = 0f)
    }

    /** Regangkan memenuhi layar. */
    fun stretchToScreen(id: String) = update(id) { l ->
        if (l.isBox) l.copy(x = 0.5f, y = 0.5f, w = 1f, h = 1f) else l
    }

    fun centerLayer(id: String) = update(id) { it.copy(x = 0.5f, y = 0.5f) }

    fun resetTransform(id: String) = update(id) { l ->
        when (l.type) {
            LayerType.Video -> l.copy(rotation = 0f, cropL = 0f, cropT = 0f, cropR = 0f, cropB = 0f).fittedTo(frameRatio, pictureOf(l))
            LayerType.Slideshow -> l.copy(w = LayerDefaults.SLIDE_BOX, h = LayerDefaults.SLIDE_BOX, scale = 1f, rotation = 0f)
            else -> l.copy(scale = 1f, rotation = 0f)
        }
    }

    fun resetCrop(id: String) = update(id) { it.copy(cropL = 0f, cropT = 0f, cropR = 0f, cropB = 0f) }

    fun rotate90(id: String) = update(id) { it.copy(rotation = (it.rotation + 90f) % 360f) }

    fun toggleVisible(id: String) = update(id) { it.copy(visible = !it.visible) }

    /** Pindah ke paling atas / paling bawah (di dalam grupnya: video atau overlay). */
    fun moveToEdge(id: String, top: Boolean) = repo.updateSceneLayers(current.id) { list ->
        val l = list.firstOrNull { it.id == id } ?: return@updateSceneLayers list
        val rest = list.filterNot { it.id == id }
        if (top) rest + l else listOf(l) + rest
    }

    // ---------------------------------------------------------------- Geser

    /**
     * Layer yang sedang digeser, diubah ukurannya, atau dipotong. Panggung dan siaran menggambarnya langsung
     * dari sini; dokumennya baru berubah saat jari diangkat, jadi Studio tidak disusun ulang tiap gerakan
     * dan satu geseran = satu langkah Undo.
     */
    var dragging by mutableStateOf<OverlayLayer?>(null)
        private set
    private var settle: Job? = null

    /** Garis bantu yang sedang aktif saat menggeser (snap). x = garis vertikal, y = garis horizontal. */
    data class Guides(val xs: List<Float> = emptyList(), val ys: List<Float> = emptyList())

    var guides by mutableStateOf(Guides())
        private set

    /** Posisi "mentah" selama drag, supaya snap tidak lengket. */
    private var raw: Pair<Float, Float>? = null

    private fun dragTarget(id: String): OverlayLayer? {
        val now = dragging?.takeIf { it.id == id } ?: current.layers.firstOrNull { it.id == id }
        return now?.takeIf { !it.locked }
    }

    private fun drag(l: OverlayLayer) {
        settle?.cancel()
        dragging = l
        engine.dragLayer(l, _verticalEdit.value)
        startMeasure()
    }

    /** Geser layer (pecahan frame), menempel ke tengah & tepi layar. */
    fun moveBy(id: String, dx: Float, dy: Float) {
        val l = dragTarget(id) ?: return
        val ratio = frameRatio
        val (rx, ry) = (raw ?: (renderer.shownX(l, ratio) to l.y)).let { (it.first + dx) to (it.second + dy) }
        raw = rx to ry
        val halfW = if (l.isBox) l.w / 2 else 0f
        val halfH = if (l.isBox) l.h / 2 else 0f
        val others = current.layers.filter { it.id != id && it.visible && it.isBox }
        val xs = mutableListOf<Float>()
        val ys = mutableListOf<Float>()
        // Menempel ke tengah & tepi layar, lalu ke tepi kotak lain.
        fun snap(v: Float, half: Float, edges: List<Float>, out: MutableList<Float>): Float {
            val t = SNAP
            val frame = listOf(0.5f to 0f, 0f to half, 1f to -half, 0f to -half, 1f to half)
            for ((target, offset) in frame + edges.flatMap { listOf(it to half, it to -half) }) {
                if (half == 0f && target != 0.5f) continue
                val pos = v - offset
                if (abs(pos - target) < t) {
                    out += target
                    return target + offset
                }
            }
            return v
        }
        val nx = snap(rx, halfW, others.flatMap { listOf(it.x - it.w / 2, it.x + it.w / 2) }, xs).coerceIn(-0.5f, 1.5f)
        val ny = snap(ry, halfH, others.flatMap { listOf(it.y - it.h / 2, it.y + it.h / 2) }, ys).coerceIn(-0.5f, 1.5f)
        guides = Guides(xs, ys)
        drag(l.copy(x = nx, y = ny))
    }

    /** Tampilkan angka jarak & ukuran di sudut layer (selama digeser, dan sebentar sesudahnya). */
    var measuring by mutableStateOf(false)
        private set
    private var measureJob: Job? = null

    private fun startMeasure() {
        measureJob?.cancel()
        if (!measuring) measuring = true
    }

    fun endDrag() {
        measureJob?.cancel()
        measureJob = viewModelScope.launch {
            delay(1500)
            measuring = false
        }
        raw = null
        guides = Guides()
        saveDrag() ?: return
        // Dilepas setelah dokumen yang baru sampai ke panggung, supaya tidak sempat melompat ke posisi lama.
        val vertical = _verticalEdit.value
        settle?.cancel()
        settle = viewModelScope.launch {
            delay(120)
            dragging = null
            engine.dragLayer(null, vertical)
        }
    }

    private fun saveDrag(): OverlayLayer? {
        val l = dragging ?: return null
        repo.updateLayerIn(current.id, l.id) {
            it.copy(
                x = l.x, y = l.y, w = l.w, h = l.h, scale = l.scale, cropL = l.cropL, cropT = l.cropT, cropR = l.cropR, cropB = l.cropB,
            )
        }
        return l
    }

    /** Selesaikan geseran sekarang juga (pindah ke tata letak lain). */
    private fun finishDrag() {
        saveDrag()
        raw = null
        guides = Guides()
        settle?.cancel()
        dragging = null
        engine.dragLayer(null, _verticalEdit.value)
    }

        /**
     * Tarik handle. [hx], [hy] = sisi handle (-1 kiri/atas, 0 tengah, 1 kanan/bawah). dx, dy dalam pecahan frame.
     * Video: sudut = ubah ukuran proporsional, sisi = regangkan. Overlay lain: skala seragam.
     * Mode crop: tepi dipotong tanpa mengubah skala isi.
     */
    fun dragHandle(id: String, hx: Int, hy: Int, dx: Float, dy: Float, frameRatio: Float) {
        val l = dragTarget(id) ?: return
        drag(resized(l, hx, hy, dx, dy, frameRatio))
    }

    private fun resized(l: OverlayLayer, hx: Int, hy: Int, dx: Float, dy: Float, frameRatio: Float): OverlayLayer {
        if (!l.isBox) {
            // Overlay: titiknya mengikuti jari. Skala = jarak jari ke tengah dibanding setengah ukuran aslinya.
            val b = renderer.bounds(l, 1000f * frameRatio, 1000f)
            val half = (abs(hx) * b.width() + abs(hy) * b.height()) / 2000f
            val grow = (hx * dx * frameRatio + hy * dy) / half.coerceAtLeast(0.02f)
            return l.copy(scale = (l.scale * (1f + grow)).coerceIn(0.1f, 8f))
        }
        if (_cropping.value == l.id) return crop(l, hx, hy, dx, dy)
        var left = l.x - l.w / 2
        var right = l.x + l.w / 2
        var top = l.y - l.h / 2
        var bottom = l.y + l.h / 2
        if (hx != 0 && hy != 0) {
            // Sudut: proporsional, titik seberang tetap.
            val ratio = l.w / l.h.coerceAtLeast(0.01f)
            val dw = if (abs(dx) >= abs(dy * ratio)) hx * dx else hy * dy * ratio
            val newW = (l.w + dw).coerceAtLeast(0.05f)
            val newH = newW / ratio
            if (hx < 0) left = right - newW else right = left + newW
            if (hy < 0) top = bottom - newH else bottom = top + newH
        } else {
            if (hx < 0) left = minOf(left + dx, right - 0.05f)
            if (hx > 0) right = maxOf(right + dx, left + 0.05f)
            if (hy < 0) top = minOf(top + dy, bottom - 0.05f)
            if (hy > 0) bottom = maxOf(bottom + dy, top + 0.05f)
        }
        return l.copy(x = (left + right) / 2, y = (top + bottom) / 2, w = right - left, h = bottom - top)
    }

    private fun crop(l: OverlayLayer, hx: Int, hy: Int, dx: Float, dy: Float): OverlayLayer {
        var c = l
        if (hx != 0) {
            val perUnit = (1f - c.cropL - c.cropR) / c.w.coerceAtLeast(0.01f)
            if (hx < 0) {
                val nl = (c.cropL + dx * perUnit).coerceIn(0f, 0.9f - c.cropR)
                val moved = (nl - c.cropL) / perUnit
                c = c.copy(cropL = nl, w = c.w - moved, x = c.x + moved / 2)
            } else {
                val nr = (c.cropR - dx * perUnit).coerceIn(0f, 0.9f - c.cropL)
                val moved = (c.cropR - nr) / perUnit
                c = c.copy(cropR = nr, w = c.w + moved, x = c.x + moved / 2)
            }
        }
        if (hy != 0) {
            val perUnit = (1f - c.cropT - c.cropB) / c.h.coerceAtLeast(0.01f)
            if (hy < 0) {
                val nt = (c.cropT + dy * perUnit).coerceIn(0f, 0.9f - c.cropB)
                val moved = (nt - c.cropT) / perUnit
                c = c.copy(cropT = nt, h = c.h - moved, y = c.y + moved / 2)
            } else {
                val nb = (c.cropB - dy * perUnit).coerceIn(0f, 0.9f - c.cropT)
                val moved = (c.cropB - nb) / perUnit
                c = c.copy(cropB = nb, h = c.h + moved, y = c.y + moved / 2)
            }
        }
        return c
    }

    /** Subtitle hanya perlu satu per scene. */
    fun hasLayer(type: LayerType): Boolean = type == LayerType.Subtitle && current.layers.any { it.type == type }

    fun addLayer(type: LayerType) {
        val scene = current
        if (type == LayerType.Subtitle) {
            subtitles.setEnabled(true)
            val layer = LayerDefaults.create(type, context.getString(layerTypeName(type)))
            repo.updateSceneLayers(scene.id) { it + layer }
            _selected.value = layer.id
            return
        }
        val count = scene.layers.count { it.type == type } + 1
        val name = context.getString(layerTypeName(type)) + " $count"
        val layer = LayerDefaults.create(type, name)
        repo.updateSceneLayers(scene.id) { it + layer }
        _selected.value = layer.id
    }

    /** Ubah layer. Yang terkunci hanya menerima perubahan yang diizinkan [guarded]. */
    fun update(id: String, transform: (OverlayLayer) -> OverlayLayer) =
        repo.updateLayerIn(current.id, id) { it.guarded(transform(it)) }

    fun toggleLock(id: String) = update(id) { it.copy(locked = !it.locked) }

    // ---------------------------------------------------------------- Pindah / salin antar scene

    /** Scene lain yang bisa menerima layer [l]. */
    fun targetsFor(l: OverlayLayer): List<Scene> {
        val here = current.id
        return repo.document.value.scenes.filter { s ->
            // Subtitle hanya satu per scene.
            s.id != here && !(l.type == LayerType.Subtitle && (if (_verticalEdit.value) s.verticalLayers else s.layers).any { it.type == LayerType.Subtitle })
        }
    }

    val canAddScene: Boolean get() = repo.document.value.scenes.size < OverlayDocument.MAX_SCENES

    /**
     * Kirim layer [id] ke scene [target]; null = scene baru. Satu langkah Undo.
     * @return nama scene tujuan, atau null kalau gagal.
     */
    fun sendToScene(id: String, target: String?, move: Boolean): String? {
        val here = current.id
        val layer = current.layers.firstOrNull { it.id == id } ?: return null
        val vertical = _verticalEdit.value
        val fresh = if (target == null) {
            if (!canAddScene) return null
            Scene(name = context.getString(R.string.overlay_scene_default_name, repo.document.value.scenes.size + 1), source = SourceKind.None)
        } else null
        val to = fresh?.id ?: target
        // Di tata letak 9:16, setiap scene punya satu gambar Program: yang dikirim hanya susunannya.
        val feed = vertical && layer.type == LayerType.Video
        val leaves = move && !feed
        val sent = if (leaves) layer else layer.copy(id = UUID.randomUUID().toString())
        repo.update { doc ->
            val scenes = if (fresh != null) doc.scenes + fresh else doc.scenes
            doc.copy(
                scenes = scenes.map { s ->
                    fun edit(change: (List<OverlayLayer>) -> List<OverlayLayer>) =
                        if (vertical) s.copy(verticalLayers = change(s.verticalLayers).normalized()) else s.copy(layers = change(s.layers).normalized())
                    when {
                        s.id == to -> edit { list -> if (feed) listOf(sent) + list.filterNot { it.type == LayerType.Video } else list + sent }
                        s.id == here && leaves -> edit { list -> list.filterNot { it.id == id } }
                        else -> s
                    }
                },
                activeSceneId = doc.activeSceneId ?: doc.activeScene.id,
            )
        }
        if (leaves && _selected.value == id) _selected.value = null
        if (leaves && _cropping.value == id) _cropping.value = null
        return repo.document.value.scenes.firstOrNull { it.id == to }?.name
    }

    fun deleteLayer(id: String) {
        if (current.layers.firstOrNull { it.id == id }?.locked == true) return
        repo.updateSceneLayers(current.id) { list -> list.filterNot { it.id == id } }
        if (_selected.value == id) _selected.value = null
        stopSubtitleIfUnused()
    }

    fun duplicate(id: String) {
        val src = current.layers.firstOrNull { it.id == id } ?: return
        if (src.type == LayerType.Subtitle) return
        val copy = src.copy(
            id = UUID.randomUUID().toString(),
            name = src.name + " (2)",
            x = (src.x + 0.03f).coerceAtMost(1f),
            y = (src.y + 0.03f).coerceAtMost(1f),
        )
        repo.updateSceneLayers(current.id) { it + copy }
        _selected.value = copy.id
    }

    /** Naik = tampil lebih di depan. */
    fun moveLayer(id: String, up: Boolean) = repo.updateSceneLayers(current.id) { list ->
        val i = list.indexOfFirst { it.id == id }
        val j = if (up) i + 1 else i - 1
        if (i < 0 || j !in list.indices) list else list.toMutableList().apply { add(j, removeAt(i)) }
    }

    /** Tambah gambar ke slideshow [id]. */
    fun addSlides(id: String, uris: List<Uri>) {
        val sceneId = current.id
        viewModelScope.launch {
            val paths = withContext(Dispatchers.IO) { uris.mapNotNull { repo.importImage(it, maxSize = 1280) } }
            repo.updateLayerIn(sceneId, id) { it.copy(slides = (it.slides + paths).take(MAX_SLIDES)) }
        }
    }

    fun importImage(id: String, uri: Uri) {
        val sceneId = current.id
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { repo.importImage(uri) } ?: return@launch
            repo.updateLayerIn(sceneId, id) { it.copy(imagePath = path) }
        }
    }

    companion object {
        private const val SNAP = 0.015f
        private const val MAX_SLIDES = 30
        private const val MAX_TRACKS = 200

        fun layerTypeName(type: LayerType): Int = when (type) {
            LayerType.Text -> R.string.layer_text
            LayerType.Image -> R.string.layer_image
            LayerType.LowerThird -> R.string.layer_lower_third
            LayerType.Clock -> R.string.layer_clock
            LayerType.LiveBadge -> R.string.layer_live_badge
            LayerType.Ticker -> R.string.layer_ticker
            LayerType.Video -> R.string.layer_video
            LayerType.Chat -> R.string.layer_chat
            LayerType.Music -> R.string.layer_music
            LayerType.Radio -> R.string.layer_radio
            LayerType.Subtitle -> R.string.subtitle_enable
            LayerType.Slideshow -> R.string.layer_slideshow
            LayerType.QrCode -> R.string.layer_qr
            LayerType.Scoreboard -> R.string.layer_scoreboard
            LayerType.Shape -> R.string.layer_shape
            LayerType.Graphic -> R.string.layer_graphic
        }

        fun sourceName(kind: SourceKind): Int = when (kind) {
            SourceKind.Camera -> R.string.sources_camera
            SourceKind.Usb -> R.string.sources_usb
            SourceKind.Wifi -> R.string.sources_wifi
            SourceKind.ColorBar -> R.string.sources_colorbar
            SourceKind.Media -> R.string.sources_media
            SourceKind.Screen -> R.string.sources_screen
            SourceKind.SecondCamera -> R.string.sources_second_camera
            SourceKind.Ndi -> R.string.sources_ndi
            SourceKind.Color -> R.string.sources_color
            SourceKind.Web -> R.string.sources_web
            SourceKind.Phone -> R.string.sources_phone
            SourceKind.Deck -> R.string.sources_deck
            SourceKind.Call -> R.string.sources_call
            SourceKind.Playlist -> R.string.sources_playlist
            SourceKind.None -> R.string.no_input
        }
    }
}
