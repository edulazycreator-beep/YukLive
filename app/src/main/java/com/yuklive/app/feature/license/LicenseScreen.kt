package com.yuklive.app.feature.license

import com.yuklive.app.core.Edition
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.BuildConfig
import com.yuklive.app.R
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.LicenseState
import com.yuklive.app.core.license.Plan
import com.yuklive.app.core.license.PlanQuota
import com.yuklive.app.core.license.Price
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.license.RedeemResult
import com.yuklive.app.feature.studio.StudioSheet
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ScreenHeader
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 29000 → "Rp29.000" */
internal fun rupiah(v: Int) = "Rp" + NumberFormat.getIntegerInstance(Locale.forLanguageTag("id")).format(v)

/** "Rp29.000 / US$1.99" */
internal fun money(rupiah: Int, dollars: Double) = rupiah(rupiah) + if (dollars > 0) " / " + usd(dollars) else ""

internal fun usd(v: Double) = "US$" + String.format(Locale.US, "%.2f", v).removeSuffix(".00")

internal fun dateOf(day: Long): String = DateFormat.getDateInstance(DateFormat.LONG).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(TimeUnit.DAYS.toMillis(day)))

/** "PRO 1 Tahun", atau "Gratis". */
@Composable
fun planName(s: LicenseState): String = when {
    !s.pro -> stringResource(Plan.Free.label)
    s.unnamed -> "PRO"
    s.trial -> stringResource(R.string.plan_trial)
    s.promo && s.lastDay != null -> stringResource(R.string.plan_promo)
    else -> "PRO " + stringResource(s.plan.label)
}

/** Sampai kapan lisensinya berlaku, dalam satu baris. */
@Composable
fun planDetail(s: LicenseState): String {
    val last = s.lastDay
    return when {
        s.store && s.plan != Plan.Lifetime -> stringResource(if (s.renews) R.string.play_renews else R.string.play_ends)
        last != null -> stringResource(R.string.license_until, dateOf(last))
        s.pro -> stringResource(R.string.license_forever)
        s.removed -> stringResource(R.string.license_removed)
        s.trialEnded -> stringResource(R.string.trial_ended)
        s.ended != null -> stringResource(R.string.license_ended, stringResource(s.ended.label))
        else -> stringResource(R.string.license_free_desc)
    }
}

/** Paket, harga, beli lewat WhatsApp atau Telegram, dan menukarkan kode. */
@Composable
fun LicenseScreen(onBack: () -> Unit) {
    val license = LocalLicense.current
    val state by license.state.collectAsStateWithLifecycle()
    val prices by license.prices.prices.collectAsStateWithLifecycle()
    val quotas by license.prices.quotas.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val noPrices by license.prices.failed.collectAsStateWithLifecycle()
    LaunchedEffect(license, prices == null) {
        if (!Edition.WEB) return@LaunchedEffect
        license.prices.refresh()
        // Belum pernah tersambung: dicoba terus selama layar ini terbuka, jadi harganya muncul begitu ada internet.
        while (prices == null) {
            delay(5_000)
            license.prices.refresh()
        }
    }
    var picked by rememberSaveable { mutableStateOf(Plan.Year) }
    var redeeming by remember { mutableStateOf(false) }
    var promo by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.license_title), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = Dimens.ScreenPadding).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(Dimens.S2),
            ) {
                // ---------------- Lisensi HP ini
                Column(Modifier.fillMaxWidth().background(YukColors.Surface).border(1.dp, if (state.pro) YukColors.Accent else YukColors.Border)) {
                    Column(Modifier.padding(Dimens.S2)) {
                        YukLabel(stringResource(R.string.license_yours))
                        Spacer(Modifier.height(6.dp))
                        Text(planName(state), style = YukType.Headline, color = YukColors.TextPrimary)
                        Text(planDetail(state), style = YukType.Body, color = if (state.ended != null || state.removed) YukColors.Warning else YukColors.TextSecondary)
                    }
                }
                if (state.open) StatusBanner(stringResource(R.string.license_open), YukColors.AccentSoft)
                TrialOffer(license)

                // ---------------- Pilih paket
                val today = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis().let { it + TimeZone.getDefault().getOffset(it) })
                val plans = state.showsPlans(today)
                if (!Edition.WEB) PlayPlans(license, state) else {
                if (plans) {
                Text(stringResource(R.string.license_pick), style = YukType.TitleSmall, color = YukColors.TextPrimary)
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    Plan.Paid.forEach { p -> PlanRow(p, prices, quotas[p], p == picked) { picked = p } }
                }
                if (prices == null) StatusBanner(stringResource(if (noPrices) R.string.price_offline else R.string.price_loading), if (noPrices) YukColors.Warning else YukColors.TextSecondary)
                SellerButtons { order(context, picked, prices?.get(picked), state) }
                }
                // Kode perpanjangan tetap bisa ditukarkan kapan saja; yang sudah Selamanya tidak memerlukannya.
                if (!state.bought || state.lastDay != null) PillButton(
                    stringResource(R.string.license_redeem), onClick = { redeeming = true }, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Redeem,
                )
                if (!state.bought) PillButton(
                    stringResource(R.string.promo_redeem), onClick = { promo = true }, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.LocalOffer,
                )
                if (plans) Text(stringResource(R.string.license_how), style = YukType.BodySmall, color = YukColors.TextSecondary)
                }

                // ---------------- Isi paket
                Text(stringResource(R.string.license_compare), style = YukType.TitleSmall, color = YukColors.TextPrimary)
                Compare()
                Spacer(Modifier.height(Dimens.S3))
            }
        }
    }
    if (Edition.WEB && redeeming) RedeemSheet(license, promo = false) { redeeming = false }
    if (Edition.WEB && promo) RedeemSheet(license, promo = true) { promo = false }
}

@Composable
private fun PlanRow(p: Plan, prices: Map<Plan, Price>?, quota: PlanQuota?, on: Boolean, onPick: () -> Unit) {
    val price = prices?.get(p)
    val month = prices?.get(Plan.Month)
    val saved = if (price != null && month != null) 100 - (price.rupiah * 100L / (month.rupiah * 12L)).toInt() else 0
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
                    p == Plan.Year && saved > 0 -> stringResource(R.string.plan_year_hint, saved)
                    p == Plan.Year -> stringResource(R.string.plan_year_plain)
                    p == Plan.Lifetime -> stringResource(R.string.plan_lifetime_hint)
                    else -> stringResource(R.string.plan_month_hint)
                },
                style = YukType.BodySmall, color = if (p == Plan.Year) YukColors.AccentSoft else YukColors.TextSecondary,
            )
            if (quota != null) Text(quotaText(p, quota), style = YukType.BodySmall, color = YukColors.TextPrimary)
        }
        if (price == null) return@Row
        Spacer(Modifier.width(Dimens.S1))
        Column(horizontalAlignment = Alignment.End) {
            price.was?.let {
                Text(rupiah(it), style = YukType.BodySmall.copy(textDecoration = TextDecoration.LineThrough), color = YukColors.TextSecondary)
            }
            Text(rupiah(price.rupiah), style = YukType.TitleSmall, color = YukColors.TextPrimary)
            Text(usd(price.dollars), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
    }
}

/** "60 kredit AI + 2 jam subtitle AI per bulan" */
@Composable
private fun quotaText(p: Plan, q: PlanQuota): String {
    val parts = buildList {
        if (q.credits > 0) add(stringResource(R.string.quota_credits, q.credits))
        if (q.minutes > 0) add(if (q.minutes % 60 == 0) stringResource(R.string.quota_hours, q.minutes / 60) else stringResource(R.string.quota_minutes, q.minutes))
    }.joinToString(" + ")
    return if (p == Plan.Year) stringResource(R.string.quota_monthly, parts) else parts
}

/** Perbandingan isi paket Gratis dan PRO. */
@Composable
private fun Compare() {
    Column(Modifier.fillMaxWidth().background(YukColors.Surface).border(1.dp, YukColors.Border)) {
        Row(Modifier.padding(horizontal = Dimens.S2, vertical = 10.dp)) {
            Spacer(Modifier.weight(1f))
            YukLabel(stringResource(Plan.Free.label), Modifier.width(COLUMN))
            YukLabel("PRO", Modifier.width(COLUMN), color = YukColors.AccentSoft)
        }
        listOf(R.string.free_live, R.string.free_inputs, R.string.free_overlay, R.string.free_audio, R.string.free_ai, R.string.free_record).forEach { CompareRow(stringResource(it), null, true) }
        ProFeature.entries.filter { Edition.WEB || it != ProFeature.Ndi }.forEach { CompareRow(stringResource(it.label), stringResource(it.description), false) }
    }
}

@Composable
private fun CompareRow(title: String, detail: String?, free: Boolean) {
    HairlineDivider()
    Row(Modifier.padding(horizontal = Dimens.S2, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Dimens.S1)) {
            Text(title, style = YukType.Body, color = YukColors.TextPrimary)
            if (detail != null) Text(detail, style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
        listOf(free, true).forEach { on ->
            Box(Modifier.width(COLUMN)) {
                if (on) Icon(Icons.Outlined.Check, stringResource(R.string.license_included), tint = YukColors.Success, modifier = Modifier.size(20.dp))
                else Text("–", style = YukType.Body, color = YukColors.TextDisabled)
            }
        }
    }
}

@Composable
private fun RedeemSheet(license: LicenseManager, promo: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by license.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<RedeemResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun send(code: String) {
        if (busy) return
        busy = true
        result = null
        scope.launch {
            result = if (promo) license.redeemPromo(code) else license.redeem(code)
            busy = false
        }
    }
    StudioSheet(stringResource(if (promo) R.string.promo_redeem else R.string.license_redeem), onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.S2)) {
            if (result == RedeemResult.Done) {
                Text(stringResource(R.string.redeem_done, planName(state)), style = YukType.Title, color = YukColors.Success)
                Text(planDetail(state), style = YukType.Body, color = YukColors.TextPrimary)
                PillButton(stringResource(R.string.action_close), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
                return@Column
            }
            Text(stringResource(if (promo) R.string.promo_hint else R.string.redeem_hint), style = YukType.Body, color = YukColors.TextSecondary)
            YukTextField(
                text,
                {
                    text = it
                    result = null
                },
                placeholder = if (promo) stringResource(R.string.promo_example) else "OPL1-…", singleLine = promo, minLines = if (promo) 1 else 3,
                error = when (result) {
                    RedeemResult.NotCode -> stringResource(R.string.redeem_not_code)
                    RedeemResult.OtherPhone -> stringResource(R.string.redeem_other_phone)
                    RedeemResult.Ended -> stringResource(R.string.redeem_ended)
                    RedeemResult.Used -> stringResource(R.string.redeem_used)
                    RedeemResult.Blocked -> stringResource(R.string.redeem_blocked)
                    RedeemResult.Forever -> stringResource(R.string.redeem_forever)
                    RedeemResult.Offline -> stringResource(R.string.redeem_offline)
                    RedeemResult.Server -> stringResource(R.string.redeem_server)
                    RedeemResult.NotPromo -> stringResource(R.string.promo_unknown)
                    RedeemResult.PromoOver -> stringResource(R.string.promo_over)
                    RedeemResult.PromoFull -> stringResource(R.string.promo_full)
                    RedeemResult.PromoUsed -> stringResource(R.string.promo_used)
                    RedeemResult.Wait -> stringResource(R.string.promo_wait)
                    RedeemResult.NotOpenYet -> stringResource(R.string.redeem_not_open)
                    else -> null
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                PillButton(stringResource(R.string.action_paste), onClick = {
                    paste(context)?.let {
                        text = it
                        send(it)
                    }
                }, variant = PillVariant.Secondary, icon = Icons.Outlined.ContentPaste, modifier = Modifier.weight(1f))
                PillButton(stringResource(if (busy) R.string.redeem_busy else R.string.redeem_activate), onClick = { send(text) }, enabled = !busy && text.isNotBlank(), modifier = Modifier.weight(1f))
            }
        }
    }
}

private val COLUMN = 56.dp

internal fun copy(context: Context, text: String) =
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("OPhoneLive", text))

/** Isi papan klip; null kalau kosong. */
fun paste(context: Context): String? =
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.ifEmpty { null }

/** Pesan untuk penjual, sudah berisi paket dan jenis HP-nya. */
private fun order(context: Context, plan: Plan, price: Price?, state: LicenseState): String = context.getString(
    R.string.license_message, context.getString(plan.label), price?.let { " (" + money(it.rupiah, it.dollars) + ")" }.orEmpty(),
    "${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")",
) + (state.lastDay?.let { "\n" + context.getString(R.string.license_message_active, dateOf(it)) } ?: "")
