package com.yuklive.app.feature.studio

import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.derivedStateOf
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import kotlin.math.roundToInt

/** Ukuran panel yang diatur pengguna, diingat di HP ini. */
private class PanelPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("studio_ui", Context.MODE_PRIVATE)
    fun get(key: String): Dp? = prefs.getFloat(key, 0f).takeIf { it > 0f }?.dp
    fun set(key: String, value: Dp) = prefs.edit().putFloat(key, value.value).apply()
}

/**
 * Ukuran panel selama ditarik. Panggung baru menyesuaikan diri setelah jari diangkat ([settled]), jadi
 * gambarnya tidak berkedip karena permukaan video berubah ukuran di setiap gerakan.
 */
internal class PanelSize(start: Float) {
    var live by mutableFloatStateOf(start)
    var settled by mutableFloatStateOf(start)
        private set

    fun settle(size: Float) {
        live = size
        settled = size
    }
}

/** Tombol dan geseran untuk membesarkan atau mengecilkan panel. */
internal class PanelControl(val canGrow: Boolean, val canShrink: Boolean, val onGrow: () -> Unit, val onShrink: () -> Unit, val drag: Modifier)

private val HANDLE = 18.dp
internal val RAIL_WIDTH = 70.dp
private val MIN_CONTENT = 112.dp

/** Sisakan tempat sebesar panel yang sudah ditetapkan, tanpa menyusun ulang isi panggung tiap piksel. */
private fun Modifier.sizedHeight(px: () -> Float): Modifier = layout { m, c ->
    val h = px().roundToInt().coerceIn(0, if (c.hasBoundedHeight) c.maxHeight else Int.MAX_VALUE)
    val p = m.measure(Constraints(c.minWidth, c.maxWidth, h, h))
    layout(p.width, h) { p.place(0, 0) }
}

private fun Modifier.sizedWidth(px: () -> Float): Modifier = layout { m, c ->
    val w = px().roundToInt().coerceIn(0, if (c.hasBoundedWidth) c.maxWidth else Int.MAX_VALUE)
    val p = m.measure(Constraints(w, w, c.minHeight, c.maxHeight))
    layout(w, p.height) { p.place(0, 0) }
}

/**
 * Studio portrait: panggung di atas, panel di bawah. Panel ditarik ke atas dari pegangannya (atau dari baris
 * tab) sampai hampir seluruh layar, ditarik ke bawah untuk mengecilkannya sampai tersisa tab saja.
 */
@Composable
internal fun StackedStudio(
    collapsed: Boolean,
    onCollapsed: (Boolean) -> Unit,
    status: @Composable () -> Unit,
    stage: @Composable (Modifier) -> Unit,
    under: @Composable () -> Unit,
    tabs: @Composable (PanelControl) -> Unit,
    content: @Composable (Modifier) -> Unit,
    footer: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val prefs = remember { PanelPrefs(context) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = maxHeight
        // Tinggi baris tetap (tab, tombol bawah, status) diukur, supaya panggung selalu kebagian tempat.
        var chrome by remember { mutableFloatStateOf(with(density) { 128.dp.toPx() }) }
        var top by remember { mutableFloatStateOf(with(density) { 76.dp.toPx() }) }
        val min = with(density) { MIN_CONTENT.toPx() }
        var bars by remember { mutableFloatStateOf(0f) }
        // Panggung tidak pernah habis: tanpa permukaan, semua input ikut berhenti.
        val max = (with(density) { (full - 96.dp).toPx() } - chrome - top - bars).coerceAtLeast(min)
        val normal = with(density) { (prefs.get(KEY_HEIGHT) ?: (full * 0.28f)).toPx() }.coerceIn(min, max)
        val size = remember { PanelSize(if (collapsed) 0f else normal) }
        val open by remember { derivedStateOf { size.live > 1f } }
        // Dibuka atau ditutup lewat tombol, atau layarnya berubah ukuran.
        LaunchedEffect(collapsed, max) {
            size.settle(if (collapsed) 0f else if (size.settled < min) normal else size.settled.coerceAtMost(max))
        }
        val store: (Float) -> Unit = { px ->
            size.settle(px)
            with(density) { prefs.set(KEY_HEIGHT, px.toDp()) }
        }
        val control = rememberControl(
            size, min, max, collapsed, onCollapsed, store, vertical = true,
            grow = { store(if (collapsed) normal else max) },
            shrink = { if (size.settled > max * 0.9f && max > min * 1.6f) store((max * 0.5f).coerceAtLeast(min)) else onCollapsed(true) },
        )
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.onSizeChanged { top = it.height.toFloat() }) { status() }
            stage(Modifier.weight(1f).fillMaxWidth())
            Column(Modifier.onSizeChanged { bars = it.height.toFloat() }) { under() }
            Spacer(Modifier.sizedHeight { size.settled + chrome })
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { chrome = it.height - size.live.roundToInt().toFloat() }
                .background(YukColors.Black),
        ) {
            Handle(control, vertical = true)
            Box(control.drag) { tabs(control) }
            Box(Modifier.fillMaxWidth().sizedHeight { size.live }) { if (open) content(Modifier.fillMaxSize()) }
            footer()
        }
    }
}

/** Ukur isinya paling kecil selebar [min], lalu potong; tombolnya tidak berdesakan selama panel ditarik. */
private fun Modifier.clippedWidth(min: Float, px: () -> Float): Modifier = clipToBounds().layout { m, c ->
    val w = px().roundToInt().coerceIn(0, if (c.hasBoundedWidth) c.maxWidth else Int.MAX_VALUE)
    val inner = maxOf(w, min.roundToInt())
    val p = m.measure(Constraints(inner, inner, c.minHeight, c.maxHeight))
    layout(w, p.height) { p.place(0, 0) }
}

/**
 * Studio landscape: panel di kanan, lebarnya ditarik dari garis pemisahnya. Ditutup = tersisa rel ikon.
 *
 * [left] sengaja dipanggil di satu tempat saja. Kalau panggung dibuat ulang saat panel dibuka atau ditutup,
 * gambarnya berkedip.
 */
@Composable
internal fun SideStudio(
    collapsed: Boolean,
    onCollapsed: (Boolean) -> Unit,
    left: @Composable (Modifier) -> Unit,
    rail: @Composable (Modifier) -> Unit,
    dock: @Composable (PanelControl, Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val prefs = remember { PanelPrefs(context) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = maxWidth
        val narrow = with(density) { RAIL_WIDTH.toPx() }
        val min = with(density) { 272.dp.toPx() }
        val max = with(density) { (full * 0.6f).toPx() }.coerceAtLeast(min)
        val normal = with(density) { (prefs.get(KEY_WIDTH) ?: (full * 0.4f).coerceIn(280.dp, 360.dp)).toPx() }.coerceIn(min, max)
        val size = remember { PanelSize(if (collapsed) narrow else normal) }
        // Dibuka atau ditutup lewat tombol, atau layarnya berubah ukuran.
        LaunchedEffect(collapsed, max) {
            size.settle(if (collapsed) narrow else if (size.settled < min) normal else size.settled.coerceAtMost(max))
        }
        val store: (Float) -> Unit = { px ->
            size.settle(px)
            with(density) { prefs.set(KEY_WIDTH, px.toDp()) }
        }
        val control = rememberControl(
            size, min, max, collapsed, onCollapsed, store, vertical = false, closed = narrow,
            grow = { store(if (collapsed) normal else max) }, shrink = { onCollapsed(true) },
        )
        val asDock by remember(narrow) { derivedStateOf { size.live > narrow * 1.4f } }
        val handle = with(density) { HANDLE.toPx() }
        Row(Modifier.fillMaxSize()) {
            left(Modifier.weight(1f).fillMaxHeight())
            Spacer(Modifier.fillMaxHeight().sizedWidth { size.settled + handle })
        }
        Row(Modifier.align(Alignment.CenterEnd).fillMaxHeight().background(YukColors.Black)) {
            Handle(control, vertical = false)
            Box(Modifier.fillMaxHeight().clippedWidth(if (asDock) min else narrow) { size.live }) {
                if (asDock) dock(control, Modifier.fillMaxSize()) else rail(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun rememberControl(
    size: PanelSize, min: Float, max: Float, collapsed: Boolean, onCollapsed: (Boolean) -> Unit,
    store: (Float) -> Unit, vertical: Boolean, grow: () -> Unit, shrink: () -> Unit, closed: Float = 0f,
): PanelControl {
    val collapse by rememberUpdatedState(onCollapsed)
    val save by rememberUpdatedState(store)
    val low by rememberUpdatedState(min)
    val high by rememberUpdatedState(max)
    val state = rememberDraggableState { d -> size.live = (size.live - d).coerceIn(closed, high) }
    val drag = Modifier.draggable(
        state, if (vertical) Orientation.Vertical else Orientation.Horizontal,
        onDragStopped = {
            // Ditarik jauh di bawah ukuran terkecil = ditutup.
            if (size.live < low * 0.6f) {
                size.settle(closed)
                collapse(true)
            } else {
                save(size.live.coerceAtLeast(low))
                collapse(false)
            }
        },
    )
    return PanelControl(
        canGrow = collapsed || size.settled < max * 0.95f, canShrink = !collapsed,
        onGrow = {
            grow()
            if (collapsed) onCollapsed(false)
        },
        onShrink = shrink, drag = drag,
    )
}

/** Pegangan kecil di tepi panel. */
@Composable
private fun Handle(control: PanelControl, vertical: Boolean) {
    val label = stringResource(R.string.dock_drag)
    Box(
        (if (vertical) Modifier.fillMaxWidth().height(HANDLE) else Modifier.fillMaxHeight().width(HANDLE))
            .background(YukColors.Black).then(control.drag)
            // Panel tertutup: pegangannya juga bisa diketuk untuk membukanya.
            .clickable(enabled = !control.canShrink, onClick = control.onGrow).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val line = if (vertical) Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp) else Modifier.align(Alignment.CenterStart).fillMaxHeight().width(1.dp)
        Box(line.background(YukColors.Border))
        Box((if (vertical) Modifier.size(44.dp, 4.dp) else Modifier.size(4.dp, 44.dp)).background(YukColors.TextDisabled, PillShape))
    }
}

private const val KEY_HEIGHT = "dockHeight"
private const val KEY_WIDTH = "dockWidth"
