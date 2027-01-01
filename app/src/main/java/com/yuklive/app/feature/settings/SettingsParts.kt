package com.yuklive.app.feature.settings

import android.provider.DocumentsContract
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.feature.license.paste
import com.yuklive.app.feature.license.planDetail
import com.yuklive.app.feature.license.planName
import com.yuklive.app.stream.RecordingStore
import com.yuklive.app.ui.components.AppLogo
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.Palettes
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.SystemLook
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.findActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Gelap atau terang, dengan contoh logo dan warnanya; langsung berlaku. */
@Composable
internal fun ThemePicker() {
    val context = LocalContext.current
    val now = YukColors.chosen
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        Palettes.All.forEach { p ->
            val on = p === now
            Column(
                Modifier.weight(1f).border(if (on) 2.dp else 1.dp, if (on) YukColors.Accent else YukColors.Border)
                    .selectable(on, role = Role.RadioButton) {
                        YukColors.choose(context, p)
                        context.findActivity()?.let { SystemLook.applyTheme(it, p) }
                    },
            ) {
                Row(
                    Modifier.fillMaxWidth().height(68.dp).background(p.background).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(painterResource(if (p.light) R.drawable.ic_logo_light else R.drawable.ic_logo), null, Modifier.size(34.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Spacer(Modifier.width(48.dp).height(8.dp).background(p.textPrimary, PillShape))
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Spacer(Modifier.width(28.dp).height(10.dp).background(p.accent, PillShape))
                            Spacer(Modifier.width(15.dp).height(10.dp).background(p.borderStrong, PillShape))
                        }
                    }
                }
                Text(
                    stringResource(p.label), style = YukType.Body, color = if (on) YukColors.TextPrimary else YukColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth().background(YukColors.Surface).padding(horizontal = 14.dp, vertical = 8.dp), maxLines = 1,
                )
            }
        }
    }
}

/** Paket yang sedang dipakai; membuka halaman lisensi. */
@Composable
internal fun LicenseRow(onOpen: () -> Unit) {
    val state by LocalLicense.current.state.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().background(YukColors.Surface).border(1.dp, YukColors.Accent).selectable(false, role = Role.Button, onClick = onOpen).padding(Dimens.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppLogo(Modifier.size(32.dp))
        Spacer(Modifier.width(Dimens.S2))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.license_row, planName(state)), style = YukType.TitleSmall, color = YukColors.TextPrimary)
            Text(if (state.pro || state.ended != null || state.trialEnded) planDetail(state) else stringResource(R.string.license_row_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = YukColors.TextSecondary)
    }
}

/** Folder rekaman: bawaan Movies/OPhoneLive, atau folder pilihan pengguna. */
@Composable
internal fun RecordingFolder(store: RecordingStore) {
    val folder by store.folder.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch { refused = !withContext(Dispatchers.IO) { store.choose(tree) } }
    }
    ListRow(
        title = stringResource(R.string.settings_recording_folder), subtitle = store.label(folder), icon = Icons.Outlined.Folder, showChevron = true,
        // Dibuka di folder yang sedang dipakai, supaya tinggal memilih atau membuat folder di sebelahnya.
        onClick = {
            val here = folder?.let(Uri::parse) ?: DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Movies")
            runCatching { picker.launch(here) }
        },
    )
    if (refused) Text(
        stringResource(R.string.record_folder_refused), style = YukType.BodySmall, color = YukColors.Warning,
        modifier = Modifier.padding(start = 52.dp, end = Dimens.S2, bottom = 12.dp),
    )
    if (folder != null) {
        HairlineDivider()
        ListRow(title = stringResource(R.string.record_folder_default), subtitle = RecordingStore.DEFAULT, onClick = {
            refused = false
            store.useDefault()
        })
    }
}

/** Hasil memeriksa API key: null = belum diperiksa, "" = berfungsi, selain itu kode masalahnya. */
data class KeyCheck(val busy: Boolean = false, val problem: String? = null)

/** API key YouTube untuk overlay chat: tombol ke halaman Google, tempel, lalu diperiksa sendiri. */
@Composable
internal fun YouTubeKey(saved: String, check: KeyCheck, onSave: (String) -> Unit, onCheck: (String) -> Unit) {
    val context = LocalContext.current
    var key by remember(saved) { mutableStateOf(saved) }
    LaunchedEffect(key) {
        if (key == saved) return@LaunchedEffect
        delay(600)
        onSave(key)
        if (key.isNotEmpty()) onCheck(key)
    }
    Column(Modifier.padding(horizontal = Dimens.S2, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            Text(stringResource(R.string.settings_youtube_key), style = YukType.Body, color = YukColors.TextPrimary)
            Text(stringResource(R.string.settings_youtube_key_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
        KeyStep(1, R.string.youtube_key_step1) {
            PillButton(
                stringResource(R.string.youtube_key_enable), onClick = { open(context, "https://console.cloud.google.com/apis/library/youtube.googleapis.com") },
                height = 40.dp, icon = Icons.AutoMirrored.Outlined.OpenInNew, modifier = Modifier.fillMaxWidth(),
            )
        }
        KeyStep(2, R.string.youtube_key_step2) {
            PillButton(
                stringResource(R.string.youtube_key_create), onClick = { open(context, "https://console.cloud.google.com/apis/credentials") },
                height = 40.dp, icon = Icons.AutoMirrored.Outlined.OpenInNew, variant = PillVariant.Secondary, modifier = Modifier.fillMaxWidth(),
            )
        }
        KeyStep(3, R.string.youtube_key_step3) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                YukTextField(key, { key = it.trim() }, Modifier.weight(1f), placeholder = "AIza…")
                PillButton(
                    stringResource(R.string.action_paste), onClick = { paste(context)?.let { key = it.filterNot(Char::isWhitespace) } },
                    height = 44.dp, icon = Icons.Outlined.ContentPaste, variant = PillVariant.Secondary,
                )
            }
        }
        val problem = check.problem
        when {
            check.busy -> Text(stringResource(R.string.youtube_key_checking), style = YukType.BodySmall, color = YukColors.TextSecondary)
            key.isEmpty() || key != saved -> Unit
            problem == "" -> Text(stringResource(R.string.youtube_key_ok), style = YukType.BodySmall, color = YukColors.Success)
            problem != null -> Text(
                stringResource(
                    when (problem) {
                        "accessNotConfigured", "SERVICE_DISABLED" -> R.string.youtube_key_not_enabled
                        "quotaExceeded", "dailyLimitExceeded", "rateLimitExceeded" -> R.string.youtube_err_quota
                        "network" -> R.string.youtube_err_network
                        else -> R.string.youtube_key_wrong
                    },
                ),
                style = YukType.BodySmall, color = YukColors.Live,
            )
            else -> PillButton(stringResource(R.string.youtube_key_check), onClick = { onCheck(key) }, variant = PillVariant.Secondary, height = 36.dp)
        }
    }
}

@Composable
private fun KeyStep(number: Int, text: Int, action: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$number. " + stringResource(text), style = YukType.BodySmall, color = YukColors.TextSecondary)
        action()
    }
}

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
