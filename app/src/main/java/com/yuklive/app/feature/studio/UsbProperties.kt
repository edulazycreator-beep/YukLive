package com.yuklive.app.feature.studio

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.UvcHub
import com.yuklive.app.video.UvcProblem
import com.yuklive.app.video.UvcSize
import com.yuklive.app.video.UvcState
import com.yuklive.app.video.UvcStatus
import com.yuklive.app.video.UvcVideoSource
import com.yuklive.app.video.findUvcFormat
import com.yuklive.app.video.uvcRate
import com.yuklive.app.video.uvcRateChoices
import com.yuklive.app.video.uvcRates

/** Properti capture card di [slot]: kartu yang dipakai, status, resolusi, dan fps. */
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
        Spacer(Modifier.height(Dimens.S1))
        Hint(R.string.usb_format_hint)
    }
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

/** Byte per mikroframe menjadi MB per detik (8000 mikroframe per detik). */
private fun usbSpeed(packet: Int) = (packet * 8 + 500) / 1000

/** Pilihan resolusi sampai 4K dan fps sampai 60. Yang tidak ditawarkan capture card-nya redup. */
@Composable
private fun Mode(card: UvcVideoSource, uvc: UvcState) {
    val now = uvc.selected
    val size = UvcSize.of(now)
    val rate = now?.let { uvcRate(it.fps) }
    val formats = uvc.formats
    val mjpeg = now?.mjpeg ?: true
    fun choose(s: UvcSize, r: Int, mjpeg: Boolean) {
        findUvcFormat(formats, s, r, mjpeg)?.let(card::selectFormat)
    }
    YukLabel(stringResource(R.string.usb_resolution))
    Spacer(Modifier.height(6.dp))
    SegmentedPills(
        listOf(stringResource(R.string.usb_format_auto)) + UvcSize.entries.map { it.label },
        if (uvc.auto) 0 else size?.let { it.ordinal + 1 } ?: -1,
        { i -> if (i == 0) card.selectFormat(null) else choose(UvcSize.entries[i - 1], rate?.coerceAtLeast(30) ?: 30, mjpeg) },
        wrap = true, available = { i -> i == 0 || uvcRates(formats, UvcSize.entries[i - 1]).isNotEmpty() },
    )
    if (now != null) {
        Spacer(Modifier.height(6.dp))
        val arriving by card.frameRate.collectAsStateWithLifecycle()
        Text(stringResource(R.string.usb_rate, now.label, arriving), style = YukType.Mono, color = YukColors.TextSecondary)
        if (uvc.share in 1 until uvc.need) {
            Text(stringResource(R.string.usb_share, usbSpeed(uvc.share), usbSpeed(uvc.need)), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
    }
    if (size != null) {
        Spacer(Modifier.height(Dimens.S1))
        YukLabel(stringResource(R.string.usb_fps))
        Spacer(Modifier.height(6.dp))
        val rates = uvcRates(formats, size, mjpeg)
        val choices = uvcRateChoices(formats, size, mjpeg)
        SegmentedPills(choices.map { "$it" }, choices.indexOf(rate), { choose(size, choices[it], mjpeg) }, wrap = true, available = { choices[it] in rates })
        Spacer(Modifier.height(Dimens.S1))
        YukLabel(stringResource(R.string.usb_picture))
        Spacer(Modifier.height(6.dp))
        SegmentedPills(
            listOf("MJPEG", "YUY2"), if (mjpeg) 0 else 1, { choose(size, 30, it == 0) },
            wrap = true, available = { uvcRates(formats, size, it == 0).isNotEmpty() },
        )
        Spacer(Modifier.height(6.dp))
        Hint(R.string.usb_picture_hint)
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
        uvc.status == UvcStatus.Error || uvc.problem != null -> R.string.usb_retry to card::retry
        uvc.status == UvcStatus.Idle -> R.string.usb_phone_settings to { open(Intent(Settings.ACTION_SETTINGS)) }
        else -> return
    }
    Spacer(Modifier.height(Dimens.S1))
    PillButton(stringResource(label), onClick = action, variant = PillVariant.Secondary, height = 44.dp, modifier = Modifier.fillMaxWidth())
}
