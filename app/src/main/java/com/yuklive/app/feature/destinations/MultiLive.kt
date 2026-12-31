package com.yuklive.app.feature.destinations

import com.yuklive.app.core.Edition
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.core.destination.DestinationState
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Sakelar live ke beberapa platform sekaligus. @param uploadMbps upload yang dibutuhkan; null = tidak ditampilkan. */
@Composable
fun MultiLive(state: DestinationState, onMulti: (Boolean) -> Unit, enabled: Boolean = true, uploadMbps: Int? = null) {
    if (!Edition.PRO || state.destinations.size < 2) return
    val license = LocalLicense.current
    Column {
        RowGroup {
            ToggleRow(
                stringResource(R.string.multi_title), state.multi, { on -> if (on) license.need(ProFeature.Multi) { onMulti(true) } else onMulti(false) },
                subtitle = if (state.multi) stringResource(R.string.multi_count, state.targets.size, DestinationState.MAX_TARGETS)
                else stringResource(R.string.multi_hint, DestinationState.MAX_TARGETS),
                enabled = enabled,
            )
        }
        if (state.multi && uploadMbps != null && state.targets.size > 1) Text(
            stringResource(R.string.multi_upload, uploadMbps), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.padding(top = 6.dp),
        )
    }
}
