package com.yuklive.app.core.project

import com.yuklive.app.overlay.SceneBackup
import android.provider.DocumentsContract
import kotlinx.coroutines.NonCancellable
import com.yuklive.app.video.network.NetworkInputHub
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.yuklive.app.R
import com.yuklive.app.audio.MusicPlayer
import com.yuklive.app.audio.MusicTrack
import com.yuklive.app.audio.SoundBoard
import com.yuklive.app.audio.SoundPad
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.core.settings.enumOr
import com.yuklive.app.overlay.FontRegistry
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayDocument
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.withParts
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.stream.gl.LutLibrary
import com.yuklive.app.subtitle.SubtitleRepository
import com.yuklive.app.video.call.CallHub
import com.yuklive.app.video.deck.DeckStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class ProjectInfo(val name: String, val scenes: List<String>)

sealed interface ProjectState {
    data object Idle : ProjectState
    data class Working(val saving: Boolean, val done: Int, val total: Int) : ProjectState
    /** File sudah dibaca; tanya dulu mau diganti atau ditambahkan. */
    data class Ask(val file: File, val info: ProjectInfo) : ProjectState
    data class Done(val message: Int, val ok: Boolean, val count: Int = 0) : ProjectState
}

/**
 * File project OPhoneLive (.opl): sebuah ZIP berisi semua scene beserta gambar, video, presentasi, musik,
 * efek suara, LUT, dan font yang dipakainya, jadi bisa dibuka lagi di HP mana pun. Stream key, API key, dan
 * tujuan siaran tidak pernah ikut.
 */
@Singleton
class ProjectManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val overlay: OverlayRepository,
    private val settings: SettingsRepository,
    private val subtitle: SubtitleRepository,
    private val music: MusicPlayer,
    private val sounds: SoundBoard,
    private val luts: LutLibrary,
    private val fonts: FontRegistry,
    private val decks: DeckStore,
    private val calls: CallHub,
    private val network: NetworkInputHub,
    private val engine: StreamEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mediaDir = File(context.filesDir, "project_media")
    private var job: Job? = null

    private val _state = MutableStateFlow<ProjectState>(ProjectState.Idle)
    val state: StateFlow<ProjectState> = _state.asStateFlow()

    fun dismiss() {
        (_state.value as? ProjectState.Ask)?.file?.delete()
        _state.value = ProjectState.Idle
    }

    fun cancel() {
        job?.cancel()
        _state.value = ProjectState.Idle
    }

    private fun work(failed: Int, task: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.value = ProjectState.Done(if (e is ProjectException) e.reason else failed, ok = false)
            }
        }
    }

    private class ProjectException(val reason: Int) : Exception()

    // ---------------------------------------------------------------- Simpan

    fun save(uri: Uri) = work(R.string.project_save_failed) {
        _state.value = ProjectState.Working(saving = true, done = 0, total = 0)
        val missing = try {
            withContext(Dispatchers.IO) { write(uri) }
        } catch (e: Throwable) {
            // File yang baru tertulis sebagian tidak bisa dibuka lagi; jangan ditinggal di penyimpanan pengguna.
            withContext(NonCancellable + Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }
            throw e
        }
        _state.value = if (missing == 0) ProjectState.Done(R.string.project_saved, ok = true)
        else ProjectState.Done(R.string.project_saved_missing, ok = true, count = missing)
    }

    /** @return jumlah file yang sudah tidak bisa dibaca. */
    private suspend fun write(uri: Uri): Int {
        val doc = overlay.document.value
        val layers = doc.scenes.flatMap { it.layers + it.verticalLayers }.flatMap { it.withParts }
        val s = settings.settings.first()
        val style = subtitle.current().style
        val hasMusic = layers.any { it.type == LayerType.Music }
        val tracks = if (hasMusic) music.state.value.tracks else emptyList()
        val pads = sounds.state.value.pads

        val media = LinkedHashSet<String>()
        layers.forEach { l ->
            l.imagePath?.let(media::add)
            media += l.slides
            if (l.type == LayerType.Video && l.videoSource == SourceKind.Media) l.mediaUri?.let(media::add)
            if (l.type == LayerType.Video && l.videoSource == SourceKind.Playlist) media += l.tracks.map { it.uri }
        }
        media += tracks.map { it.uri }
        media += pads.map { it.uri }
        s.stingerUri.ifBlank { null }?.let(media::add)
        val used = layers.filter { it.type == LayerType.Video && it.videoSource == SourceKind.Deck }.mapNotNull { decks.deck(it.mediaUri) }.distinct()
        val lutFiles = layers.map { it.lut }.filter { it.startsWith("file:") }.map { it.removePrefix("file:") }.distinct()
        val fontFiles = (layers.map { it.fontKey } + style.fontKey).filter { it.startsWith(FontRegistry.CUSTOM_PREFIX) }.map { it.removePrefix(FontRegistry.CUSTOM_PREFIX) }.distinct()

        val total = media.size + used.sumOf { it.pages } + 1
        var done = 0
        var missing = 0
        fun step() {
            _state.value = ProjectState.Working(saving = true, done = ++done, total = total)
        }
        val names = JSONObject()
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        ZipOutputStream(out.buffered(256 * 1024)).use { zip ->
            // Gambar dan video sudah terkompres; dikompres lagi hanya membuang waktu.
            zip.setLevel(1)
            fun put(name: String, open: () -> InputStream?): Boolean {
                val input = runCatching(open).getOrNull() ?: return false
                zip.putNextEntry(ZipEntry(name))
                input.use { it.copyTo(zip, 256 * 1024) }
                zip.closeEntry()
                return true
            }
            media.forEachIndexed { i, address ->
                job?.let { if (!it.isActive) throw CancellationException() }
                val name = "assets/${i + 1}.${extension(address)}"
                if (put(name) { open(address) }) names.put(address, name) else missing++
                step()
            }
            used.forEach { d ->
                for (p in 0 until d.pages) {
                    put("decks/${d.id}/s${p + 1}.webp") { decks.image(d.id, p).inputStream() }
                    put("decks/${d.id}/t${p + 1}.webp") { decks.thumb(d.id, p).inputStream() }
                    step()
                }
                put("decks/${d.id}/deck.json") { File(File(decks.root, d.id), "deck.json").inputStream() }
            }
            lutFiles.forEach { n -> put("luts/$n") { luts.file(n).inputStream() } }
            fontFiles.forEach { n -> put("fonts/$n") { fonts.file(n).inputStream() } }
            val project = JSONObject()
                .put("active", doc.activeScene.id).put("scenes", overlay.scenesTo(doc.scenes))
                .put("assets", names).put("subtitle", subtitle.styleJson(style))
                .put("music", list(tracks.map { it.uri to it.title })).put("sounds", list(pads.map { it.uri to it.title }))
                .put(
                    "settings",
                    JSONObject().put("orientation", s.orientation.name).put("dual", s.dualOutput).put("transition", s.transition.name).put("transitionMs", s.transitionMs)
                        .put("stinger", s.stingerUri).put("stingerPoint", s.stingerPointMs).put("safeArea", s.safeArea).put("fallback", s.fallbackSceneId),
                )
            put("project.json") { project.toString().byteInputStream() }
            val manifest = JSONObject().put("format", FORMAT).put("version", VERSION).put("name", displayName(uri))
                .put("created", System.currentTimeMillis()).put("scenes", JSONArray(doc.scenes.map { it.name }))
            put("manifest.json") { manifest.toString().byteInputStream() }
            step()
        }
        return missing
    }

    private fun list(items: List<Pair<String, String>>) = JSONArray().apply { items.forEach { (u, t) -> put(JSONObject().put("u", u).put("t", t)) } }

    private fun open(address: String): InputStream? =
        if (address.startsWith("/")) File(address).inputStream() else context.contentResolver.openInputStream(Uri.parse(address))

    private fun extension(address: String): String {
        val path = address.substringAfterLast('/').substringAfterLast('.', "")
        if ((address.startsWith("/") || address.startsWith("file:")) && path.length in 1..5) return path.lowercase()
        val type = runCatching { context.contentResolver.getType(Uri.parse(address)) }.getOrNull()
        return MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: when {
            type?.startsWith("video/") == true -> "mp4"
            type?.startsWith("audio/") == true -> "mp3"
            else -> "bin"
        }
    }

    // ---------------------------------------------------------------- Buka

    /** Salin file ke tempat sementara dan baca isinya; hasilnya [ProjectState.Ask]. */
    fun open(uri: Uri) = work(R.string.project_open_failed) {
        cleaning?.join()
        if (engine.state.value.let { it.isActive || it.recording }) throw ProjectException(R.string.project_busy)
        _state.value = ProjectState.Working(saving = false, done = 0, total = 0)
        val file = File(context.cacheDir, "open.opl")
        val info = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { i -> file.outputStream().use { i.copyTo(it, 256 * 1024) } } ?: throw IOException()
            runCatching {
                ZipFile(file).use { zip ->
                    val m = JSONObject(zip.text("manifest.json"))
                    require(m.optString("format") == FORMAT)
                    if (m.optInt("version", 1) > VERSION) throw ProjectException(R.string.project_too_new)
                    val scenes = m.optJSONArray("scenes")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
                    ProjectInfo(m.optString("name").ifBlank { displayName(uri) }, scenes)
                }
            }.getOrElse { e ->
                file.delete()
                throw if (e is ProjectException) e else ProjectException(R.string.project_not_opl)
            }
        }
        _state.value = ProjectState.Ask(file, info)
    }

    private fun ZipFile.text(name: String) = getInputStream(getEntry(name) ?: throw IOException(name)).use { it.readBytes().decodeToString() }

    /** @param replace true = ganti semua scene; false = tambahkan ke scene yang sudah ada. */
    fun apply(ask: ProjectState.Ask, replace: Boolean) = work(R.string.project_open_failed) {
        val added = ArrayList<File>()
        try {
            val loaded = withContext(Dispatchers.IO) { ZipFile(ask.file).use { read(it, added) } }
            put(loaded, replace)
        } catch (e: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { added.forEach { it.deleteRecursively() } }
            throw e
        } finally {
            ask.file.delete()
        }
    }

    private class Loaded(val scenes: List<Scene>, val active: String?, val music: List<MusicTrack>, val sounds: List<SoundPad>, val style: JSONObject?, val settings: JSONObject?, val stinger: String, val fallback: String)

    private fun read(zip: ZipFile, added: MutableList<File>): Loaded {
        val o = JSONObject(zip.text("project.json"))
        val names = o.optJSONObject("assets") ?: JSONObject()
        val total = zip.size()
        var done = 0
        fun step() {
            job?.let { if (!it.isActive) throw CancellationException() }
            _state.value = ProjectState.Working(saving = false, done = ++done, total = total)
        }
        fun copy(entry: ZipEntry, to: File) {
            to.parentFile?.mkdirs()
            zip.getInputStream(entry).use { i -> to.outputStream().use { i.copyTo(it, 256 * 1024) } }
            step()
        }

        // Alamat lama di project → file baru di HP ini.
        val files = HashMap<String, File>()
        names.keys().forEach { address ->
            val name = names.getString(address)
            val entry = zip.getEntry(name) ?: return@forEach
            val to = File(mediaDir, "${UUID.randomUUID()}.${name.substringAfterLast('.', "bin").filter { it.isLetterOrDigit() }.take(5)}")
            added += to
            copy(entry, to)
            files[address] = to
        }
        val deckIds = HashMap<String, String>()
        zip.entries().asSequence().filter { it.name.startsWith("decks/") && !it.isDirectory }.forEach { e ->
            val parts = e.name.split('/')
            if (parts.size != 3 || !DECK_FILE.matches(parts[2])) return@forEach
            val id = deckIds.getOrPut(parts[1]) { UUID.randomUUID().toString().take(8).also { added += File(decks.root, it) } }
            copy(e, File(File(decks.root, id), parts[2]))
        }
        // Nama file dibersihkan: isi ZIP tidak boleh menulis ke luar foldernya.
        fun plain(n: String) = n.substringAfter('/').takeIf { it.isNotBlank() && '/' !in it && '\\' !in it && ".." !in it }
        zip.entries().asSequence().filter { !it.isDirectory }.forEach { e ->
            val n = plain(e.name) ?: return@forEach
            when {
                e.name.startsWith("luts/") -> if (!luts.file(n).exists()) copy(e, luts.file(n))
                e.name.startsWith("fonts/") -> if (!fonts.file(n).exists()) copy(e, fonts.file(n))
            }
        }

        val sceneIds = HashMap<String, String>()
        val callIds = HashMap<String, String>()
        val listIds = HashMap<String, String>()
        fun fix(l: OverlayLayer): OverlayLayer = l.copy(
            id = UUID.randomUUID().toString(),
            imagePath = l.imagePath?.let { files[it]?.path ?: it },
            slides = l.slides.map { files[it]?.path ?: it },
            parts = l.parts.map(::fix),
            tracks = l.tracks.map { t -> files[t.uri]?.let { t.copy(uri = Uri.fromFile(it).toString()) } ?: t },
            mediaUri = if (l.type != LayerType.Video) l.mediaUri else when (l.videoSource) {
                SourceKind.Media -> l.mediaUri?.let { a -> files[a]?.let { Uri.fromFile(it).toString() } ?: a }
                SourceKind.Deck -> l.mediaUri?.let { deckIds[it] ?: it }
                // Tautan tamu baru: siapa pun yang menerima file ini tidak boleh mendapat tautan panggilan yang lama.
                SourceKind.Call -> l.mediaUri?.let { a -> callIds.getOrPut(a) { calls.newId() } }
                SourceKind.Playlist -> l.mediaUri?.let { a -> listIds.getOrPut(a) { UUID.randomUUID().toString().take(8) } }
                else -> l.mediaUri
            },
        )
        val scenes = overlay.scenesFrom(o.getJSONArray("scenes")).map { s ->
            s.copy(id = UUID.randomUUID().toString().also { sceneIds[s.id] = it }, layers = s.layers.map(::fix), verticalLayers = s.verticalLayers.map(::fix))
        }
        if (scenes.isEmpty()) throw IOException("kosong")
        fun items(key: String) = o.optJSONArray(key)?.let { a ->
            List(a.length()) { a.getJSONObject(it) }.mapNotNull { j -> files[j.optString("u")]?.let { Uri.fromFile(it).toString() to j.optString("t") } }
        }.orEmpty()
        val st = o.optJSONObject("settings")
        return Loaded(
            scenes, sceneIds[o.optString("active")], items("music").map { MusicTrack(it.first, it.second) }, items("sounds").map { SoundPad(it.first, it.second) },
            o.optJSONObject("subtitle"), st, st?.optString("stinger")?.let { files[it] }?.let { Uri.fromFile(it).toString() }.orEmpty(), sceneIds[st?.optString("fallback").orEmpty()].orEmpty(),
        )
    }

    /** Pengirim Wi-Fi diatur per HP; yang tidak dikenal di sini diganti pengirim baru yang siap diatur. */
    private fun withSenders(scenes: List<Scene>): List<Scene> {
        val own = HashMap<String?, String>()
        fun fix(l: OverlayLayer) = if (l.type != LayerType.Video || l.videoSource != SourceKind.Wifi || l.mediaUri?.let(network::config) != null) l
        else l.copy(mediaUri = own.getOrPut(l.mediaUri) { network.pick(own.values.toSet()) })
        return scenes.map { it.copy(layers = it.layers.map(::fix), verticalLayers = it.verticalLayers.map(::fix)) }
    }

    private suspend fun put(p: Loaded, replace: Boolean) {
        val scenes = withSenders(p.scenes)
        decks.reload()
        luts.refresh()
        fonts.refresh()
        if (!replace) {
            val room = OverlayDocument.MAX_SCENES - overlay.document.value.scenes.size
            if (room <= 0) throw ProjectException(R.string.project_no_room)
            overlay.update { it.copy(scenes = it.scenes + scenes.take(room), activeSceneId = it.activeSceneId ?: it.activeScene.id) }
            if (p.music.isNotEmpty()) music.setTracks(music.state.value.tracks + p.music)
            if (p.sounds.isNotEmpty()) sounds.setPads(sounds.state.value.pads + p.sounds)
            _state.value = if (scenes.size > room) ProjectState.Done(R.string.project_added_some, ok = true, count = room) else ProjectState.Done(R.string.project_opened, ok = true)
            return
        }
        // Bisa dibatalkan dengan Urungkan di Studio, seperti perubahan scene lainnya.
        overlay.update { OverlayDocument(scenes = scenes.take(OverlayDocument.MAX_SCENES), activeSceneId = p.active ?: scenes.first().id) }
        engine.showActiveScene()
        if (p.music.isNotEmpty()) music.setTracks(p.music)
        if (p.sounds.isNotEmpty()) sounds.setPads(p.sounds)
        p.style?.let { json -> subtitle.update { c -> c.copy(style = subtitle.styleOf(json)) } }
        p.settings?.let { j ->
            settings.update {
                it.copy(
                    orientation = enumOr(j.optString("orientation"), StreamOrientation.Landscape), dualOutput = j.optBoolean("dual"),
                    transition = enumOr(j.optString("transition"), TransitionType.Fade),
                    transitionMs = j.optInt("transitionMs", it.transitionMs).coerceIn(StreamSettings.TransitionRange), stingerPointMs = j.optInt("stingerPoint", it.stingerPointMs),
                    safeArea = j.optBoolean("safeArea"), fallbackSceneId = p.fallback, stingerUri = p.stinger.ifEmpty { it.stingerUri },
                )
            }
        }
        _state.value = ProjectState.Done(R.string.project_opened, ok = true)
    }

    // ---------------------------------------------------------------- Cadangan otomatis

    suspend fun backups(): List<SceneBackup> = withContext(Dispatchers.IO) { overlay.backups() }

    fun restore(b: SceneBackup) = work(R.string.backup_failed) {
        if (engine.state.value.let { it.isActive || it.recording }) throw ProjectException(R.string.project_busy)
        if (!withContext(Dispatchers.IO) { overlay.restore(b) }) throw ProjectException(R.string.backup_failed)
        engine.showActiveScene()
        _state.value = ProjectState.Done(R.string.backup_restored, ok = true)
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.substringBeforeLast('.').orEmpty()

    // ---------------------------------------------------------------- Bersih-bersih

    private var cleaning: Job? = null

    /**
     * Buang file milik project dan presentasi yang sudah tidak dipakai scene mana pun. Hanya saat aplikasi baru
     * dibuka: sesudah itu Urungkan masih bisa memunculkannya lagi.
     */
    fun cleanUp() {
        if (cleaning != null) return
        cleaning = scope.launch {
            val stinger = settings.settings.first().stingerUri
            // Yang dipakai cadangan otomatis juga disimpan, supaya cadangannya kembali utuh.
            val kept = overlay.document.value.scenes + withContext(Dispatchers.IO) { overlay.backedUpScenes() }
            withContext(Dispatchers.IO) {
                val layers = kept.flatMap { it.layers + it.verticalLayers }.flatMap { it.withParts }
                val used = (layers.flatMap { listOfNotNull(it.mediaUri, it.imagePath) + it.slides } + music.state.value.tracks.map { it.uri } +
                    sounds.state.value.pads.map { it.uri } + stinger).map { it.substringAfterLast('/') }.toSet()
                mediaDir.listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
                File(context.cacheDir, "open.opl").delete()
            }
            decks.keepOnly((overlay.document.value.scenes + kept).flatMap { it.layers }.filter { it.videoSource == SourceKind.Deck }.mapNotNull { it.mediaUri }.toSet())
        }
    }

    companion object {
        const val EXTENSION = "opl"
        private const val FORMAT = "OPhoneLive"
        private const val VERSION = 1
        private val DECK_FILE = Regex("deck\\.json|[st]\\d{1,3}\\.webp")
    }
}
