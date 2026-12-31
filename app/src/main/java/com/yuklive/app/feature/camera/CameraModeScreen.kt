package com.yuklive.app.feature.camera

import com.yuklive.app.ui.util.CalmDisplay
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.viewModelScope
import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.video.phone.OutputStatus
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.feature.studio.PermissionGate
import com.yuklive.app.stream.EngineState
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.ui.components.BlinkingDot
import com.yuklive.app.ui.components.HoldButton
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillIconButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.KeepScreenOn
import com.yuklive.app.ui.util.LockOrientation
import com.yuklive.app.ui.util.VisibleEffect
import com.yuklive.app.ui.util.rememberLocalNetworkAccess
import com.yuklive.app.video.phone.PhoneCameraServer
import com.yuklive.app.video.phone.PhoneCameraState
import com.yuklive.app.video.phone.Tally
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.math.pow

@HiltViewModel
class CameraModeViewModel @Inject constructor(
    val server: PhoneCameraServer,
    engine: StreamEngine,
    private val destinations: DestinationRepository,
) : ViewModel() {
    val state: StateFlow<PhoneCameraState> = server.state
    val engineState: StateFlow<EngineState> = engine.state

    /** Tujuan siaran yang sudah tersimpan dan bisa dikirimi langsung dari kamera ini. */
    val rtmp: StateFlow<List<Destination>> = destinations.state.map { s -> s.destinations.filter { it.isRtmp && it.validate() == null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(d: Destination) {
        viewModelScope.launch { destinations.save(d) }
    }
}

private enum class Side { None, Controls, Outputs }

/** HP ini menjadi kamera untuk OPhoneLive di HP lain. */
@Composable
fun CameraModeScreen(onBack: () -> Unit) {
    val vm: CameraModeViewModel = hiltViewModel()
    val engine by vm.engineState.collectAsStateWithLifecycle()
    if (engine.isActive || engine.recording) {
        // Kamera dan encoder sedang dipakai siaran HP ini sendiri.
        BackHandler(onBack = onBack)
        Column(Modifier.fillMaxSize().padding(Dimens.ScreenPadding), verticalArrangement = Arrangement.Center) {
            Text(stringResource(R.string.camera_mode_busy), style = YukType.Body, color = YukColors.TextPrimary)
            Spacer(Modifier.height(Dimens.S2))
            PillButton(stringResource(R.string.action_back), onClick = onBack)
        }
        return
    }
    PermissionGate { CameraModeContent(vm, onBack) }
}

/**
 * Gambar di tengah tanpa ada yang menutupinya, tombol di sisi kiri dan kanan. Warnanya mengikuti tema pilihan pengguna.
 */
@Composable
private fun CameraModeContent(vm: CameraModeViewModel, onBack: () -> Unit) {
    val server = vm.server
    val cam by server.camera.collectAsStateWithLifecycle()
    val st by server.state.collectAsStateWithLifecycle()
    KeepScreenOn(true)
    LockOrientation(portrait = false)
    CalmDisplay()
    var side by rememberSaveable { mutableStateOf(Side.None) }
    var leaving by remember { mutableStateOf(false) }
    // Keluar menghentikan kiriman, jadi ditanya dulu supaya tidak tertekan tanpa sengaja.
    val leave = { if (st.rtmp.active || st.ndi.viewers > 0) leaving = true else onBack() }
    BackHandler { if (side != Side.None) side = Side.None else leave() }

    var denied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkAccess { denied = true }
    LifecycleStartEffect(Unit) {
        withLocalNetwork { server.startServer() }
        onStopOrDispose { server.stopServer() }
    }
    VisibleEffect(Unit) {
        while (true) {
            server.refreshAddress()
            delay(5_000)
        }
    }

    Row(Modifier.fillMaxSize().background(YukColors.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.width(LEFT_RAIL).fillMaxHeight().padding(vertical = 4.dp)) {
            Box(Modifier.size(48.dp).clickable(onClick = leave), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), tint = YukColors.TextPrimary)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.Bottom) {
                CameraName(st.name, server::setName)
                Spacer(Modifier.height(4.dp))
                Outputs(st)
                Connection(st, denied)
            }
        }
        Viewfinder(server, st, Modifier.weight(1f).fillMaxHeight())
        val panel = Modifier.width(PANEL).fillMaxHeight().background(YukColors.Surface)
        when (side) {
            Side.Controls -> ControlsPanel(server, st, { side = Side.None }, panel)
            Side.Outputs -> {
                val destinations by vm.rtmp.collectAsStateWithLifecycle()
                OutputsPanel(server, st, destinations, vm::add, { side = Side.None }, panel)
            }
            Side.None -> Unit
        }
        Column(
            Modifier.width(RIGHT_RAIL).fillMaxHeight().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PillIconButton(
                Icons.Outlined.Podcasts, stringResource(R.string.camera_out_title), { side = if (side == Side.Outputs) Side.None else Side.Outputs },
                active = side == Side.Outputs || st.rtmp.active || st.ndi.active, size = RAIL_BUTTON,
            )
            PillIconButton(
                Icons.Outlined.Tune, stringResource(R.string.cam_panel_open), { side = if (side == Side.Controls) Side.None else Side.Controls },
                active = side == Side.Controls, size = RAIL_BUTTON,
            )
            if (st.canFlip) PillIconButton(Icons.Outlined.Cameraswitch, stringResource(R.string.camera_mode_flip), server::flip, size = RAIL_BUTTON)
            if (cam.torchAvailable) {
                PillIconButton(
                    if (cam.torch) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, stringResource(R.string.camera_mode_torch),
                    { server.setTorch(!cam.torch) }, active = cam.torch, size = RAIL_BUTTON,
                )
            }
            Spacer(Modifier.weight(1f))
            if (cam.zoomRange.endInclusive > cam.zoomRange.start) ZoomCapsule(server, cam.zoom)
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.camera_out_leave), style = YukType.Title) },
        text = { Text(stringResource(R.string.camera_out_leave_body), style = YukType.Body, color = YukColors.TextSecondary) },
        confirmButton = {
            PillButton(stringResource(R.string.camera_out_stop), onClick = {
                leaving = false
                onBack()
            }, height = 40.dp)
        },
        dismissButton = { PillButton(stringResource(R.string.action_cancel), onClick = { leaving = false }, variant = PillVariant.Secondary, height = 40.dp) },
    )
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

/** Output langsung yang sedang menyala. */
@Composable
private fun Outputs(st: PhoneCameraState) {
    listOf("RTMP" to st.rtmp, "NDI" to st.ndi).forEach { (label, o) ->
        if (o.status == OutputStatus.Off) return@forEach
        Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BlinkingDot(outputColor(o), blinking = o.status != OutputStatus.On)
            Spacer(Modifier.width(6.dp))
            Text(
                if (label == "NDI" && o.status == OutputStatus.On) "$label · ${o.viewers}" else label,
                style = YukType.TitleSmall, color = YukColors.TextPrimary,
            )
        }
    }
}

/** Status sambungan: menunggu, tersambung, atau apa yang menghalangi. */
@Composable
private fun Connection(st: PhoneCameraState, denied: Boolean) {
    val connected = st.studios.isNotEmpty()
    val problem = when {
        denied -> R.string.local_network_denied
        st.ip == null && !connected -> R.string.remote_no_wifi
        connected && st.slow -> R.string.camera_mode_slow
        else -> null
    }
    if (!denied && (connected || st.ip != null)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlinkingDot(if (connected) YukColors.Success else YukColors.Warning, blinking = !connected)
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(if (connected) R.string.camera_mode_connected else R.string.camera_mode_waiting),
                style = YukType.BodySmall, color = YukColors.TextSecondary,
            )
        }
        Text(
            if (connected) st.studios.joinToString() else st.ip.orEmpty(), style = YukType.Mono, color = YukColors.TextPrimary,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
        if (!connected && !st.rtmp.active && !st.ndi.active) Text(
            stringResource(R.string.camera_mode_how), style = YukType.BodySmall, color = YukColors.TextSecondary,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    if (problem != null) Text(stringResource(problem), style = YukType.BodySmall, color = YukColors.Warning, modifier = Modifier.padding(top = 4.dp))
}

/** Gambar kamera dengan bingkai tally di luarnya, supaya terlihat dari jauh tanpa menutupi gambar. */
@Composable
private fun Viewfinder(server: PhoneCameraServer, st: PhoneCameraState, modifier: Modifier) {
    val (color, label) = when (st.tally) {
        Tally.Live -> YukColors.Live to stringResource(R.string.tally_live)
        Tally.Program -> YukColors.TextPrimary to stringResource(R.string.tally_program)
        Tally.Preview -> YukColors.Success to stringResource(R.string.tally_preview)
        Tally.Off -> YukColors.Border to null
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth - TALLY * 2, (maxHeight - TALLY * 2) * 16f / 9f)
        val height = width * 9f / 16f
        Box(
            Modifier.size(width + TALLY * 2, height + TALLY * 2).border(if (label == null) 1.dp else TALLY, color).padding(TALLY),
            contentAlignment = Alignment.Center,
        ) {
            CameraPreview(server, Modifier.fillMaxSize())
            Aim(server, st.grid)
            if (label != null) {
                Text(
                    label.uppercase(), style = YukType.TitleSmall, color = if (st.tally == Tally.Program) YukColors.Black else if (st.tally == Tally.Live || YukColors.palette.light) Color.White else Color.Black,
                    modifier = Modifier.align(Alignment.TopCenter).background(color).padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
            if (st.cameraError) {
                Text(
                    stringResource(R.string.msg_camera_error), style = YukType.Body, color = YukColors.Warning, textAlign = TextAlign.Center,
                    modifier = Modifier.background(YukColors.Overlay).padding(12.dp),
                )
            }
        }
    }
}

/** Ketuk untuk fokus di titik itu, dan garis bantu sepertigaan. Hanya di layar ini, tidak ikut dikirim. */
@Composable
private fun Aim(server: PhoneCameraServer, grid: Boolean) {
    var at by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(at) {
        if (at == null) return@LaunchedEffect
        delay(1_200)
        at = null
    }
    Canvas(
        Modifier.fillMaxSize().pointerInput(server) {
            detectTapGestures { p ->
                at = p
                server.focusAt(p.x / size.width, p.y / size.height)
            }
        },
    ) {
        if (grid) for (i in 1..2) {
            val x = size.width * i / 3
            val y = size.height * i / 3
            drawLine(GRID, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            drawLine(GRID, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        at?.let {
            val half = 26.dp.toPx()
            drawRect(Color.White, it - Offset(half, half), Size(half * 2, half * 2), style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** Tahan + atau − untuk zoom halus, ketuk angkanya untuk kembali ke 1x. */
@Composable
private fun ZoomCapsule(server: PhoneCameraServer, zoom: Float) {
    var direction by remember { mutableIntStateOf(0) }
    LaunchedEffect(direction) {
        while (direction != 0) {
            server.setZoom(server.camera.value.zoom * 2f.pow(direction * ZOOM_STEP))
            delay(33)
        }
    }
    Column(Modifier.border(1.dp, YukColors.BorderStrong, PillShape), horizontalAlignment = Alignment.CenterHorizontally) {
        HoldButton("+", stringResource(R.string.cam_zoom_in), outline = false) { direction = if (it) 1 else 0 }
        Box(Modifier.size(48.dp, 28.dp).clickable { server.setZoom(1f) }, contentAlignment = Alignment.Center) {
            Text(String.format(Locale.US, "%.1fx", zoom), style = YukType.Mono, color = YukColors.TextPrimary)
        }
        HoldButton("−", stringResource(R.string.cam_zoom_out), outline = false) { direction = if (it) -1 else 0 }
    }
}

@Composable
private fun CameraName(name: String, onRename: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Row(Modifier.clickable { editing = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name, style = YukType.TitleSmall, color = YukColors.TextPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Outlined.Edit, stringResource(R.string.action_rename), tint = YukColors.TextSecondary, modifier = Modifier.size(16.dp))
    }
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
        modifier = modifier,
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

private val LEFT_RAIL = 136.dp
private val RIGHT_RAIL = 76.dp
private val TALLY = 7.dp
private val PANEL = 300.dp
private val RAIL_BUTTON = 40.dp
private val GRID = Color.White.copy(alpha = 0.35f)

/** Perubahan zoom per langkah, dalam kelipatan dua: sekitar satu detik dari 1x ke 2x. */
private const val ZOOM_STEP = 0.034f
