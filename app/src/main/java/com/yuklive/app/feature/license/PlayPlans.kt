package com.yuklive.app.feature.license

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.LicenseState
import com.yuklive.app.core.license.Offer
import com.yuklive.app.core.license.Plan
import com.yuklive.app.core.license.PlayIds
import com.yuklive.app.core.license.ShopNote
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.findActivity

/** Hemat berapa persen dibanding bayar per bulan; 0 = tidak lebih murah atau tidak bisa dibandingkan. */
internal fun savedPercent(plan: Plan, offers: Map<Plan, Offer>): Int {
    val months = when (plan) {
        Plan.Quarter -> 3
        Plan.Year -> 12
        else -> return 0
    }
    val month = offers[Plan.Month] ?: return 0
    val price = offers[plan] ?: return 0
    if (month.micros <= 0 || month.currency != price.currency) return 0
    return (100 - price.micros * 100.0 / (month.micros * months)).toInt().coerceAtLeast(0)
}

/** Paket dan harga dari Google Play. */
@Composable
internal fun PlayPlans(license: LicenseManager, state: LicenseState) {
    val shop = license.shop
    val offers by shop.offers.collectAsStateWithLifecycle()
    val note by shop.note.collectAsStateWithLifecycle()
    val busy by shop.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DisposableEffect(shop) {
        shop.refresh()
        onDispose { shop.clearNote() }
    }
    val forever = state.pro && state.plan == Plan.Lifetime
    if (state.doubled) StatusBanner(stringResource(R.string.play_doubled), YukColors.Warning) { manage(context) }
    if (!forever) {
        val known = offers
        val sold = Plan.Store.filter { known?.containsKey(it) == true }
        var picked by rememberSaveable { mutableStateOf(Plan.Year) }
        val pick = picked.takeIf { it in sold } ?: sold.firstOrNull()
        Text(stringResource(if (state.pro) R.string.play_switch else R.string.license_pick), style = YukType.TitleSmall, color = YukColors.TextPrimary)
        if (known != null) Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            sold.forEach { p -> StoreRow(p, known, p == pick, mine = state.pro && !state.unnamed && state.plan == p) { picked = p } }
        }
        if (known == null) {
            if (note == null) StatusBanner(stringResource(R.string.price_loading), YukColors.TextSecondary)
        } else if (sold.isEmpty() && note != ShopNote.NotReady) StatusBanner(stringResource(R.string.play_not_ready), YukColors.Warning)
        if (pick != null && known != null) {
            val mine = state.pro && !state.unnamed && state.plan == pick
            PillButton(
                stringResource(
                    when {
                        mine -> R.string.play_current
                        pick == Plan.Lifetime -> R.string.play_buy
                        state.pro -> R.string.play_change
                        else -> R.string.play_subscribe
                    },
                ),
                onClick = { context.findActivity()?.let { shop.buy(it, pick, license.phone) } }, enabled = !busy && !mine, modifier = Modifier.fillMaxWidth(),
            )
            Text(terms(pick, known.getValue(pick).price), style = YukType.BodySmall, color = YukColors.TextSecondary)
            if (pick == Plan.Lifetime && state.pro) Text(stringResource(R.string.play_lifetime_switch), style = YukType.BodySmall, color = YukColors.Warning)
        }
    }
    note?.let { n ->
        StatusBanner(
            stringResource(
                when (n) {
                    ShopNote.Bought -> R.string.play_note_bought
                    ShopNote.Pending -> R.string.play_note_pending
                    ShopNote.Offline -> R.string.play_note_offline
                    ShopNote.NoStore -> R.string.play_note_no_store
                    ShopNote.NotReady -> R.string.play_not_ready
                    ShopNote.Failed -> R.string.play_note_failed
                    ShopNote.Restored -> R.string.play_note_restored
                    ShopNote.Nothing -> R.string.play_note_nothing
                },
            ),
            when (n) {
                ShopNote.Bought, ShopNote.Restored -> YukColors.Success
                ShopNote.Pending, ShopNote.Nothing -> YukColors.TextSecondary
                else -> YukColors.Warning
            },
        )
    }
    PillButton(
        stringResource(if (busy) R.string.play_restoring else R.string.play_restore), onClick = { shop.refresh(told = true) }, enabled = !busy,
        variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
    )
    if (state.pro && (!forever || state.doubled)) PillButton(
        stringResource(R.string.play_manage), onClick = { manage(context) }, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
    )
}

/** Yang harus jelas sebelum membayar: berapa, tiap kapan, dan cara berhenti. */
@Composable
private fun terms(p: Plan, price: String): String = when (p) {
    Plan.Month -> stringResource(R.string.play_terms_month, price)
    Plan.Quarter -> stringResource(R.string.play_terms_quarter, price)
    Plan.Year -> stringResource(R.string.play_terms_year, price)
    else -> stringResource(R.string.play_terms_lifetime, price)
}

@Composable
private fun StoreRow(p: Plan, offers: Map<Plan, Offer>, on: Boolean, mine: Boolean, onPick: () -> Unit) {
    val saved = savedPercent(p, offers)
    Row(
        Modifier.fillMaxWidth().background(YukColors.Surface).border(if (on) 2.dp else 1.dp, if (on) YukColors.Accent else YukColors.Border)
            .selectable(on, role = Role.RadioButton, onClick = onPick).padding(Dimens.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).border(2.dp, if (on) YukColors.Accent else YukColors.BorderStrong, PillShape), contentAlignment = Alignment.Center) {
            if (on) Box(Modifier.size(10.dp).background(YukColors.Accent, PillShape))
        }
        Spacer(Modifier.width(Dimens.S2))
        Column(Modifier.weight(1f)) {
            Text(stringResource(p.label), style = YukType.TitleSmall, color = YukColors.TextPrimary)
            Text(
                when {
                    mine -> stringResource(R.string.play_current)
                    saved > 0 -> stringResource(R.string.plan_year_hint, saved)
                    p == Plan.Lifetime -> stringResource(R.string.plan_lifetime_hint)
                    p == Plan.Month -> stringResource(R.string.plan_month_hint)
                    else -> stringResource(R.string.play_cancel_anytime)
                },
                style = YukType.BodySmall, color = if (mine || saved > 0) YukColors.AccentSoft else YukColors.TextSecondary,
            )
        }
        Spacer(Modifier.width(Dimens.S1))
        Column(horizontalAlignment = Alignment.End) {
            Text(offers.getValue(p).price, style = YukType.TitleSmall, color = YukColors.TextPrimary)
            Text(
                stringResource(
                    when (p) {
                        Plan.Month -> R.string.play_per_month
                        Plan.Quarter -> R.string.play_per_quarter
                        Plan.Year -> R.string.play_per_year
                        else -> R.string.play_once
                    },
                ),
                style = YukType.BodySmall, color = YukColors.TextSecondary,
            )
        }
    }
}

/** Halaman langganan di Google Play: ganti kartu, berhenti, atau lanjutkan lagi. */
private fun manage(context: Context) {
    val page = Uri.parse("https://play.google.com/store/account/subscriptions?sku=${PlayIds.PRO}&package=${context.packageName}")
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page)) }
}
