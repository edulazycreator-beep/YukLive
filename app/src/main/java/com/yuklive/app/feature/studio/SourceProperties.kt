package com.yuklive.app.feature.studio

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.audio.MixerState
import com.yuklive.app.audio.MusicState
import com.yuklive.app.overlay.chat.ChatStatus
import com.yuklive.app.stream.gl.LutPreset
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/**
 * Bottom sheet bersudut tajam untuk properti source / tambah source.
 * @param preview gambar yang tetap terlihat selagi isinya digulir: di kiri pada layar mendatar, di atas pada layar tegak.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSheet(title: String, onDismiss: () -> Unit, preview: (@Composable (Modifier) -> Unit)? = null, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SharpShape,
        containerColor = YukColors.Surface,
        contentColor = YukColors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 4.dp).size(width = 32.dp, height = 2.dp).background(YukColors.BorderStrong))
        },
    ) {
        if (preview != null) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding)) {
            val body: @Composable (Modifier) -> Unit = { m ->
                Column(m.verticalScroll(rememberScrollState()).padding(bottom = Dimens.S4)) { content() }
            }
            val (w, h) = maxWidth to maxHeight
            if (w > 480.dp && h < 480.dp) Row {
                Column(Modifier.width(w * 0.4f)) {
                    Text(title, style = YukType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Dimens.S1))
                    preview(Modifier.fillMaxWidth().heightIn(max = (h - 84.dp).coerceAtLeast(96.dp)))
                }
                Spacer(Modifier.width(Dimens.S2))
                body(Modifier.weight(1f))
            } else Column {
                Text(title, style = YukType.Title)
                Spacer(Modifier.height(Dimens.S1))
                preview(Modifier.fillMaxWidth().heightIn(max = 210.dp))
                Spacer(Modifier.height(Dimens.S2))
                body(Modifier.weight(1f, fill = false).fillMaxWidth())
            }
        } else Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding)
                .padding(bottom = Dimens.S4),
        ) {
            Text(title, style = YukType.Title)
            Spacer(Modifier.height(Dimens.S2))
            content()
        }
    }
}

fun chatStatusText(status: ChatStatus): Int = when (status) {
    ChatStatus.Idle -> R.string.chat_idle
    ChatStatus.NoKey -> R.string.chat_no_key
    ChatStatus.Connecting -> R.string.chat_connecting
    ChatStatus.Connected -> R.string.chat_connected
    ChatStatus.NotLive -> R.string.chat_not_live
    ChatStatus.Error -> R.string.chat_error
}

/** Properti source Musik: playlist & kontrol. Musik berbunyi selama scene-nya tayang. */
@Composable
fun MusicProperties(
    music: MusicState,
    mixer: MixerState,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
) {
    Text(stringResource(R.string.music_source_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(Dimens.S1))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                music.current?.title ?: stringResource(R.string.music_empty), style = YukType.Body, maxLines = 1,
                color = if (music.current != null) YukColors.TextPrimary else YukColors.TextSecondary,
            )
            if (music.playing) Text(
                stringResource(if (mixer.ducked) R.string.music_ducked else R.string.music_playing),
                style = YukType.BodySmall, color = if (mixer.ducked) YukColors.Warning else YukColors.Success,
            )
        }
        DockIcon(Icons.Outlined.SkipPrevious, stringResource(R.string.music_prev), enabled = music.tracks.isNotEmpty(), onClick = onPrev)
        DockIcon(
            if (music.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
            stringResource(R.string.music_play), enabled = music.tracks.isNotEmpty(), onClick = onToggle,
        )
        DockIcon(Icons.Outlined.SkipNext, stringResource(R.string.music_next), enabled = music.tracks.isNotEmpty(), onClick = onNext)
    }
    Spacer(Modifier.height(Dimens.S1))
    RowGroup {
        music.tracks.forEachIndexed { i, t ->
            if (i > 0) HairlineDivider()
            Row(Modifier.fillMaxWidth().padding(start = Dimens.S2, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${i + 1}. ${t.title}", style = YukType.BodySmall, maxLines = 1,
                    color = if (i == music.index) YukColors.TextPrimary else YukColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                DockIcon(Icons.Outlined.Close, stringResource(R.string.action_delete)) { onRemove(i) }
            }
        }
        if (music.tracks.isNotEmpty()) HairlineDivider()
        ListRow(title = stringResource(R.string.music_add), icon = Icons.Outlined.Add, onClick = onAdd)
    }
}

/** Simpan & panggil preset kamera. */
@Composable
fun CameraPresetSection(viewModel: StudioViewModel) {
    val presets by viewModel.cameraPresets.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    YukLabel(stringResource(R.string.cam_presets))
    Spacer(Modifier.height(4.dp))
    Text(stringResource(R.string.cam_presets_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(6.dp))
    RowGroup {
        presets.forEachIndexed { i, p ->
            if (i > 0) HairlineDivider()
            ListRow(
                title = p.name,
                onClick = { viewModel.applyCameraPreset(p) },
                trailing = {
                    DockIcon(Icons.Outlined.Close, stringResource(R.string.action_delete)) {
                        viewModel.deleteCameraPreset(p.name)
                    }
                },
            )
        }
        if (presets.isNotEmpty()) HairlineDivider()
        if (naming) {
            Column(Modifier.padding(Dimens.S2)) {
                YukTextField(name, { name = it.take(24) }, placeholder = stringResource(R.string.cam_preset_name_hint))
                Spacer(Modifier.height(6.dp))
                PillButton(stringResource(R.string.action_save), onClick = {
                    if (name.isNotBlank()) viewModel.saveCameraPreset(name.trim())
                    naming = false
                    name = ""
                }, height = 32.dp)
            }
        } else {
            ListRow(title = stringResource(R.string.cam_preset_save), icon = Icons.Outlined.Add,
                onClick = { naming = true })
        }
    }
}

fun lutName(p: LutPreset): Int = when (p) {
    LutPreset.Warm -> R.string.lut_warm
    LutPreset.Cool -> R.string.lut_cool
    LutPreset.Mono -> R.string.lut_bw
    LutPreset.Vintage -> R.string.lut_vintage
    LutPreset.Cinematic -> R.string.lut_cinematic
    LutPreset.Vivid -> R.string.lut_vivid
}
