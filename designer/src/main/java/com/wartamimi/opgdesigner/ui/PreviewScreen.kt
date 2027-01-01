package com.wartamimi.opgdesigner.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wartamimi.opgdesigner.AppModel
import com.wartamimi.opgdesigner.R
import com.wartamimi.opgdesigner.core.LayerAnim
import com.wartamimi.opgdesigner.core.Renderer

/** Grafis seperti saat tayang: muncul, bergerak, dan menghilang. */
@Composable
fun PreviewScreen(model: AppModel) {
    val design = model.design ?: return
    BackHandler { model.previewing = false }
    val opened = remember { SystemClock.elapsedRealtime() }
    // Hitung mundur dan stopwatch mulai dari saat pratinjau dibuka.
    val graphic = remember(design) { System.currentTimeMillis().let { now -> model.graphicOf(design.copy(layers = design.layers.map { it.copy(timerStartedAt = now, timerPaused = false, timerAccumMs = 0L) })) } }
    var on by remember { mutableStateOf(false) }
    var since by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(opened) }
    LaunchedEffect(Unit) {
        on = true
        since = SystemClock.elapsedRealtime() + 300
        while (true) withFrameNanos { now = SystemClock.elapsedRealtime() }
    }
    Box(Modifier.fillMaxSize().background(C.Pit).windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
        Canvas(Modifier.aspectRatio(16f / 9f).fillMaxSize().clipToBounds()) {
            backdrop(model.backdrop)
            val t = ((now - since) / Renderer.ANIM_MS.toFloat()).coerceIn(0f, 1f)
            val anim = if (on) graphic.animIn else graphic.animOut
            val shown = when {
                anim == LayerAnim.None -> if (on == now >= since) 1f else 0f
                on -> t
                else -> 1f - t
            }
            drawIntoCanvas { model.renderer.draw(it.nativeCanvas, size.width, size.height, graphic, now, shown, if (t < 1f) anim else LayerAnim.None, opened) }
        }
        val toggle = {
            on = !on
            since = SystemClock.elapsedRealtime()
        }
        val label = stringResource(if (on) R.string.take_out else R.string.take_in)
        val tools: @Composable () -> Unit = {
            IconTap(Icons.Outlined.Close, stringResource(R.string.close), { model.previewing = false })
            IconTap(Icons.Outlined.Wallpaper, stringResource(R.string.backdrop, stringResource(model.backdrop.label)), model::nextBackdrop)
        }
        // Mendatar: semua tombol di samping gambar, supaya grafis di bagian bawah layar tidak tertutup.
        if (LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) Column(Modifier.align(Alignment.CenterEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tools()
            IconTap(if (on) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, label, toggle, on = true)
        } else {
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp)) { tools() }
            PillButton(label, toggle, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}
