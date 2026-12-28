package com.yuklive.app.feature.studio

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.CameraUiState
import com.yuklive.app.video.LensKind
import com.yuklive.app.video.ManualCamera
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class CamParam { Iso, Shutter, White, Focus, Ev, Zoom, Lens, Preset }

private val ISO_STEPS = listOf(
    50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400,
)
private val SHUTTER_STEPS = listOf(
    15, 20, 24, 25, 30, 40, 50, 60, 80, 100, 120, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500,
    3200, 4000, 5000, 6400, 8000,
)
private val KELVIN_STEPS = (2500..8000 step 100).toList()
private const val FOCUS_STEPS = 60
private const val ZOOM_STEPS = 40
private const val DEFAULT_ISO = 400
private const val DEFAULT_SHUTTER = 60
private const val DEFAULT_KELVIN = 5200

private fun nsOf(denominator: Int) = 1_000_000_000L / denominator

/**
 * Kontrol kamera manual di atas panggung, seperti aplikasi kamera profesional: baris parameter
 * (ISO, shutter, white balance, fokus, …) dan dial geser untuk parameter yang dipilih.
 */
@Composable
fun CameraPanel(cam: CameraUiState, viewModel: StudioViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var param by rememberSaveable { mutableStateOf(CamParam.Iso) }
    val m = cam.manual
    val auto = stringResource(R.string.cam_auto)
    val lens = cam.selected?.let { stringResource(if (it.kind == LensKind.UltraWide) R.string.lens_ultrawide_short else lensName(it.kind)) } ?: "-"
    val shutterNow = m.shutterNs?.let { (1_000_000_000.0 / it).roundToInt() }

    Column(modifier.background(YukColors.Overlay).clickable(enabled = false) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (!cam.isOpen) {
                    Text(
                        stringResource(R.string.cam_panel_closed), style = YukType.BodySmall, color = YukColors.Warning,
                        modifier = Modifier.padding(horizontal = Dimens.S2, vertical = 10.dp),
                    )
                } else {
                    ParamDial(param, cam, viewModel)
                }
            }
            if (m != ManualCamera()) {
                Text(
                    stringResource(R.string.cam_reset_all).uppercase(), style = YukType.LabelSmall, color = YukColors.AccentSoft,
                    modifier = Modifier.clickable(onClick = viewModel::resetManual).padding(horizontal = 10.dp, vertical = 18.dp),
                )
            }
            DockIcon(Icons.Outlined.Close, stringResource(R.string.action_close), onClick = onClose)
        }
        // Delapan parameter dibagi rata kalau muat; di layar sempit bisa digeser.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fits = maxWidth / 8 >= 58.dp
            val cell = if (fits) Modifier.width(maxWidth / 8) else Modifier.widthIn(min = 66.dp)
            Row(if (fits) Modifier else Modifier.horizontalScroll(rememberScrollState())) {
                ParamCell(cell, "ISO", if (m.exposureManual) "${m.iso ?: DEFAULT_ISO}" else auto, m.exposureManual, param == CamParam.Iso) { param = CamParam.Iso }
                ParamCell(
                    cell, stringResource(R.string.cam_shutter), if (m.exposureManual) "1/${shutterNow ?: DEFAULT_SHUTTER}" else auto,
                    m.exposureManual, param == CamParam.Shutter,
                ) { param = CamParam.Shutter }
                ParamCell(cell, "WB", m.kelvin?.let { "${it}K" } ?: auto, m.kelvin != null, param == CamParam.White) { param = CamParam.White }
                ParamCell(
                    cell, stringResource(R.string.cam_focus), m.focus?.let { focusLabel(it) } ?: auto, m.focus != null, param == CamParam.Focus,
                ) { param = CamParam.Focus }
                ParamCell(cell, "EV", if (cam.exposure > 0) "+${cam.exposure}" else "${cam.exposure}", cam.exposure != 0, param == CamParam.Ev) { param = CamParam.Ev }
                ParamCell(cell, "ZOOM", String.format(Locale.US, "%.1fx", cam.zoom), false, param == CamParam.Zoom) { param = CamParam.Zoom }
                ParamCell(cell, stringResource(R.string.cam_lens), lens, false, param == CamParam.Lens) { param = CamParam.Lens }
                ParamCell(cell, "PRESET", "···", false, param == CamParam.Preset) { param = CamParam.Preset }
            }
        }
    }
}

@Composable
private fun ParamCell(modifier: Modifier, label: String, value: String, manual: Boolean, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier
            .height(48.dp)
            .background(if (selected) YukColors.Border else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label.uppercase(), style = YukType.LabelSmall, color = YukColors.TextSecondary, maxLines = 1)
        Text(value, style = YukType.BodySmall, color = if (manual) YukColors.AccentSoft else YukColors.TextPrimary, maxLines = 1)
    }
}

/** Dial untuk parameter terpilih, atau pesan kalau kamera tidak mendukungnya. */
@Composable
private fun ParamDial(param: CamParam, cam: CameraUiState, vm: StudioViewModel) {
    val m = cam.manual
    fun nearest(list: List<Int>, v: Int) = list.indices.minByOrNull { abs(list[it] - v) } ?: 0
    when (param) {
        CamParam.Iso -> {
            val steps = remember(cam.isoRange) { ISO_STEPS.filter { it in cam.isoRange }.ifEmpty { listOf(cam.isoRange.first) } }
            Dial(
                supported = cam.manualSupported, auto = !m.exposureManual,
                onAuto = { vm.setManual { it.copy(iso = null, shutterNs = null) } },
                count = steps.size, index = nearest(steps, m.iso ?: DEFAULT_ISO), label = { "${steps[it]}" }, name = "ISO",
            ) { i -> vm.setManual { it.copy(iso = steps[i], shutterNs = it.shutterNs ?: nsOf(DEFAULT_SHUTTER)) } }
        }
        CamParam.Shutter -> {
            val steps = remember(cam.shutterRange) {
                SHUTTER_STEPS.filter { nsOf(it) in cam.shutterRange }.ifEmpty { listOf(DEFAULT_SHUTTER) }
            }
            val now = (1_000_000_000.0 / (m.shutterNs ?: nsOf(DEFAULT_SHUTTER))).roundToInt()
            Dial(
                supported = cam.manualSupported, auto = !m.exposureManual,
                onAuto = { vm.setManual { it.copy(iso = null, shutterNs = null) } },
                count = steps.size, index = nearest(steps, now), label = { "1/${steps[it]}" }, name = stringResource(R.string.cam_shutter),
            ) { i -> vm.setManual { it.copy(iso = it.iso ?: DEFAULT_ISO, shutterNs = nsOf(steps[i])) } }
        }
        CamParam.White -> Dial(
            supported = true, auto = m.kelvin == null, onAuto = { vm.setManual { it.copy(kelvin = null) } },
            count = KELVIN_STEPS.size, index = nearest(KELVIN_STEPS, m.kelvin ?: DEFAULT_KELVIN), label = { "${KELVIN_STEPS[it]}K" }, name = "White balance",
        ) { i -> vm.setManual { it.copy(kelvin = KELVIN_STEPS[i]) } }
        CamParam.Focus -> {
            val max = cam.minFocusDiopter
            Dial(
                supported = max > 0f, auto = m.focus == null, onAuto = { vm.setManual { it.copy(focus = null) } },
                count = FOCUS_STEPS + 1, index = if (max > 0f) ((m.focus ?: 0f) / max * FOCUS_STEPS).roundToInt() else 0,
                label = { focusLabel(max * it / FOCUS_STEPS) }, name = stringResource(R.string.cam_focus),
            ) { i -> vm.setManual { it.copy(focus = max * i / FOCUS_STEPS) } }
        }
        CamParam.Ev -> {
            val r = cam.exposureRange
            if (m.exposureManual) DialNote(R.string.cam_ev_needs_auto)
            else Dial(
                supported = r.last > r.first, auto = cam.exposure == 0, onAuto = { vm.setExposure(0) },
                count = r.last - r.first + 1, index = cam.exposure - r.first,
                label = { val v = r.first + it; if (v > 0) "+$v" else "$v" }, name = "EV",
            ) { i -> vm.setExposure(r.first + i) }
        }
        CamParam.Zoom -> {
            val z = cam.zoomRange
            // Skala perkalian, supaya langkah 1x→2x terasa sama dengan 2x→4x.
            val ratio = (z.endInclusive / z.start).toDouble()
            fun at(i: Int) = (z.start * Math.pow(ratio, i / ZOOM_STEPS.toDouble())).toFloat()
            val now = if (ratio > 1.0) (Math.log((cam.zoom / z.start).toDouble()) / Math.log(ratio) * ZOOM_STEPS).roundToInt() else 0
            Dial(
                supported = ratio > 1.0, auto = null, onAuto = {}, count = ZOOM_STEPS + 1, index = now,
                label = { String.format(Locale.US, "%.1fx", at(it)) }, name = "Zoom",
            ) { i -> vm.setZoom(at(i)) }
        }
        CamParam.Lens -> PillRow {
            ScrollPills(cam.lenses.map { stringResource(lensName(it.kind)) }, cam.lenses.indexOf(cam.selected).coerceAtLeast(0), { vm.selectLens(cam.lenses[it]) })
        }
        CamParam.Preset -> {
            val presets by vm.cameraPresets.collectAsStateWithLifecycle()
            val name = presetName(m, presets.size + 1)
            PillRow {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(R.string.cam_preset_quick_save), onClick = { vm.saveCameraPreset(name) }, height = 36.dp)
                    presets.forEach { p ->
                        PillButton(p.name, onClick = { vm.applyCameraPreset(p) }, variant = PillVariant.Secondary, height = 36.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PillRow(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(DIAL_HEIGHT).padding(horizontal = Dimens.S2), contentAlignment = Alignment.CenterStart) { content() }
}

@Composable
private fun DialNote(text: Int) {
    Box(Modifier.fillMaxWidth().height(DIAL_HEIGHT).padding(horizontal = Dimens.S2), contentAlignment = Alignment.CenterStart) {
        Text(stringResource(text), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

private val DIAL_HEIGHT = 60.dp

/**
 * Penggaris geser: geser ke kiri/kanan untuk mengubah nilai, satu garis = satu langkah.
 * [auto] null = parameter tanpa mode otomatis.
 */
@Composable
private fun Dial(
    supported: Boolean,
    auto: Boolean?,
    onAuto: () -> Unit,
    count: Int,
    index: Int,
    label: (Int) -> String,
    name: String,
    onIndex: (Int) -> Unit,
) {
    if (!supported) {
        DialNote(R.string.cam_param_unsupported)
        return
    }
    val safe = index.coerceIn(0, (count - 1).coerceAtLeast(0))
    val current by rememberUpdatedState(safe)
    val change by rememberUpdatedState(onIndex)
    val last by rememberUpdatedState(count - 1)
    val haptic = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    var drag by remember { mutableFloatStateOf(0f) }
    val small = YukType.LabelSmall

    Row(Modifier.fillMaxWidth().height(DIAL_HEIGHT).padding(horizontal = Dimens.S1), verticalAlignment = Alignment.CenterVertically) {
        if (auto != null) {
            PillButton(
                stringResource(R.string.cam_auto), onClick = onAuto, height = 40.dp,
                variant = if (auto) PillVariant.Primary else PillVariant.Secondary,
            )
            Spacer(Modifier.width(10.dp))
        }
        Canvas(
            Modifier
                .weight(1f)
                .height(DIAL_HEIGHT)
                .clipToBounds()
                .semantics {
                    contentDescription = name
                    stateDescription = label(safe)
                    progressBarRangeInfo = ProgressBarRangeInfo(safe.toFloat(), 0f..last.coerceAtLeast(1).toFloat(), (last - 1).coerceAtLeast(0))
                    setProgress { v ->
                        onIndex(v.roundToInt().coerceIn(0, last))
                        true
                    }
                }
                .pointerInput(Unit) {
                    val step = 12.dp.toPx()
                    var target = 0
                    detectHorizontalDragGestures(
                        onDragStart = {
                            target = current
                            drag = 0f
                        },
                        onDragEnd = { drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { change0, dx ->
                        change0.consume()
                        drag -= dx
                        val moved = (drag / step).toInt()
                        if (moved != 0) {
                            drag -= moved * step
                            val next = (target + moved).coerceIn(0, last)
                            if (next != target) {
                                target = next
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                change(next)
                            }
                        }
                    }
                },
        ) {
            val step = 12.dp.toPx()
            val cx = size.width / 2
            val base = size.height - 6.dp.toPx()
            val reach = (cx / step).toInt() + 1
            for (i in (safe - reach).coerceAtLeast(0)..(safe + reach).coerceAtMost(count - 1)) {
                val x = cx + (i - safe) * step - drag
                val major = i % 5 == 0
                val fade = (1f - abs(x - cx) / cx).coerceIn(0.15f, 1f)
                drawLine(
                    YukColors.TextPrimary.copy(alpha = fade * if (major) 0.9f else 0.45f),
                    Offset(x, base), Offset(x, base - (if (major) 14.dp else 8.dp).toPx()), strokeWidth = 1.5.dp.toPx(),
                )
            }
            // Penunjuk tengah + nilai sekarang.
            drawLine(YukColors.Accent, Offset(cx, base + 2.dp.toPx()), Offset(cx, base - 22.dp.toPx()), strokeWidth = 3.dp.toPx())
            val text = measurer.measure(label(safe), small.copy(color = if (auto == true) YukColors.TextSecondary else YukColors.TextPrimary))
            drawText(text, topLeft = Offset(cx - text.size.width / 2f, 4.dp.toPx()))
        }
    }
}

/** Jarak fokus: diopter → meter (0 = tak hingga). */
private fun focusLabel(diopter: Float): String {
    if (diopter < 0.05f) return "∞"
    val meter = 1f / diopter
    return if (meter >= 1f) String.format(Locale.US, "%.1f m", meter) else "${(meter * 100).roundToInt()} cm"
}

/** Nama preset otomatis dari nilainya, mis. "400 · 1/60 · 5200K". */
private fun presetName(m: ManualCamera, number: Int): String =
    listOfNotNull(
        m.iso?.let { "$it" },
        m.shutterNs?.let { "1/${(1_000_000_000.0 / it).roundToInt()}" },
        m.kelvin?.let { "${it}K" },
        m.focus?.let { focusLabel(it) },
    ).joinToString(" · ").ifEmpty { "Preset $number" }

fun lensName(kind: LensKind): Int = when (kind) {
    LensKind.Back -> R.string.lens_back
    LensKind.UltraWide -> R.string.lens_ultrawide
    LensKind.Tele -> R.string.lens_tele
    LensKind.Front -> R.string.lens_front
}
