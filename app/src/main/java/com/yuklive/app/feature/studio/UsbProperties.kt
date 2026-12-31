package com.yuklive.app.feature.studio

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.feature.license.copy
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.UvcBandwidth
import com.yuklive.app.video.UvcHub
import com.yuklive.app.video.UvcProblem
import com.yuklive.app.video.UvcRates
import com.yuklive.app.video.UvcSize
import com.yuklive.app.video.UvcState
import com.yuklive.app.video.UvcStatus
import com.yuklive.app.video.UvcVideoSource
import com.yuklive.app.video.findUvcFormat
import com.yuklive.app.video.uvcRate
import com.yuklive.app.video.uvcRates

/** Properti capture card di [slot]: status, resolusi & fps, dan setelan lanjutan untuk HP yang rewel. */
@Composable
internal fun UsbProperties(slot: Int, hub: UvcHub, onSlot: (Int) -> Unit) {
    val card = hub.slots[slot]
    val uvc by card.state.collectAsStateWithLifecycle()
    Slots(slot, hub, onSlot)
    val (text, color) = status(uvc)
    StatusBanner(text, color)
    Fix(card, uvc)
    if (uvc.formats.isNotEmpty()) {
        Spacer(Modifier.height(Dimens.S1))
        Mode(card, uvc)
        if (uvc.options.allFormats) {
            Spacer(Modifier.height(Dimens.S1))
            YukLabel(stringResource(R.string.usb_format))
            Spacer(Modifier.height(6.dp))
            RowGroup {
                uvc.formats.take(80).forEachIndexed { i, f ->
                    if (i > 0) HairlineDivider()
                    val on = !uvc.auto && f == uvc.selected
                    ListRow(title = f.label, onClick = { card.selectFormat(f) }, trailing = { PillToggle(on, { card.selectFormat(f) }) })
                }
            }
        }
        Spacer(Modifier.height(Dimens.S1))
        Hint(R.string.usb_format_hint)
    }
    Advanced(slot, hub, uvc)
}

/** Capture card mana yang tampil di input ini. */
@Composable
private fun Slots(slot: Int, hub: UvcHub, onSlot: (Int) -> Unit) {
    val devices by hub.devices.collectAsStateWithLifecycle()
    YukLabel(stringResource(R.string.usb_slot))
    Spacer(Modifier.height(6.dp))
    SegmentedPills(hub.slots.map { UvcHub.usbLetter(it.index) }, slot, onSlot, wrap = true)
    // Dengan satu capture card, status di bawahnya sudah menyebut namanya.
    if (devices.size > 1) {
        Spacer(Modifier.height(6.dp))
        Text(
            devices.filter { it.slot != null }.sortedBy { it.slot }.joinToString("\n") { "${UvcHub.usbLetter(it.slot!!)}: ${it.name}" },
            style = YukType.BodySmall, color = YukColors.TextSecondary,
        )
    }
    Spacer(Modifier.height(Dimens.S1))
}

/** Pilihan resolusi sampai 4K dan fps sampai 60. Yang tidak ditawarkan capture card-nya redup. */
@Composable
private fun Mode(card: UvcVideoSource, uvc: UvcState) {
    val now = uvc.selected
    val size = UvcSize.of(now)
    val rate = now?.let { uvcRate(it.fps) }
    val formats = uvc.formats
    fun choose(s: UvcSize, r: Int, mjpeg: Boolean = true) {
        findUvcFormat(formats, s, r, mjpeg)?.let(card::selectFormat)
    }
    YukLabel(stringResource(R.string.usb_resolution))
    Spacer(Modifier.height(6.dp))
    SegmentedPills(
        listOf(stringResource(R.string.usb_format_auto)) + UvcSize.entries.map { it.label },
        if (uvc.auto) 0 else size?.let { it.ordinal + 1 } ?: -1,
        { i -> if (i == 0) card.selectFormat(null) else choose(UvcSize.entries[i - 1], rate ?: 30) },
        wrap = true, available = { i -> i == 0 || uvcRates(formats, UvcSize.entries[i - 1]).isNotEmpty() },
    )
    if (now != null) {
        Spacer(Modifier.height(6.dp))
        Text(now.label, style = YukType.Mono, color = YukColors.TextSecondary)
    }
    if (size != null) {
        Spacer(Modifier.height(Dimens.S1))
        YukLabel(stringResource(R.string.usb_fps))
        Spacer(Modifier.height(6.dp))
        val rates = uvcRates(formats, size)
        SegmentedPills(UvcRates.map { "$it" }, UvcRates.indexOf(rate), { choose(size, UvcRates[it]) }, wrap = true, available = { UvcRates[it] in rates })
        // Hanya kalau capture card menawarkan keduanya untuk pilihan ini.
        if (rate != null && listOf(true, false).all { rate in uvcRates(formats, size, it) }) {
            Spacer(Modifier.height(Dimens.S1))
            YukLabel(stringResource(R.string.usb_compression))
            Spacer(Modifier.height(6.dp))
            SegmentedPills(listOf("MJPEG", "YUYV"), if (now.mjpeg) 0 else 1, { choose(size, rate, it == 0) }, wrap = true)
        }
        val heavy = size >= UvcSize.P1440 || size == UvcSize.P1080 && (rate ?: 0) > 30
        if (heavy) {
            Spacer(Modifier.height(Dimens.S1))
            Text(stringResource(R.string.usb_heavy), style = YukType.BodySmall, color = YukColors.Warning)
        }
    }
    if (UvcSize.entries.any { uvcRates(formats, it).isEmpty() }) {
        Spacer(Modifier.height(Dimens.S1))
        Hint(R.string.usb_dimmed)
    }
}

@Composable
private fun status(uvc: UvcState): Pair<String, Color> {
    val name = uvc.deviceName.orEmpty()
    return when {
        uvc.problem == UvcProblem.Denied -> stringResource(R.string.msg_usb_permission) to YukColors.Live
        uvc.problem == UvcProblem.Busy -> stringResource(R.string.usb_busy) to YukColors.Live
        uvc.problem == UvcProblem.NoFormat -> stringResource(R.string.usb_no_format) to YukColors.Live
        uvc.problem == UvcProblem.Crowded -> stringResource(R.string.usb_crowded) to YukColors.Live
        uvc.problem == UvcProblem.NoPicture -> stringResource(R.string.usb_no_picture) to YukColors.Live
        uvc.status == UvcStatus.Error -> stringResource(R.string.usb_error) to YukColors.Live
        uvc.status == UvcStatus.NoOtg -> stringResource(R.string.usb_no_otg) to YukColors.Live
        uvc.status == UvcStatus.Idle -> stringResource(R.string.usb_idle) to YukColors.TextSecondary
        uvc.status == UvcStatus.Standby -> stringResource(R.string.usb_standby, name) to YukColors.TextSecondary
        uvc.status == UvcStatus.NeedCamera -> stringResource(R.string.usb_need_camera) to YukColors.Warning
        uvc.unasked -> stringResource(R.string.usb_unasked, name) to YukColors.Warning
        uvc.status == UvcStatus.WaitingPermission -> stringResource(R.string.usb_waiting_permission, name) to YukColors.Warning
        uvc.receiving -> stringResource(R.string.usb_ready, name) to YukColors.Success
        uvc.attempt > 0 -> stringResource(R.string.usb_trying, uvc.selected?.label.orEmpty(), uvc.attempt, uvc.attempts) to YukColors.Warning
        uvc.status == UvcStatus.Opening -> stringResource(R.string.usb_opening) to YukColors.Warning
        else -> stringResource(R.string.usb_waiting_picture, name) to YukColors.Warning
    }
}

/** Tombol untuk hal yang menahan capture card sekarang: izin USB, izin kamera, atau OTG yang belum menyala. */
@Composable
private fun Fix(card: UvcVideoSource, uvc: UvcState) {
    val context = LocalContext.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refused = !it }
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    val (label, action) = when {
        uvc.problem == UvcProblem.Denied || uvc.status == UvcStatus.WaitingPermission -> R.string.usb_ask_again to card::askAgain
        // Setelah ditolak dua kali Android tidak menampilkan pertanyaannya lagi; tinggal lewat Pengaturan.
        uvc.status == UvcStatus.NeedCamera && refused -> R.string.usb_camera_settings to {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
        uvc.status == UvcStatus.NeedCamera -> R.string.usb_allow_camera to { camera.launch(Manifest.permission.CAMERA) }
        uvc.status == UvcStatus.Idle -> R.string.usb_phone_settings to { open(Intent(Settings.ACTION_SETTINGS)) }
        else -> return
    }
    Spacer(Modifier.height(Dimens.S1))
    PillButton(stringResource(label), onClick = action, variant = PillVariant.Secondary, height = 44.dp, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun Advanced(slot: Int, hub: UvcHub, uvc: UvcState) {
    val card = hub.slots[slot]
    val context = LocalContext.current
    val o = uvc.options
    var open by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.settings_advanced), style = YukType.Body, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
        Icon(
            if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
            stringResource(if (open) R.string.fold_close else R.string.fold_open), tint = YukColors.TextSecondary,
        )
    }
    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        val rate by card.frameRate.collectAsStateWithLifecycle()
        if (uvc.selected != null) Text(stringResource(R.string.usb_rate, uvc.selected.label, rate), style = YukType.Mono, color = YukColors.TextPrimary)
        val devices by hub.devices.collectAsStateWithLifecycle()
        if (devices.size > 1) {
            YukLabel(stringResource(R.string.usb_device, UvcHub.usbLetter(slot)))
            RowGroup {
                devices.forEachIndexed { i, d ->
                    if (i > 0) HairlineDivider()
                    ListRow(title = d.name, onClick = { hub.assign(slot, d.id) }, trailing = { PillToggle(d.slot == slot, { hub.assign(slot, d.id) }) })
                }
            }
        }
        RowGroup {
            ToggleRow(stringResource(R.string.usb_rescue), o.rescue, { card.setOptions(o.copy(rescue = it)) }, subtitle = stringResource(R.string.usb_rescue_hint))
            HairlineDivider()
            ToggleRow(stringResource(R.string.usb_all_formats), o.allFormats, { card.setOptions(o.copy(allFormats = it)) }, subtitle = stringResource(R.string.usb_all_formats_hint))
            if (uvc.systemSupported || o.system) {
                HairlineDivider()
                ToggleRow(stringResource(R.string.usb_system), o.system, { card.setOptions(o.copy(system = it)) }, subtitle = stringResource(R.string.usb_system_hint))
            }
        }
        if (!o.system) {
            YukLabel(stringResource(R.string.usb_bandwidth))
            SegmentedPills(
                listOf(R.string.usb_format_auto, R.string.usb_bandwidth_on, R.string.settings_off).map { stringResource(it) }, o.bandwidth.ordinal,
                { card.setOptions(o.copy(bandwidth = UvcBandwidth.entries[it])) }, wrap = true,
            )
            Hint(R.string.usb_bandwidth_hint)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            PillButton(stringResource(R.string.usb_retry), onClick = card::retry, variant = PillVariant.Secondary, height = 44.dp, modifier = Modifier.weight(1f))
            PillButton(stringResource(if (copied) R.string.ai_copied else R.string.usb_report), onClick = {
                copy(context, hub.report())
                copied = true
            }, variant = PillVariant.Secondary, height = 44.dp, modifier = Modifier.weight(1f))
        }
        Hint(R.string.usb_report_hint)
    }
}
