package com.yuklive.app.feature.studio

import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerType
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

/** Bottom sheet bersudut tajam untuk properti source / tambah source. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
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
        Column(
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

/** Menu "+" di dock Sources: ganti sumber video scene atau tambah layer overlay. */
@Composable
fun AddSourceSheet(
    usedVideo: (SourceKind) -> Boolean,
    onAddVideo: (SourceKind) -> Unit,
    onAddLayer: (LayerType) -> Unit,
    onAddTemplate: (com.yuklive.app.overlay.OverlayTemplate) -> Unit,
    onDismiss: () -> Unit,
    showVideo: Boolean = true,
    usedLayer: (LayerType) -> Boolean = { false },
    outputRatio: Float = 16f / 9f,
    onSplit: (com.yuklive.app.overlay.SplitLayout) -> Unit = {},
) {
    StudioSheet(stringResource(R.string.dock_add_source), onDismiss) {
        if (showVideo) {
            YukLabel(stringResource(R.string.add_section_video))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.add_video_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(Dimens.S1))
            VideoInputList(usedVideo) {
                onAddVideo(it)
                onDismiss()
            }
            Spacer(Modifier.height(Dimens.S2))
            YukLabel(stringResource(R.string.split_title))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.split_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
            Spacer(Modifier.height(Dimens.S1))
            SplitPicker(outputRatio) {
                onSplit(it)
                onDismiss()
            }
            Spacer(Modifier.height(Dimens.S2))
        }
        YukLabel(stringResource(R.string.add_section_overlay))
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            (listOf(LayerType.Subtitle) + LayerType.entries.filter { it != LayerType.Video && it != LayerType.Music && it != LayerType.Subtitle }).forEachIndexed { i, t ->
                if (i > 0) HairlineDivider()
                val used = usedLayer(t)
                ListRow(
                    title = stringResource(SceneEditorViewModel.layerTypeName(t)),
                    icon = layerIcon(t),
                    value = if (used) stringResource(R.string.add_in_use) else null,
                    onClick = if (used) null else ({ onAddLayer(t); onDismiss() }),
                )
            }
        }
        Spacer(Modifier.height(Dimens.S2))
        YukLabel(stringResource(R.string.add_section_template))
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            com.yuklive.app.overlay.OverlayTemplate.entries.forEachIndexed { i, t ->
                if (i > 0) HairlineDivider()
                ListRow(
                    title = stringResource(templateName(t)),
                    icon = androidx.compose.material.icons.Icons.Outlined.AutoAwesome,
                    onClick = { onAddTemplate(t); onDismiss() },
                )
            }
        }
        Spacer(Modifier.height(Dimens.S2))
        YukLabel(stringResource(R.string.add_section_audio))
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            ListRow(
                title = stringResource(R.string.layer_music),
                icon = layerIcon(LayerType.Music),
                onClick = { onAddLayer(LayerType.Music); onDismiss() },
            )
        }
    }
}


fun chatStatusText(status: com.yuklive.app.overlay.chat.ChatStatus): Int = when (status) {
    com.yuklive.app.overlay.chat.ChatStatus.Idle -> R.string.chat_idle
    com.yuklive.app.overlay.chat.ChatStatus.NoKey -> R.string.chat_no_key
    com.yuklive.app.overlay.chat.ChatStatus.Connecting -> R.string.chat_connecting
    com.yuklive.app.overlay.chat.ChatStatus.Connected -> R.string.chat_connected
    com.yuklive.app.overlay.chat.ChatStatus.NotLive -> R.string.chat_not_live
    com.yuklive.app.overlay.chat.ChatStatus.Error -> R.string.chat_error
}

/** Properti source Musik: playlist & kontrol. Musik berbunyi selama scene-nya tayang. */
@Composable
fun MusicProperties(
    music: com.yuklive.app.audio.MusicState,
    mixer: com.yuklive.app.audio.MixerState,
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
        DockIcon(androidx.compose.material.icons.Icons.Outlined.SkipPrevious, stringResource(R.string.music_prev), enabled = music.tracks.isNotEmpty(), onClick = onPrev)
        DockIcon(
            if (music.playing) androidx.compose.material.icons.Icons.Outlined.Pause else androidx.compose.material.icons.Icons.Outlined.PlayArrow,
            stringResource(R.string.music_play), enabled = music.tracks.isNotEmpty(), onClick = onToggle,
        )
        DockIcon(androidx.compose.material.icons.Icons.Outlined.SkipNext, stringResource(R.string.music_next), enabled = music.tracks.isNotEmpty(), onClick = onNext)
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
                DockIcon(androidx.compose.material.icons.Icons.Outlined.Close, stringResource(R.string.action_delete)) { onRemove(i) }
            }
        }
        if (music.tracks.isNotEmpty()) HairlineDivider()
        ListRow(title = stringResource(R.string.music_add), icon = androidx.compose.material.icons.Icons.Outlined.Add, onClick = onAdd)
    }
}

fun templateName(t: com.yuklive.app.overlay.OverlayTemplate): Int = when (t) {
    com.yuklive.app.overlay.OverlayTemplate.Title -> R.string.tpl_title
    com.yuklive.app.overlay.OverlayTemplate.NameTitle -> R.string.tpl_name
    com.yuklive.app.overlay.OverlayTemplate.Promo -> R.string.tpl_promo
    com.yuklive.app.overlay.OverlayTemplate.LiveClock -> R.string.tpl_live_clock
    com.yuklive.app.overlay.OverlayTemplate.StartingSoon -> R.string.tpl_starting
    com.yuklive.app.overlay.OverlayTemplate.BeRightBack -> R.string.tpl_brb
    com.yuklive.app.overlay.OverlayTemplate.ThankYou -> R.string.tpl_thanks
}

/** Simpan & panggil preset kamera. */
@Composable
fun CameraPresetSection(viewModel: StudioViewModel) {
    val presets by viewModel.cameraPresets.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    YukLabel(stringResource(R.string.cam_presets))
    Spacer(Modifier.height(6.dp))
    RowGroup {
        presets.forEachIndexed { i, p ->
            if (i > 0) HairlineDivider()
            ListRow(
                title = p.name,
                onClick = { viewModel.applyCameraPreset(p) },
                trailing = {
                    DockIcon(androidx.compose.material.icons.Icons.Outlined.Close, stringResource(R.string.action_delete)) {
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
            ListRow(title = stringResource(R.string.cam_preset_save), icon = androidx.compose.material.icons.Icons.Outlined.Add,
                onClick = { naming = true })
        }
    }
}

fun lutName(p: com.yuklive.app.stream.gl.LutPreset): Int = when (p) {
    com.yuklive.app.stream.gl.LutPreset.Warm -> R.string.lut_warm
    com.yuklive.app.stream.gl.LutPreset.Cool -> R.string.lut_cool
    com.yuklive.app.stream.gl.LutPreset.Mono -> R.string.lut_bw
    com.yuklive.app.stream.gl.LutPreset.Vintage -> R.string.lut_vintage
    com.yuklive.app.stream.gl.LutPreset.Cinematic -> R.string.lut_cinematic
    com.yuklive.app.stream.gl.LutPreset.Vivid -> R.string.lut_vivid
}
