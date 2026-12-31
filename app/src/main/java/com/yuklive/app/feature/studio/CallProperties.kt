package com.yuklive.app.feature.studio

import com.yuklive.app.core.Edition
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.device.NetworkUtils
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.call.CallState
import com.yuklive.app.video.call.CallStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun callStatusText(state: CallState?): String = when (state?.status) {
    null, CallStatus.Opening -> stringResource(R.string.call_opening)
    CallStatus.Waiting -> stringResource(R.string.call_waiting)
    CallStatus.Live -> {
        val name = state.guest.ifBlank { stringResource(R.string.call_guest) }
        when {
            state.width > 0 -> stringResource(R.string.call_live, name, state.height)
            state.cameraOff -> stringResource(R.string.call_live_audio, name)
            else -> stringResource(R.string.call_joined, name)
        }
    }
    CallStatus.Recovering -> stringResource(R.string.call_recovering)
    CallStatus.Left -> stringResource(R.string.call_left)
    CallStatus.Offline -> stringResource(R.string.call_offline)
    CallStatus.Failed -> stringResource(R.string.call_failed)
}

@Composable
internal fun callStatusColor(state: CallState?): Color = when (state?.status) {
    CallStatus.Live -> YukColors.Success
    CallStatus.Recovering, CallStatus.Left -> YukColors.Warning
    CallStatus.Offline, CallStatus.Failed -> YukColors.Live
    else -> YukColors.TextSecondary
}

internal fun shareText(context: Context, text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Undang tamu OPLCall: tautan dan kode QR yang tetap sama selama input ini ada. */
@Composable
internal fun CallProperties(layer: OverlayLayer, vm: StudioViewModel) {
    val license = LocalLicense.current
    val plan by license.state.collectAsStateWithLifecycle()
    if (!plan.pro && !plan.open) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            StatusBanner(stringResource(R.string.pro_needed), YukColors.Warning)
            if (Edition.PRO) Text(stringResource(ProFeature.Call.description), style = YukType.Body, color = YukColors.TextPrimary)
            if (Edition.PRO) PillButton(stringResource(R.string.pro_see_plans), onClick = { license.need(ProFeature.Call) {} }, modifier = Modifier.fillMaxWidth())
        }
        return
    }
    val id = layer.mediaUri ?: return
    val states by vm.callStates.collectAsStateWithLifecycle()
    val state = states[id]
    val link = remember(id) { vm.callLink(id) }
    val qr by produceState<Bitmap?>(null, link) { value = withContext(Dispatchers.Default) { NetworkUtils.qrBitmap(link, 480) } }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val invite = stringResource(R.string.call_invite_text, link)
    val inviteTitle = stringResource(R.string.call_invite)
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        StatusBanner(callStatusText(state), callStatusColor(state))
        Text(stringResource(R.string.call_how), style = YukType.Body, color = YukColors.TextPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            PillButton(inviteTitle, onClick = { shareText(context, invite, inviteTitle) }, icon = Icons.Outlined.Share, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.call_copy), onClick = { clipboard.setText(AnnotatedString(link)) },
                icon = Icons.Outlined.ContentCopy, variant = PillVariant.Secondary, modifier = Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.background(Color.White).padding(8.dp).size(168.dp)) { qr?.let { Image(it.asImageBitmap(), stringResource(R.string.call_qr), Modifier.fillMaxSize()) } }
        }
        Text(stringResource(R.string.call_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}
