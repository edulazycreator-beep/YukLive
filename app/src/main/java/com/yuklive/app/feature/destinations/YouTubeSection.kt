package com.yuklive.app.feature.destinations

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.AccountPicker
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.yuklive.app.R
import com.yuklive.app.core.youtube.YouTubeApi
import com.yuklive.app.core.youtube.YouTubePrivacy
import com.yuklive.app.core.youtube.YouTubeStream
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import java.security.MessageDigest

/** Keadaan bagian YouTube di dialog tujuan. */
data class YouTubeState(
    val busy: Boolean = false,
    val stream: YouTubeStream? = null,
    /** Alasan gagal: kode dari YouTube atau dari Google. */
    val error: String? = null,
    val link: String? = null,
)

/**
 * Pilih akun, lalu minta izin YouTube lewat layanan Google di HP. Kata sandi tidak pernah lewat aplikasi ini,
 * dan izinnya diingat Google, jadi tidak ada token yang disimpan di sini.
 */
@Composable
private fun rememberGoogleLogin(onToken: (String) -> Unit, onError: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    fun failed(e: Throwable) = onError(
        when {
            e is ApiException && (e.statusCode == CommonStatusCodes.CANCELED || e.statusCode == 12501) -> null
            e is ApiException && (e.statusCode == CommonStatusCodes.DEVELOPER_ERROR || "UNREGISTERED" in e.message.orEmpty().uppercase()) -> "unregistered"
            e is ApiException && e.statusCode == CommonStatusCodes.NETWORK_ERROR -> "network"
            e is ApiException -> "google${e.statusCode}"
            else -> "noPlayServices"
        },
    )
    fun done(r: AuthorizationResult) = r.accessToken?.let(onToken) ?: onError("googleEmpty")
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        // Dibatalkan pun datanya bisa berisi alasan, mis. aplikasi belum didaftarkan.
        runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data) }.fold(::done, ::failed)
    }
    val accounts = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val name = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (result.resultCode != Activity.RESULT_OK || name == null) {
            onError(null)
            return@rememberLauncherForActivityResult
        }
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(YouTubeApi.SCOPE))).setAccount(Account(name, "com.google")).build()
        Identity.getAuthorizationClient(context).authorize(request)
            .addOnSuccessListener { r ->
                val ask = r.pendingIntent
                if (r.hasResolution() && ask != null) consent.launch(IntentSenderRequest.Builder(ask.intentSender).build()) else done(r)
            }
            .addOnFailureListener(::failed)
    }
    return {
        try {
            accounts.launch(
                AccountPicker.newChooseAccountIntent(
                    AccountPicker.AccountChooserOptions.Builder().setAllowableAccountsTypes(listOf("com.google")).setAlwaysShowAccountPicker(true).build(),
                ),
            )
        } catch (_: ActivityNotFoundException) {
            onError("noPlayServices")
        }
    }
}

/** Menunggu pendaftaran di Google Cloud selesai. Selama false, stream key disalin dari YouTube Studio. */
private const val GOOGLE_LOGIN = false

/** Masuk dengan Google untuk mengisi stream key, lalu (kalau mau) membuat siarannya sekalian. */
@Composable
internal fun YouTubeSection(viewModel: DestinationsViewModel, state: YouTubeState) {
    val context = LocalContext.current
    val login = rememberGoogleLogin(onToken = viewModel::youtubeLogin, onError = viewModel::youtubeFailed)
    Column(
        Modifier.fillMaxWidth().border(1.dp, YukColors.Border).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val stream = state.stream
        if (stream == null) {
            if (GOOGLE_LOGIN) {
                PillButton(
                    stringResource(if (state.busy) R.string.youtube_loading else R.string.youtube_login), onClick = login, enabled = !state.busy,
                    icon = Icons.AutoMirrored.Outlined.Login, modifier = Modifier.fillMaxWidth(), height = 44.dp,
                )
                Text(stringResource(R.string.youtube_login_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            } else Text(stringResource(R.string.youtube_studio_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            PillButton(
                stringResource(R.string.youtube_open_studio), onClick = { open(context, "https://www.youtube.com/live_dashboard") },
                variant = PillVariant.Secondary, icon = Icons.AutoMirrored.Outlined.OpenInNew, modifier = Modifier.fillMaxWidth(), height = 40.dp,
            )
        } else {
            Text(stringResource(R.string.youtube_connected, stream.channel), style = YukType.Body, color = YukColors.Success)
            PillButton(stringResource(R.string.youtube_other_account), onClick = login, enabled = !state.busy, variant = PillVariant.Secondary, height = 36.dp)
            NewBroadcast(state, viewModel::youtubeBroadcast)
        }
        state.error?.let { YouTubeProblem(it) }
    }
}

@Composable
private fun NewBroadcast(state: YouTubeState, onCreate: (String, YouTubePrivacy, Boolean) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf(YouTubePrivacy.Public) }
    var kids by remember { mutableStateOf(false) }
    val link = state.link
    if (link != null) {
        Text(stringResource(R.string.youtube_broadcast_ready), style = YukType.Body, color = YukColors.TextPrimary)
        SelectionContainer { Text(link, style = YukType.Mono, color = YukColors.AccentSoft) }
        PillButton(stringResource(R.string.youtube_share), onClick = {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null))
        }, variant = PillVariant.Secondary, height = 40.dp)
        return
    }
    Text(stringResource(R.string.youtube_broadcast_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    YukTextField(title, { title = it.take(100) }, label = stringResource(R.string.youtube_title))
    val names = listOf(R.string.youtube_public, R.string.youtube_unlisted, R.string.youtube_private).map { stringResource(it) }
    SegmentedPills(names, YouTubePrivacy.entries.indexOf(privacy), { privacy = YouTubePrivacy.entries[it] }, wrap = true)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.youtube_kids), style = YukType.BodySmall, color = YukColors.TextSecondary, modifier = Modifier.weight(1f))
        PillToggle(kids, { kids = it })
    }
    PillButton(
        stringResource(if (state.busy) R.string.youtube_loading else R.string.youtube_create), onClick = { onCreate(title, privacy, kids) },
        enabled = !state.busy && title.isNotBlank(), modifier = Modifier.fillMaxWidth(), height = 44.dp,
    )
}

@Composable
private fun YouTubeProblem(code: String) {
    val context = LocalContext.current
    Text(
        when (code) {
            "liveStreamingNotEnabled", "livePermissionBlocked", "insufficientLivePermissions" -> stringResource(R.string.youtube_err_live)
            "youtubeSignupRequired" -> stringResource(R.string.youtube_err_channel)
            "accessNotConfigured", "SERVICE_DISABLED" -> stringResource(R.string.youtube_err_api)
            "quotaExceeded", "rateLimitExceeded", "dailyLimitExceeded" -> stringResource(R.string.youtube_err_quota)
            "network" -> stringResource(R.string.youtube_err_network)
            "noPlayServices" -> stringResource(R.string.youtube_err_play)
            "unregistered" -> stringResource(R.string.youtube_err_unregistered)
            else -> stringResource(R.string.youtube_err_other, code)
        },
        style = YukType.BodySmall, color = YukColors.Live,
    )
    if (code == "liveStreamingNotEnabled") PillButton(
        stringResource(R.string.youtube_enable_live), onClick = { open(context, "https://www.youtube.com/features") }, variant = PillVariant.Secondary, height = 40.dp,
    )
    // Dua data ini yang diminta Google Cloud saat mendaftarkan aplikasi.
    if (code == "unregistered") SelectionContainer {
        Text("${context.packageName}\nSHA-1 ${remember { signature(context) }}", style = YukType.Mono, color = YukColors.TextPrimary)
    }
}

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** SHA-1 tanda tangan aplikasi yang sedang terpasang. */
@Suppress("DEPRECATION")
private fun signature(context: Context): String = runCatching {
    val pm = context.packageManager
    val bytes = if (Build.VERSION.SDK_INT >= 28) {
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0].toByteArray()
    } else pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!![0].toByteArray()
    MessageDigest.getInstance("SHA-1").digest(bytes).joinToString(":") { "%02X".format(it) }
}.getOrDefault("?")
