package com.yuklive.app.feature.camera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.destination.Destination
import com.yuklive.app.core.destination.Platform
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.feature.studio.BrightnessPart
import com.yuklive.app.feature.studio.CameraPart
import com.yuklive.app.feature.studio.DockHeader
import com.yuklive.app.feature.studio.DockIcon
import com.yuklive.app.feature.studio.ExposurePart
import com.yuklive.app.feature.studio.FocusPart
import com.yuklive.app.feature.studio.WhitePart
import com.yuklive.app.feature.studio.lensName
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.phone.OutputLink
import com.yuklive.app.video.phone.OutputStatus
import com.yuklive.app.video.phone.PhoneCameraServer
import com.yuklive.app.video.phone.PhoneCameraState

@Composable
private fun Panel(title: String, onClose: () -> Unit, modifier: Modifier, action: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(modifier) {
        DockHeader(title) {
            action()
            DockIcon(Icons.Outlined.Close, stringResource(R.string.action_close), onClick = onClose)
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.S2, vertical = Dimens.S1),
            verticalArrangement = Arrangement.spacedBy(Dimens.S3),
        ) { content() }
    }
}

@Composable
private fun Hint(text: Int) =
    Text(stringResource(text), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.padding(top = 6.dp))

/** Lensa, format, terang, fokus, dan warna. */
@Composable
internal fun ControlsPanel(server: PhoneCameraServer, st: PhoneCameraState, onClose: () -> Unit, modifier: Modifier) {
    val cam by server.camera.collectAsStateWithLifecycle()
    Panel(stringResource(R.string.cam_panel_title), onClose, modifier, action = {
        DockIcon(Icons.Outlined.RestartAlt, stringResource(R.string.cam_reset_all), onClick = server::resetCamera)
    }) {
        if (cam.lenses.size > 1) CameraPart(R.string.cam_lens) {
            ScrollPills(cam.lenses.map { stringResource(lensName(it.kind)) }, cam.lenses.indexOf(cam.selected).coerceAtLeast(0), { server.selectLens(cam.lenses[it]) })
        }
        CameraPart(R.string.camera_mode_format, "${st.height}p · ${st.fps} fps") {
            ScrollPills(listOf("720p", "1080p"), if (st.fullHd) 1 else 0, { server.setFullHd(it == 1) }, enabled = !st.formatLocked)
            Spacer(Modifier.height(Dimens.S1))
            ScrollPills(st.fpsOptions.map { "$it fps" }, st.fpsOptions.indexOf(st.fps), { server.setFps(st.fpsOptions[it]) }, enabled = !st.formatLocked)
            if (st.formatLocked) Hint(R.string.camera_mode_format_locked)
        }
        CameraPart(R.string.camera_mode_quality, "${st.mbps} Mbps") {
            val options = PhoneCameraServer.MBPS_OPTIONS
            ScrollPills(options.map { "$it" }, options.indexOf(st.mbps), { server.setMbps(options[it]) })
            Hint(R.string.camera_mode_quality_hint)
        }
        BrightnessPart(cam, server)
        if (!cam.manual.exposureManual) RowGroup {
            ToggleRow(stringResource(R.string.camera_mode_lock_exposure), st.exposureLocked, server::setExposureLocked, subtitle = stringResource(R.string.camera_mode_lock_exposure_hint))
        }
        FocusPart(cam, server)
        WhitePart(cam, server)
        RowGroup {
            ToggleRow(stringResource(R.string.quick_stabilization), cam.stabilization, server::setStabilization)
            HairlineDivider()
            ToggleRow(stringResource(R.string.camera_mode_grid), st.grid, server::setGrid)
        }
        if (cam.manualSupported) ExposurePart(cam, server)
    }
}

/** Kirim kamera ini langsung ke RTMP dan NDI, tanpa HP studio. */
@Composable
internal fun OutputsPanel(
    server: PhoneCameraServer, st: PhoneCameraState, destinations: List<Destination>, onAdd: (Destination) -> Unit, onClose: () -> Unit, modifier: Modifier,
) {
    val license = LocalLicense.current
    Panel(stringResource(R.string.camera_out_title), onClose, modifier) {
        CameraPart(R.string.camera_out_rtmp) {
            if (st.rtmp.status != OutputStatus.Off) {
                StatusBanner(rtmpText(st.rtmp), outputColor(st.rtmp))
                Spacer(Modifier.height(Dimens.S1))
            }
            if (st.rtmp.active) {
                PillButton(stringResource(R.string.camera_out_stop), onClick = server::stopRtmp, height = 40.dp, variant = PillVariant.Secondary)
            } else {
                if (destinations.isNotEmpty()) RowGroup {
                    destinations.forEachIndexed { i, d ->
                        if (i > 0) HairlineDivider()
                        ListRow(
                            title = d.name, subtitle = d.platform.displayName,
                            trailing = { PillButton(stringResource(R.string.camera_out_start), onClick = { server.startRtmp(d.name, d.routes()) }, height = 36.dp) },
                        )
                    }
                }
                Spacer(Modifier.height(Dimens.S1))
                NewAddress(onAdd)
            }
        }
        CameraPart(R.string.camera_out_ndi) {
            RowGroup {
                ToggleRow(
                    stringResource(R.string.camera_out_ndi_send), st.ndi.active,
                    { on -> if (on) license.need(ProFeature.Ndi) { server.startNdi() } else server.stopNdi() },
                    subtitle = ndiText(st.ndi),
                )
            }
            Hint(R.string.camera_out_ndi_hint)
        }
        RowGroup {
            ToggleRow(stringResource(R.string.camera_out_mic), !st.micMuted, { server.setMicMuted(!it) }, subtitle = stringResource(R.string.camera_out_mic_hint))
        }
        Text(stringResource(R.string.camera_out_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

/** Alamat baru disimpan bersama tujuan siaran lain (key-nya terenkripsi). */
@Composable
private fun NewAddress(onAdd: (Destination) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (!open) {
        PillButton(stringResource(R.string.camera_out_add), onClick = { open = true }, height = 40.dp, variant = PillVariant.Secondary)
        return
    }
    var server by remember { mutableStateOf("rtmp://") }
    var key by remember { mutableStateOf("") }
    val made = Destination(
        platform = Platform.CustomRtmp, name = server.substringAfter("://").substringBefore('/').ifBlank { "RTMP" },
        server = server.trim(), streamKey = key.trim(),
    )
    YukTextField(server, { server = it }, label = stringResource(R.string.camera_out_server), placeholder = "rtmp://192.168.1.10/live", keyboardType = KeyboardType.Uri)
    Spacer(Modifier.height(Dimens.S1))
    YukTextField(key, { key = it }, label = stringResource(R.string.camera_out_key), password = true)
    Spacer(Modifier.height(Dimens.S1))
    PillButton(
        stringResource(R.string.action_save), enabled = made.isRtmp && made.validate() == null, height = 40.dp,
        onClick = {
            onAdd(made)
            open = false
        },
    )
}

internal val Destination.isRtmp: Boolean get() = server.trim().let { it.startsWith("rtmp://", true) || it.startsWith("rtmps://", true) }

internal fun outputColor(o: OutputLink) = when (o.status) {
    OutputStatus.On -> YukColors.Live
    OutputStatus.Off -> YukColors.TextSecondary
    else -> YukColors.Warning
}

@Composable
internal fun rtmpText(o: OutputLink): String = when (o.status) {
    OutputStatus.Off -> ""
    OutputStatus.Connecting -> stringResource(R.string.camera_out_connecting, o.name)
    OutputStatus.On -> stringResource(R.string.camera_out_live, o.name)
    OutputStatus.Retrying -> stringResource(R.string.camera_out_retry, o.name)
    OutputStatus.Failed -> stringResource(R.string.camera_out_failed, o.name, o.detail)
}

@Composable
internal fun ndiText(o: OutputLink): String = when (o.status) {
    OutputStatus.Off -> stringResource(R.string.camera_out_ndi_off)
    OutputStatus.Connecting, OutputStatus.Retrying -> stringResource(R.string.ndi_connecting)
    OutputStatus.On -> if (o.viewers > 0) stringResource(R.string.camera_out_ndi_viewers, o.name, o.viewers) else stringResource(R.string.camera_out_ndi_ready, o.name)
    OutputStatus.Failed -> stringResource(if (o.detail == PhoneCameraServer.NDI_CAMERA_REFUSED) R.string.camera_out_ndi_refused else R.string.ndi_unsupported)
}
