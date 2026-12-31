package com.yuklive.app.feature.studio

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.stream.OnlineStatus
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Sakelar remote online, tautan beserta PIN-nya, dan berapa yang tersambung. */
@Composable
internal fun RemoteOnlineSection(vm: StudioViewModel) {
    val st by vm.remoteOnline.collectAsStateWithLifecycle()
    val license = LocalLicense.current
    val context = LocalContext.current
    ToggleRow(
        stringResource(R.string.online_title), st.running,
        { on -> if (on) license.need(ProFeature.RemoteOnline) { vm.setRemoteOnline(true) } else vm.setRemoteOnline(false) },
        subtitle = stringResource(R.string.online_hint),
    )
    val problem = when (st.status) {
        OnlineStatus.Refused -> R.string.online_refused
        OnlineStatus.OldServer -> R.string.online_old_server
        else -> null
    }
    if (problem != null) Text(
        stringResource(problem), style = YukType.BodySmall, color = YukColors.Warning, modifier = Modifier.padding(horizontal = Dimens.S2, vertical = Dimens.S1),
    )
    if (!st.running) return
    HairlineDivider()
    Column(
        Modifier.fillMaxWidth().padding(Dimens.S2), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.S1),
    ) {
        // PIN ikut di kode QR, di belakang tanda #, jadi yang memindai langsung masuk.
        val qr = remember(st.url, st.pin) { NetworkUtils.qrBitmap(st.url + "#" + st.pin, 360) }
        qr?.let { Image(it.asImageBitmap(), null, Modifier.size(150.dp)) }
        Text(st.url.removePrefix("https://"), style = YukType.Mono, color = YukColors.TextPrimary, textAlign = TextAlign.Center)
        Text(stringResource(R.string.remote_pin, st.pin), style = YukType.Title, color = YukColors.TextPrimary)
        val on = st.status == OnlineStatus.On
        Text(
            if (!on) stringResource(R.string.online_connecting)
            else if (st.viewers == 0) stringResource(R.string.online_none) else stringResource(R.string.online_viewers, st.viewers),
            style = YukType.BodySmall, color = if (on) YukColors.Success else YukColors.Warning,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            PillButton(
                stringResource(R.string.online_share), height = 40.dp, variant = PillVariant.Secondary, modifier = Modifier.weight(1f),
                onClick = { shareText(context, context.getString(R.string.online_message, st.url, st.pin), context.getString(R.string.online_title)) },
            )
            PillButton(stringResource(R.string.online_renew), height = 40.dp, variant = PillVariant.Secondary, modifier = Modifier.weight(1f), onClick = vm::renewRemoteOnline)
        }
        Text(stringResource(R.string.online_renew_hint), style = YukType.BodySmall, color = YukColors.TextSecondary, textAlign = TextAlign.Center)
    }
}
