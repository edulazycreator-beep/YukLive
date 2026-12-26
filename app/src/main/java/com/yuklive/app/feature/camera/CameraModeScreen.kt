package com.yuklive.app.feature.camera

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.feature.studio.DockIcon
import com.yuklive.app.feature.studio.PermissionGate
import com.yuklive.app.stream.EngineState
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukSlider
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.ImmersiveMode
import com.yuklive.app.ui.util.KeepScreenOn
import com.yuklive.app.ui.util.LockOrientation
import com.yuklive.app.ui.util.rememberLocalNetworkAccess
import com.yuklive.app.video.phone.PhoneCameraServer
import com.yuklive.app.video.phone.PhoneCameraState
import com.yuklive.app.video.phone.Tally
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class CameraModeViewModel @Inject constructor(
    val server: PhoneCameraServer,
    engine: StreamEngine,
) : ViewModel() {
    val state: StateFlow<PhoneCameraState> = server.state
    val engineState: StateFlow<EngineState> = engine.state
}

/** HP ini menjadi kamera untuk OPhoneLive di HP lain. */
@Composable
fun CameraModeScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val vm: CameraModeViewModel = hiltViewModel()
    val engine by vm.engineState.collectAsStateWithLifecycle()
    if (engine.isActive || engine.recording) {
        // Kamera dan encoder sedang dipakai siaran HP ini sendiri.
        Column(Modifier.fillMaxSize().padding(Dimens.ScreenPadding), verticalArrangement = Arrangement.Center) {
            Text(stringResource(R.string.camera_mode_busy), style = YukType.Body, color = YukColors.TextPrimary)
            Spacer(Modifier.height(Dimens.S2))
            PillButton(stringResource(R.string.action_back), onClick = onBack)
        }
        return
    }
    PermissionGate { CameraModeContent(vm.server, onBack) }
}

@Composable
private fun CameraModeContent(server: PhoneCameraServer, onBack: () -> Unit) {
    val st by server.state.collectAsStateWithLifecycle()
    KeepScreenOn(true)
    LockOrientation(portrait = false)
    ImmersiveMode(true)

    var denied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkAccess { denied = true }
    LifecycleStartEffect(Unit) {
        withLocalNetwork { server.startServer() }
        onStopOrDispose { server.stopServer() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            server.refreshAddress()
            delay(5_000)
        }
    }

    val (color, label) = when (st.tally) {
        Tally.Live -> YukColors.Live to stringResource(R.string.tally_live)
        Tally.Program -> YukColors.TextPrimary to stringResource(R.string.tally_program)
        Tally.Preview -> YukColors.Success to stringResource(R.string.tally_preview)
        Tally.Off -> Color.Transparent to null
    }
    Box(Modifier.fillMaxSize().background(YukColors.Black)) {
        CameraPreview(server, Modifier.align(Alignment.Center))
        // Bingkai tebal supaya terlihat dari kejauhan oleh juru kamera.
        Box(Modifier.fillMaxSize().border(if (st.tally == Tally.Live) 10.dp else 6.dp, color))
        if (label != null) {
            Text(
                label.uppercase(), style = YukType.Title,
                color = if (st.tally == Tally.Live) YukColors.TextPrimary else YukColors.Black,
                modifier = Modifier.align(Alignment.TopCenter).background(color).padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        Column(Modifier.align(Alignment.TopStart).padding(16.dp).background(YukColors.Overlay).padding(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DockIcon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                CameraName(st.name, server::setName)
            }
        }
        Column(
            Modifier.align(Alignment.TopEnd).padding(16.dp).background(YukColors.Overlay).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            when {
                denied -> Text(stringResource(R.string.local_network_denied), style = YukType.BodySmall, color = YukColors.Warning)
                st.studios.isNotEmpty() -> {
                    YukLabel(stringResource(R.string.camera_mode_connected), color = YukColors.Success)
                    Text(st.studios.joinToString(), style = YukType.Body, color = YukColors.TextPrimary)
                    if (st.slow) Text(stringResource(R.string.camera_mode_slow), style = YukType.BodySmall, color = YukColors.Warning)
                }
                st.ip == null -> Text(stringResource(R.string.remote_no_wifi), style = YukType.BodySmall, color = YukColors.Warning)
                else -> {
                    YukLabel(stringResource(R.string.camera_mode_waiting))
                    Text(st.ip.orEmpty(), style = YukType.Mono, color = YukColors.TextPrimary)
                    Text(
                        stringResource(R.string.camera_mode_how), style = YukType.BodySmall, color = YukColors.TextSecondary,
                        modifier = Modifier.width(240.dp).padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    )
                }
            }
        }
        if (st.cameraError) {
            Text(
                stringResource(R.string.msg_camera_error), style = YukType.Body, color = YukColors.Warning,
                modifier = Modifier.align(Alignment.Center).background(YukColors.Overlay).padding(12.dp),
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(16.dp).background(YukColors.Overlay).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (st.canFlip) DockIcon(Icons.Outlined.Cameraswitch, stringResource(R.string.camera_mode_flip), onClick = server::flip)
            if (st.torchAvailable) {
                DockIcon(
                    if (st.torch) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, stringResource(R.string.camera_mode_torch),
                    onClick = { server.setTorch(!st.torch) },
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(String.format(Locale.US, "%.1fx", st.zoom), style = YukType.Mono, color = YukColors.TextPrimary)
            Spacer(Modifier.width(8.dp))
            if (st.zoomRange.endInclusive > st.zoomRange.start) {
                YukSlider(st.zoom, server::setZoom, Modifier.width(180.dp), valueRange = st.zoomRange)
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(150.dp)) {
                ScrollPills(listOf("720p", "1080p"), if (st.fullHd) 1 else 0, { server.setFullHd(it == 1) })
            }
        }
    }
    st.request?.let { req ->
        AlertDialog(
            onDismissRequest = {},
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.camera_mode_request, req.name), style = YukType.Title) },
            text = { Text(stringResource(R.string.camera_mode_request_body), style = YukType.Body, color = YukColors.TextSecondary) },
            confirmButton = { PillButton(stringResource(R.string.camera_mode_allow), onClick = { server.answer(true) }, height = 40.dp) },
            dismissButton = {
                PillButton(stringResource(R.string.camera_mode_deny), onClick = { server.answer(false) }, variant = PillVariant.Secondary, height = 40.dp)
            },
        )
    }
}

@Composable
private fun CameraName(name: String, onRename: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Text(name, style = YukType.Body, color = YukColors.TextPrimary, maxLines = 1)
    DockIcon(Icons.Outlined.Edit, stringResource(R.string.action_rename)) { editing = true }
    if (!editing) return
    var value by remember { mutableStateOf(name) }
    AlertDialog(
        onDismissRequest = { editing = false },
        shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.camera_mode_name), style = YukType.Title) },
        text = { YukTextField(value, { value = it.take(24) }) },
        confirmButton = {
            PillButton(stringResource(R.string.action_save), onClick = {
                onRename(value)
                editing = false
            }, height = 40.dp)
        },
        dismissButton = {
            PillButton(stringResource(R.string.action_cancel), onClick = { editing = false }, variant = PillVariant.Secondary, height = 40.dp)
        },
    )
}

@Composable
private fun CameraPreview(server: PhoneCameraServer, modifier: Modifier) {
    DisposableEffect(server) { onDispose { server.setPreview(null) } }
    AndroidView(
        modifier = modifier.fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true),
        factory = { ctx ->
            SurfaceView(ctx).also { v ->
                v.holder.setFixedSize(1280, 720)
                v.holder.addCallback(object : SurfaceHolder.Callback {
                    private var shown: Surface? = null
                    override fun surfaceCreated(holder: SurfaceHolder) = Unit
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        if (shown === holder.surface) return
                        shown = holder.surface
                        server.setPreview(holder.surface)
                    }
                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        shown = null
                        server.setPreview(null)
                    }
                })
            }
        },
    )
}
