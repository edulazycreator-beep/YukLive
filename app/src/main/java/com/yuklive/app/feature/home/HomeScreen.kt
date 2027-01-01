package com.yuklive.app.feature.home

import com.yuklive.app.video.LensKind
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.overlay.SceneBackup
import com.yuklive.app.feature.studio.HomePermissions
import com.yuklive.app.feature.project.rememberProjectFiles
import com.yuklive.app.core.project.ProjectManager
import com.yuklive.app.core.device.UsbKind
import com.yuklive.app.core.device.UsbGearMonitor
import com.yuklive.app.core.device.UsbGear
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.produceState
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yuklive.app.R
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.destination.DestinationState
import com.yuklive.app.core.device.DeviceStatus
import com.yuklive.app.core.device.DeviceStatusMonitor
import com.yuklive.app.core.diagnostics.CrashReporter
import com.yuklive.app.core.live.LiveSessionRepository
import com.yuklive.app.ui.components.AppLogo
import com.yuklive.app.ui.components.BlinkingDot
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.SectionHeader
import com.yuklive.app.ui.components.StatusBadge
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.CameraController
import com.yuklive.app.video.UvcHub
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HomeViewModel @Inject constructor(
    liveSession: LiveSessionRepository,
    private val destinations: DestinationRepository,
    device: DeviceStatusMonitor,
    camera: CameraController,
    private val uvc: UvcHub,
    usb: UsbGearMonitor,
    private val projects: ProjectManager,
) : ViewModel() {
    val deviceStatus: StateFlow<DeviceStatus> = device.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeviceStatus())
    val online: StateFlow<Boolean> = device.online
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val lenses: List<LensKind> = camera.state.value.lenses.map { it.kind }
    val usbGear: StateFlow<List<UsbGear>> = usb.gear
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isLive: StateFlow<Boolean> = liveSession.state
        .map { it.isLive }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val destinationState: StateFlow<DestinationState> = destinations.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DestinationState())

    /** Izin kamera sudah ada: pertanyaan izin USB untuk kartu yang tercolok muncul di sini. */
    fun prepareUsb() = uvc.prepare()

    suspend fun backups(): List<SceneBackup> = projects.backups()
    fun restore(b: SceneBackup) {
        projects.restore(b)
    }

    fun selectDestination(id: String) {
        viewModelScope.launch { destinations.pick(id) }
    }
}

@Composable
fun HomeScreen(
    onOpenStudio: () -> Unit,
    onOpenDestinations: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenCameraMode: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val isLive by viewModel.isLive.collectAsStateWithLifecycle()
    val dests by viewModel.destinationState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var crashed by rememberSaveable {
        mutableStateOf(CrashReporter.endedBadly(context))
    }
    val files = rememberProjectFiles()
    var pickBackup by rememberSaveable { mutableStateOf(false) }
    if (pickBackup) BackupDialog(viewModel::backups, onPick = { pickBackup = false; viewModel.restore(it) }, onDismiss = { pickBackup = false })

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding, vertical = Dimens.S3),
    ) {
        if (crashed) item {
            // Aplikasi sempat tertutup tiba-tiba: pekerjaannya masih ada, tinggal dilanjutkan.
            Column(
                Modifier.fillMaxWidth().border(1.dp, YukColors.Warning).padding(Dimens.S2),
            ) {
                Text(stringResource(R.string.crash_banner), style = YukType.Body, color = YukColors.TextPrimary)
                Spacer(Modifier.height(Dimens.S1))
                PillButton(stringResource(R.string.crash_resume), onClick = {
                    CrashReporter.markSeen(context)
                    crashed = false
                    onOpenStudio()
                }, modifier = Modifier.fillMaxWidth(), height = 40.dp)
                Spacer(Modifier.height(Dimens.S1))
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    // Aplikasi yang macet tidak meninggalkan laporan.
                    if (CrashReporter.hasUnseen(context)) PillButton(stringResource(R.string.crash_share), onClick = {
                        CrashReporter.share(context)
                        CrashReporter.markSeen(context)
                        crashed = false
                    }, variant = PillVariant.Secondary, height = 32.dp)
                    PillButton(stringResource(R.string.action_close), onClick = {
                        CrashReporter.markSeen(context)
                        crashed = false
                    }, variant = PillVariant.Secondary, height = 32.dp)
                }
            }
            Spacer(Modifier.height(Dimens.S2))
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppLogo(Modifier.size(32.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = YukType.Headline,
                    color = YukColors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(
                    text = stringResource(if (isLive) R.string.status_on_air else R.string.status_offline),
                    active = isLive,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(if (isLive) R.string.home_subtitle_live else R.string.home_subtitle_idle),
                style = YukType.Body,
                color = YukColors.TextSecondary,
            )
            Spacer(Modifier.height(Dimens.S3))
            HomePermissions(viewModel::prepareUsb)
            if (isLive) {
                PillButton(
                    text = stringResource(R.string.home_back_to_studio),
                    onClick = onOpenStudio,
                    modifier = Modifier.fillMaxWidth(),
                    height = 64.dp,
                    leading = { BlinkingDot(color = YukColors.Live, size = 10.dp) },
                )
            } else if (dests.destinations.isEmpty()) {
                // Belum ada tujuan: langkah pertama yang benar adalah menambah tujuan.
                PillButton(
                    text = stringResource(R.string.home_destinations_add),
                    onClick = onOpenDestinations,
                    modifier = Modifier.fillMaxWidth(),
                    height = 64.dp,
                    icon = Icons.Outlined.Add,
                )
                Spacer(Modifier.height(Dimens.S1))
                PillButton(
                    text = stringResource(R.string.home_open_studio),
                    onClick = onOpenStudio,
                    modifier = Modifier.fillMaxWidth(),
                    variant = PillVariant.Secondary,
                    icon = Icons.Outlined.Videocam,
                )
            } else {
                PillButton(
                    text = stringResource(R.string.home_start_live),
                    onClick = onOpenStudio,
                    modifier = Modifier.fillMaxWidth(),
                    height = 64.dp,
                    icon = Icons.Outlined.Videocam,
                )
            }
        }

        item {
            SectionHeader(stringResource(R.string.home_section_ready))
            val d by viewModel.deviceStatus.collectAsStateWithLifecycle()
            val online by viewModel.online.collectAsStateWithLifecycle()
            val usb by viewModel.usbGear.collectAsStateWithLifecycle()
            RowGroup {
                ReadyRow(
                    stringResource(R.string.home_ready_destination),
                    dests.targets.joinToString { it.name }.ifEmpty { stringResource(R.string.home_ready_destination_none) },
                    if (dests.selected != null) YukColors.Success else YukColors.Warning,
                )
                HairlineDivider()
                ReadyRow(
                    stringResource(R.string.home_ready_internet),
                    stringResource(if (online) R.string.home_ready_online else R.string.home_ready_offline),
                    if (online) YukColors.Success else YukColors.Live,
                )
                HairlineDivider()
                ReadyRow(
                    stringResource(R.string.home_ready_camera), lensText(viewModel.lenses),
                    if (viewModel.lenses.isNotEmpty()) YukColors.Success else YukColors.Warning,
                )
                HairlineDivider()
                ReadyRow(
                    stringResource(R.string.home_ready_usb),
                    if (usb.isEmpty()) stringResource(R.string.home_ready_usb_none) else stringResource(R.string.home_ready_usb_value, usb.size),
                    if (usb.isEmpty()) YukColors.TextDisabled else YukColors.Success,
                )
                usb.forEach { g ->
                    ReadyRow(
                        stringResource(
                            when (g.kind) {
                                UsbKind.Capture -> R.string.home_usb_capture
                                UsbKind.Audio -> R.string.home_usb_audio
                                UsbKind.Other -> R.string.home_usb_other
                            },
                        ),
                        g.name, color = null,
                    )
                }
                HairlineDivider()
                val batt = d.batteryPercent?.let { "$it%" } ?: "—"
                val temp = d.temperatureC?.let { " · ${it.toInt()}°C" } ?: ""
                ReadyRow(
                    stringResource(R.string.home_ready_battery),
                    batt + temp,
                    when {
                        d.isHot || (d.batteryPercent ?: 100) <= 20 -> YukColors.Warning
                        else -> YukColors.Success
                    },
                )
            }
        }

        // Belum ada tujuan: tombol di atas sudah mengajak menambahkannya.
        if (dests.destinations.isNotEmpty()) item {
            SectionHeader(stringResource(R.string.home_section_destinations))
            RowGroup {
                dests.destinations.forEachIndexed { i, d ->
                    if (i > 0) HairlineDivider()
                    ListRow(
                        title = d.name,
                        subtitle = "${d.platform.displayName} · ${d.platform.protocolLabel}",
                        onClick = { viewModel.selectDestination(d.id) },
                        trailing = {
                            if (dests.isOn(d)) YukLabel(stringResource(R.string.home_selected), color = YukColors.Success)
                        },
                    )
                }
                HairlineDivider()
                ListRow(title = stringResource(R.string.home_manage_destinations), showChevron = true, onClick = onOpenDestinations)
            }
        }

        item {
            SectionHeader(stringResource(R.string.project_title))
            RowGroup {
                ListRow(title = stringResource(R.string.project_open), subtitle = stringResource(R.string.project_open_hint), icon = Icons.Outlined.FileOpen, showChevron = true, onClick = files.open)
                HairlineDivider()
                ListRow(title = stringResource(R.string.project_save), subtitle = stringResource(R.string.project_save_hint), icon = Icons.Outlined.SaveAlt, showChevron = true, onClick = files.save)
                HairlineDivider()
                ListRow(title = stringResource(R.string.backup_title), subtitle = stringResource(R.string.backup_hint), icon = Icons.Outlined.History, showChevron = true, onClick = { pickBackup = true })
            }
        }

        item {
            SectionHeader(stringResource(R.string.home_section_tools))
            RowGroup {
                ListRow(
                    title = stringResource(R.string.camera_mode_title),
                    subtitle = stringResource(R.string.camera_mode_desc),
                    icon = Icons.Outlined.PhoneAndroid,
                    showChevron = true,
                    onClick = onOpenCameraMode,
                )
                HairlineDivider()
                ListRow(
                    title = stringResource(R.string.screen_subtitle),
                    subtitle = stringResource(R.string.home_tools_subtitle_desc),
                    icon = Icons.Outlined.Subtitles,
                    showChevron = true,
                    onClick = onOpenSubtitle,
                )
            }
            Spacer(Modifier.height(Dimens.S3))
        }
    }
}

/** [color] null = rincian dari baris di atasnya. */
@Composable
private fun ReadyRow(label: String, value: String, color: Color?) {
    Row(
        Modifier.fillMaxWidth().padding(start = Dimens.S2, end = Dimens.S2, top = if (color == null) 0.dp else 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color ?: Color.Transparent, PillShape))
        Spacer(Modifier.width(Dimens.S2))
        val style = if (color == null) YukType.BodySmall else YukType.Body
        Text(label, style = style, color = YukColors.TextSecondary)
        Spacer(Modifier.width(Dimens.S2))
        Text(value, style = style, color = YukColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** "Depan dan belakang", atau jumlahnya kalau ada beberapa kamera di sisi yang sama. */
@Composable
private fun lensText(lenses: List<LensKind>): String {
    val front = lenses.count { it == LensKind.Front }
    val back = lenses.size - front
    return when {
        lenses.isEmpty() -> stringResource(R.string.home_camera_none)
        back == 0 -> stringResource(R.string.lens_front)
        front == 0 && back == 1 -> stringResource(R.string.lens_back)
        front == 0 -> stringResource(R.string.home_camera_back, back)
        front == 1 && back == 1 -> stringResource(R.string.home_camera_both)
        else -> stringResource(R.string.home_camera_count, front, back)
    }
}

@Composable
private fun BackupDialog(load: suspend () -> List<SceneBackup>, onPick: (SceneBackup) -> Unit, onDismiss: () -> Unit) {
    val items by produceState<List<SceneBackup>?>(null) { value = load() }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.backup_title), style = YukType.Title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                val list = items ?: return@Column
                Text(stringResource(if (list.isEmpty()) R.string.backup_empty else R.string.backup_ask), style = YukType.Body, color = YukColors.TextSecondary)
                if (list.isNotEmpty()) RowGroup {
                    list.forEachIndexed { i, b ->
                        if (i > 0) HairlineDivider()
                        ListRow(
                            title = DateUtils.formatDateTime(LocalContext.current, b.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                            subtitle = b.scenes.joinToString(" · ") + "\n" + stringResource(R.string.backup_layers, b.layers), onClick = { onPick(b) },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { PillButton(stringResource(R.string.action_cancel), onClick = onDismiss, variant = PillVariant.Secondary, height = 40.dp) },
    )
}
