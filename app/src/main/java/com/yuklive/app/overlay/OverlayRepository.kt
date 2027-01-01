package com.yuklive.app.overlay

import kotlinx.coroutines.launch
import java.io.FileOutputStream
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.enumOr
import com.yuklive.app.stream.gl.Cutout
import com.yuklive.app.video.network.NetworkInputHub
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** Satu cadangan otomatis. [layers] = jumlah overlay di semua scene-nya. */
data class SceneBackup(val time: Long, val scenes: List<String>, val layers: Int, val file: File)

/** "1798813233000.json" → 1798813233000; nama lain = 0. */
internal fun String.timeOfCopy(): Long = if (endsWith(".json")) removeSuffix(".json").toLongOrNull() ?: 0L else 0L

private const val BACKUP_EVERY_MS = 2 * 60_000L
private const val BACKUPS = 12

/** Menyimpan scene & layer di filesDir/overlay.json, dengan cadangan berkala di filesDir/overlay_backup. Gambar disalin ke filesDir/overlay_images. */
@OptIn(FlowPreview::class)
@Singleton
class OverlayRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val file = File(context.filesDir, "overlay.json")
    private val imageDir = File(context.filesDir, "overlay_images").apply { mkdirs() }
    private val backupDir = File(context.filesDir, "overlay_backup").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _doc = MutableStateFlow(load())
    val document: StateFlow<OverlayDocument> = _doc.asStateFlow()

    init {
        _doc.drop(1).debounce(400).onEach {
            save(it)
            backUp(it)
        }.launchIn(scope)
        // Keadaan terakhir kali aplikasi dipakai, sebelum ada yang diubah lagi.
        if (file.exists()) scope.launch { backUp(_doc.value, now = true) }
    }

    private val history = EditHistory()
    private val _undoState = MutableStateFlow(false to false)
    /** (bisa undo, bisa redo). */
    val undoState: StateFlow<Pair<Boolean, Boolean>> = _undoState.asStateFlow()

    /** @param track false = tidak masuk riwayat Undo (ganti scene aktif, skor). */
    fun update(track: Boolean = true, transform: (OverlayDocument) -> OverlayDocument) {
        val before = _doc.value
        _doc.update(transform)
        if (track && _doc.value != before) synchronized(history) {
            history.record(before, SystemClock.elapsedRealtime())
            _undoState.value = history.canUndo to history.canRedo
        }
    }

    /** Siaran berganti bentuk dari [from] ke [to] (lebar : tinggi): kotak di semua scene ikut menyesuaikan. */
    fun reshape(from: Float, to: Float) {
        if (abs(from - to) < 0.01f) return
        update { doc -> doc.copy(scenes = doc.scenes.map { s -> s.copy(layers = s.layers.map { it.reshaped(from, to) }) }) }
    }

    /**
     * Sekali saja, untuk scene portrait buatan versi lama: input yang memenuhi frame dulu selalu tampil 16:9 di
     * tengah. Kotaknya dibuat sebentuk itu supaya tampilannya tidak berubah.
     */
    fun keepPortraitLook(portrait: Boolean) {
        val prefs = context.getSharedPreferences("overlay", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SHAPES, false)) return
        prefs.edit().putBoolean(KEY_SHAPES, true).apply()
        if (!portrait) return
        update(track = false) { doc ->
            doc.copy(scenes = doc.scenes.map { s -> s.copy(layers = s.layers.map { if (it.isUntouchedFull) it.fittedTo(9f / 16f) else it }) })
        }
    }

    fun undo() = step(history::undo)
    fun redo() = step(history::redo)

    private fun step(move: (OverlayDocument) -> OverlayDocument?) = synchronized(history) {
        move(_doc.value)?.let { _doc.value = it }
        _undoState.value = history.canUndo to history.canRedo
    }

    // ---------------------------------------------------------------- Cadangan otomatis

    /** Cadangan scene, terbaru dulu. */
    fun backups(): List<SceneBackup> = copies().mapNotNull { f ->
        read(f)?.let { SceneBackup(f.name.timeOfCopy(), it.scenes.map { s -> s.name }, it.scenes.sumOf { s -> s.layers.size }, f) }
    }

    /** Scene di semua cadangan; file yang masih dipakai di sini jangan dibuang. */
    fun backedUpScenes(): List<Scene> = copies().mapNotNull(::read).flatMap { it.scenes }

    /** Kembalikan isi [b]. Yang sekarang dicadangkan dulu, dan bisa dibatalkan dengan Urungkan. @return false = filenya tidak bisa dibaca. */
    fun restore(b: SceneBackup): Boolean {
        val doc = read(b.file) ?: return false
        backUp(_doc.value, now = true)
        update { doc }
        return true
    }

    private fun copies(): List<File> = backupDir.listFiles().orEmpty().filter { it.name.timeOfCopy() > 0 }.sortedByDescending { it.name.timeOfCopy() }

    /** Paling sering sekali tiap [BACKUP_EVERY_MS], dan hanya kalau isinya berubah. */
    private fun backUp(doc: OverlayDocument, now: Boolean = false) = synchronized(backupDir) {
        runCatching {
            val time = System.currentTimeMillis()
            val newest = copies().firstOrNull()
            if (!now && newest != null && time - newest.name.timeOfCopy() in 0 until BACKUP_EVERY_MS) return@runCatching
            if (doc.scenes.all { it.layers.isEmpty() }) return@runCatching
            val text = textOf(doc)
            if (newest != null && newest.readText() == text) return@runCatching
            write(File(backupDir, "$time.json"), text)
            copies().drop(BACKUPS).forEach { it.delete() }
        }
    }

    /** Untuk file project: scene ke dan dari JSON, alamat filenya apa adanya. */
    fun scenesTo(scenes: List<Scene>) = JSONArray().apply { scenes.forEach { put(sceneTo(it)) } }
    fun scenesFrom(arr: JSONArray): List<Scene> = (0 until arr.length()).map { sceneFrom(arr.getJSONObject(it)) }

    /** Editor sedang mengubah tata letak vertikal (9:16) — semua edit layer diarahkan ke sana. */
    @Volatile var editVertical = false

    fun updateSceneLayers(sceneId: String, transform: (List<OverlayLayer>) -> List<OverlayLayer>) = update { doc ->
        doc.copy(
            scenes = doc.scenes.map {
                when {
                    it.id != sceneId -> it
                    editVertical -> it.copy(verticalLayers = transform(it.verticalLayers).normalized())
                    else -> it.copy(layers = transform(it.layers).normalized())
                }
            },
        )
    }

    fun updateLayerIn(sceneId: String, id: String, transform: (OverlayLayer) -> OverlayLayer) =
        updateSceneLayers(sceneId) { layers -> layers.map { if (it.id == id) transform(it) else it } }

    fun moveScene(id: String, up: Boolean) = update { doc ->
        val i = doc.scenes.indexOfFirst { it.id == id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in doc.scenes.indices) doc
        else doc.copy(scenes = doc.scenes.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun setActiveScene(id: String) = update(track = false) { it.copy(activeSceneId = id) }

    /** @return id scene baru, atau null kalau sudah 8 scene. */
    fun addScene(name: String, source: SourceKind, copyFrom: Scene?, activate: Boolean = false): String? {
        if (_doc.value.scenes.size >= OverlayDocument.MAX_SCENES) return null
        val scene = Scene(
            name = name,
            source = source,
            layers = copyFrom?.layers?.map { it.copy(id = UUID.randomUUID().toString()) }.orEmpty(),
            verticalLayers = copyFrom?.verticalLayers?.map { it.copy(id = UUID.randomUUID().toString()) } ?: defaultVerticalLayers(),
        )
        update { doc ->
            doc.copy(
                scenes = doc.scenes + scene,
                activeSceneId = if (activate) scene.id else (doc.activeSceneId ?: doc.activeScene.id),
            )
        }
        return scene.id
    }

    fun deleteScene(id: String) = update { doc ->
        if (doc.scenes.size <= 1) return@update doc
        val rest = doc.scenes.filterNot { it.id == id }
        doc.copy(scenes = rest, activeSceneId = if (doc.activeSceneId == id) rest.first().id else doc.activeSceneId)
    }

    fun updateScene(id: String, transform: (Scene) -> Scene) = update { doc ->
        doc.copy(scenes = doc.scenes.map { if (it.id == id) transform(it) else it })
    }

    /** Salin gambar PNG dari pemilih file, diperkecil maks [maxSize] px. */
    fun importImage(uri: Uri, maxSize: Int = 1920): String? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / sample > maxSize) sample *= 2
        val bmp = context.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val target = File(imageDir, "img_${UUID.randomUUID()}.png")
        target.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        target.absolutePath
    }.getOrNull()

    // ---------------------------------------------------------------- JSON

    /** File utama yang rusak (mis. HP mati mendadak saat menyimpan) diganti cadangan terbaru yang masih bisa dibaca. */
    private fun load(): OverlayDocument = (if (file.exists()) read(file) else null) ?: copies().firstNotNullOfOrNull(::read) ?: OverlayDocument()

    private fun read(from: File): OverlayDocument? = runCatching {
        val root = JSONObject(from.readText())
        val scenes = root.getJSONArray("scenes").let { arr ->
            (0 until arr.length()).map { sceneFrom(arr.getJSONObject(it)) }
        }
        if (scenes.isEmpty()) null
        else OverlayDocument(scenes = scenes, activeSceneId = root.optString("active").ifBlank { null })
    }.getOrNull()

    private fun textOf(doc: OverlayDocument) = JSONObject()
        .put("active", doc.activeSceneId ?: "")
        .put("scenes", JSONArray().apply { doc.scenes.forEach { put(sceneTo(it)) } }).toString()

    /** Ditulis ke file lain dan dipastikan sampai ke penyimpanan sebelum menggantikan yang lama. */
    private fun write(to: File, text: String) {
        val tmp = File(to.parentFile, to.name + ".tmp")
        FileOutputStream(tmp).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        tmp.renameTo(to)
    }

    private fun save(doc: OverlayDocument) {
        runCatching { write(file, textOf(doc)) }
    }

    private fun sceneTo(s: Scene) = JSONObject()
        .put("id", s.id).put("name", s.name).put("source", s.source.name).put("v2", true).put("v3", true).put("v4", true)
        .put("vlayers", JSONArray().apply { s.verticalLayers.forEach { put(layerTo(it)) } })
        .put("media", s.mediaUri ?: "")
        .put("layers", JSONArray().apply { s.layers.forEach { put(layerTo(it)) } })

    private fun sceneFrom(o: JSONObject): Scene {
        val source = enumOr(o.optString("source"), SourceKind.Camera)
        val media = o.optString("media").ifBlank { null }
        var layers = o.optJSONArray("layers")?.let { arr -> (0 until arr.length()).map { layerFrom(arr.getJSONObject(it)) } }.orEmpty()
        // Format lama: video utama disimpan di scene → jadikan source video layar penuh di lapisan paling bawah.
        if (o.has("source") && !o.optBoolean("v2", false) && layers.none { it.type == LayerType.Video }) {
            layers = listOf(LayerDefaults.video(source, media, nameFor(source))) + layers
        }
        // Dulu setiap scene baru otomatis berisi color bar. Yang belum pernah diubah dibuang sekali saja.
        if (!o.optBoolean("v3", false)) layers = layers.filterNot(::isOldDefaultBar)
        // Dulu pengaturan NDI & Wi-Fi satu untuk semua, dan warna badge / tebal huruf chat tidak berpengaruh.
        val old = !o.optBoolean("v4", false)
        if (old) layers = layers.map(::upgrade)
        return Scene(
            id = o.getString("id"),
            name = o.optString("name", "Scene"),
            source = source,
            mediaUri = media,
            layers = layers.normalized(),
            verticalLayers = o.optJSONArray("vlayers")?.let { arr -> (0 until arr.length()).map { layerFrom(arr.getJSONObject(it)) } }
                ?.let { list -> if (old) list.map(::upgrade) else list }?.normalized() ?: defaultVerticalLayers(),
        )
    }

    /** Sesuaikan layer dari versi lama supaya tampilannya tetap sama. */
    private fun upgrade(l: OverlayLayer): OverlayLayer = when {
        l.type == LayerType.LiveBadge -> with(LayerDefaults) { l.badgeLook() }
        l.type == LayerType.Chat -> l.copy(fontWeight = 400)
        l.type != LayerType.Video -> l
        l.videoSource == SourceKind.Ndi && l.mediaUri == null -> oldNdi.let { p ->
            l.copy(mediaUri = p.getString("source", null)?.ifBlank { null }, ndiLow = p.getBoolean("low", false))
        }
        l.videoSource == SourceKind.Wifi && l.mediaUri == null ->
            l.copy(mediaUri = NetworkInputHub.FIRST)
        else -> l
    }

    private val oldNdi get() = context.getSharedPreferences("ndi_input", Context.MODE_PRIVATE)

    private fun nameFor(kind: SourceKind): String = context.getString(
        when (kind) {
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
        },
    )

    private fun isOldDefaultBar(l: OverlayLayer) =
        l.type == LayerType.Video && l.videoSource == SourceKind.ColorBar && l.w == 1f && l.h == 1f && l.x == 0.5f && l.y == 0.5f

    private fun layerTo(l: OverlayLayer) = JSONObject()
        .put("id", l.id).put("type", l.type.name).put("name", l.name)
        .put("x", l.x.toDouble()).put("y", l.y.toDouble()).put("scale", l.scale.toDouble())
        .put("rotation", l.rotation.toDouble()).put("opacity", l.opacity.toDouble())
        .put("visible", l.visible).put("locked", l.locked)
        .put("text", l.text).put("subText", l.subText).put("font", l.fontKey).put("weight", l.fontWeight)
        .put("textSize", l.textSize.toDouble()).put("textColor", l.textColor).put("strokeColor", l.strokeColor)
        .put("strokeWidth", l.strokeWidth.toDouble()).put("bgColor", l.bgColor).put("bgEnabled", l.bgEnabled)
        .put("image", l.imagePath ?: "").put("clockMode", l.clockMode.name).put("countdown", l.countdownSeconds)
        .put("timerStart", l.timerStartedAt).put("tickerSpeed", l.tickerSpeed.toDouble())
        .put("animIn", l.animIn.name).put("animOut", l.animOut.name)
        .put("tPaused", l.timerPaused).put("tAccum", l.timerAccumMs).put("tEnd", l.timerEndText)
        .put("vsrc", l.videoSource.name).put("vmedia", l.mediaUri ?: "")
        .put("w", l.w.toDouble()).put("h", l.h.toDouble())
        .put("vol", l.volume.toDouble()).put("muted", l.muted).put("loop", l.loop).put("resume", l.resume).put("ndiLow", l.ndiLow)
        .put("fb", l.brightness.toDouble()).put("fc", l.contrast.toDouble()).put("fs", l.saturation.toDouble())
        .put("mirror", l.mirror).put("key", l.chromaKey).put("keyColor", l.keyColor)
        .put("lut", l.lut).put("lutMix", l.lutMix.toDouble())
        .put("cut", l.cutout.name).put("follow", l.followFace)
        .put("keySim", l.keySimilarity.toDouble()).put("keySmooth", l.keySmooth.toDouble()).put("keyOut", l.keyOutside).put("mediaRatio", l.mediaRatio.toDouble())
        .put("cl", l.cropL.toDouble()).put("ct", l.cropT.toDouble()).put("cr", l.cropR.toDouble()).put("cb", l.cropB.toDouble())
        .put("bw", l.borderWidth.toDouble()).put("bc", l.borderColor).put("corner", l.corner.toDouble())
        .put("bars", l.barStyle).put("fill", l.fillColor)
        .put("slides", JSONArray(l.slides)).put("slideSec", l.slideSeconds)
        .put("tracks", JSONArray().apply { l.tracks.forEach { t -> put(JSONObject().put("i", t.id).put("u", t.uri).put("n", t.name).put("v", t.video)) } })
        .put("shuffle", l.shuffle).put("fillBox", l.fill)
        .put("scoreA", l.scoreA).put("scoreB", l.scoreB)
        .put("chat", l.chatVideo).put("chatLines", l.chatLines)
        .put("tiltX", l.tiltX.toDouble()).put("tiltY", l.tiltY.toDouble()).put("depth", l.depth.toDouble()).put("depthColor", l.depthColor)
        .put("motion", l.motion.name).put("shape", l.shape.name).put("fill2", l.fillColor2).put("fillDown", l.fillDown).put("align", l.align)
        .also { o -> if (l.parts.isNotEmpty()) o.put("parts", layersTo(l.parts)) }

    /** Untuk file grafis (.opg): hanya layernya. */
    fun layersTo(layers: List<OverlayLayer>): JSONArray = JSONArray().apply { layers.forEach { put(layerTo(it)) } }
    fun layersFrom(arr: JSONArray): List<OverlayLayer> = List(arr.length()) { layerFrom(arr.getJSONObject(it)) }

    /** Warna sebagai angka, atau "#RRGGBB" / "#AARRGGBB" dari file buatan aplikasi lain. */
    private fun JSONObject.color(key: String, or: Int): Int {
        val v = opt(key) as? String ?: return optInt(key, or)
        val hex = v.removePrefix("#").toLongOrNull(16) ?: return or
        return if (v.length <= 7) (hex or 0xFF000000).toInt() else hex.toInt()
    }

    private fun layerFrom(o: JSONObject): OverlayLayer {
        val d = OverlayLayer(type = LayerType.Text, name = "")
        return OverlayLayer(
            id = o.optString("id", d.id),
            type = enumOr(o.optString("type"), LayerType.Text),
            name = o.optString("name"),
            x = o.optDouble("x", 0.5).toFloat(),
            y = o.optDouble("y", 0.5).toFloat(),
            scale = o.optDouble("scale", 1.0).toFloat(),
            rotation = o.optDouble("rotation", 0.0).toFloat(),
            opacity = o.optDouble("opacity", 1.0).toFloat(),
            visible = o.optBoolean("visible", true),
            locked = o.optBoolean("locked", false),
            text = o.optString("text"),
            subText = o.optString("subText"),
            fontKey = o.optString("font", d.fontKey),
            fontWeight = o.optInt("weight", d.fontWeight),
            textSize = o.optDouble("textSize", d.textSize.toDouble()).toFloat(),
            textColor = o.color("textColor", d.textColor),
            strokeColor = o.color("strokeColor", d.strokeColor),
            strokeWidth = o.optDouble("strokeWidth", 0.0).toFloat(),
            bgColor = o.color("bgColor", d.bgColor),
            bgEnabled = o.optBoolean("bgEnabled", false),
            imagePath = o.optString("image").ifBlank { null },
            clockMode = enumOr(o.optString("clockMode"), ClockMode.Clock),
            countdownSeconds = o.optInt("countdown", 300),
            timerStartedAt = o.optLong("timerStart", System.currentTimeMillis()),
            tickerSpeed = o.optDouble("tickerSpeed", 0.12).toFloat(),
            animIn = enumOr(o.optString("animIn"), LayerAnim.Fade),
            animOut = enumOr(o.optString("animOut"), LayerAnim.Fade),
            timerPaused = o.optBoolean("tPaused", false),
            timerAccumMs = o.optLong("tAccum", 0L),
            timerEndText = o.optString("tEnd"),
            videoSource = enumOr(o.optString("vsrc"), SourceKind.Camera),
            mediaUri = o.optString("vmedia").ifBlank { null },
            w = o.optDouble("w", 1.0).toFloat(),
            h = o.optDouble("h", 1.0).toFloat(),
            volume = o.optDouble("vol", 1.0).toFloat().coerceIn(0f, 2f),
            muted = o.optBoolean("muted", false),
            loop = o.optBoolean("loop", true), resume = o.optBoolean("resume"),
            ndiLow = o.optBoolean("ndiLow", false),
            brightness = o.optDouble("fb", 0.0).toFloat(),
            contrast = o.optDouble("fc", 1.0).toFloat(),
            saturation = o.optDouble("fs", 1.0).toFloat(),
            mirror = o.optBoolean("mirror", false),
            chromaKey = o.optBoolean("key", false),
            keyColor = o.optInt("keyColor", 0xFF00FF00.toInt()),
            keySimilarity = o.optDouble("keySim", 0.35).toFloat(),
            keySmooth = o.optDouble("keySmooth", 0.08).toFloat(),
            keyOutside = o.optBoolean("keyOut", false), mediaRatio = o.optDouble("mediaRatio", 0.0).toFloat(),
            lut = o.optString("lut"),
            lutMix = o.optDouble("lutMix", 1.0).toFloat(),
            cutout = enumOr(o.optString("cut"), Cutout.Off),
            followFace = o.optBoolean("follow", false),
            cropL = o.optDouble("cl", 0.0).toFloat(),
            cropT = o.optDouble("ct", 0.0).toFloat(),
            cropR = o.optDouble("cr", 0.0).toFloat(),
            cropB = o.optDouble("cb", 0.0).toFloat(),
            borderWidth = o.optDouble("bw", 0.0).toFloat(),
            borderColor = o.color("bc", d.borderColor),
            corner = o.optDouble("corner", 0.0).toFloat(),
            barStyle = o.optInt("bars", 0),
            fillColor = o.color("fill", d.fillColor),
            slides = o.optJSONArray("slides")?.let { arr -> List(arr.length()) { arr.getString(it) } }.orEmpty(),
            slideSeconds = o.optInt("slideSec", 5).coerceIn(2, 60),
            tracks = o.optJSONArray("tracks")?.let { arr ->
                List(arr.length()) { arr.getJSONObject(it) }.map { t -> MediaTrack(t.optString("i").ifBlank { UUID.randomUUID().toString() }, t.optString("u"), t.optString("n"), t.optBoolean("v", true)) }
            }.orEmpty(),
            shuffle = o.optBoolean("shuffle", false),
            fill = o.optBoolean("fillBox", false),
            scoreA = o.optInt("scoreA", 0),
            scoreB = o.optInt("scoreB", 0),
            chatVideo = o.optString("chat"),
            chatLines = o.optInt("chatLines", 5).coerceIn(1, 10),
            tiltX = o.optDouble("tiltX", 0.0).toFloat(), tiltY = o.optDouble("tiltY", 0.0).toFloat(),
            depth = o.optDouble("depth", 0.0).toFloat().coerceIn(0f, 0.2f), depthColor = o.color("depthColor", d.depthColor),
            motion = enumOr(o.optString("motion"), LayerMotion.None), shape = enumOr(o.optString("shape"), ShapeKind.Box),
            fillColor2 = o.color("fill2", 0), fillDown = o.optBoolean("fillDown", false), align = o.optInt("align", 0).coerceIn(-1, 1),
            parts = o.optJSONArray("parts")?.let(::layersFrom).orEmpty(),
        )
    }
}

private const val KEY_SHAPES = "shapes"
