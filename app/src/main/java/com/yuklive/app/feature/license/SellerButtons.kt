package com.yuklive.app.feature.license

import com.yuklive.app.core.Edition
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.yuklive.app.R
import com.yuklive.app.core.license.SELLER_TELEGRAM
import com.yuklive.app.core.license.SELLER_WHATSAPP
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Tempat memesan ke penjual. */
enum class Seller(val label: String, val contact: String, val link: String) {
    WhatsApp("WhatsApp", "+$SELLER_WHATSAPP", "https://wa.me/$SELLER_WHATSAPP?text="),
    Telegram("Telegram", "@$SELLER_TELEGRAM", "https://t.me/$SELLER_TELEGRAM?text="),
}

/** Tombol pesan lewat WhatsApp dan Telegram. @param message dibuat saat ditekan, berisi pilihan pembeli. */
@Composable
fun SellerButtons(message: () -> String) {
    if (!Edition.PRO) return
    val context = LocalContext.current
    var sent by remember { mutableStateOf<Pair<Seller, Boolean>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        Text(stringResource(R.string.license_buy), style = YukType.BodySmall, color = YukColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            Seller.entries.forEach { s ->
                PillButton(
                    s.label, onClick = { sent = s to open(context, s, message()) }, modifier = Modifier.weight(1f),
                    icon = if (s == Seller.WhatsApp) Icons.AutoMirrored.Outlined.Chat else Icons.AutoMirrored.Outlined.Send,
                )
            }
        }
        sent?.let { (s, opened) ->
            if (!opened) StatusBanner(stringResource(R.string.license_no_app, s.label, s.contact), YukColors.Warning)
            // Telegram versi lama membuka obrolannya tanpa mengisi pesan.
            else if (s == Seller.Telegram) Text(stringResource(R.string.license_paste_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
    }
}

/** Pesannya selalu ikut disalin, jadi bisa ditempel kalau aplikasinya tidak mengisinya. @return false = tidak bisa dibuka. */
private fun open(context: Context, seller: Seller, message: String): Boolean {
    copy(context, message)
    return runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(seller.link + Uri.encode(message)))) }.isSuccess
}
