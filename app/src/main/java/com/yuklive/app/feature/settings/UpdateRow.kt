package com.yuklive.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yuklive.app.BuildConfig
import com.yuklive.app.R
import com.yuklive.app.core.license.LicenseServer
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlinx.coroutines.launch

/** Tanya server apakah ada versi baru. APK-nya diunduh lewat browser, jadi aplikasi tidak perlu izin memasang. */
@Composable
internal fun UpdateRow() {
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    var busy by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<Result<LicenseServer.Release?>?>(null) }
    val found = answer?.getOrNull()?.takeIf { it.code > BuildConfig.VERSION_CODE }
    ListRow(
        title = stringResource(R.string.update_check),
        subtitle = when {
            busy -> stringResource(R.string.update_checking)
            answer == null -> null
            answer?.isFailure == true -> stringResource(R.string.update_failed)
            found != null -> stringResource(R.string.update_found, "${found.name} (${found.code})")
            else -> stringResource(R.string.update_none)
        },
        icon = Icons.Outlined.SystemUpdate,
        onClick = {
            if (busy) return@ListRow
            busy = true
            scope.launch {
                answer = LicenseServer.release()
                busy = false
            }
        },
    )
    if (busy || found == null) return
    Column(Modifier.fillMaxWidth().padding(start = Dimens.S2, end = Dimens.S2, bottom = Dimens.S2), verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        if (found.notes.isNotBlank()) Text(found.notes, style = YukType.BodySmall, color = YukColors.TextSecondary)
        PillButton(
            stringResource(R.string.update_download, ((found.size + (1 shl 19)) shr 20).toInt()), onClick = { runCatching { browser.openUri(LicenseServer.DOWNLOAD_PAGE) } },
            icon = Icons.Outlined.Download, height = 44.dp, modifier = Modifier.fillMaxWidth(),
        )
    }
}
