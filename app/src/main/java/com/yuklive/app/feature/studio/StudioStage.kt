package com.yuklive.app.feature.studio

import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlin.math.abs

/** Ukuran terbesar dengan rasio [ratio] yang muat di (maxW, maxH). */
internal fun fit(maxW: Dp, maxH: Dp, ratio: Float): Pair<Dp, Dp> {
    val wByH = maxH * ratio
    return if (wByH <= maxW) wByH to maxH else maxW to (maxW / ratio)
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
)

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
    onAttach: (SurfaceView) -> Unit,
    onDetach: (SurfaceView) -> Unit,
    onAttachPvw: (android.view.Surface, Int, Int) -> Unit,
    onDetachPvw: (android.view.Surface) -> Unit,
    onFocus: (SurfaceView, Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onTransition: () -> Unit,
    transitionLabel: String,
    modifier: Modifier = Modifier,
    /** Preview pipeline tanpa overlay (mode "Keduanya") → overlay digambar di UI. */
    cleanPreview: Boolean = false,
    /** Putar ulang sedang tayang: overlay sudah ada di dalam rekamannya. */
    hideOverlay: Boolean = false,
    /** Tombol di kotak "NO INPUT": null = scene kosong, id = kotak split itu. */
    onAddInput: ((String?) -> Unit)? = null,
) {
    if (!studioMode) {
        ProgramPanel(
            outputRatio, programScene, selectedKey, croppingId, renderer, editor, liveStartedAt,
            editable = true, drawOverlay = cleanPreview && !hideOverlay, label = null, isLive = isLive,
            onAttach, onDetach, onFocus, onZoom, modifier, onAddInput,
        )
        return
    }
    Column(modifier) {
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewPanel(
                outputRatio, previewScene,
                selectedKey, croppingId, renderer, editor, liveStartedAt,
                onAttachPvw, onDetachPvw, Modifier.weight(1f).fillMaxHeight(), onAddInput = onAddInput,
            )
            ProgramPanel(
                outputRatio, programScene, null, null, renderer, editor, liveStartedAt,
                editable = false, drawOverlay = !hideOverlay,
                label = stringResource(R.string.studio_program_short), isLive = isLive,
                onAttach, onDetach, onFocus, onZoom,
                Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            PillButton(transitionLabel, onClick = onTransition, height = 36.dp)
        }
    }
}


/**
 * Menentukan kapan overlay satu panel perlu digambar lagi. Overlay yang diam tidak digambar ulang sama
 * sekali; yang bergerak paling banyak 30 kali per detik, sama seperti di siaran.
 */
internal class OverlayTicker(private val renderer: OverlayRenderer) {
    private val tick = mutableLongStateOf(0L)
    private var dueAt = 0L
    private var subtitle = -1L

    /** Baca di dalam gambar, supaya hanya gambarnya yang diulang, bukan seluruh susunan layar. */
    fun DrawScope.draw(scene: Scene, liveStartedAt: Long?, slot: String?) {
        @Suppress("UNUSED_VARIABLE") val again = tick.longValue
        val now = SystemClock.elapsedRealtime()
        subtitle = renderer.subtitleFrame().version
        drawSceneOverlay(scene, renderer, liveStartedAt, now, videoPlaceholders = false, slot = slot)
        val wait = renderer.nextDelayMs
        dueAt = if (wait == Long.MAX_VALUE) Long.MAX_VALUE else now + wait
    }

    suspend fun run(intervalMs: Long) {
        while (true) {
            kotlinx.coroutines.delay(intervalMs)
            val now = SystemClock.elapsedRealtime()
            if (now >= dueAt || renderer.subtitleFrame().version != subtitle) tick.longValue = now
        }
    }
}

@Composable
internal fun rememberOverlayTicker(renderer: OverlayRenderer, enabled: Boolean = true, intervalMs: Long = 33L): OverlayTicker {
    val ticker = remember(renderer) { OverlayTicker(renderer) }
    LaunchedEffect(ticker, enabled, intervalMs) { if (enabled) ticker.run(intervalMs) }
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

private fun handlePoint(r: android.graphics.RectF, hx: Int, hy: Int) = Offset(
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
    if (l.type == LayerType.Music) return
    val r = renderer.bounds(l, size.width, size.height)
    val crop = croppingId == l.id
    val color = when {
        l.locked -> YukColors.TextSecondary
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
        l.visible && l.type != LayerType.Music && (l.type != LayerType.Subtitle || renderer.subtitleFrame().visible) &&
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
): Modifier = pointerInput(editable) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        val sc = scene()
        val sel = selected()
        val touch = 28.dp.toPx()
        var mode: DragMode? = null
        if (editable && w > 0f) {
            sc.layers.firstOrNull { it.id == sel && !it.locked && it.type != LayerType.Music }?.let { l ->
                val r = renderer.bounds(l, w, h)
                val handle = HANDLES.minByOrNull { (hx, hy) -> (handlePoint(r, hx, hy) - down.position).getDistance() }
                if (handle != null && (handlePoint(r, handle.first, handle.second) - down.position).getDistance() < touch) {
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
                    val hit = hitTest(sc, down.position.x, down.position.y, w, h, renderer)
                    if (hit != null) {
                        editor.onSelect(hit)
                        val layer = sc.layers.firstOrNull { it.id == hit }
                        mode = when {
                            layer != null && !layer.locked -> DragMode.Move(hit)
                            else -> null
                        }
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
    onAttach: (SurfaceView) -> Unit,
    onDetach: (SurfaceView) -> Unit,
    onFocus: (SurfaceView, Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    modifier: Modifier,
    onAddInput: ((String?) -> Unit)? = null,
) {
    val currentScene by rememberUpdatedState(scene)
    val selected by rememberUpdatedState(selectedKey)
    val focus by rememberUpdatedState(onFocus)
    val zoom by rememberUpdatedState(onZoom)
    val detach by rememberUpdatedState(onDetach)
    var surface by remember { mutableStateOf<SurfaceView?>(null) }
    val ticker = rememberOverlayTicker(renderer, enabled = drawOverlay)

    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val (w, h) = fit(maxWidth, maxHeight, ratio)
        Box(
            Modifier
                .size(w, h)
                .clipToBounds()
                .then(
                    if (label != null) Modifier.border(2.dp, if (isLive) YukColors.Live else YukColors.BorderStrong)
                    else Modifier,
                ),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> SurfaceView(ctx).also { surface = it; onAttach(it) } },
                onRelease = { detach(it) },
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
                            when {
                                // Tap lagi kamera yang sudah dipilih = fokus di titik itu.
                                hit != null && hit == selected && layer?.type == LayerType.Video &&
                                    layer.videoSource == SourceKind.Camera -> surface?.let { focus(it, pos.x, pos.y) }
                                hit != null -> editor.onSelect(hit)
                                selected != null -> editor.onSelect(null)
                                else -> surface?.let { focus(it, pos.x, pos.y) }
                            }
                        },
                        onZoom = { zoom(it) },
                    ),
            ) {
                drawNoInput(scene, renderer, withButton = onAddInput != null)
                if (drawOverlay) with(ticker) { draw(scene, liveStartedAt, slot = "program") }
                if (editable) {
                    drawSelection(scene, selectedKey, croppingId, renderer, editor)
                    drawGuides(editor)
                }
            }
            if (onAddInput != null) AddInputButtons(scene, w, h, onAddInput)
            if (label != null) PanelLabel(label, live = isLive, modifier = Modifier.align(Alignment.TopStart))
        }
    }
}

/** PREVIEW Studio Mode: video langsung disusun sendiri oleh pipeline (tata letak scene Preview). */
@Composable
internal fun PreviewPanel(
    ratio: Float,
    scene: Scene,
    selectedKey: String?,
    croppingId: String?,
    renderer: OverlayRenderer,
    editor: StageEditor,
    liveStartedAt: Long?,
    onAttachPvw: (android.view.Surface, Int, Int) -> Unit,
    onDetachPvw: (android.view.Surface) -> Unit,
    modifier: Modifier,
    editable: Boolean = true,
    onAddInput: ((String?) -> Unit)? = null,
) {
    val ticker = rememberOverlayTicker(renderer)
    val currentScene by rememberUpdatedState(scene)
    val selected by rememberUpdatedState(selectedKey)
    val attach by rememberUpdatedState(onAttachPvw)
    val detach by rememberUpdatedState(onDetachPvw)

    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val (w, h) = fit(maxWidth, maxHeight, ratio)
        Box(
            Modifier
                .size(w, h)
                .clipToBounds()
                .background(Color.Black)
                .border(2.dp, YukColors.Success),
        ) {
            run {
                AndroidView(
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
            }
            Canvas(
                Modifier
                    .fillMaxSize()
                    .stageGestures(
                        editable = editable,
                        scene = { currentScene },
                        selected = { selected },
                        renderer = renderer,
                        editor = editor,
                        onTap = { _, hit -> editor.onSelect(if (hit == null && selected != null) null else hit) },
                        onZoom = {},
                    ),
            ) {
                drawNoInput(scene, renderer, withButton = onAddInput != null)
                with(ticker) { draw(scene, liveStartedAt, slot = "preview") }
                if (editable) {
                    drawSelection(scene, selectedKey, croppingId, renderer, editor)
                    drawGuides(editor)
                }
            }
            if (onAddInput != null) AddInputButtons(scene, w, h, onAddInput)
            PanelLabel(stringResource(R.string.studio_preview_label, scene.name), live = false, modifier = Modifier.align(Alignment.TopStart))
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
            color = YukColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Garis snap (biru muda) dan safe area 90% / 80% (putus-putus). */
private fun DrawScope.drawGuides(editor: StageEditor) {
    val g = editor.guides()
    val c = Color(0xFF4FC3F7)
    g.xs.forEach { x -> drawLine(c, Offset(x * size.width, 0f), Offset(x * size.width, size.height), strokeWidth = 1.dp.toPx()) }
    g.ys.forEach { y -> drawLine(c, Offset(0f, y * size.height), Offset(size.width, y * size.height), strokeWidth = 1.dp.toPx()) }
    if (editor.safeArea()) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        listOf(0.05f, 0.1f).forEach { m ->
            drawRect(
                Color.White.copy(alpha = 0.45f),
                Offset(size.width * m, size.height * m),
                Size(size.width * (1 - 2 * m), size.height * (1 - 2 * m)),
                style = Stroke(width = 1.dp.toPx(), pathEffect = dash),
            )
        }
    }
}
