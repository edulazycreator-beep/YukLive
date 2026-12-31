package com.yuklive.app.feature.ai

import com.yuklive.app.core.Edition
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ai.AiQuota
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.Spacer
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
import com.yuklive.app.feature.license.money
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

/** Fitur AI yang memakai internet terbuka untuk lisensi sekarang. */
@Composable
internal fun hasAi(): Boolean {
    val state by LocalLicense.current.state.collectAsStateWithLifecycle()
    return state.pro
}

@Composable
internal fun Note(text: String) = Text(text, style = YukType.BodySmall, color = YukColors.TextSecondary)

@Composable
internal fun Gap() = Spacer(Modifier.height(Dimens.S1))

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
    if (!Edition.PRO) return
    val license = LocalLicense.current
    val plan by license.state.collectAsStateWithLifecycle()
    val state by ai.state.collectAsStateWithLifecycle()
    var topUp by remember { mutableStateOf(false) }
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
                    AiProblem.Rejected -> stringResource(R.string.builtin_rejected, e.detail)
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
        if (q.packs.isEmpty() && q.custom == null) return@Column
        PillButton(stringResource(R.string.builtin_top_up), onClick = { topUp = !topUp }, variant = PillVariant.Secondary, height = 44.dp, modifier = Modifier.fillMaxWidth())
        if (topUp) TopUp(q, plan.device)
    }
}

/** Pilihan isi ulang dari server, atau jumlah yang dipilih sendiri. */
@Composable
private fun TopUp(q: AiQuota, customer: String) {
    val context = LocalContext.current
    var picked by remember { mutableIntStateOf(0) }
    var credits by rememberSaveable { mutableStateOf("100") }
    var hours by rememberSaveable { mutableStateOf("0") }
    // Pilihannya bisa berubah di server selagi layar ini terbuka.
    val last = if (q.custom == null) q.packs.lastIndex else q.packs.size
    val at = picked.coerceAtMost(last)
    RowGroup {
        q.packs.forEachIndexed { i, p ->
            if (i > 0) HairlineDivider()
            ListRow(title = packName(p), subtitle = money(p.rupiah, p.dollars), onClick = { picked = i }, trailing = { PillToggle(i == at, { picked = i }) })
        }
        if (q.custom != null) {
            if (q.packs.isNotEmpty()) HairlineDivider()
            val i = q.packs.size
            ListRow(title = stringResource(R.string.builtin_custom), onClick = { picked = i }, trailing = { PillToggle(i == at, { picked = i }) })
        }
    }
    var pack = q.packs.getOrNull(at)
    if (pack == null && q.custom != null) {
        val c = q.custom
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            if (c.creditRupiah > 0) YukTextField(
                credits, { credits = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = stringResource(R.string.builtin_credits), keyboardType = KeyboardType.Number,
            )
            if (c.hourRupiah > 0) YukTextField(
                hours, { hours = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f), label = stringResource(R.string.builtin_custom_hours), keyboardType = KeyboardType.Number,
            )
        }
        val mine = c.pack(if (c.creditRupiah > 0) credits.toIntOrNull() ?: 0 else 0, if (c.hourRupiah > 0) hours.toIntOrNull() ?: 0 else 0)
        if (mine.credits == 0 && mine.minutes == 0) {
            Note(stringResource(R.string.builtin_custom_empty))
            return
        }
        Text(money(mine.rupiah, mine.dollars), style = YukType.Title, color = YukColors.TextPrimary)
        pack = mine
    }
    val order = pack ?: return
    val name = packName(order)
    SellerButtons { context.getString(R.string.builtin_message, name, money(order.rupiah, order.dollars), customer) }
    Note(stringResource(R.string.builtin_top_up_hint))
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
