package com.yuklive.app.feature.settings

import com.yuklive.app.core.Edition
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yuklive.app.BuildConfig
import com.yuklive.app.R
import com.yuklive.app.ai.BuiltInAi
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.device.EncoderSupport
import com.yuklive.app.core.diagnostics.CrashReporter
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.settings.Corner
import com.yuklive.app.core.settings.Resolution
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.Warn
import com.yuklive.app.core.settings.VideoCodecOption
import com.yuklive.app.core.youtube.YouTubeApi
import com.yuklive.app.feature.ai.AiQuotaCard
import com.yuklive.app.feature.ai.AiViewModel
import com.yuklive.app.feature.ai.SessionContent
import com.yuklive.app.feature.devicetest.DeviceTestSettings
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.feature.license.proLabel
import com.yuklive.app.feature.studio.StudioSheet
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.stream.RecordingStore
import com.yuklive.app.stream.SessionHistory
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.ui.components.AppLogo
import com.yuklive.app.ui.components.BitrateField
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScreenHeader
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.formatDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val engine: StreamEngine,
    private val history: SessionHistory,
    private val destinationRepo: DestinationRepository,
    private val overlay: OverlayRepository,
    private val license: LicenseManager,
    private val youtube: YouTubeApi,
    val recordings: RecordingStore,
) : ViewModel() {
    private val _keyCheck = MutableStateFlow(KeyCheck())
    val keyCheck: StateFlow<KeyCheck> = _keyCheck

    fun checkYouTubeKey(key: String) {
        viewModelScope.launch {
            _keyCheck.value = KeyCheck(busy = true)
            _keyCheck.value = KeyCheck(problem = youtube.checkKey(key).orEmpty())
        }
    }

    /** 0 = landscape, 1 = portrait, 2 = keduanya. Kotak di semua scene ikut menyesuaikan supaya gambarnya tidak gepeng. */
    fun setOrientation(now: StreamSettings, choice: Int) {
        val next = when (choice) {
            2 -> now.copy(orientation = StreamOrientation.Landscape, dualOutput = true)
            else -> now.copy(orientation = StreamOrientation.entries[choice], dualOutput = false)
        }
        overlay.reshape(now.outputWidth / now.outputHeight.toFloat(), next.outputWidth / next.outputHeight.toFloat())
        update { it.copy(orientation = next.orientation, dualOutput = next.dualOutput) }
    }

    val sessions = history.items
    val destinations = destinationRepo.state.map { it.destinations }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun clearSessions() = history.clear()

    val settings: StateFlow<StreamSettings> = combine(repo.settings, license.state) { s, _ -> license.limit(s) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StreamSettings())
    val live: StateFlow<Boolean> = engine.state.map { it.isActive }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Bitrate siaran; saat live langsung berlaku tanpa memutus siaran. */
    fun setBitrate(kbps: Int) = engine.setLiveBitrate(kbps)

    fun update(transform: (StreamSettings) -> StreamSettings) {
        viewModelScope.launch { repo.update(transform) }
    }
}

private val LanguageTags = listOf("id", "en")
private const val DEVELOPER_SITE = "https://wartamimi.web.id"

@Composable
fun SettingsScreen(
    onOpenLicense: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    val locked = live
    val license = LocalLicense.current
    val ai: AiViewModel = hiltViewModel()
    var openSession by remember { mutableStateOf<Long?>(null) }
    openSession?.let { startedAt ->
        StudioSheet(stringResource(R.string.ai_session_title), onDismiss = { openSession = null }) {
            SessionContent(startedAt, ai)
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.screen_settings))
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding),
        ) {
            if (locked) {
                StatusBanner(stringResource(R.string.settings_locked_live), YukColors.Warning)
            }

            // ---------------- Lisensi
            Spacer(Modifier.height(Dimens.S1))
            LicenseRow(onOpenLicense)

            // ---------------- Tema
            SettingsSection(stringResource(R.string.settings_section_look))
            ThemePicker()

            // ---------------- Video
            SettingsSection(stringResource(R.string.settings_section_video))
            SettingsCard {
                val resolutions = EncoderSupport.supportedResolutions()
                Field(stringResource(R.string.settings_resolution)) {
                    ScrollPills(
                        resolutions.map { if (it == Resolution.UHD4K) proLabel(it.label) else it.label }, resolutions.indexOf(s.resolution).coerceAtLeast(0),
                        { i ->
                            val r = resolutions[i]
                            val use = { viewModel.update { it.withFormat(r, it.fps) } }
                            if (r == Resolution.UHD4K) license.need(ProFeature.Uhd, use) else use()
                        },
                        enabled = !locked,
                    )
                }
                FieldDivider()
                Field(stringResource(R.string.settings_orientation)) {
                    // Horizontal saja, Vertikal saja, atau Keduanya (16:9 + 9:16 sekaligus).
                    SegmentedPills(
                        listOf(
                            stringResource(R.string.orientation_landscape), stringResource(R.string.orientation_portrait),
                            proLabel(stringResource(R.string.orientation_both)),
                        ),
                        if (s.dualOutput) 2 else s.orientation.ordinal,
                        { i -> if (i == 2) license.need(ProFeature.Both) { viewModel.setOrientation(s, i) } else viewModel.setOrientation(s, i) },
                        enabled = !locked, wrap = true,
                    )
                    if (s.dualOutput) {
                        Spacer(Modifier.height(Dimens.S1))
                        Text(stringResource(R.string.dual_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                        Spacer(Modifier.height(Dimens.S1))
                        val dests by viewModel.destinations.collectAsStateWithLifecycle()
                        Text(stringResource(R.string.dual_vertical_dest), style = YukType.LabelSmall, color = YukColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        if (dests.isEmpty()) {
                            Text(stringResource(R.string.dual_no_dest), style = YukType.BodySmall, color = YukColors.Warning)
                        } else {
                            ScrollPills(
                                dests.map { it.name },
                                dests.indexOfFirst { it.id == s.verticalDestinationId },
                                { i -> viewModel.update { it.copy(verticalDestinationId = dests[i].id) } },
                                enabled = !locked,
                            )
                        }
                    }
                }
                FieldDivider()
                Field(stringResource(R.string.settings_fps)) {
                    SegmentedPills(StreamSettings.FpsOptions.map { "$it fps" }, StreamSettings.FpsOptions.indexOf(s.fps).coerceAtLeast(0), { i ->
                        val f = StreamSettings.FpsOptions[i]
                        viewModel.update { it.withFormat(it.resolution, f) }
                    }, enabled = !locked, wrap = true)
                    if (s.fps > 30) {
                        Spacer(Modifier.height(Dimens.S1))
                        Text(stringResource(R.string.settings_fps_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                    }
                }
                FieldDivider()
                val recommended = StreamSettings.recommendedBitrate(s.resolution, s.fps)
                Field(stringResource(R.string.settings_video_bitrate)) {
                    // Boleh diganti kapan saja, juga saat live.
                    BitrateField(
                        s.videoBitrateKbps, viewModel::setBitrate, StreamSettings.BitrateOptions,
                        StreamSettings.MinVideoBitrate..StreamSettings.MaxVideoBitrate, recommended,
                    )
                    Spacer(Modifier.height(Dimens.S1))
                    val outputs = if (s.dualOutput) 2 else 1
                    Text(
                        stringResource(
                            R.string.settings_bitrate_need, Math.round(s.videoBitrateKbps * 1.4f * outputs / 1000f).coerceAtLeast(1),
                            EncoderSupport.dataPerHour(s.videoBitrateKbps * outputs, s.audioBitrateKbps * outputs),
                        ),
                        style = YukType.BodySmall, color = YukColors.TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(Dimens.S2))
            SettingsCard {
                DeviceTestSettings(hiltViewModel())
                Advanced {
                    Field(stringResource(R.string.settings_codec)) {
                        ScrollPills(VideoCodecOption.entries.map { it.label }, s.codec.ordinal, { i ->
                            viewModel.update { it.copy(codec = VideoCodecOption.entries[i]) }
                        }, enabled = !locked)
                    }
                    FieldDivider()
                    Field(stringResource(R.string.settings_keyframe)) {
                        ScrollPills(StreamSettings.KeyframeOptions.map { "$it s" }, StreamSettings.KeyframeOptions.indexOf(s.keyframeSec).coerceAtLeast(0), { i ->
                            viewModel.update { it.copy(keyframeSec = StreamSettings.KeyframeOptions[i]) }
                        }, enabled = !locked)
                    }
                    FieldDivider()
                    ToggleRow(stringResource(R.string.quick_adaptive), s.adaptiveBitrate, { on -> viewModel.update { it.copy(adaptiveBitrate = on) } },
                        subtitle = stringResource(R.string.quick_adaptive_hint))
                    if (s.adaptiveBitrate) {
                        FieldDivider()
                        Field(stringResource(R.string.settings_min_bitrate)) {
                            val opts = listOf(400, 600, 1000, 1500, 2500)
                            ScrollPills(opts.map { "$it kbps" }, opts.indexOf(s.minBitrateKbps).coerceAtLeast(0), { i ->
                                viewModel.update { it.copy(minBitrateKbps = opts[i]) }
                            })
                            Text(stringResource(R.string.settings_min_bitrate_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                        }
                    }
                }
            }

            // ---------------- Audio
            SettingsSection(stringResource(R.string.settings_section_audio))
            SettingsCard {
                Advanced(value = "${s.audioBitrateKbps} kbps · ${s.sampleRate / 1000.0} kHz") {
                    Field(stringResource(R.string.settings_audio_bitrate)) {
                        ScrollPills(StreamSettings.AudioBitrateOptions.map { "$it kbps" },
                            StreamSettings.AudioBitrateOptions.indexOf(s.audioBitrateKbps).coerceAtLeast(0), { i ->
                                viewModel.update { it.copy(audioBitrateKbps = StreamSettings.AudioBitrateOptions[i]) }
                            }, enabled = !locked)
                    }
                    FieldDivider()
                    Field(stringResource(R.string.settings_sample_rate)) {
                        ScrollPills(StreamSettings.SampleRateOptions.map { "${it / 1000.0} kHz" },
                            StreamSettings.SampleRateOptions.indexOf(s.sampleRate).coerceAtLeast(0), { i ->
                                viewModel.update { it.copy(sampleRate = StreamSettings.SampleRateOptions[i]) }
                            }, enabled = !locked)
                    }
                    FieldDivider()
                    ToggleRow(stringResource(R.string.settings_stereo), s.stereo, { on -> viewModel.update { it.copy(stereo = on) } }, enabled = !locked)
                }
            }

            // ---------------- Penyimpanan
            SettingsSection(stringResource(R.string.settings_section_storage))
            RowGroup {
                ToggleRow(stringResource(R.string.quick_record), s.recordLocally, { on -> viewModel.update { it.copy(recordLocally = on) } },
                    subtitle = stringResource(R.string.quick_record_hint))
                HairlineDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.record_bitrate), style = YukType.Body, color = YukColors.TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    BitrateField(
                        s.recordBitrateKbps, { v -> viewModel.update { it.copy(recordBitrateKbps = v) } }, StreamSettings.RecordBitrateOptions,
                        1_000..StreamSettings.MaxRecordBitrate, StreamSettings.recommendedRecordBitrate(s.resolution, s.fps), enabled = !locked,
                    )
                    Spacer(Modifier.height(6.dp))
                    val split = s.recordBitrateKbps > s.videoBitrateKbps && s.splitRecordLoad <= EncoderSupport.pixelBudget
                    Text(
                        stringResource(
                            if (split || s.recordBitrateKbps <= s.videoBitrateKbps) R.string.record_bitrate_hint else R.string.record_bitrate_shared,
                            EncoderSupport.dataPerHour(maxOf(s.recordBitrateKbps, s.videoBitrateKbps), s.audioBitrateKbps),
                        ),
                        style = YukType.BodySmall, color = YukColors.TextSecondary,
                    )
                }
                HairlineDivider()
                ToggleRow(proLabel(stringResource(R.string.settings_clean_record)), s.cleanRecord,
                    { on -> if (on) license.need(ProFeature.CleanRecord) { viewModel.update { it.copy(cleanRecord = true) } } else viewModel.update { it.copy(cleanRecord = false) } },
                    subtitle = stringResource(R.string.settings_clean_record_hint), enabled = !locked)
                if (s.cleanRecord) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.settings_clean_bitrate), style = YukType.LabelSmall, color = YukColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        ScrollPills(StreamSettings.CleanBitrateOptions.map { "${it / 1000} Mbps" },
                            StreamSettings.CleanBitrateOptions.indexOf(s.cleanBitrateKbps).coerceAtLeast(0), { i ->
                                viewModel.update { it.copy(cleanBitrateKbps = StreamSettings.CleanBitrateOptions[i]) }
                            }, enabled = !locked)
                    }
                }
                HairlineDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.settings_replay), style = YukType.Body, color = YukColors.TextPrimary)
                    Text(stringResource(R.string.settings_replay_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    ScrollPills(StreamSettings.ReplayOptions.map { if (it == 0) stringResource(R.string.settings_off) else "$it s" },
                        StreamSettings.ReplayOptions.indexOf(s.replaySeconds).coerceAtLeast(0), { i ->
                            viewModel.update { it.copy(replaySeconds = StreamSettings.ReplayOptions[i]) }
                        })
                }
                HairlineDivider()
                RecordingFolder(viewModel.recordings)
            }

            // ---------------- Kontrol
            SettingsSection(stringResource(R.string.settings_section_control))
            RowGroup {
                ToggleRow(
                    stringResource(R.string.settings_hotkeys), s.hotkeys, { on -> viewModel.update { it.copy(hotkeys = on) } },
                    subtitle = stringResource(R.string.settings_hotkeys_hint),
                )
            }

            // ---------------- Watermark, hanya di paket Gratis
            val plan by license.state.collectAsStateWithLifecycle()
            if (plan.marked) {
                SettingsSection(stringResource(R.string.settings_section_watermark))
                SettingsCard {
                    Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                        Text(stringResource(R.string.watermark_note), style = YukType.BodySmall, color = YukColors.TextSecondary)
                        ScrollPills(
                            listOf(R.string.corner_top_left, R.string.corner_top_right, R.string.corner_bottom_left, R.string.corner_bottom_right).map { stringResource(it) },
                            s.watermark.ordinal, { i -> viewModel.update { it.copy(watermark = Corner.entries[i]) } },
                        )
                        PillButton(stringResource(R.string.watermark_remove), onClick = { license.need(ProFeature.NoWatermark) {} }, variant = PillVariant.Secondary, height = 36.dp)
                    }
                }
            }

            // ---------------- Peringatan
            SettingsSection(stringResource(R.string.settings_section_warnings))
            RowGroup {
                Warn.entries.forEachIndexed { i, w ->
                    if (i > 0) HairlineDivider()
                    val (title, hint) = warnText(w)
                    ToggleRow(
                        stringResource(title), s.shows(w),
                        { on -> viewModel.update { it.copy(hiddenWarnings = if (on) it.hiddenWarnings - w else it.hiddenWarnings + w) } },
                        subtitle = stringResource(hint),
                    )
                }
            }
            Spacer(Modifier.height(Dimens.S1))
            Text(stringResource(R.string.warn_note), style = YukType.BodySmall, color = YukColors.TextSecondary)

            // ---------------- AI
            SettingsSection(stringResource(R.string.builtin_credits))
            SettingsCard {
                Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) { CreditSettings(ai.builtIn) }
            }

            // ---------------- Integrasi
            SettingsSection(stringResource(R.string.settings_section_integration))
            SettingsCard {
                val check by viewModel.keyCheck.collectAsStateWithLifecycle()
                YouTubeKey(s.youtubeApiKey, check, onSave = { k -> viewModel.update { it.copy(youtubeApiKey = k) } }, onCheck = viewModel::checkYouTubeKey)
            }

            // ---------------- Diagnostik
            SettingsSection(stringResource(R.string.settings_section_diagnostics))
            CrashCard()
            Spacer(Modifier.height(Dimens.S2))
            SessionsCard(viewModel) { openSession = it }

            // ---------------- Bahasa
            SettingsSection(stringResource(R.string.settings_section_language))
            LanguagePicker()

            // ---------------- Tentang
            SettingsSection(stringResource(R.string.settings_section_about))
            RowGroup {
                Row(Modifier.fillMaxWidth().padding(Dimens.S2), verticalAlignment = Alignment.CenterVertically) {
                    AppLogo(Modifier.size(40.dp))
                    Spacer(Modifier.width(Dimens.S2))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = YukType.TitleSmall, color = YukColors.TextPrimary)
                        Text(stringResource(R.string.settings_about_desc), style = YukType.BodySmall, color = YukColors.TextSecondary)
                    }
                    Text("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = YukType.BodySmall, color = YukColors.TextSecondary)
                }
                HairlineDivider()
                if (Edition.WEB) {
                    UpdateRow()
                    HairlineDivider()
                }
                val browser = LocalUriHandler.current
                ListRow(
                    title = stringResource(R.string.settings_privacy), icon = Icons.Outlined.PrivacyTip, showChevron = true,
                    onClick = { runCatching { browser.openUri(Edition.PRIVACY) } },
                )
                HairlineDivider()
                ListRow(
                    title = stringResource(R.string.settings_developer),
                    subtitle = DEVELOPER_SITE.removePrefix("https://"),
                    value = stringResource(R.string.settings_developer_name),
                    icon = Icons.Outlined.Person,
                    showChevron = Edition.WEB,
                    onClick = if (Edition.WEB) { { runCatching { browser.openUri(DEVELOPER_SITE) } } } else null,
                )
                HairlineDivider()
                ListRow(title = stringResource(R.string.settings_licenses), subtitle = stringResource(R.string.settings_licenses_desc))
            }
            Spacer(Modifier.height(Dimens.S4))
        }
    }
}

private fun warnText(w: Warn): Pair<Int, Int> = when (w) {
    Warn.Heat -> R.string.warn_heat to R.string.warn_heat_hint
    Warn.SlowNet -> R.string.warn_slow to R.string.warn_slow_hint
    Warn.LostNet -> R.string.warn_lost to R.string.warn_lost_hint
    Warn.Platform -> R.string.warn_platform to R.string.warn_platform_hint
    Warn.Battery -> R.string.warn_battery to R.string.warn_battery_hint
    Warn.Input -> R.string.warn_input to R.string.warn_input_hint
}

/** Sisa kredit untuk pemilik lisensi PRO, atau tawaran paketnya. */
@Composable
private fun CreditSettings(ai: BuiltInAi) {
    AiQuotaCard(ai)
    Spacer(Modifier.height(Dimens.S1))
    Text(stringResource(R.string.builtin_privacy), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

@Composable
private fun LanguagePicker() {
    // Bahasa yang benar-benar tampil, juga saat mengikuti bahasa HP.
    val initial = if (stringResource(R.string.language_code) == "id") 0 else 1
    var selected by remember(initial) { mutableIntStateOf(initial) }
    SegmentedPills(
        options = listOf(stringResource(R.string.language_indonesian), stringResource(R.string.language_english)),
        selectedIndex = selected,
        onSelect = { index ->
            if (index != selected) {
                selected = index
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(LanguageTags[index]))
            }
        },
    )
}

/** Judul bagian pengaturan: lebih besar dari label isian supaya hierarkinya jelas. */
@Composable
private fun SettingsSection(title: String) {
    Text(
        title,
        style = YukType.TitleSmall,
        color = YukColors.TextPrimary,
        modifier = Modifier.padding(top = Dimens.S4, bottom = Dimens.S1),
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(YukColors.Surface)
            .border(Dimens.Hairline, YukColors.Border, SharpShape),
        content = content,
    )
}

@Composable
private fun Field(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.S2, vertical = 12.dp)) {
        YukLabel(label)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun FieldDivider() = HairlineDivider()

/** Setelan teknis yang jarang perlu diubah: tertutup sampai dibuka pengguna. */
@Composable
private fun Advanced(hint: Int = R.string.settings_advanced_hint, value: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        HairlineDivider()
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = Dimens.S2, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_advanced), style = YukType.Body, color = YukColors.TextPrimary)
                Text(value ?: stringResource(hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            }
            Icon(
                if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                stringResource(if (open) R.string.fold_close else R.string.fold_open), tint = YukColors.TextSecondary,
            )
        }
        if (open) {
            HairlineDivider()
            content()
        }
    }
}

@Composable
private fun CrashCard() {
    val context = LocalContext.current
    var count by remember { mutableStateOf(CrashReporter.reports(context).size) }
    SettingsCard {
        Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) {
            Text(stringResource(R.string.crash_title), style = YukType.Body, color = YukColors.TextPrimary)
            Text(
                if (count == 0) stringResource(R.string.crash_none) else stringResource(R.string.crash_count, count),
                style = YukType.BodySmall, color = YukColors.TextSecondary,
            )
            if (count > 0) {
                Spacer(Modifier.height(Dimens.S1))
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    PillButton(stringResource(R.string.crash_share), onClick = {
                        CrashReporter.share(context)
                    }, variant = PillVariant.Secondary, height = 32.dp)
                    PillButton(stringResource(R.string.crash_clear), onClick = {
                        CrashReporter.clear(context)
                        count = 0
                    }, variant = PillVariant.Secondary, height = 32.dp)
                }
            }
        }
    }
}

@Composable
private fun SessionsCard(viewModel: SettingsViewModel, onOpen: (Long) -> Unit) {
    val items by viewModel.sessions.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()) }
    SettingsCard {
        Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) {
            Text(stringResource(R.string.session_history), style = YukType.Body, color = YukColors.TextPrimary)
            if (items.isEmpty()) {
                Text(stringResource(R.string.session_history_empty), style = YukType.BodySmall, color = YukColors.TextSecondary)
            }
            items.forEach { s ->
                HairlineDivider(Modifier.padding(vertical = 6.dp))
                ListRow(
                    title = "${fmt.format(Date(s.startedAt))} · ${formatDuration(s.durationMs)}",
                    subtitle = s.destination + if (s.hasTranscript) " · " + stringResource(R.string.session_has_transcript) else "",
                    showChevron = true, onClick = { onOpen(s.startedAt) },
                )
            }
            if (items.isNotEmpty()) {
                Spacer(Modifier.height(Dimens.S1))
                PillButton(stringResource(R.string.crash_clear), onClick = viewModel::clearSessions, variant = PillVariant.Secondary, height = 32.dp)
            }
        }
    }
}
