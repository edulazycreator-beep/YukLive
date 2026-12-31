package com.yuklive.app.feature.studio

import com.yuklive.app.core.Edition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.rememberLocalNetworkAccess
import com.yuklive.app.video.ndi.NdiLink
import com.yuklive.app.video.ndi.NdiStatus

/** Pilih source NDI untuk satu input, kualitasnya, dan IP manual (berlaku untuk semua input NDI). */
@Composable
fun NdiProperties(layer: OverlayLayer, scenes: SceneEditorViewModel, viewModel: StudioViewModel) {
    if (!Edition.WEB) return StatusBanner(stringResource(R.string.ndi_not_here), YukColors.Warning)
    val ndi by viewModel.ndiState.collectAsStateWithLifecycle()
    val links by viewModel.ndiLinks.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkAccess { denied = true }
    DisposableEffect(Unit) {
        var on = false
        withLocalNetwork {
            on = true
            viewModel.browseNdi(true)
        }
        onDispose { if (on) viewModel.browseNdi(false) }
    }
    val source = layer.mediaUri
    val link = links[source]
    when {
        denied -> StatusBanner(stringResource(R.string.local_network_denied), YukColors.Warning)
        ndi.unsupported -> StatusBanner(stringResource(R.string.ndi_failed, ndi.problem.orEmpty().take(160)), YukColors.Live)
        source == null -> StatusBanner(stringResource(R.string.ndi_pick), YukColors.TextSecondary)
        else -> StatusBanner(ndiStatusText(source, link), ndiStatusColor(link?.status))
    }
    Spacer(Modifier.height(Dimens.S2))
    YukLabel(stringResource(R.string.ndi_sources))
    Spacer(Modifier.height(6.dp))
    // Source tersimpan tetap terlihat walau pengirimnya sedang mati.
    val names = (ndi.sources + listOfNotNull(source)).distinct()
    if (names.isEmpty()) {
        Text(stringResource(R.string.ndi_empty), style = YukType.BodySmall, color = YukColors.TextSecondary)
    } else RowGroup {
        names.forEachIndexed { i, n ->
            if (i > 0) HairlineDivider()
            ListRow(
                title = n,
                subtitle = if (n !in ndi.sources) stringResource(R.string.ndi_offline) else ndi.addresses[n]?.takeIf { it != n },
                onClick = { scenes.setNdi(layer.id, n) },
                trailing = { PillToggle(n == source, { scenes.setNdi(layer.id, n) }) },
            )
        }
    }
    Spacer(Modifier.height(Dimens.S2))
    RowGroup {
        ToggleRow(
            stringResource(R.string.ndi_low), layer.ndiLow, { on -> viewModel.editInput(layer.id) { it.copy(ndiLow = on) } },
            subtitle = stringResource(R.string.ndi_low_hint),
        )
    }
    Spacer(Modifier.height(Dimens.S1))
    YukTextField(
        ndi.manualIp, { v -> viewModel.setNdiIp(v.filter { c -> c.isDigit() || c in "., :" }.take(80)) },
        label = stringResource(R.string.ndi_ip), placeholder = "192.168.1.20", keyboardType = KeyboardType.Uri,
    )
    Text(stringResource(R.string.ndi_ip_hint), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
    Spacer(Modifier.height(Dimens.S1))
    if (ndi.version.isNotEmpty()) {
        Text(
            stringResource(R.string.ndi_diagnose, ndi.version.removePrefix("NDI SDK ANDROID ").take(40), viewModel.localIp ?: "—", ndi.sources.size),
            style = YukType.BodySmall, color = YukColors.TextSecondary,
        )
    }
    val uri = LocalUriHandler.current
    Text(
        stringResource(R.string.ndi_trademark), style = YukType.BodySmall, color = YukColors.TextSecondary,
        modifier = Modifier.clickable { runCatching { uri.openUri("https://ndi.video") } }.padding(vertical = 6.dp),
    )
}

@Composable
fun ndiStatusText(source: String, link: NdiLink?): String = when (link?.status) {
    null, NdiStatus.Idle -> stringResource(R.string.ndi_idle)
    NdiStatus.Searching -> stringResource(R.string.ndi_waiting, source)
    NdiStatus.Connecting -> stringResource(R.string.ndi_connecting)
    NdiStatus.Playing -> stringResource(R.string.ndi_playing, link.width, link.height, link.fps)
    NdiStatus.Lost -> stringResource(R.string.ndi_lost)
    NdiStatus.Unsupported -> stringResource(R.string.ndi_unsupported)
}

private fun ndiStatusColor(s: NdiStatus?) = when (s) {
    NdiStatus.Playing -> YukColors.Success
    NdiStatus.Unsupported -> YukColors.Live
    null, NdiStatus.Idle -> YukColors.TextSecondary
    else -> YukColors.Warning
}
