package com.yuklive.app.feature.license

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

val LocalLicense = staticCompositionLocalOf<LicenseManager> { error("LocalLicense belum dipasang") }

/** Tawaran lisensi saat fitur PRO disentuh di paket Gratis. Dipasang sekali di akar aplikasi. */
@Composable
fun ProHost(onOpenPlans: () -> Unit) {
    val license = LocalLicense.current
    LifecycleResumeEffect(license) {
        license.refresh()
        onPauseOrDispose { }
    }
    val asked by license.asked.collectAsStateWithLifecycle()
    val f = asked ?: return
    AlertDialog(
        onDismissRequest = license::dismissAsk,
        shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.pro_ask_title, stringResource(f.label)), style = YukType.Title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(f.description), style = YukType.Body, color = YukColors.TextPrimary)
                Text(stringResource(R.string.pro_ask_body), style = YukType.BodySmall, color = YukColors.TextSecondary)
            }
        },
        confirmButton = {
            PillButton(stringResource(R.string.pro_see_plans), onClick = {
                license.dismissAsk()
                onOpenPlans()
            }, height = 40.dp)
        },
        dismissButton = { PillButton(stringResource(R.string.pro_later), onClick = license::dismissAsk, variant = PillVariant.Secondary, height = 40.dp) },
    )
}

/** Tanda kecil PRO di samping fitur berlisensi; hilang setelah lisensinya aktif. */
@Composable
fun ProBadge(modifier: Modifier = Modifier) {
    val state by LocalLicense.current.state.collectAsStateWithLifecycle()
    if (state.pro) return
    Text("PRO", style = YukType.LabelSmall, color = YukColors.AccentSoft, modifier = modifier.border(1.dp, YukColors.AccentSoft).padding(horizontal = 4.dp))
}

/** Nama pilihan dengan tanda PRO, untuk tombol pill yang hanya berisi teks. */
@Composable
fun proLabel(text: String): String {
    val state by LocalLicense.current.state.collectAsStateWithLifecycle()
    return if (state.pro) text else "$text · PRO"
}
