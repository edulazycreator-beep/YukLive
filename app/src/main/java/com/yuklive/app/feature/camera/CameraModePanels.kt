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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.feature.studio.BrightnessPart
import com.yuklive.app.feature.studio.CameraPart
import com.yuklive.app.feature.studio.DockHeader
import com.yuklive.app.feature.studio.DockIcon
import com.yuklive.app.feature.studio.ExposurePart
import com.yuklive.app.feature.studio.FocusPart
import com.yuklive.app.feature.studio.WhitePart
import com.yuklive.app.feature.studio.lensName
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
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
            ScrollPills(listOf("720p", "1080p"), if (st.fullHd) 1 else 0, { server.setFullHd(it == 1) })
            Spacer(Modifier.height(Dimens.S1))
            ScrollPills(st.fpsOptions.map { "$it fps" }, st.fpsOptions.indexOf(st.fps), { server.setFps(st.fpsOptions[it]) })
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
