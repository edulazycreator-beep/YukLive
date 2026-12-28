package com.yuklive.app.feature.studio

import com.yuklive.app.video.CameraController
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukSlider
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.CameraUiState
import com.yuklive.app.video.LensKind
import com.yuklive.app.video.ManualCamera
import com.yuklive.app.video.WhiteBalance
import com.yuklive.app.video.ZoomSpeed
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

private val ISO_STEPS = listOf(
    50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400,
)
private val SHUTTER_STEPS = listOf(
    15, 20, 24, 25, 30, 40, 50, 60, 80, 100, 120, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500,
    3200, 4000, 5000, 6400, 8000,
)
private const val DEFAULT_ISO = 400
private const val DEFAULT_SHUTTER = 60
private const val DEFAULT_KELVIN = 5200
private const val MIN_KELVIN = 2500f
private const val MAX_KELVIN = 8000f

private fun nsOf(denominator: Int) = 1_000_000_000L / denominator
private fun nearest(list: List<Int>, v: Int) = list.indices.minByOrNull { abs(list[it] - v) } ?: 0
private fun zoomLabel(z: Float) = String.format(Locale.US, if (z >= 10f) "%.0fx" else "%.1fx", z)

/**
 * Kontrol kamera di tempat panel, jadi gambarnya tidak tertutup. Setiap bagian memakai nama yang dilihat
 * hasilnya (gelap–terang, dekat–jauh, dingin–hangat); ISO dan shutter ada di bagian Lanjutan.
 */
@Composable
fun CameraPanel(viewModel: StudioViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val cam by viewModel.cameraState.collectAsStateWithLifecycle()
    val m = cam.manual
    Column(modifier) {
        DockHeader(stringResource(R.string.cam_panel_title)) {
            if (m != ManualCamera() || cam.exposure != 0) {
                DockIcon(Icons.Outlined.RestartAlt, stringResource(R.string.cam_reset_all)) {
                    viewModel.resetManual()
                    viewModel.setExposure(0)
                }
            }
            DockIcon(Icons.Outlined.Close, stringResource(R.string.action_close), onClick = onClose)
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.S2, vertical = Dimens.S2),
            verticalArrangement = Arrangement.spacedBy(Dimens.S3),
        ) {
            if (!cam.isOpen) StatusBanner(stringResource(R.string.cam_panel_closed), YukColors.Warning)
            if (cam.lenses.size > 1) Part(R.string.cam_lens) {
                ScrollPills(
                    cam.lenses.map { stringResource(lensName(it.kind)) }, cam.lenses.indexOf(cam.selected).coerceAtLeast(0),
                    { viewModel.selectLens(cam.lenses[it]) },
                )
            }
            ZoomPart(cam, viewModel)
            BrightnessPart(cam, viewModel)
            FocusPart(cam, viewModel)
            WhitePart(cam, viewModel)
            RowGroup {
                ToggleRow(stringResource(R.string.quick_stabilization), cam.stabilization, viewModel::setStabilization)
                HairlineDivider()
                ToggleRow(stringResource(R.string.quick_torch), cam.torch, viewModel::setTorch, enabled = cam.torchAvailable)
            }
            if (cam.manualSupported) ExposurePart(cam, viewModel)
            Column { CameraPresetSection(viewModel) }
        }
    }
}

@Composable
private fun Part(title: Int, value: String? = null, content: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), style = YukType.TitleSmall, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
            if (value != null) Text(value, style = YukType.Mono, color = YukColors.TextSecondary)
        }
        content()
    }
}

/** Penggeser dengan arti di kedua ujungnya. */
@Composable
private fun EndsSlider(from: Int, to: Int, value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>) {
    YukSlider(value.coerceIn(range), onChange, valueRange = range)
    Row(Modifier.fillMaxWidth()) {
        Text(stringResource(from), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.weight(1f))
        Text(stringResource(to), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

// =============================================================== Zoom

@Composable
private fun ZoomPart(cam: CameraUiState, vm: StudioViewModel) {
    val z = cam.zoomRange
    if (z.endInclusive <= z.start) return
    Part(R.string.cam_zoom, zoomLabel(cam.zoom)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            HoldButton("−", stringResource(R.string.cam_zoom_out)) { on -> vm.zoomHold(if (on) -1 else 0) }
            // Skala perkalian, supaya jarak 1x ke 2x sama dengan 2x ke 4x.
            YukSlider(
                log2(cam.zoom.coerceIn(z)), { v -> vm.setZoom(2f.pow(v)) }, Modifier.weight(1f),
                valueRange = log2(z.start)..log2(z.endInclusive),
            )
            HoldButton("+", stringResource(R.string.cam_zoom_in)) { on -> vm.zoomHold(if (on) 1 else 0) }
        }
        Spacer(Modifier.height(Dimens.S1))
        val presets = CameraController.ZOOM_PRESETS.filter { it in z }
        ScrollPills(presets.map(::zoomLabel), presets.indexOfFirst { abs(it - cam.zoom) < it * 0.03f }, { vm.zoomTo(presets[it]) })
        Spacer(Modifier.height(Dimens.S1))
        Text(stringResource(R.string.cam_zoom_speed), style = YukType.BodySmall, color = YukColors.TextSecondary)
        Spacer(Modifier.height(4.dp))
        ScrollPills(
            listOf(R.string.cam_speed_slow, R.string.cam_speed_medium, R.string.cam_speed_fast).map { stringResource(it) },
            cam.zoomSpeed.ordinal, { vm.setZoomSpeed(ZoomSpeed.entries[it]) },
        )
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.cam_zoom_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

/** Tombol yang bekerja selama ditahan. */
@Composable
private fun HoldButton(text: String, label: String, onHold: (Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(48.dp).clip(PillShape)
            .background(if (pressed) YukColors.Accent else YukColors.Black)
            .border(1.dp, if (pressed) YukColors.Accent else YukColors.BorderStrong, PillShape)
            .semantics {
                contentDescription = label
                role = Role.Button
                // Pembaca layar tidak bisa menahan tombol: satu ketukan = satu dorongan pendek.
                onClick {
                    hold(true)
                    hold(false)
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    hold(true)
                    try {
                        awaitRelease()
                    } finally {
                        pressed = false
                        hold(false)
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) { Text(text, style = YukType.Title, color = if (pressed) YukColors.OnAccent else YukColors.TextPrimary) }
}

// =============================================================== Terang, fokus, warna

@Composable
private fun BrightnessPart(cam: CameraUiState, vm: StudioViewModel) {
    val r = cam.exposureRange
    if (r.last <= r.first) return
    val v = cam.exposure
    Part(R.string.cam_brightness, if (cam.manual.exposureManual) null else if (v > 0) "+$v" else "$v") {
        if (cam.manual.exposureManual) {
            Text(stringResource(R.string.cam_brightness_manual), style = YukType.BodySmall, color = YukColors.TextSecondary)
        } else {
            EndsSlider(R.string.cam_darker, R.string.cam_brighter, v.toFloat(), { f ->
                val i = f.roundToInt()
                if (i != v) vm.setExposure(i)
            }, r.first.toFloat()..r.last.toFloat())
        }
    }
}

@Composable
private fun FocusPart(cam: CameraUiState, vm: StudioViewModel) {
    val max = cam.minFocusDiopter
    val manual = cam.manual.focus
    val modes = listOfNotNull(R.string.cam_mode_auto, R.string.cam_focus_lock, if (max > 0f) R.string.cam_mode_manual else null)
    val now = if (manual != null) 2 else if (cam.focusLocked) 1 else 0
    Part(R.string.cam_focus, manual?.let { focusLabel(it) }) {
        ScrollPills(modes.map { stringResource(it) }, now, { i ->
            when (i) {
                0 -> {
                    if (manual != null) vm.setManual { it.copy(focus = null) }
                    vm.setFocusLocked(false)
                }
                1 -> {
                    if (manual != null) vm.setManual { it.copy(focus = null) }
                    vm.setFocusLocked(true)
                }
                else -> vm.setManual { it.copy(focus = it.focus ?: (max * 0.2f)) }
            }
        })
        Spacer(Modifier.height(4.dp))
        if (manual != null) EndsSlider(R.string.cam_far, R.string.cam_near, manual, { v -> vm.setManual { it.copy(focus = v) } }, 0f..max)
        else Text(stringResource(if (now == 1) R.string.cam_focus_lock_hint else R.string.cam_focus_auto_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

@Composable
private fun WhitePart(cam: CameraUiState, vm: StudioViewModel) {
    val kelvin = cam.manual.kelvin
    val names = listOf(
        R.string.cam_mode_auto, R.string.wb_daylight, R.string.wb_cloudy, R.string.wb_indoor, R.string.wb_fluorescent, R.string.cam_focus_lock, R.string.cam_mode_manual,
    )
    Part(R.string.cam_white, kelvin?.let { "${it}K" }) {
        ScrollPills(names.map { stringResource(it) }, if (kelvin != null) names.lastIndex else WhiteBalance.entries.indexOf(cam.whiteBalance), { i ->
            if (i == names.lastIndex) vm.setManual { it.copy(kelvin = it.kelvin ?: DEFAULT_KELVIN) }
            else {
                if (kelvin != null) vm.setManual { it.copy(kelvin = null) }
                vm.setWhiteBalance(WhiteBalance.entries[i])
            }
        })
        if (kelvin != null) {
            Spacer(Modifier.height(4.dp))
            EndsSlider(R.string.cam_cool, R.string.cam_warm, kelvin.toFloat(), { v ->
                val k = (v / 100f).roundToInt() * 100
                if (k != kelvin) vm.setManual { it.copy(kelvin = k) }
            }, MIN_KELVIN..MAX_KELVIN)
        }
    }
}

// =============================================================== Lanjutan

@Composable
private fun ExposurePart(cam: CameraUiState, vm: StudioViewModel) {
    val m = cam.manual
    var open by rememberSaveable { mutableStateOf(m.exposureManual) }
    val iso = remember(cam.isoRange) { ISO_STEPS.filter { it in cam.isoRange }.ifEmpty { listOf(cam.isoRange.first) } }
    val shutter = remember(cam.shutterRange) { SHUTTER_STEPS.filter { nsOf(it) in cam.shutterRange }.ifEmpty { listOf(DEFAULT_SHUTTER) } }
    Part(R.string.cam_advanced) {
        RowGroup {
            ToggleRow(stringResource(R.string.cam_exposure_manual), m.exposureManual, { on ->
                open = on
                vm.setManual { if (on) it.copy(iso = it.iso ?: DEFAULT_ISO, shutterNs = it.shutterNs ?: nsOf(DEFAULT_SHUTTER)) else it.copy(iso = null, shutterNs = null) }
            }, subtitle = stringResource(R.string.cam_exposure_manual_hint))
        }
        if (m.exposureManual || open) {
            val isoAt = nearest(iso, m.iso ?: DEFAULT_ISO)
            val shutterAt = nearest(shutter, (1_000_000_000.0 / (m.shutterNs ?: nsOf(DEFAULT_SHUTTER))).roundToInt())
            Spacer(Modifier.height(Dimens.S1))
            Steps("ISO", "${iso[isoAt]}", isoAt, iso.lastIndex) { i -> vm.setManual { it.copy(iso = iso[i], shutterNs = it.shutterNs ?: nsOf(DEFAULT_SHUTTER)) } }
            Text(stringResource(R.string.cam_iso_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(Dimens.S1))
            Steps(stringResource(R.string.cam_shutter), "1/${shutter[shutterAt]}", shutterAt, shutter.lastIndex) { i ->
                vm.setManual { it.copy(iso = it.iso ?: DEFAULT_ISO, shutterNs = nsOf(shutter[i])) }
            }
            Text(stringResource(R.string.cam_shutter_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
    }
}

/** Penggeser untuk daftar nilai baku. */
@Composable
private fun Steps(label: String, value: String, index: Int, last: Int, onIndex: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = YukType.Body, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
        Text(value, style = YukType.Mono, color = YukColors.TextSecondary)
    }
    if (last > 0) YukSlider(index.toFloat(), { v -> v.roundToInt().let { if (it != index) onIndex(it) } }, valueRange = 0f..last.toFloat())
}

/** Jarak fokus: diopter → meter (0 = tak hingga). */
private fun focusLabel(diopter: Float): String {
    if (diopter < 0.05f) return "∞"
    val meter = 1f / diopter
    return if (meter >= 1f) String.format(Locale.US, "%.1f m", meter) else "${(meter * 100).roundToInt()} cm"
}

fun lensName(kind: LensKind): Int = when (kind) {
    LensKind.Back -> R.string.lens_back
    LensKind.UltraWide -> R.string.lens_ultrawide
    LensKind.Tele -> R.string.lens_tele
    LensKind.Front -> R.string.lens_front
}
