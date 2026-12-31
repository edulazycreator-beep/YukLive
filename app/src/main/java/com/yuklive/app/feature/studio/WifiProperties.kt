package com.yuklive.app.feature.studio

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukCard
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.isLocalAddress
import com.yuklive.app.ui.util.localNetworkAllowed
import com.yuklive.app.ui.util.rememberLocalNetworkAccess
import com.yuklive.app.video.network.NetworkInputConfig
import com.yuklive.app.video.network.NetworkInputState
import com.yuklive.app.video.network.NetworkInputType
import com.yuklive.app.video.network.NetworkStatus

private val TYPES = listOf(
    NetworkInputType.SrtListener to R.string.net_type_srt_listener,
    NetworkInputType.SrtCaller to R.string.net_type_srt_caller,
    NetworkInputType.Rtsp to R.string.net_type_rtsp,
    NetworkInputType.Rtmp to R.string.net_type_rtmp,
    NetworkInputType.HttpFlv to R.string.net_type_flv,
)

/** Pengirim Wi-Fi untuk satu input: pilih yang sudah tersimpan atau buat baru, lalu atur alamatnya. */
@Composable
fun WifiProperties(layer: OverlayLayer, scenes: SceneEditorViewModel, vm: StudioViewModel) {
    val senders by vm.networkSenders.collectAsStateWithLifecycle()
    val states by vm.networkStates.collectAsStateWithLifecycle()
    val id = layer.mediaUri
    val current = senders.firstOrNull { it.id == id }

    if (current != null) {
        val state = states[current.id]
        StatusBanner(
            if (state == null && !layer.visible) stringResource(R.string.net_hidden) else networkStatusText(state),
            networkStatusColor(state?.status),
        )
        if (state?.status == NetworkStatus.Playing) {
            Spacer(Modifier.height(Dimens.S1))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S2)) {
                Stat(stringResource(R.string.net_stat_size), if (state.videoWidth > 0) "${state.videoWidth}×${state.videoHeight}" else "—")
                Stat(stringResource(R.string.net_stat_bitrate), stringResource(R.string.studio_bitrate_value, state.bitrateKbps))
                Stat(stringResource(R.string.net_stat_latency), "${state.bufferMs} ms")
            }
        }
        Spacer(Modifier.height(Dimens.S2))
    }

    YukLabel(stringResource(R.string.net_senders))
    Spacer(Modifier.height(6.dp))
    // Pengirim yang masih dipakai input lain tidak boleh dihapus.
    val used = scenes.usedSenders()
    RowGroup {
        senders.forEach { s ->
            ListRow(
                title = senderName(s.config),
                subtitle = stringResource(TYPES.first { it.first == s.config.type }.second),
                onClick = { scenes.setSender(layer.id, s.id) },
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (s.id !in used) DockIcon(Icons.Outlined.Close, stringResource(R.string.action_delete)) { vm.removeSender(s.id) }
                        PillToggle(s.id == id, { scenes.setSender(layer.id, s.id) })
                    }
                },
            )
            HairlineDivider()
        }
        ListRow(title = stringResource(R.string.net_sender_new), icon = Icons.Outlined.Add, onClick = { scenes.setSender(layer.id, vm.createSender()) })
    }
    if (current == null) return
    Spacer(Modifier.height(Dimens.S2))
    key(current.id) { SenderForm(current.id, current.config, vm) }
}

/** Nama pendek pengirim untuk daftar. Nama pengguna & kata sandi di alamat tidak ikut ditampilkan. */
@Composable
fun senderName(c: NetworkInputConfig): String = when {
    c.type == NetworkInputType.SrtListener -> stringResource(R.string.net_sender_port, c.port)
    c.url.isBlank() -> stringResource(R.string.net_sender_empty)
    else -> Uri.parse(c.url).host?.ifBlank { null } ?: stringResource(R.string.net_sender_empty)
}

@Composable
fun networkStatusText(s: NetworkInputState?): String = when (s?.status) {
    null, NetworkStatus.Idle -> stringResource(R.string.net_status_idle)
    NetworkStatus.Connecting -> stringResource(R.string.net_status_connecting)
    NetworkStatus.WaitingSender -> stringResource(R.string.net_status_waiting)
    NetworkStatus.Playing -> stringResource(R.string.net_status_playing)
    NetworkStatus.Reconnecting -> stringResource(R.string.net_status_reconnecting, s.attempt)
    NetworkStatus.Error -> stringResource(R.string.net_status_error)
}

private fun networkStatusColor(s: NetworkStatus?): Color = when (s) {
    null, NetworkStatus.Idle -> YukColors.TextSecondary
    NetworkStatus.Playing -> YukColors.Success
    NetworkStatus.Error -> YukColors.Live
    else -> YukColors.Warning
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        YukLabel(label)
        Text(value, style = YukType.Mono, color = YukColors.TextPrimary)
    }
}

@Composable
private fun SenderForm(id: String, saved: NetworkInputConfig, vm: StudioViewModel) {
    var type by rememberSaveable { mutableStateOf(saved.type) }
    var url by rememberSaveable { mutableStateOf(saved.url) }
    var port by rememberSaveable { mutableStateOf(saved.port.toString()) }
    var latency by rememberSaveable { mutableStateOf(saved.latencyMs.toString()) }
    var pass by rememberSaveable { mutableStateOf(saved.passphrase) }
    var showErrors by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkAccess { denied = true }

    val draft = saved.copy(
        type = type, url = url.trim(), port = port.toIntOrNull() ?: 0, latencyMs = latency.toIntOrNull() ?: 120, passphrase = pass,
    )
    val listener = type == NetworkInputType.SrtListener
    val passOk = pass.isEmpty() || pass.length in 10..79 // batas dari SRT

    // Input baru langsung menunggu pengirim, jadi izinnya diminta di sini tanpa menunggu tombol simpan.
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val local = saved.type == NetworkInputType.SrtListener || isLocalAddress(saved.url)
        if (local && !context.localNetworkAllowed()) withLocalNetwork { vm.restartSender(id) }
    }
    val portTaken = listener && vm.portTaken(id, draft.port)

    YukLabel(stringResource(R.string.net_mode))
    Spacer(Modifier.height(6.dp))
    ScrollPills(TYPES.map { stringResource(it.second) }, TYPES.indexOfFirst { it.first == type }, { type = TYPES[it].first })
    Spacer(Modifier.height(Dimens.S1))

    if (listener) {
        YukTextField(
            port, { port = it.filter(Char::isDigit).take(5) }, label = stringResource(R.string.net_port), keyboardType = KeyboardType.Number,
            error = when {
                portTaken -> stringResource(R.string.net_port_taken)
                showErrors && !draft.isValid() -> stringResource(R.string.net_port_invalid)
                else -> null
            },
        )
    } else {
        YukTextField(
            url, { url = it }, label = stringResource(R.string.net_url), keyboardType = KeyboardType.Uri,
            placeholder = when (type) {
                NetworkInputType.Rtsp -> "rtsp://192.168.1.10:554/stream"
                NetworkInputType.SrtCaller -> "srt://192.168.1.10:9000"
                NetworkInputType.Rtmp -> "rtmp://192.168.1.10/live/stream"
                else -> "http://192.168.1.10:8080/live.flv"
            },
            error = if (showErrors && !draft.isValid()) stringResource(R.string.net_url_invalid) else null,
        )
    }
    if (listener || type == NetworkInputType.SrtCaller) {
        Spacer(Modifier.height(Dimens.S1))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            YukTextField(latency, { latency = it.filter(Char::isDigit).take(4) }, label = stringResource(R.string.net_latency),
                keyboardType = KeyboardType.Number, modifier = Modifier.weight(1f))
            YukTextField(pass, { pass = it }, label = stringResource(R.string.net_passphrase), password = true,
                modifier = Modifier.weight(1f),
                error = if (!passOk) stringResource(R.string.net_passphrase_length) else null)
        }
    }
    if (denied) {
        Spacer(Modifier.height(Dimens.S1))
        StatusBanner(stringResource(R.string.local_network_denied), YukColors.Warning)
    }
    Spacer(Modifier.height(Dimens.S1))
    PillButton(
        stringResource(if (draft == saved) R.string.net_saved else R.string.net_save_connect), enabled = draft != saved,
        onClick = {
            showErrors = true
            if (draft.isValid() && !portTaken && passOk) {
                denied = false
                val save = { vm.saveSender(id, draft) }
                if (listener || isLocalAddress(draft.url)) withLocalNetwork(save) else save()
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )

    // Alamat untuk HP pengirim: hanya berlaku untuk pengaturan yang sudah disimpan.
    if (saved.type != NetworkInputType.SrtListener || !listener) return
    Spacer(Modifier.height(Dimens.S1))
    Text(stringResource(R.string.net_listener_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(Dimens.S1))
    val ip = remember { vm.localIp }
    if (ip == null) {
        StatusBanner(stringResource(R.string.net_no_wifi), YukColors.Warning)
        return
    }
    val address = "srt://$ip:${saved.port}"
    YukCard {
        YukLabel(stringResource(R.string.net_send_to))
        Spacer(Modifier.height(4.dp))
        Text(address, style = YukType.TitleSmall)
        Spacer(Modifier.height(Dimens.S2))
        remember(address) { NetworkUtils.qrBitmap(address)?.asImageBitmap() }?.let { qr ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(qr, contentDescription = address, modifier = Modifier.size(180.dp).background(Color.White))
            }
        }
    }
}
