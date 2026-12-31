package com.yuklive.app.feature.devicetest

import androidx.compose.ui.platform.LocalConfiguration
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yuklive.app.R
import com.yuklive.app.core.device.BackgroundAccess
import com.yuklive.app.core.device.DeviceReport
import com.yuklive.app.core.device.DeviceTester
import com.yuklive.app.core.device.SettingsAdvice
import com.yuklive.app.core.device.TestMode
import com.yuklive.app.core.device.TestNeed
import com.yuklive.app.core.device.TestStep
import com.yuklive.app.core.device.advice
import com.yuklive.app.core.settings.Resolution
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.feature.studio.StudioSheet
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.bitrateLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.core.destination.DestinationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Tes yang sedang berjalan atau baru selesai. */
data class TestRun(
    val need: TestNeed,
    val step: TestStep,
    val part: Float,
    val report: DeviceReport,
    /** Terisi setelah selesai. */
    val advice: SettingsAdvice? = null,
)

@HiltViewModel
class DeviceTestViewModel @Inject constructor(
    private val tester: DeviceTester,
    private val engine: StreamEngine,
    private val settings: SettingsRepository,
    private val destinations: DestinationRepository,
) : ViewModel() {
    val report: StateFlow<DeviceReport?> = tester.report
    val mode: StateFlow<TestMode> = tester.mode
    val live = engine.state
    fun setMode(m: TestMode) = tester.setMode(m)

    private val _run = MutableStateFlow<TestRun?>(null)
    val run: StateFlow<TestRun?> = _run.asStateFlow()
    private var job: Job? = null

    init {
        // Live yang sering terputus: internetnya diperiksa lagi sebelum live berikutnya.
        viewModelScope.launch { engine.lastSession.filterNotNull().collect { if (it.reconnects > 1) tester.noteTrouble() } }
    }

    /** Yang perlu dites sebelum GO LIVE. Selama merekam tidak dites, supaya rekamannya tidak tersendat. */
    fun due(local: Boolean): TestNeed = if (engine.state.value.let { it.recording || it.isActive }) TestNeed.None else tester.due(local)

    fun start(need: TestNeed) {
        job?.cancel()
        _run.value = first(need).copy(report = tester.report.value ?: DeviceReport())
        job = viewModelScope.launch {
            val report = tester.run(need) { step, part, sofar -> _run.value = TestRun(need, step, part, sofar) }
            val warm = tester.isWarm(engine.state.value.device)
            _run.value = TestRun(need, TestStep.Internet, 1f, report, report.advice(settings.current(), warm, local = !need.internet, targets = destinations.current().targets.size.coerceAtLeast(1)))
        }
    }

    fun stop() {
        job?.cancel()
        _run.value = null
    }

    /** Simpan setelan yang disarankan, lalu tunggu encoder memakainya sebelum [then]. */
    fun apply(advice: SettingsAdvice, then: () -> Unit) {
        viewModelScope.launch {
            settings.update(advice::applyTo)
            withTimeoutOrNull(2_000) { engine.state.first { advice.matches(it.settings) } }
            then()
        }
    }
}

private fun first(need: TestNeed) = TestRun(need, if (need.phone) TestStep.Encoder else TestStep.Internet, 0f, DeviceReport())

/** "1080p · 30 fps" */
private fun format(r: Resolution, fps: Int) = "${r.label} · $fps fps"

/**
 * Tes HP lalu saran setelan.
 * @param forLive dibuka dari tombol GO LIVE; [onGo] meneruskan ke siaran.
 */
@Composable
fun DeviceTestSheet(need: TestNeed, vm: DeviceTestViewModel, forLive: Boolean, onDismiss: () -> Unit, onGo: () -> Unit = {}) {
    val run by vm.run.collectAsStateWithLifecycle()
    val engine by vm.live.collectAsStateWithLifecycle()
    LaunchedEffect(need) { vm.start(need) }
    val close = {
        vm.stop()
        onDismiss()
    }
    StudioSheet(stringResource(if (forLive) R.string.test_title_live else R.string.test_title), onDismiss = close) {
        val now = run
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.S2)) {
            val advice = now?.advice
            if (now == null || advice == null) {
                Steps(now ?: first(need))
                PillButton(
                    stringResource(if (forLive) R.string.test_skip else R.string.action_cancel), modifier = Modifier.fillMaxWidth(), variant = PillVariant.Secondary,
                    onClick = {
                        vm.stop()
                        if (forLive) onGo() else onDismiss()
                    },
                )
                return@Column
            }
            Facts(now.report)
            // Di layar mendatar tempatnya pendek: dua kolom, supaya tombolnya terlihat tanpa digulir.
            if (LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S2)) {
                Suggestion(advice, engine.settings, Modifier.weight(1f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.S2)) {
                    Notes(advice)
                    BackgroundRow()
                }
            } else {
                Suggestion(advice, engine.settings)
                Notes(advice)
                BackgroundRow()
            }
            val same = advice.matches(engine.settings)
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                if (forLive) {
                    if (!same) PillButton(stringResource(R.string.test_keep), onClick = {
                        vm.stop()
                        onGo()
                    }, variant = PillVariant.Secondary, modifier = Modifier.weight(1f))
                    PillButton(stringResource(if (same) R.string.test_go else R.string.test_apply_go), onClick = {
                        vm.apply(advice) {
                            vm.stop()
                            onGo()
                        }
                    }, modifier = Modifier.weight(1f))
                } else {
                    PillButton(stringResource(R.string.action_close), onClick = close, variant = PillVariant.Secondary, modifier = Modifier.weight(1f))
                    if (!same) PillButton(stringResource(R.string.test_apply), onClick = { vm.apply(advice, close) }, modifier = Modifier.weight(1f), enabled = !engine.isActive)
                }
            }
        }
    }
}

@Composable
private fun Steps(run: TestRun) {
    val r = run.report
    val need = run.need
    val steps = TestStep.entries.filter { if (it == TestStep.Internet) need.internet else need.phone }
    val at = steps.indexOf(run.step).coerceAtLeast(0)
    // Bilah kemajuan: tes internet memakan waktu paling lama.
    val phone = if (!need.phone) 0f else if (need.internet) 0.4f else 1f
    val total = when (run.step) {
        TestStep.Encoder -> phone * 0.9f * run.part
        TestStep.Camera -> phone * 0.95f
        TestStep.Internet -> phone + (1f - phone) * run.part
    }
    Box(Modifier.fillMaxWidth().height(3.dp).background(YukColors.Border)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(total.coerceIn(0.02f, 1f)).background(YukColors.Accent))
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (need.phone) Text(listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL, "· Android ${Build.VERSION.RELEASE}").joinToString(" "),
            style = YukType.BodySmall, color = YukColors.TextSecondary)
        steps.forEachIndexed { i, step ->
            StepRow(
                when (step) {
                    TestStep.Encoder -> Icons.Outlined.Memory
                    TestStep.Camera -> Icons.Outlined.CameraAlt
                    TestStep.Internet -> Icons.Outlined.CloudUpload
                },
                stringResource(
                    when (step) {
                        TestStep.Encoder -> R.string.test_step_encoder
                        TestStep.Camera -> R.string.test_step_camera
                        TestStep.Internet -> R.string.test_step_internet
                    },
                ),
                value = when {
                    i > at -> ""
                    i == at -> stringResource(R.string.test_running)
                    step == TestStep.Encoder -> encoderText(r)
                    else -> cameraText(r)
                },
                done = i < at,
            )
        }
    }
}

@Composable
private fun StepRow(icon: ImageVector, title: String, value: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (done) Icons.Outlined.CheckCircle else icon, null, tint = if (done) YukColors.Success else YukColors.TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, style = YukType.Body, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
        Text(value, style = YukType.Mono, color = YukColors.TextSecondary)
    }
}

@Composable
private fun encoderText(r: DeviceReport): String = stringResource(R.string.test_encoder_value, if (r.fullHd > 0) "1080p" else "720p", if (r.fullHd > 0) r.fullHd else r.hd)

@Composable
private fun cameraText(r: DeviceReport): String = stringResource(if (r.camera60) R.string.test_camera_60 else R.string.test_camera_30)

@Composable
private fun uploadText(r: DeviceReport): String? = r.uploadKbps?.let { String.format(Locale.getDefault(), "%.1f Mbps", it / 1000f) }

/** Hasil ukur dalam satu baris. */
@Composable
private fun Facts(r: DeviceReport) {
    val facts = listOfNotNull(
        if (r.measured) stringResource(R.string.test_step_encoder) + " " + encoderText(r) else null,
        if (r.measured) stringResource(R.string.test_step_camera) + " " + cameraText(r) else null,
        uploadText(r)?.let { stringResource(R.string.test_upload_value, it) },
    )
    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

@Composable
private fun Suggestion(advice: SettingsAdvice, s: StreamSettings, modifier: Modifier = Modifier) {
    val same = advice.matches(s)
    Column(
        modifier.fillMaxWidth().background(YukColors.Black).border(1.dp, YukColors.Accent).padding(Dimens.S2),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        YukLabel(stringResource(if (same) R.string.test_already_good else R.string.test_suggested), color = YukColors.AccentSoft)
        Text(format(advice.resolution, advice.fps), style = YukType.Headline, color = YukColors.TextPrimary)
        Text(stringResource(R.string.test_bitrates, bitrateLabel(advice.videoKbps), bitrateLabel(advice.recordKbps)), style = YukType.Body, color = YukColors.TextSecondary)
        if (!same) Text(
            stringResource(R.string.test_current, format(s.resolution, s.fps), bitrateLabel(s.videoBitrateKbps)),
            style = YukType.BodySmall, color = YukColors.TextSecondary,
        )
    }
}

/** Alasan di balik sarannya. */
@Composable
private fun Notes(advice: SettingsAdvice) {
    val notes = advice.notes.map {
        stringResource(
            when (it) {
                SettingsAdvice.Note.Warm -> R.string.test_note_warm
                SettingsAdvice.Note.NoInternet -> R.string.test_note_no_internet
                SettingsAdvice.Note.SlowInternet -> R.string.test_note_slow
                SettingsAdvice.Note.WeakPhone -> R.string.test_note_weak
            },
        )
    } + listOfNotNull(advice.upTo?.let { (res, fps) -> stringResource(R.string.test_note_up_to, format(res, fps)) })
    if (notes.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        notes.forEach { Text(it, style = YukType.BodySmall, color = YukColors.TextSecondary) }
    }
}

/** Ajakan memberi izin bekerja di layar belakang; hilang setelah diizinkan. */
@Composable
fun BackgroundRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(BackgroundAccess.allowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = BackgroundAccess.allowed(context)
        onPauseOrDispose { }
    }
    if (allowed) return
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.background_hint), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Dimens.S1))
        PillButton(stringResource(R.string.background_allow), onClick = { BackgroundAccess.ask(context) }, variant = PillVariant.Secondary, height = 36.dp)
    }
}

/** Bagian Pengaturan: hasil tes terakhir, tes sekarang, dan kapan tesnya berjalan sendiri. */
@Composable
fun DeviceTestSettings(vm: DeviceTestViewModel) {
    val report by vm.report.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val engine by vm.live.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    if (open) DeviceTestSheet(TestNeed.Full, vm, forLive = false, onDismiss = { open = false })
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.S2, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.test_title), style = YukType.Body, color = YukColors.TextPrimary)
                val r = report
                val line = if (r == null) stringResource(R.string.test_hint) else listOfNotNull(
                    if (r.measured) encoderText(r) else null, uploadText(r)?.let { stringResource(R.string.test_upload_value, it) },
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(r.testedAt)),
                ).joinToString(" · ")
                Text(line, style = YukType.BodySmall, color = YukColors.TextSecondary)
            }
            Spacer(Modifier.width(Dimens.S1))
            PillButton(stringResource(R.string.test_run), onClick = { open = true }, variant = PillVariant.Secondary, height = 36.dp, enabled = !engine.isActive && !engine.recording)
        }
        YukLabel(stringResource(R.string.test_when))
        ScrollPills(listOf(R.string.test_when_auto, R.string.test_when_always, R.string.settings_off).map { stringResource(it) }, mode.ordinal, { vm.setMode(TestMode.entries[it]) })
        if (mode == TestMode.Auto) Text(stringResource(R.string.test_when_auto_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        BackgroundRow()
    }
}
