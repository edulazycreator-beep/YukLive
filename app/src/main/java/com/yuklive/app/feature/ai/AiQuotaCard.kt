package com.yuklive.app.feature.ai

import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.feature.license.SellerButtons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.ai.AiPack
import com.yuklive.app.ai.AiProblem
import com.yuklive.app.ai.BuiltInAi
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.feature.license.dateOf
import com.yuklive.app.feature.license.rupiah
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import java.text.NumberFormat

/** Pengganti semua layar AI di paket Gratis. */
@Composable
fun AiOffer() {
    val license = LocalLicense.current
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        Text(stringResource(ProFeature.Assistant.description), style = YukType.Body, color = YukColors.TextPrimary)
        PillButton(stringResource(R.string.pro_see_plans), onClick = { license.need(ProFeature.Assistant) {} }, height = 44.dp, modifier = Modifier.fillMaxWidth())
    }
}

/** Sisa jatah AI OPhoneLive dan isi ulangnya. */
@Composable
fun AiQuotaCard(ai: BuiltInAi) {
    val license = LocalLicense.current
    val plan by license.state.collectAsStateWithLifecycle()
    val state by ai.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var topUp by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<AiPack?>(null) }
    LaunchedEffect(plan) { ai.refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        if (!plan.pro) {
            AiOffer()
            return@Column
        }
        val q = state.quota
        state.problem?.let { e ->
            StatusBanner(
                when (e.problem) {
                    AiProblem.Network -> stringResource(R.string.builtin_offline)
                    AiProblem.BadKey -> stringResource(R.string.builtin_rejected, e.detail)
                    else -> stringResource(R.string.ai_err_server, e.detail)
                },
                YukColors.Warning, onClick = ai::refresh,
            )
        }
        if (q == null) {
            if (state.loading) Note(stringResource(R.string.builtin_loading))
            return@Column
        }
        Meter(stringResource(R.string.builtin_credits), stringResource(R.string.builtin_credits_left, number(q.credits)), q.credits, q.creditsTotal)
        Meter(stringResource(R.string.builtin_subtitle), stringResource(R.string.builtin_time_left, time(q.seconds)), q.seconds, q.secondsTotal)
        Note(q.renews?.let { stringResource(R.string.builtin_renews, dateOf(it)) } ?: stringResource(R.string.builtin_no_renew))
        if (q.packs.isEmpty()) return@Column
        PillButton(stringResource(R.string.builtin_top_up), onClick = { topUp = !topUp }, variant = PillVariant.Secondary, height = 44.dp, modifier = Modifier.fillMaxWidth())
        if (!topUp) return@Column
        // Pilihannya bisa berubah di server selagi layar ini terbuka.
        val pack = picked?.takeIf { it in q.packs } ?: q.packs.first()
        RowGroup {
            q.packs.forEachIndexed { i, p ->
                if (i > 0) HairlineDivider()
                ListRow(title = packName(p), value = rupiah(p.rupiah), onClick = { picked = p }, trailing = { PillToggle(p == pack, { picked = p }) })
            }
        }
        val name = packName(pack)
        SellerButtons { context.getString(R.string.builtin_message, name, rupiah(pack.rupiah), plan.device) }
        Note(stringResource(R.string.builtin_top_up_hint))
    }
}

@Composable
private fun packName(p: AiPack): String = listOfNotNull(
    if (p.credits > 0) stringResource(R.string.builtin_pack_credits, number(p.credits)) else null,
    if (p.minutes > 0) stringResource(R.string.builtin_pack_time, time(p.minutes * 60)) else null,
).joinToString(" + ")

private fun number(v: Int): String = NumberFormat.getIntegerInstance().format(v)

@Composable
private fun time(seconds: Int): String {
    val m = seconds / 60
    return when {
        m < 60 -> stringResource(R.string.builtin_minutes, m)
        m % 60 == 0 -> stringResource(R.string.builtin_hours, m / 60)
        else -> stringResource(R.string.builtin_hours_minutes, m / 60, m % 60)
    }
}

@Composable
private fun Meter(title: String, left: String, value: Int, total: Int) {
    Column(Modifier.fillMaxWidth().background(YukColors.Surface).padding(Dimens.S2)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = YukType.Body, color = YukColors.TextSecondary, modifier = Modifier.weight(1f))
            Text(left, style = YukType.TitleSmall, color = if (value > 0) YukColors.TextPrimary else YukColors.Live)
        }
        // Isi ulang bisa membuat sisanya melebihi jatah paket; batangnya cukup penuh.
        val part = if (total > 0) (value.toFloat() / total).coerceIn(0f, 1f) else if (value > 0) 1f else 0f
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).background(YukColors.Border)) {
            Box(Modifier.fillMaxWidth(part).height(4.dp).background(if (part > 0.15f) YukColors.Accent else YukColors.Warning))
        }
    }
}
