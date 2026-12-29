package com.yuklive.app.feature.license

import com.yuklive.app.core.license.Price
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.BuildConfig
import com.yuklive.app.R
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.LicenseState
import com.yuklive.app.core.license.Plan
import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.license.RedeemResult
import com.yuklive.app.core.license.SELLER_WHATSAPP
import com.yuklive.app.feature.studio.DockIcon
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
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** 29000 → "Rp29.000" */
internal fun rupiah(v: Int) = "Rp" + NumberFormat.getIntegerInstance(Locale.forLanguageTag("id")).format(v)

internal fun dateOf(day: Long): String = DateFormat.getDateInstance(DateFormat.LONG).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(TimeUnit.DAYS.toMillis(day)))

/** "PRO 1 Tahun", atau "Gratis". */
@Composable
fun planName(s: LicenseState): String = if (s.pro) "PRO " + stringResource(s.plan.label) else stringResource(Plan.Free.label)

/** Sampai kapan lisensinya berlaku, dalam satu baris. */
@Composable
fun planDetail(s: LicenseState): String {
    val last = s.lastDay
    return when {
        last != null -> stringResource(R.string.license_until, dateOf(last))
        s.pro -> stringResource(R.string.license_forever)
        s.ended != null -> stringResource(R.string.license_ended, stringResource(s.ended.label))
        else -> stringResource(R.string.license_free_desc)
    }
}

/** Paket, harga, beli lewat WhatsApp, dan menukarkan kode. */
@Composable
fun LicenseScreen(onBack: () -> Unit) {
    val license = LocalLicense.current
    val state by license.state.collectAsStateWithLifecycle()
    val prices by license.prices.prices.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(license) { license.prices.refresh() }
    var picked by rememberSaveable { mutableStateOf(Plan.Year) }
    var redeeming by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var noWhatsApp by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        delay(2_000)
        copied = false
    }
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
                        Text(planDetail(state), style = YukType.Body, color = if (state.ended != null) YukColors.Warning else YukColors.TextSecondary)
                    }
                    HairlineDivider()
                    Row(Modifier.padding(start = Dimens.S2), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                            Text(stringResource(if (copied) R.string.license_copied else R.string.license_device), style = YukType.BodySmall,
                                color = if (copied) YukColors.Success else YukColors.TextSecondary)
                            Text(state.device, style = YukType.Mono, color = YukColors.TextPrimary)
                        }
                        DockIcon(Icons.Outlined.ContentCopy, stringResource(R.string.license_copy)) {
                            copy(context, state.device)
                            copied = true
                        }
                    }
                }
                if (state.open) StatusBanner(stringResource(R.string.license_open), YukColors.AccentSoft)

                // ---------------- Pilih paket
                Text(stringResource(R.string.license_pick), style = YukType.TitleSmall, color = YukColors.TextPrimary)
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    Plan.Paid.forEach { p -> PlanRow(p, prices, p == picked) { picked = p } }
                }
                PillButton(
                    stringResource(R.string.license_buy), onClick = { noWhatsApp = !buy(context, picked, prices.getValue(picked), state) }, modifier = Modifier.fillMaxWidth(),
                    icon = Icons.AutoMirrored.Outlined.Chat,
                )
                if (noWhatsApp) StatusBanner(stringResource(R.string.license_no_whatsapp), YukColors.Warning)
                PillButton(
                    stringResource(R.string.license_redeem), onClick = { redeeming = true }, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Redeem,
                )
                Text(stringResource(R.string.license_how), style = YukType.BodySmall, color = YukColors.TextSecondary)

                // ---------------- Isi paket
                Text(stringResource(R.string.license_compare), style = YukType.TitleSmall, color = YukColors.TextPrimary)
                Compare()
                Spacer(Modifier.height(Dimens.S3))
            }
        }
    }
    if (redeeming) RedeemSheet(license) { redeeming = false }
}

@Composable
private fun PlanRow(p: Plan, prices: Map<Plan, Price>, on: Boolean, onPick: () -> Unit) {
    val price = prices.getValue(p)
    val saved = 100 - (price.rupiah * 100L / (prices.getValue(Plan.Month).rupiah * 12L)).toInt()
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
        }
        Spacer(Modifier.width(Dimens.S1))
        Column(horizontalAlignment = Alignment.End) {
            price.was?.let {
                Text(rupiah(it), style = YukType.BodySmall.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough), color = YukColors.TextSecondary)
            }
            Text(rupiah(price.rupiah), style = YukType.TitleSmall, color = YukColors.TextPrimary)
            Text("B$" + price.ringgitBrunei, style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
    }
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
        ProFeature.entries.forEach { CompareRow(stringResource(it.label), stringResource(it.description), false) }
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
private fun RedeemSheet(license: LicenseManager, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by license.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<RedeemResult?>(null) }
    fun send(code: String) {
        result = license.redeem(code)
    }
    StudioSheet(stringResource(R.string.license_redeem), onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.S2)) {
            if (result == RedeemResult.Done) {
                Text(stringResource(R.string.redeem_done, planName(state)), style = YukType.Title, color = YukColors.Success)
                Text(planDetail(state), style = YukType.Body, color = YukColors.TextPrimary)
                PillButton(stringResource(R.string.action_close), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
                return@Column
            }
            Text(stringResource(R.string.redeem_hint), style = YukType.Body, color = YukColors.TextSecondary)
            YukTextField(
                text,
                {
                    text = it
                    result = null
                },
                placeholder = "OPL1-…", singleLine = false, minLines = 3,
                error = when (result) {
                    RedeemResult.NotCode -> stringResource(R.string.redeem_not_code)
                    RedeemResult.OtherPhone -> stringResource(R.string.redeem_other_phone, state.device)
                    RedeemResult.Ended -> stringResource(R.string.redeem_ended)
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
                PillButton(stringResource(R.string.redeem_activate), onClick = { send(text) }, enabled = text.isNotBlank(), modifier = Modifier.weight(1f))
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

/** Buka WhatsApp penjual dengan pesan yang sudah berisi paket dan ID HP ini. @return false = tidak bisa dibuka, pesannya disalin. */
private fun buy(context: Context, plan: Plan, price: Price, state: LicenseState): Boolean {
    val message = context.getString(
        R.string.license_message, context.getString(plan.label), rupiah(price.rupiah) + " / B$" + price.ringgitBrunei, state.device,
        "${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")",
    ) + (state.lastDay?.let { "\n" + context.getString(R.string.license_message_active, dateOf(it)) } ?: "")
    return messageSeller(context, message)
}

/** Buka WhatsApp penjual. @return false = tidak bisa dibuka, pesannya disalin. */
internal fun messageSeller(context: Context, message: String): Boolean {
    val link = Uri.parse("https://wa.me/$SELLER_WHATSAPP?text=" + Uri.encode(message))
    val opened = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link)) }.isSuccess
    if (!opened) copy(context, "+$SELLER_WHATSAPP\n$message")
    return opened
}
