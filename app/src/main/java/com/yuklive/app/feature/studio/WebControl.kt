package com.yuklive.app.feature.studio

import android.annotation.SuppressLint
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.WebPageState
import com.yuklive.app.video.WebVideoSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Layar untuk mengendalikan halaman web yang sedang dipakai sebagai input: tap, geser, dan cubit langsung di
 * gambarnya, pindah halaman, dan mengetik. Yang terjadi di sini langsung terlihat di siaran.
 */
@Composable
internal fun WebControlDialog(layer: OverlayLayer, vm: StudioViewModel, onDismiss: () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(YukColors.Black).systemBarsPadding().imePadding()) {
            // Input-nya bisa baru menyala sesaat setelah layar ini dibuka.
            val source by produceState(vm.webPage(layer.id), layer.id) {
                while (true) {
                    value = vm.webPage(layer.id)
                    delay(500)
                }
            }
            val idle = remember { MutableStateFlow(WebPageState(loading = false)) }
            val page by (source?.page ?: idle).collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                DockIcon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.web_back), enabled = page.canGoBack) { source?.back() }
                DockIcon(Icons.AutoMirrored.Outlined.ArrowForward, stringResource(R.string.web_forward), enabled = page.canGoForward, size = 44.dp) { source?.forward() }
                DockIcon(Icons.Outlined.Refresh, stringResource(R.string.web_reload), size = 44.dp) { source?.reload() }
                DockIcon(Icons.Outlined.Home, stringResource(R.string.web_home), size = 44.dp) { source?.open(layer.mediaUri.orEmpty()) }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(page.title.ifBlank { layer.name }, style = YukType.Body, color = YukColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(page.url.substringAfter("://"), style = YukType.LabelSmall, color = YukColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DockIcon(Icons.Outlined.Close, stringResource(R.string.action_close), onClick = onDismiss)
            }
            HairlineDivider()
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
                val (w, h) = fit(maxWidth, maxHeight, 16f / 9f)
                Box(Modifier.size(w, h).border(1.dp, YukColors.BorderStrong)) { PageSurface(layer.id, vm, source) }
                if (source == null) StatusBanner(stringResource(R.string.web_not_running), YukColors.Warning, Modifier.padding(Dimens.S2))
            }
            HairlineDivider()
            Keyboard(source)
        }
    }
}

/** Gambar halaman yang sama dengan di siaran; sentuhannya diteruskan ke halaman itu. */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun PageSurface(id: String, vm: StudioViewModel, source: WebVideoSource?) {
    val target by rememberUpdatedState(source)
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            SurfaceView(ctx).also { v ->
                // Dialog punya jendela sendiri; permukaannya harus di atas latar jendela itu.
                v.setZOrderMediaOverlay(true)
                v.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = Unit
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = vm.attachSolo(id, holder.surface, width, height)
                    override fun surfaceDestroyed(holder: SurfaceHolder) = vm.detachSolo(holder.surface)
                })
                v.setOnTouchListener { view, event ->
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    val copy = MotionEvent.obtain(event)
                    val m = Matrix().apply { setScale(WebVideoSource.W / view.width.toFloat(), WebVideoSource.H / view.height.toFloat()) }
                    copy.transform(m)
                    target?.touch(copy)
                    copy.recycle()
                    true
                }
            }
        },
        onRelease = { v -> vm.detachSolo(v.holder.surface) },
    )
}

/** Mengetik ke kolom yang sedang dipilih di halaman. */
@Composable
private fun Keyboard(source: WebVideoSource?) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(Dimens.S1), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            YukTextField(text, { text = it }, Modifier.weight(1f), placeholder = stringResource(R.string.web_type_hint))
            PillButton(stringResource(R.string.web_type), onClick = {
                source?.type(text)
                text = ""
            }, enabled = text.isNotEmpty() && source != null, height = 44.dp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.web_control_hint), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            DockIcon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.web_scroll_up), size = 40.dp) { source?.scroll(-0.8f) }
            DockIcon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.web_scroll_down), size = 40.dp) { source?.scroll(0.8f) }
            DockIcon(Icons.AutoMirrored.Outlined.Backspace, stringResource(R.string.web_backspace), size = 40.dp) { source?.press(WebVideoSource.Key.Backspace) }
            DockIcon(Icons.AutoMirrored.Outlined.KeyboardReturn, "Enter", size = 40.dp) { source?.press(WebVideoSource.Key.Enter) }
        }
    }
}
