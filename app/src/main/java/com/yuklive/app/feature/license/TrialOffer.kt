package com.yuklive.app.feature.license

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.TrialResult
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlinx.coroutines.launch

/**
 * Tombol uji coba PRO, hanya untuk HP yang belum pernah memakai PRO dan selama server menawarkannya. Setelah ditekan,
 * jawabannya tetap tampil di tempat yang sama.
 */
@Composable
fun TrialOffer(license: LicenseManager, onDone: () -> Unit = {}) {
    val state by license.state.collectAsStateWithLifecycle()
    val days by license.prices.trial.collectAsStateWithLifecycle()
    var result by remember { mutableStateOf<TrialResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(license) { license.prices.refresh() }
    val offered = state.canTry && !state.pro && days > 0
    if (!offered && result == null) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (offered) PillButton(
            if (busy) stringResource(R.string.redeem_busy) else stringResource(R.string.trial_start, days),
            onClick = {
                if (!busy) {
                    busy = true
                    result = null
                    scope.launch {
                        result = license.startTrial()
                        busy = false
                        if (result == TrialResult.Done) onDone()
                    }
                }
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.CardGiftcard, height = 44.dp,
        )
        val done = result == TrialResult.Done
        Text(
            when (result) {
                null -> stringResource(R.string.trial_hint)
                TrialResult.Done -> stringResource(R.string.trial_done)
                TrialResult.Used -> stringResource(R.string.trial_used)
                TrialResult.Full -> stringResource(R.string.trial_full)
                TrialResult.Off -> stringResource(R.string.trial_off)
                TrialResult.Blocked -> stringResource(R.string.trial_blocked)
                TrialResult.Wait -> stringResource(R.string.trial_wait)
                TrialResult.Offline -> stringResource(R.string.trial_offline)
                TrialResult.Server -> stringResource(R.string.redeem_server)
            },
            style = YukType.BodySmall, color = if (result == null) YukColors.TextSecondary else if (done) YukColors.Success else YukColors.Warning,
        )
    }
}
