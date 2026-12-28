package com.yuklive.app.feature.studio

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxWithConstraints
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.audio.AudioChannel
import com.yuklive.app.audio.MixerState
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukSlider
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Tombol yang paling sering dipakai saat siaran; ditaruh di jangkauan jempol. */
class QuickActions(
    val micOn: Boolean,
    val onMic: () -> Unit,
    /** Kamera depan / belakang; null = scene ini tidak memakai kamera HP. */
    val onFlip: (() -> Unit)?,
)

/**
 * Panel Mode Mudah: empat tombol besar dan daftar yang sedang tampil. Semua istilah dan pengaturan
 * teknis ada di Mode Lengkap.
 */
@Composable
fun EasyPanel(
    items: List<SourceItem>,
    status: @Composable (OverlayLayer) -> String?,
    quick: QuickActions,
    onAddCamera: () -> Unit,
    onAdd: () -> Unit,
    onVolume: () -> Unit,
    onOpen: (SourceItem) -> Unit,
    onToggleVisible: (SourceItem) -> Unit,
    onGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = Dimens.S2)) {
        item {
            Column(Modifier.padding(horizontal = Dimens.S2, vertical = Dimens.S1), verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    if (quick.onFlip != null) {
                        EasyTile(Icons.Outlined.Cameraswitch, stringResource(R.string.easy_flip), Modifier.weight(1f), onClick = quick.onFlip)
                    } else {
                        EasyTile(Icons.Outlined.CameraAlt, stringResource(R.string.easy_add_camera), Modifier.weight(1f), onClick = onAddCamera)
                    }
                    EasyTile(
                        if (quick.micOn) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                        stringResource(if (quick.micOn) R.string.easy_mic_on else R.string.easy_mic_off),
                        Modifier.weight(1f), alert = !quick.micOn, onClick = quick.onMic,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    EasyTile(Icons.Outlined.Add, stringResource(R.string.easy_add), Modifier.weight(1f), onClick = onAdd)
                    EasyTile(Icons.Outlined.GraphicEq, stringResource(R.string.easy_volume), Modifier.weight(1f), onClick = onVolume)
                }
            }
        }
        item {
            YukLabel(stringResource(R.string.easy_on_screen), modifier = Modifier.padding(horizontal = Dimens.S2, vertical = Dimens.S1))
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.easy_empty), style = YukType.BodySmall, color = YukColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Dimens.S2),
                )
            }
        }
        items(items, key = { it.key }) { item ->
            val layer = (item as SourceItem.Layer).layer
            HairlineDivider()
            ListRow(
                title = layer.name,
                subtitle = status(layer),
                icon = if (layer.type == LayerType.Video) videoIcon(layer.videoSource) else layerIcon(layer.type),
                onClick = { onOpen(item) },
                trailing = { PillToggle(layer.visible, { onToggleVisible(item) }) },
            )
        }
        item {
            HairlineDivider()
            ListRow(stringResource(R.string.guide_open), icon = Icons.Outlined.Info, showChevron = true, onClick = onGuide)
        }
    }
}

@Composable
private fun EasyTile(icon: ImageVector, label: String, modifier: Modifier, alert: Boolean = false, onClick: () -> Unit) {
    val color: Color = if (alert) YukColors.Live else YukColors.TextPrimary
    Column(
        modifier
            .height(68.dp)
            .background(YukColors.Surface)
            .border(1.dp, if (alert) YukColors.Live else YukColors.Border)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = YukType.BodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Volume tiap suara yang sedang dipakai, tanpa efek dan pengaturan lanjutan. */
@Composable
fun EasyVolume(mixer: MixerState, onMute: (AudioChannel, Boolean) -> Unit, onGain: (AudioChannel, Float) -> Unit) {
    if (mixer.masterMuted) {
        Text(stringResource(R.string.easy_all_muted), style = YukType.BodySmall, color = YukColors.Warning)
        Spacer(Modifier.height(Dimens.S1))
    }
    AudioChannel.entries.filter { it == AudioChannel.Mic || mixer.channels.getValue(it).active }.forEach { ch ->
        val cs = mixer.channels.getValue(ch)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(channelLabel(ch)), style = YukType.Body, color = YukColors.TextPrimary, modifier = Modifier.weight(1f))
            PillToggle(!cs.muted, { on -> onMute(ch, !on) })
        }
        Spacer(Modifier.height(6.dp))
        PeakMeter(if (cs.muted || mixer.masterMuted) 0f else cs.level)
        YukSlider(value = cs.gain, onValueChange = { onGain(ch, it) }, valueRange = 0f..2f)
        Spacer(Modifier.height(Dimens.S2))
    }
    Text(stringResource(R.string.easy_volume_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

// =============================================================== Panduan pertama

/** Apakah panduan pertama sudah pernah ditampilkan. */
object StudioGuide {
    private fun prefs(context: Context) = context.getSharedPreferences("studio_guide", Context.MODE_PRIVATE)
    fun seen(context: Context): Boolean = prefs(context).getBoolean("seen", false)
    fun markSeen(context: Context) = prefs(context).edit().putBoolean("seen", true).apply()
}

/** Tiga langkah memakai Studio, lalu pilihan tampilan. */
@Composable
fun StudioGuideContent(easy: Boolean, onPick: (Boolean) -> Unit) {
    listOf(R.string.guide_step_1, R.string.guide_step_2, R.string.guide_step_3).forEachIndexed { i, text ->
        Row(Modifier.padding(vertical = 6.dp)) {
            Text("${i + 1}", style = YukType.TitleSmall, color = YukColors.AccentSoft, modifier = Modifier.width(24.dp))
            Text(stringResource(text), style = YukType.Body, color = YukColors.TextPrimary)
        }
    }
    Spacer(Modifier.height(Dimens.S2))
    YukLabel(stringResource(R.string.guide_pick_mode))
    Spacer(Modifier.height(Dimens.S1))
    ModeCards(easy, onPick)
    Spacer(Modifier.height(Dimens.S1))
    Text(stringResource(R.string.guide_change_later), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

/** Pilihan Mode Mudah / Mode Lengkap; dipakai di panduan dan Pengaturan. Berdampingan kalau layarnya lebar. */
@Composable
fun ModeCards(easy: Boolean, onPick: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 480.dp) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                ModeCard(true, easy, onPick, Modifier.weight(1f).fillMaxHeight())
                ModeCard(false, easy, onPick, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                ModeCard(true, easy, onPick, Modifier.fillMaxWidth())
                ModeCard(false, easy, onPick, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ModeCard(value: Boolean, easy: Boolean, onPick: (Boolean) -> Unit, modifier: Modifier) {
    val on = value == easy
    Column(
        modifier
            .background(if (on) YukColors.Border else YukColors.Surface)
            .border(if (on) 2.dp else 1.dp, if (on) YukColors.Accent else YukColors.BorderStrong)
            .selectable(on, role = Role.RadioButton) { onPick(value) }
            .padding(Dimens.S2),
    ) {
        Text(stringResource(if (value) R.string.mode_easy else R.string.mode_full), style = YukType.TitleSmall, color = YukColors.TextPrimary)
        Text(stringResource(if (value) R.string.mode_easy_hint else R.string.mode_full_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}
