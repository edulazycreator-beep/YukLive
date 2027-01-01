package com.yuklive.app.feature.studio

import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import com.yuklive.app.R
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.core.settings.TransitionType
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.Watermark
import com.yuklive.app.overlay.isBox
import com.yuklive.app.overlay.isSound
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.stream.gl.SceneMix
import com.yuklive.app.stream.gl.ease
import com.yuklive.app.stream.ProgramView
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.VisibleEffect
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Ukuran terbesar dengan rasio [ratio] yang muat di (maxW, maxH). */
internal fun fit(maxW: Dp, maxH: Dp, ratio: Float): Pair<Dp, Dp> {
    val wByH = maxH * ratio
    return if (wByH <= maxW) wByH to maxH else maxW to (maxW / ratio)
}

/** Watermark paket Gratis untuk panggung Program; null = tidak ada. */
val LocalWatermark = compositionLocalOf<Watermark?> { null }

/** Watermark di tempat yang sama dengan di siaran. Disentuh = cara menghapusnya. */
@Composable
private fun WatermarkSpot(w: Dp, h: Dp) {
    val mark = LocalWatermark.current ?: return
    val license = LocalLicense.current
    val density = LocalDensity.current
    val at = with(density) { mark.place(w.toPx(), h.toPx()) }
    val hint = stringResource(R.string.watermark_remove)
    Canvas(
        Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }
            .size(with(density) { at.width().toDp() }, with(density) { at.height().toDp() })
            .clickable(onClickLabel = hint, role = Role.Button) { license.need(ProFeature.NoWatermark) {} }
            .semantics { contentDescription = hint },
    ) { drawIntoCanvas { mark.draw(it.nativeCanvas, RectF(0f, 0f, size.width, size.height)) } }
}

/** Aksi edit di panggung (kotak merah ala OBS). */
class StageEditor(
    val onSelect: (String?) -> Unit,
    /** Geser source (pecahan frame). */
    val onMove: (String, Float, Float) -> Unit,
    /** Tarik handle: id, sisi x (-1/0/1), sisi y (-1/0/1), dx, dy (pecahan frame), rasio frame. */
    val onHandle: (String, Int, Int, Float, Float, Float) -> Unit,
    val onDragEnd: () -> Unit,
    /** Garis bantu snap saat ini & tampilkan safe area. */
    val guides: () -> SceneEditorViewModel.Guides,
    val safeArea: () -> Boolean,
    /** Layer sedang digeser / diubah ukurannya → tampilkan angka penepat. */
    val measuring: () -> Boolean = { false },
    /** Ukuran video keluaran (piksel) untuk angka penepat. */
    val output: () -> Pair<Int, Int> = { 1920 to 1080 },
    /** Layer yang sedang digeser dengan posisi barunya (belum disimpan). */
    val live: () -> OverlayLayer? = { null },
    /** Kunci / buka kunci layer dari panggung. */
    val onToggleLock: (String) -> Unit = {},
) {
    /**
     * Untuk output Keduanya: dua panggung berbagi satu editor. Menyentuh salah satunya memilih tata letak itu
     * ([activate]) sebelum aksinya dijalankan; garis bantu hanya tampil di yang sedang [active].
     */
    fun panel(active: () -> Boolean, activate: () -> Unit, output: () -> Pair<Int, Int>) = StageEditor(
        onSelect = { activate(); onSelect(it) },
        onMove = { id, x, y -> activate(); onMove(id, x, y) },
        onHandle = { id, hx, hy, dx, dy, r -> activate(); onHandle(id, hx, hy, dx, dy, r) },
        onDragEnd = onDragEnd,
        guides = { if (active()) guides() else SceneEditorViewModel.Guides() },
        safeArea = safeArea, measuring = { active() && measuring() }, output = output, live = live,
        onToggleLock = { activate(); onToggleLock(it) },
    )
}

/** Scene seperti yang terlihat sekarang: layer yang sedang digeser sudah di posisi barunya. */
private fun StageEditor.shown(scene: Scene): Scene {
    val l = live() ?: return scene
    return if (scene.layers.none { it.id == l.id }) scene else scene.copy(layers = scene.layers.map { if (it.id == l.id) l else it })
}

/** Yang terjadi di jalur siaran dan harus terlihat juga di panggung: perpindahan scene dan label putar ulang. */
class ProgramFeed(val mix: () -> SceneMix?, val covered: () -> Boolean, val label: (android.graphics.Canvas, Float, Float) -> Unit)

/**
 * Panggung Studio. Mode biasa: hanya PROGRAM (hasil pipeline asli).
 * Studio Mode: PREVIEW (digambar di UI; video langsung kalau susunannya sama dengan Program)
 * + PROGRAM (video asli, overlay digambar di UI).
 */
@Composable
fun StudioStage(
    studioMode: Boolean,
    outputRatio: Float,
    programScene: Scene,
    previewScene: Scene,
    selectedKey: String?,
    croppingId: String?,
    renderer: OverlayRenderer,
    editor: StageEditor,
    liveStartedAt: Long?,
    isLive: Boolean,
    onAttach: (ProgramView) -> Unit,
    onDetach: (ProgramView) -> Unit,
    onAttachPvw: (Surface, Int, Int) -> Unit,
    onDetachPvw: (Surface) -> Unit,
    onFocus: (ProgramView, Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    transitionBar: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    feed: ProgramFeed? = null,
    /** Putar ulang sedang tayang: overlay sudah ada di dalam rekamannya. */
    hideOverlay: Boolean = false,
    /** Tombol di kotak "NO INPUT": null = scene kosong, id = kotak split itu. */
    onAddInput: ((String?) -> Unit)? = null,
    /** Meter suara keluar: di sela Preview dan Program, atau di tepi kanan kalau hanya ada Program. */
    meter: (@Composable (Boolean, Modifier) -> Unit)? = null,
    /** Output Keduanya: garis hijau menandai panggung yang sedang diedit. null = hanya ada satu panggung. */
    editing: Boolean? = null,
) {
    if (!studioMode) {
        BoxWithConstraints(modifier) {
            val room = maxWidth - if (meter != null) METER_GAP else 0.dp
            // Meternya menempel di gambar dan setinggi gambarnya, bukan setinggi tempatnya, juga selagi panel digeser.
            val (w, h) = fit(room, maxHeight, outputRatio)
            ProgramPanel(
                outputRatio, programScene, selectedKey, croppingId, renderer, editor, liveStartedAt,
                editable = true, drawOverlay = !hideOverlay, label = null, isLive = isLive,
                onAttach, onDetach, onFocus, onZoom, Modifier.width(room).fillMaxHeight(), onAddInput, feed, editing,
            )
            meter?.invoke(true, Modifier.align(Alignment.CenterStart).offset(x = (room + w) / 2 + METER_GAP - METER_SIZE).size(METER_SIZE, h))
        }
        return
    }
    Column(modifier) {
        PairLayout(
            outputRatio, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp),
            first = { m ->
                PreviewPanel(
                    outputRatio, previewScene,
                    selectedKey, croppingId, renderer, editor, liveStartedAt,
                    onAttachPvw, onDetachPvw, m, onAddInput = onAddInput,
                )
            },
            between = meter,
            second = { m ->
                ProgramPanel(
                    outputRatio, programScene, null, null, renderer, editor, liveStartedAt,
                    editable = false, drawOverlay = !hideOverlay,
                    label = stringResource(R.string.studio_program_short), isLive = isLive,
                    onAttach, onDetach, onFocus, onZoom, m, feed = feed,
                )
            },
        )
        transitionBar(Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
}

/**
 * Preview dan Program berdampingan atau bertumpuk, mana yang gambarnya lebih besar. [between] mengisi sela di
 * antaranya; parameternya true = selanya tegak.
 */
@Composable
private fun PairLayout(
    ratio: Float, modifier: Modifier, first: @Composable (Modifier) -> Unit, between: (@Composable (Boolean, Modifier) -> Unit)?, second: @Composable (Modifier) -> Unit,
) = BoxWithConstraints(modifier) {
    val gap = if (between != null) METER_GAP else 6.dp
    val beside = fit((maxWidth - gap) / 2, maxHeight, ratio).second
    val stacked = fit(maxWidth, (maxHeight - gap) / 2, ratio).second
    // Meternya selebar atau setinggi gambarnya.
    if (stacked > beside * 1.15f) Column(Modifier.fillMaxSize()) {
        first(Modifier.weight(1f).fillMaxWidth())
        Box(Modifier.height(gap).fillMaxWidth(), contentAlignment = Alignment.Center) { between?.invoke(false, Modifier.size(stacked * ratio, METER_SIZE)) }
        second(Modifier.weight(1f).fillMaxWidth())
    } else Row(Modifier.fillMaxSize()) {
        first(Modifier.weight(1f).fillMaxHeight())
        Box(Modifier.width(gap).fillMaxHeight(), contentAlignment = Alignment.Center) { between?.invoke(true, Modifier.size(METER_SIZE, beside)) }
        second(Modifier.weight(1f).fillMaxHeight())
    }
}

/**
 * Output Keduanya: panggung utama dan panggung 9:16 tampil bersama. Yang 9:16 setinggi tempatnya, sisanya
 * untuk panggung utama. Di layar tegak keduanya ditumpuk.
 */
@Composable
internal fun DualLayout(modifier: Modifier, main: @Composable (Modifier) -> Unit, portrait: @Composable (Modifier) -> Unit) = BoxWithConstraints(modifier) {
    val side = minOf(maxHeight * 9f / 16f, maxWidth * 0.4f)
    val top = minOf(maxWidth * 9f / 16f, maxHeight * 0.45f)
    if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        main(Modifier.weight(1f).fillMaxHeight())
        portrait(Modifier.width(side).fillMaxHeight())
    } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        main(Modifier.fillMaxWidth().height(top))
        portrait(Modifier.weight(1f).fillMaxWidth())
    }
}

/**
 * Menentukan kapan overlay satu panel perlu digambar lagi. Overlay yang diam tidak digambar ulang sama
 * sekali; yang bergerak terus (jam, teks berjalan) paling banyak 30 kali per detik, sama seperti di
 * siaran. Overlay yang sedang muncul, menghilang, atau digeser mengikuti kecepatan layar.
 */
internal class OverlayTicker(private val renderer: OverlayRenderer, private val feed: ProgramFeed?) {
    private val tick = mutableLongStateOf(0L)
    private var dueAt = 0L
    private var subtitle = -1L
    @Volatile private var smooth = false
    private val adding = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }

    private fun mix(now: Long) = feed?.mix?.invoke()?.takeIf { !it.done(now) }

    /** Baca di dalam gambar, supaya hanya gambarnya yang diulang, bukan seluruh susunan layar. */
    fun DrawScope.draw(scene: Scene?, liveStartedAt: Long?, slot: String?) {
        @Suppress("UNUSED_VARIABLE") val again = tick.longValue
        val now = SystemClock.elapsedRealtime()
        dueAt = Long.MAX_VALUE
        smooth = false
        if (scene != null) {
            subtitle = renderer.subtitleFrame().version
            val mix = mix(now)
            if (mix != null) {
                drawMix(mix, liveStartedAt, now)
                // Overlay scene baru sudah tampil lewat campurannya: sesudah itu tidak beranimasi masuk lagi.
                slot?.let(renderer::forget)
                smooth = true
            } else {
                drawSceneOverlay(scene, renderer, liveStartedAt, now, videoPlaceholders = false, slot = slot)
                val wait = renderer.nextDelayMs
                if (wait != Long.MAX_VALUE) dueAt = now + wait
                smooth = renderer.transitioning
            }
        }
        feed?.let { f -> drawIntoCanvas { f.label(it.nativeCanvas, size.width, size.height) } }
    }

    /** Overlay dua scene selama transisi, sama seperti yang dikerjakan jalur siaran. */
    private fun DrawScope.drawMix(mix: SceneMix, liveStartedAt: Long?, now: Long) = drawIntoCanvas { c ->
        val canvas = c.nativeCanvas
        val t = mix.at(now)
        fun one(s: Scene) = drawSceneOverlay(s, renderer, liveStartedAt, now, videoPlaceholders = false, slot = null)
        when {
            t <= 0f -> one(mix.from)
            t >= 1f -> one(mix.to)
            mix.style == TransitionType.Slide -> {
                val x = size.width * ease(t)
                canvas.withTranslation(-x) { one(mix.from) }
                canvas.withTranslation(size.width - x) { one(mix.to) }
            }
            mix.style == TransitionType.Wipe -> {
                val y = size.height * ease(t)
                canvas.withClip(0f, y, size.width, size.height) { one(mix.from) }
                canvas.withClip(0f, 0f, size.width, y) { one(mix.to) }
            }
            else -> {
                // Dijumlahkan, bukan ditumpuk: overlay yang ada di kedua scene tidak ikut meredup.
                canvas.saveLayer(null, null)
                canvas.saveLayerAlpha(null, ((1f - t) * 255).toInt())
                one(mix.from)
                canvas.restore()
                adding.alpha = (t * 255).toInt()
                canvas.saveLayer(null, adding)
                one(mix.to)
                canvas.restore()
                canvas.restore()
            }
        }
    }

    suspend fun run(intervalMs: Long) {
        while (true) {
            if (smooth) {
                withFrameNanos { tick.longValue = SystemClock.elapsedRealtime() }
                continue
            }
            delay(intervalMs)
            val now = SystemClock.elapsedRealtime()
            if (now >= dueAt || renderer.subtitleFrame().version != subtitle || mix(now) != null || feed?.covered?.invoke() == true) tick.longValue = now
        }
    }
}

@Composable
internal fun rememberOverlayTicker(renderer: OverlayRenderer, intervalMs: Long = 33L, feed: ProgramFeed? = null): OverlayTicker {
    val ticker = remember(renderer, feed) { OverlayTicker(renderer, feed) }
    VisibleEffect(ticker, intervalMs) { ticker.run(intervalMs) }
    return ticker
}

/** Overlay scene (termasuk subtitle), digambar di UI (Studio Mode). */
internal fun DrawScope.drawSceneOverlay(
    scene: Scene,
    renderer: OverlayRenderer,
    liveStartedAt: Long?,
    now: Long,
    videoPlaceholders: Boolean,
    /** Nama panel untuk status animasi overlay; null = tanpa animasi. */
    slot: String?,
) {
    drawIntoCanvas { c ->
        renderer.drawVideoPlaceholders = videoPlaceholders
        renderer.draw(c.nativeCanvas, size.width, size.height, scene.layers, liveStartedAt, now, slot)
        renderer.drawVideoPlaceholders = true
    }
}

private val HANDLES = listOf(-1 to -1, 0 to -1, 1 to -1, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0)

private fun handlePoint(r: RectF, hx: Int, hy: Int) = Offset(
    when (hx) { -1 -> r.left; 1 -> r.right; else -> r.centerX() },
    when (hy) { -1 -> r.top; 1 -> r.bottom; else -> r.centerY() },
)

/** Kotak seleksi merah dengan titik sudut & sisi (kuning saat mode crop). */
private fun DrawScope.drawSelection(
    scene: Scene,
    selected: String?,
    croppingId: String?,
    renderer: OverlayRenderer,
    editor: StageEditor,
) {
    val l = scene.layers.firstOrNull { it.id == selected } ?: return
    if (l.type.isSound) return
    val r = renderer.bounds(l, size.width, size.height)
    val crop = croppingId == l.id
    val color = when {
        l.locked -> Color(0xFFBDBDBD)
        crop -> YukColors.Warning
        else -> YukColors.Live
    }
    drawRect(color, Offset(r.left, r.top), Size(r.width(), r.height()), style = Stroke(width = 2.dp.toPx()))
    if (l.locked) return
    val hs = 9.dp.toPx()
    HANDLES.forEach { (hx, hy) ->
        val p = handlePoint(r, hx, hy)
        if (crop) {
            // Mode crop: garis tebal di tepi.
            val horizontal = hy != 0 && hx == 0
            val sz = if (horizontal) Size(hs * 2.4f, hs * 0.6f) else if (hx != 0 && hy == 0) Size(hs * 0.6f, hs * 2.4f) else Size(hs, hs)
            drawRect(color, Offset(p.x - sz.width / 2, p.y - sz.height / 2), sz)
        } else {
            drawRect(Color.White, Offset(p.x - hs / 2, p.y - hs / 2), Size(hs, hs))
            drawRect(color, Offset(p.x - hs / 2, p.y - hs / 2), Size(hs, hs), style = Stroke(width = 1.5.dp.toPx()))
        }
    }
    if (editor.measuring()) drawMeasure(r, editor.output())
}

/** Source teratas di titik (x, y): overlay, lalu video. */
private fun hitTest(
    scene: Scene, x: Float, y: Float, w: Float, h: Float,
    renderer: OverlayRenderer,
): String? {
    return scene.layers.asReversed().firstOrNull { l ->
        // Subtitle hanya bisa ditap saat ada teksnya; kalau tidak, area kosongnya menutupi source lain.
        l.visible && !l.type.isSound && (l.type != LayerType.Subtitle || renderer.subtitleFrame().visible) &&
            renderer.bounds(l, w, h).contains(x, y)
    }?.id
}

private sealed interface DragMode {
    data class Move(val id: String) : DragMode
    data class Handle(val id: String, val hx: Int, val hy: Int) : DragMode
}

/**
 * Gestur panggung ala OBS:
 * - tap = pilih source (tap lagi source kamera yang terpilih = fokus), tap kosong = batal pilih
 * - tarik titik merah = ubah ukuran / crop, tarik di dalam kotak = geser
 * - cubit dua jari tanpa pilihan = zoom kamera
 */
private fun Modifier.stageGestures(
    editable: Boolean,
    scene: () -> Scene,
    selected: () -> String?,
    renderer: OverlayRenderer,
    editor: StageEditor,
    onTap: (Offset, String?) -> Unit,
    onZoom: (Float) -> Unit,
): Modifier = pointerInput(editable, editor) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        val sc = scene()
        val sel = selected()
        val touch = 28.dp.toPx()
        var mode: DragMode? = null
        if (editable && w > 0f) {
            sc.layers.firstOrNull { it.id == sel && !it.locked && !it.type.isSound }?.let { l ->
                val r = renderer.bounds(l, w, h)
                val handle = HANDLES.minByOrNull { (hx, hy) -> (handlePoint(r, hx, hy) - down.position).getDistance() }
                // Di kotak kecil semua titik berdekatan: bagian dalamnya tetap untuk menggeser, bukan mengubah ukuran.
                val reach = if (r.contains(down.position.x, down.position.y)) minOf(touch, minOf(r.width(), r.height()) * 0.28f) else touch
                if (handle != null && (handlePoint(r, handle.first, handle.second) - down.position).getDistance() < reach) {
                    mode = DragMode.Handle(l.id, handle.first, handle.second)
                } else if (r.contains(down.position.x, down.position.y)) {
                    mode = DragMode.Move(l.id)
                }
            }
        }
        var moved = false
        var multi = false
        var total = Offset.Zero
        while (true) {
            val ev = awaitPointerEvent()
            val pressed = ev.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2) {
                multi = true
                val z = ev.calculateZoom()
                if (z != 1f && selected() == null) onZoom(z)
                ev.changes.forEach { it.consume() }
                continue
            }
            val ch = pressed.first()
            val d = ch.position - ch.previousPosition
            total += d
            if (!moved && total.getDistance() > viewConfiguration.touchSlop) {
                moved = true
                if (mode == null && editable && w > 0f) {
                    // Mulai geser source lain langsung tanpa tap dulu.
                    val layer = hitTest(sc, down.position.x, down.position.y, w, h, renderer)?.let { hit -> sc.layers.firstOrNull { it.id == hit } }
                    // Input selayar penuh harus dipilih dulu: menyentuh panggung tidak boleh menggesernya.
                    val whole = layer != null && layer.isBox && layer.w >= 0.98f && layer.h >= 0.98f
                    if (layer != null && !layer.locked && !whole) {
                        editor.onSelect(layer.id)
                        mode = DragMode.Move(layer.id)
                    }
                }
                // Yang sudah tergeser sebelum melewati batas sentuh ikut dihitung.
                if (mode != null) applyDrag(mode!!, total, w, h, editor)
                ch.consume()
                continue
            }
            if (moved && mode != null && (abs(d.x) > 0f || abs(d.y) > 0f)) {
                applyDrag(mode!!, d, w, h, editor)
                ch.consume()
            }
        }
        if (moved) editor.onDragEnd()
        if (!moved && !multi) {
            val hit = if (editable && w > 0f) hitTest(sc, down.position.x, down.position.y, w, h, renderer) else null
            onTap(down.position, hit)
        }
    }
}

private fun applyDrag(mode: DragMode, d: Offset, w: Float, h: Float, editor: StageEditor) {
    when (mode) {
        is DragMode.Move -> editor.onMove(mode.id, d.x / w, d.y / h)
        is DragMode.Handle -> editor.onHandle(mode.id, mode.hx, mode.hy, d.x / w, d.y / h, w / h)
    }
}

/** Video asli (SurfaceView) + lapisan edit. */
@Composable
internal fun ProgramPanel(
    ratio: Float,
    scene: Scene,
    selectedKey: String?,
    croppingId: String?,
    renderer: OverlayRenderer,
    editor: StageEditor,
    liveStartedAt: Long?,
    editable: Boolean,
    drawOverlay: Boolean,
    label: String?,
    isLive: Boolean,
    onAttach: (ProgramView) -> Unit,
    onDetach: (ProgramView) -> Unit,
    onFocus: (ProgramView, Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    modifier: Modifier,
    onAddInput: ((String?) -> Unit)? = null,
    feed: ProgramFeed? = null,
    editing: Boolean? = null,
    /** Digambar di dalam jendela aplikasi, untuk Multiview (lihat [ProgramView]). */
    inWindow: Boolean = false,
) {
    val currentScene by rememberUpdatedState(scene)
    val selected by rememberUpdatedState(selectedKey)
    val focus by rememberUpdatedState(onFocus)
    val zoom by rememberUpdatedState(onZoom)
    val waiting by rememberUpdatedState(editing == false)
    val detach by rememberUpdatedState(onDetach)
    var surface by remember { mutableStateOf<ProgramView?>(null) }
    val ticker = rememberOverlayTicker(renderer, feed = feed)

    BoxWithConstraints(modifier.background(YukColors.Black), contentAlignment = Alignment.Center) {
        val (w, h) = fit(maxWidth, maxHeight, ratio)
        EmptyArea(editor)
        Box(
            Modifier
                .size(w, h)
                .clipToBounds()
                .then(
                    when {
                        label != null -> Modifier.border(2.dp, if (isLive) YukColors.Live else YukColors.BorderStrong)
                        editing != null -> Modifier.editFrame(editing)
                        else -> Modifier
                    },
                ),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    (if (inWindow) TextureView(ctx) else SurfaceView(ctx)).also { v ->
                        ProgramView(v).let {
                            surface = it
                            onAttach(it)
                        }
                    }
                },
                onRelease = { surface?.let(detach) },
            )
            Canvas(
                Modifier
                    .fillMaxSize()
                    .stageGestures(
                        editable = editable,
                        scene = { currentScene },
                        selected = { selected },
                        renderer = renderer,
                        editor = editor,
                        onTap = { pos, hit ->
                            val layer = currentScene.layers.firstOrNull { it.id == hit }
                            val camera = layer?.type == LayerType.Video && layer.videoSource == SourceKind.Camera
                            // Menekan gambar kamera juga mengatur fokusnya: kamera layar penuh di setiap ketukan,
                            // kamera di kotak kecil setelah dipilih.
                            if ((hit == null && selected == null) || (camera && (hit == selected || layer!!.fillsFrame))) surface?.let { focus(it, pos.x, pos.y) }
                            val next = afterTap(currentScene, hit, selected)
                            if (next != selected || waiting) editor.onSelect(next)
                        },
                        onZoom = { zoom(it) },
                    ),
            ) {
                val now = if (editable) editor.shown(scene) else scene
                drawNoInput(now, renderer, withButton = onAddInput != null)
                with(ticker) { draw(if (drawOverlay) now else null, liveStartedAt, slot = "program") }
                if (editor.safeArea()) drawSafeArea()
                if (editable) {
                    drawSelection(now, selectedKey, croppingId, renderer, editor)
                    drawGuides(editor)
                }
            }
            WatermarkSpot(w, h)
            if (onAddInput != null) AddInputButtons(scene, w, h, onAddInput)
            if (editable) StageLock(scene, selectedKey, renderer, editor, w, h)
            if (label != null) PanelLabel(label, live = isLive, modifier = Modifier.align(Alignment.TopStart))
        }
    }
}

/**
 * PREVIEW Studio Mode dan panggung 9:16: video langsung disusun sendiri oleh pipeline menurut tata letaknya.
 * @param editing diisi untuk panggung 9:16; null = panel PREVIEW dengan nama scene-nya.
 */
@Composable
internal fun PreviewPanel(
    ratio: Float,
    scene: Scene,
    selectedKey: String?,
    croppingId: String?,
    renderer: OverlayRenderer,
    editor: StageEditor,
    liveStartedAt: Long?,
    onAttachPvw: (Surface, Int, Int) -> Unit,
    onDetachPvw: (Surface) -> Unit,
    modifier: Modifier,
    editable: Boolean = true,
    onAddInput: ((String?) -> Unit)? = null,
    editing: Boolean? = null,
    inWindow: Boolean = false,
) {
    val ticker = rememberOverlayTicker(renderer)
    val currentScene by rememberUpdatedState(scene)
    val selected by rememberUpdatedState(selectedKey)
    val attach by rememberUpdatedState(onAttachPvw)
    val detach by rememberUpdatedState(onDetachPvw)

    BoxWithConstraints(modifier.background(YukColors.Black), contentAlignment = Alignment.Center) {
        val (w, h) = fit(maxWidth, maxHeight, ratio)
        EmptyArea(editor)
        Box(
            Modifier
                .size(w, h)
                .clipToBounds()
                .background(Color.Black)
                .then(if (editing != null) Modifier.editFrame(editing) else Modifier.border(2.dp, YukColors.Success)),
        ) {
            if (inWindow) WindowSurface(attach, detach, Modifier.fillMaxSize()) else AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceView(ctx).also { v ->
                        v.holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {}
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                attach(holder.surface, width, height)
                            }
                            override fun surfaceDestroyed(holder: SurfaceHolder) = detach(holder.surface)
                        })
                    }
                },
                onRelease = { v -> detach(v.holder.surface) },
            )
            Canvas(
                Modifier
                    .fillMaxSize()
                    .stageGestures(
                        editable = editable,
                        scene = { currentScene },
                        selected = { selected },
                        renderer = renderer,
                        editor = editor,
                        onTap = { _, hit -> editor.onSelect(afterTap(currentScene, hit, selected)) },
                        onZoom = {},
                    ),
            ) {
                val now = if (editable) editor.shown(scene) else scene
                drawNoInput(now, renderer, withButton = onAddInput != null)
                with(ticker) { draw(now, liveStartedAt, slot = if (editing != null) "portrait" else "preview") }
                if (editor.safeArea()) drawSafeArea()
                if (editable) {
                    drawSelection(now, selectedKey, croppingId, renderer, editor)
                    drawGuides(editor)
                }
            }
            if (onAddInput != null) AddInputButtons(scene, w, h, onAddInput)
            if (editable) StageLock(scene, selectedKey, renderer, editor, w, h)
            if (editing == null) PanelLabel(stringResource(R.string.studio_preview_label, scene.name), live = false, modifier = Modifier.align(Alignment.TopStart))
        }
    }
}

@Composable
private fun PanelLabel(text: String, live: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(6.dp)
            .background(if (live) YukColors.Live else YukColors.Overlay)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text.uppercase(),
            style = YukType.LabelSmall,
            color = if (live) YukColors.OnLive else YukColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Gembok kecil di sudut overlay terpilih: sekali tekan, overlay-nya tidak bisa digeser atau diubah.
 * Posisinya mengikuti geseran jari.
 */
@Composable
private fun StageLock(scene: Scene, selectedKey: String?, renderer: OverlayRenderer, editor: StageEditor, w: Dp, h: Dp) {
    val layer = scene.layers.firstOrNull { it.id == selectedKey && !it.type.isSound && it.visible } ?: return
    // Selama digeser tempat ini dipakai angka jarak.
    if (editor.measuring()) return
    val size = 30.dp
    Box(
        Modifier
            .offset {
                val fw = w.toPx()
                val fh = h.toPx()
                val r = renderer.bounds(editor.shown(scene).layers.firstOrNull { it.id == layer.id } ?: layer, fw, fh)
                val s = size.toPx()
                val gap = 6.dp.toPx()
                // Di luar kotak kalau ada tempat; kalau tidak, di dalam sudut kanan atasnya.
                val y = if (r.top - s - gap >= 0f) r.top - s - gap else r.top + gap * 2
                val x = if (r.top - s - gap >= 0f) r.right - s else r.right - s - gap * 2
                IntOffset(x.coerceIn(gap, (fw - s - gap).coerceAtLeast(gap)).roundToInt(), y.coerceIn(gap, (fh - s - gap).coerceAtLeast(gap)).roundToInt())
            }
            .size(size)
            .clip(PillShape)
            .background(if (layer.locked) YukColors.Accent else Color.Black.copy(alpha = 0.6f))
            .clickable(role = Role.Button) { editor.onToggleLock(layer.id) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (layer.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
            stringResource(if (layer.locked) R.string.dock_unlock else R.string.dock_toggle_lock),
            tint = if (layer.locked) YukColors.OnAccent else Color.White, modifier = Modifier.size(16.dp),
        )
    }
}

/** Garis snap (biru muda). */
private fun DrawScope.drawGuides(editor: StageEditor) {
    val g = editor.guides()
    val c = Color(0xFF4FC3F7)
    g.xs.forEach { x -> drawLine(c, Offset(x * size.width, 0f), Offset(x * size.width, size.height), strokeWidth = 1.dp.toPx()) }
    g.ys.forEach { y -> drawLine(c, Offset(0f, y * size.height), Offset(size.width, y * size.height), strokeWidth = 1.dp.toPx()) }
}

/** Area aman 90% dan 80%. Tipis dan tembus pandang supaya tidak mengganggu; bayangan hitamnya untuk gambar yang terang. */
private fun DrawScope.drawSafeArea() {
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    val under = Color.Black.copy(alpha = 0.18f)
    val line = Color.White.copy(alpha = 0.45f)
    fun frame(m: Float, color: Color, width: Float, effect: PathEffect?) = drawRect(
        color, Offset(size.width * m, size.height * m), Size(size.width * (1 - 2 * m), size.height * (1 - 2 * m)), style = Stroke(width, pathEffect = effect),
    )
    listOf(0.05f, 0.1f).forEach { m ->
        frame(m, under, 2.dp.toPx(), null)
        frame(m, line, 1.dp.toPx(), dash)
    }
    // Titik tengah.
    val arm = 6.dp.toPx()
    listOf(under to 2.dp.toPx(), line to 1.dp.toPx()).forEach { (c, w) ->
        drawLine(c, center - Offset(arm, 0f), center + Offset(arm, 0f), w)
        drawLine(c, center - Offset(0f, arm), center + Offset(0f, arm), w)
    }
}

/** Bagian di luar gambar: menekannya melepas pilihan layer. */
@Composable
private fun BoxScope.EmptyArea(editor: StageEditor) {
    val now by rememberUpdatedState(editor)
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { now.onSelect(null) } })
}

/** Input selayar penuh dianggap latar, bukan benda di atas panggung. */
private val OverlayLayer.fillsFrame: Boolean get() = isBox && w >= 0.98f && h >= 0.98f

/** Layer yang terpilih setelah panggung ditekan. Selama ada yang terpilih, menekan ruang kosong atau latar melepasnya. */
private fun afterTap(scene: Scene, hit: String?, selected: String?): String? {
    val layer = scene.layers.firstOrNull { it.id == hit } ?: return null
    return if (selected != null && layer.fillsFrame) null else layer.id
}

@Composable
private fun Modifier.editFrame(editing: Boolean) = border(if (editing) 2.dp else 1.dp, if (editing) YukColors.Accent else YukColors.BorderStrong)

/** Tebal meter dan sela tempatnya. */
internal val METER_SIZE = 7.dp
internal val METER_GAP = 13.dp
