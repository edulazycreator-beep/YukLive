package com.yuklive.app.feature.settings

import com.yuklive.app.ui.theme.Palettes
import com.yuklive.app.ui.components.BitrateField
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import android.os.Environment
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yuklive.app.BuildConfig
import com.yuklive.app.R
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.StreamOrientation
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.core.settings.VideoCodecOption
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.core.device.EncoderSupport
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.theme.SharpShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScreenHeader
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val engine: StreamEngine,
    private val speedTest: com.yuklive.app.core.diagnostics.SpeedTest,
    private val history: com.yuklive.app.stream.SessionHistory,
    private val backup: com.yuklive.app.core.backup.BackupManager,
    private val destinationRepo: com.yuklive.app.core.destination.DestinationRepository,
    private val overlay: com.yuklive.app.overlay.OverlayRepository,
) : ViewModel() {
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
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())
    fun clearSessions() = history.clear()

    private val _backupMsg = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    val backupMsg: StateFlow<Int?> = _backupMsg

    fun exportBackup(uri: android.net.Uri) = viewModelScope.launch {
        _backupMsg.value = if (backup.export(uri)) R.string.backup_exported else R.string.backup_failed
    }

    fun importBackup(uri: android.net.Uri) = viewModelScope.launch {
        _backupMsg.value = if (backup.import(uri)) R.string.backup_imported else R.string.backup_failed
    }

    sealed interface SpeedUi {
        data object Idle : SpeedUi
        data class Running(val progress: Float) : SpeedUi
        data class Done(val result: com.yuklive.app.core.diagnostics.SpeedResult) : SpeedUi
        data object Failed : SpeedUi
    }

    private val _speed = kotlinx.coroutines.flow.MutableStateFlow<SpeedUi>(SpeedUi.Idle)
    val speed: StateFlow<SpeedUi> = _speed

    fun runSpeedTest() {
        if (_speed.value is SpeedUi.Running) return
        _speed.value = SpeedUi.Running(0f)
        viewModelScope.launch {
            _speed.value = runCatching {
                speedTest.run { p -> _speed.value = SpeedUi.Running(p) }
            }.fold({ SpeedUi.Done(it) }, { SpeedUi.Failed })
        }
    }

    val settings: StateFlow<StreamSettings> = repo.settings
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
    onOpenSubtitle: () -> Unit,
    onOpenDestinations: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    val locked = live
    val ai: com.yuklive.app.feature.ai.AiViewModel = hiltViewModel()
    var openSession by remember { mutableStateOf<Long?>(null) }
    openSession?.let { startedAt ->
        com.yuklive.app.feature.studio.StudioSheet(stringResource(R.string.ai_session_title), onDismiss = { openSession = null }) {
            com.yuklive.app.feature.ai.SessionContent(startedAt, ai)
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
                com.yuklive.app.ui.components.StatusBanner(stringResource(R.string.settings_locked_live), YukColors.Warning)
            }

            // ---------------- Tema
            SettingsSection(stringResource(R.string.settings_section_look), first = !locked)
            ThemePicker()

            // ---------------- Video
            SettingsSection(stringResource(R.string.settings_section_video))
            SettingsCard {
                val resolutions = EncoderSupport.supportedResolutions()
                Field(stringResource(R.string.settings_resolution)) {
                    ScrollPills(resolutions.map { it.label }, resolutions.indexOf(s.resolution).coerceAtLeast(0), { i ->
                        val r = resolutions[i]
                        viewModel.update { it.withFormat(r, it.fps) }
                    }, enabled = !locked)
                }
                FieldDivider()
                Field(stringResource(R.string.settings_orientation)) {
                    // Horizontal saja, Vertikal saja, atau Keduanya (16:9 + 9:16 sekaligus).
                    SegmentedPills(
                        listOf(
                            stringResource(R.string.orientation_landscape), stringResource(R.string.orientation_portrait),
                            stringResource(R.string.orientation_both),
                        ),
                        if (s.dualOutput) 2 else s.orientation.ordinal,
                        { i -> viewModel.setOrientation(s, i) },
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
                SpeedTestField(viewModel, s, viewModel::setBitrate)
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
                ToggleRow(stringResource(R.string.settings_clean_record), s.cleanRecord, { on -> viewModel.update { it.copy(cleanRecord = on) } },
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
                ListRow(
                    title = stringResource(R.string.settings_recording_folder),
                    value = "${Environment.DIRECTORY_MOVIES}/OPhoneLive",
                    icon = Icons.Outlined.Folder,
                )
            }

            // ---------------- Kontrol
            SettingsSection(stringResource(R.string.settings_section_control))
            RowGroup {
                ToggleRow(
                    stringResource(R.string.settings_hotkeys), s.hotkeys, { on -> viewModel.update { it.copy(hotkeys = on) } },
                    subtitle = stringResource(R.string.settings_hotkeys_hint),
                )
            }

            // ---------------- AI
            SettingsSection(stringResource(R.string.ai_settings_section))
            SettingsCard {
                Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) { com.yuklive.app.feature.ai.AiProviderForm(ai) }
            }

            // ---------------- Integrasi
            SettingsSection(stringResource(R.string.settings_section_integration))
            SettingsCard {
                Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) {
                    var key by remember(s.youtubeApiKey) { mutableStateOf(s.youtubeApiKey) }
                    com.yuklive.app.ui.components.YukTextField(
                        key, { key = it.trim() }, label = stringResource(R.string.settings_youtube_key),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.settings_youtube_key_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                    androidx.compose.runtime.LaunchedEffect(key) {
                        kotlinx.coroutines.delay(600)
                        if (key != s.youtubeApiKey) viewModel.update { it.copy(youtubeApiKey = key) }
                    }
                }
            }

            // ---------------- Diagnostik
            SettingsSection(stringResource(R.string.settings_section_diagnostics))
            CrashCard()
            Spacer(Modifier.height(Dimens.S2))
            SessionsCard(viewModel) { openSession = it }

            // ---------------- Project & cadangan
            SettingsSection(stringResource(R.string.project_title))
            ProjectCard()

            SettingsSection(stringResource(R.string.settings_section_backup))
            BackupCard(viewModel)

            // ---------------- Bahasa
            SettingsSection(stringResource(R.string.settings_section_language))
            LanguagePicker()

            // ---------------- Kelola
            SettingsSection(stringResource(R.string.settings_section_manage))
            RowGroup {
                ListRow(stringResource(R.string.screen_subtitle), icon = Icons.Outlined.Subtitles, showChevron = true, onClick = onOpenSubtitle)
                HairlineDivider()
                ListRow(stringResource(R.string.screen_destinations), icon = Icons.Outlined.Cast, showChevron = true, onClick = onOpenDestinations)
            }

            // ---------------- Tentang
            SettingsSection(stringResource(R.string.settings_section_about))
            RowGroup {
                ListRow(
                    title = stringResource(R.string.app_name),
                    subtitle = stringResource(R.string.settings_about_desc),
                    value = BuildConfig.VERSION_NAME,
                    icon = Icons.Outlined.Info,
                )
                HairlineDivider()
                val browser = androidx.compose.ui.platform.LocalUriHandler.current
                ListRow(
                    title = stringResource(R.string.settings_developer),
                    subtitle = DEVELOPER_SITE.removePrefix("https://"),
                    value = stringResource(R.string.settings_developer_name),
                    icon = Icons.Outlined.Person,
                    showChevron = true,
                    onClick = { runCatching { browser.openUri(DEVELOPER_SITE) } },
                )
                HairlineDivider()
                ListRow(title = stringResource(R.string.settings_licenses), subtitle = stringResource(R.string.settings_licenses_desc))
            }
            Spacer(Modifier.height(Dimens.S4))
        }
    }
}

@Composable
private fun LanguagePicker() {
    val initial = remember {
        val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        if (current.startsWith("en")) 1 else 0
    }
    var selected by remember { mutableIntStateOf(initial) }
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

/** Pilihan tema dengan contoh warnanya; langsung berlaku. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ThemePicker() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val now = YukColors.palette
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.S1), verticalArrangement = Arrangement.spacedBy(Dimens.S1), maxItemsInEachRow = 3,
    ) {
        Palettes.All.forEach { p ->
            val on = p === now
            Column(
                Modifier.weight(1f).border(if (on) 2.dp else 1.dp, if (on) YukColors.Accent else YukColors.Border)
                    .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) { YukColors.choose(context, p) },
            ) {
                // Contoh kecil: latar, panel, dan tombol tema itu.
                Column(Modifier.fillMaxWidth().height(52.dp).background(p.background).padding(8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Spacer(Modifier.fillMaxWidth(0.7f).height(10.dp).background(p.surface).border(1.dp, p.border))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Spacer(Modifier.width(30.dp).height(12.dp).background(p.accent, com.yuklive.app.ui.theme.PillShape))
                        Spacer(Modifier.width(18.dp).height(12.dp).background(p.textPrimary, com.yuklive.app.ui.theme.PillShape))
                    }
                }
                Text(
                    stringResource(p.label), style = YukType.BodySmall, color = if (on) YukColors.TextPrimary else YukColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth().background(YukColors.Surface).padding(horizontal = 8.dp, vertical = 6.dp), maxLines = 1,
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.settings_theme_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

/** Judul bagian pengaturan: lebih besar dari label isian supaya hierarkinya jelas. */
@Composable
private fun SettingsSection(title: String, first: Boolean = false) {
    Text(
        title,
        style = YukType.TitleSmall,
        color = YukColors.TextPrimary,
        modifier = Modifier.padding(top = if (first) Dimens.S1 else Dimens.S4, bottom = Dimens.S1),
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

/** Simpan dan buka file project .opl. */
@Composable
private fun ProjectCard() {
    val files = com.yuklive.app.feature.project.rememberProjectFiles()
    SettingsCard {
        ListRow(stringResource(R.string.project_save), subtitle = stringResource(R.string.project_save_hint), showChevron = true, onClick = files.save)
        HairlineDivider()
        ListRow(stringResource(R.string.project_open), showChevron = true, onClick = files.open)
    }
}

/** Setelan teknis yang jarang perlu diubah: tertutup sampai dibuka pengguna. */
@Composable
private fun Advanced(hint: Int = R.string.settings_advanced_hint, value: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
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
private fun SpeedTestField(viewModel: SettingsViewModel, s: StreamSettings, onUse: (Int) -> Unit) {
    val speed by viewModel.speed.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.speed_title), style = YukType.Body, color = YukColors.TextPrimary)
                val line = when (val sp = speed) {
                    SettingsViewModel.SpeedUi.Idle -> stringResource(R.string.speed_hint)
                    is SettingsViewModel.SpeedUi.Running -> stringResource(R.string.speed_running, (sp.progress * 100).roundToInt())
                    is SettingsViewModel.SpeedUi.Done -> stringResource(
                        R.string.speed_result,
                        sp.result.uploadKbps / 1000f,
                        sp.result.pingMs,
                    )
                    SettingsViewModel.SpeedUi.Failed -> stringResource(R.string.speed_failed)
                }
                Text(
                    line, style = YukType.BodySmall,
                    color = if (speed is SettingsViewModel.SpeedUi.Failed) YukColors.Live else YukColors.TextSecondary,
                )
            }
            Spacer(Modifier.width(Dimens.S1))
            PillButton(
                stringResource(R.string.speed_run), onClick = viewModel::runSpeedTest,
                variant = PillVariant.Secondary, height = 32.dp,
                enabled = speed !is SettingsViewModel.SpeedUi.Running,
            )
        }
        (speed as? SettingsViewModel.SpeedUi.Done)?.let { d ->
            val suggestion = d.result.suggestedVideoKbps(
                s.audioBitrateKbps, StreamSettings.MinVideoBitrate, StreamSettings.recommendedBitrate(s.resolution, s.fps) * 3 / 2,
            )
            Spacer(Modifier.height(6.dp))
            val tooSlow = d.result.uploadKbps < 1500
            Text(
                stringResource(if (tooSlow) R.string.speed_too_slow else R.string.speed_suggest, suggestion),
                style = YukType.BodySmall, color = if (tooSlow) YukColors.Warning else YukColors.Success,
            )
            if (!tooSlow && suggestion != s.videoBitrateKbps) {
                Spacer(Modifier.height(6.dp))
                PillButton(stringResource(R.string.speed_use, suggestion), onClick = { onUse(suggestion) },
                    variant = PillVariant.Secondary, height = 32.dp)
            }
        }
    }
}

@Composable
private fun CrashCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var count by remember { mutableStateOf(com.yuklive.app.core.diagnostics.CrashReporter.reports(context).size) }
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
                        com.yuklive.app.core.diagnostics.CrashReporter.share(context)
                    }, variant = PillVariant.Secondary, height = 32.dp)
                    PillButton(stringResource(R.string.crash_clear), onClick = {
                        com.yuklive.app.core.diagnostics.CrashReporter.clear(context)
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
    val fmt = remember { java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()) }
    SettingsCard {
        Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) {
            Text(stringResource(R.string.session_history), style = YukType.Body, color = YukColors.TextPrimary)
            if (items.isEmpty()) {
                Text(stringResource(R.string.session_history_empty), style = YukType.BodySmall, color = YukColors.TextSecondary)
            }
            items.forEach { s ->
                HairlineDivider(Modifier.padding(vertical = 6.dp))
                ListRow(
                    title = "${fmt.format(java.util.Date(s.startedAt))} · ${com.yuklive.app.ui.util.formatDuration(s.durationMs)}",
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

@Composable
private fun BackupCard(viewModel: SettingsViewModel) {
    val msg by viewModel.backupMsg.collectAsStateWithLifecycle()
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let { viewModel.exportBackup(it) } }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { viewModel.importBackup(it) } }
    SettingsCard {
        Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp)) {
            Text(stringResource(R.string.backup_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(Dimens.S1))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                PillButton(stringResource(R.string.backup_export), onClick = { exporter.launch("ophonelive-backup.json") },
                    variant = PillVariant.Secondary, height = 32.dp)
                PillButton(stringResource(R.string.backup_import), onClick = { importer.launch(arrayOf("application/json", "*/*")) },
                    variant = PillVariant.Secondary, height = 32.dp)
            }
            msg?.let {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(it), style = YukType.BodySmall,
                    color = if (it == R.string.backup_failed) YukColors.Live else YukColors.Success)
            }
        }
    }
}
