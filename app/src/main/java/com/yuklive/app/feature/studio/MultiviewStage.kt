package com.yuklive.app.feature.studio

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayRenderer
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.hasInput
import com.yuklive.app.stream.MultiviewSlot
import com.yuklive.app.ui.components.BlinkingDot
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlin.math.roundToInt

/** Sambungan multiview ke mesin streaming. */
class MultiviewHost(
    val onActive: (Boolean) -> Unit,
    val onSlots: (List<MultiviewSlot>) -> Unit,
    val onAttach: (Surface, Int, Int) -> Unit,
    val onDetach: (Surface) -> Unit,
)

private const val DOUBLE_TAP_MS = 400L

/**
 * Multiview ala OBS / switcher: Preview dan Program besar, semua scene di kotak kecil dengan video
 * langsung. Bingkai putih = Program (merah saat live), hijau = Preview.
 *
 * Studio Mode: tap = ke Preview, tap dua kali = langsung tayang. Mode biasa: tap = tayang.
 */
@Composable
fun MultiviewStage(
    studioMode: Boolean,
    outputRatio: Float,
    scenes: List<Scene>,
    programScene: Scene,
    previewScene: Scene,
    noSignal: Set<String>,
    renderer: OverlayRenderer,
    editor: StageEditor,
    liveStartedAt: Long?,
    isLive: Boolean,
    feed: ProgramFeed?,
    hideOverlay: Boolean,
    host: MultiviewHost,
    onSelectScene: (String) -> Unit,
    onAttach: (SurfaceView) -> Unit,
    onDetach: (SurfaceView) -> Unit,
    onAttachPvw: (Surface, Int, Int) -> Unit,
    onDetachPvw: (Surface) -> Unit,
    onFocus: (SurfaceView, Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onTransition: () -> Unit,
    transitionLabel: String,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(host) {
        host.onActive(true)
        onDispose { host.onActive(false) }
    }
    var lastTap by remember { mutableLongStateOf(0L) }
    var lastTapId by remember { mutableStateOf<String?>(null) }
    val onTile: (String) -> Unit = { id ->
        val t = SystemClock.elapsedRealtime()
        if (studioMode && id == lastTapId && t - lastTap < DOUBLE_TAP_MS) {
            lastTapId = null
            // Scene yang sudah tayang tidak ditayangkan ulang; [onTransition] sendiri memeriksa apakah isinya berubah.
            onTransition() // tap pertama sudah menaruh scene ini di Preview
        } else {
            lastTapId = id
            lastTap = t
            onSelectScene(id)
        }
    }

    Column(modifier) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(4.dp)) {
            val density = LocalDensity.current
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val gap = with(density) { 6.dp.toPx() }
            val label = with(density) { TILE_LABEL.toPx() }
            val layout = remember(wPx, hPx, outputRatio, studioMode, scenes.size, gap, label) {
                multiviewLayout(wPx, hPx, outputRatio, if (studioMode) 2 else 1, scenes.size, gap, label)
            }
            if (layout.scenes.isEmpty()) return@BoxWithConstraints

            fun MvRect.place() = with(density) {
                Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.size(w.toDp(), h.toDp())
            }

            // Semua kotak scene berbagi satu permukaan video, digambar oleh pipeline.
            val left = layout.scenes.minOf { it.x }
            val top = layout.scenes.minOf { it.y }
            val grid = MvRect(left, top, layout.scenes.maxOf { it.x + it.w } - left, layout.scenes.maxOf { it.y + it.h } - top)
            val slots = remember(layout, scenes.map { it.id }) {
                scenes.zip(layout.scenes) { s, r ->
                    MultiviewSlot(
                        s.id, (r.x - grid.x) / grid.w, (r.y - grid.y) / grid.h,
                        (r.x + r.w - grid.x) / grid.w, (r.y + r.h - grid.y) / grid.h,
                    )
                }
            }
            LaunchedEffect(slots) { host.onSlots(slots) }
            ScenesSurface(host, grid.place())

            if (studioMode) {
                PreviewPanel(
                    outputRatio, previewScene, null, null, renderer, editor, liveStartedAt,
                    onAttachPvw, onDetachPvw, layout.big.first().place(), editable = false,
                )
            }
            ProgramPanel(
                outputRatio, programScene, null, null, renderer, editor, liveStartedAt,
                editable = false, drawOverlay = !hideOverlay,
                label = stringResource(R.string.studio_program_short), isLive = isLive,
                onAttach, onDetach, onFocus, onZoom, layout.big.last().place(), feed = feed,
            )
            scenes.zip(layout.scenes).forEachIndexed { i, (scene, rect) ->
                val onAir = scene.id == programScene.id
                SceneTile(
                    number = i + 1,
                    scene = scene,
                    onAir = onAir,
                    inPreview = studioMode && scene.id == previewScene.id && !onAir,
                    isLive = isLive,
                    noSignal = scene.id in noSignal,
                    renderer = renderer, liveStartedAt = liveStartedAt,
                    onClick = { onTile(scene.id) },
                    // Bingkainya di sela antar kotak, jadi tepi gambarnya tidak tertutup.
                    modifier = with(density) { TILE_FRAME.toPx() }.let { f -> MvRect(rect.x - f, rect.y - f, rect.w + 2 * f, rect.h + label + 2 * f).place() },
                    picture = with(density) { rect.h.toDp() },
                )
            }
        }
        if (studioMode) {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                PillButton(transitionLabel, onClick = onTransition, height = 36.dp)
            }
        }
    }
}

/**
 * Permukaan bersama semua kotak scene. Sengaja bukan SurfaceView: lapisannya terpisah dari jendela aplikasi, dan di
 * sebagian HP tidak ikut membesar saat susunannya berganti, jadi baris bawah tertinggal hitam.
 */
@Composable
private fun ScenesSurface(host: MultiviewHost, modifier: Modifier) {
    val current by rememberUpdatedState(host)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).also { v ->
                v.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var surface: Surface? = null

                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        surface = Surface(texture).also { current.onAttach(it, width, height) }
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                        surface?.let { current.onAttach(it, width, height) }
                    }

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        surface?.let {
                            current.onDetach(it)
                            it.release()
                        }
                        surface = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
    )
}

@Composable
private fun SceneTile(
    number: Int,
    scene: Scene,
    onAir: Boolean,
    inPreview: Boolean,
    isLive: Boolean,
    noSignal: Boolean,
    renderer: OverlayRenderer,
    liveStartedAt: Long?,
    onClick: () -> Unit,
    modifier: Modifier,
    /** Tinggi gambarnya; nama scene di bawahnya. */
    picture: Dp,
) {
    val tally = when {
        onAir && isLive -> YukColors.Live
        onAir -> YukColors.TextPrimary
        inPreview -> YukColors.Success
        else -> YukColors.BorderStrong
    }
    val state = when {
        onAir -> stringResource(R.string.multiview_on_program)
        inPreview -> stringResource(R.string.multiview_on_preview)
        else -> null
    }
    val description = listOfNotNull(scene.name, state).joinToString(", ")
    // Overlay di kotak kecil cukup diperbarui 10 kali per detik.
    val ticker = rememberOverlayTicker(renderer, intervalMs = 100L)
    Column(
        modifier
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .border(if (onAir || inPreview) TILE_FRAME else 1.dp, tally)
            .padding(TILE_FRAME),
    ) {
        Box(Modifier.fillMaxWidth().height(picture).clipToBounds(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                with(ticker) { draw(scene, liveStartedAt, slot = null) }
            }
            val empty = when {
                !scene.hasInput -> "NO INPUT"
                noSignal -> stringResource(R.string.multiview_no_signal)
                else -> null
            }
            if (empty != null) Text(empty, style = YukType.LabelSmall, color = YukColors.TextSecondary)
        }
        Row(
            Modifier.fillMaxWidth().weight(1f).background(if (onAir) tally else YukColors.Surface).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = if (!onAir) YukColors.TextPrimary else if (isLive) YukColors.OnLive else YukColors.Black
            Text("$number", style = YukType.LabelSmall, color = if (onAir) ink else if (inPreview) tally else YukColors.TextSecondary, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(scene.name, style = YukType.LabelSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onAir && isLive) BlinkingDot(ink, 6.dp)
        }
    }
}

/** Tempat nama scene di bawah gambarnya, dan tebal bingkai kotak yang tayang atau di Preview. */
private val TILE_LABEL = 18.dp
private val TILE_FRAME = 2.dp
