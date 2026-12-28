package com.yuklive.app.feature.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.LabeledSlider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlin.math.roundToInt

/** Properti input Playlist: daftar file, urutan, dan cara memutarnya. */
@Composable
internal fun PlaylistProperties(layer: OverlayLayer, scenes: SceneEditorViewModel, vm: StudioViewModel) = Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
    val st = rememberMediaStatus(layer, vm)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> scenes.addTracks(layer.id, uris) }
    fun edit(change: (OverlayLayer) -> OverlayLayer) = vm.editInput(layer.id, change)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (st == null) stringResource(R.string.media_not_on_air) else st.title, style = YukType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (st == null) YukColors.TextSecondary else YukColors.TextPrimary, modifier = Modifier.weight(1f),
        )
        DockIcon(Icons.Outlined.SkipPrevious, stringResource(R.string.music_prev), enabled = st != null) { vm.stepMedia(layer.id, -1) }
        DockIcon(
            if (st?.playing == true) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(if (st?.playing == true) R.string.media_pause else R.string.media_play), enabled = st != null,
        ) { vm.toggleMedia(layer.id) }
        DockIcon(Icons.Outlined.SkipNext, stringResource(R.string.music_next), enabled = st != null) { vm.stepMedia(layer.id, 1) }
    }
    RowGroup {
        layer.tracks.forEachIndexed { i, t ->
            val now = st != null && st.index == i
            Row(
                Modifier.fillMaxWidth().clickable(enabled = st != null, role = Role.Button) { vm.jumpMedia(layer.id, i) }.padding(start = Dimens.S2, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (t.video) Icons.Outlined.Movie else Icons.Outlined.Image, null, tint = if (now) YukColors.AccentSoft else YukColors.TextSecondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("${i + 1}. ${t.name}", style = YukType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (now) YukColors.AccentSoft else YukColors.TextPrimary, modifier = Modifier.weight(1f))
                DockIcon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.action_move_up), enabled = i > 0, size = 44.dp) {
                    edit { l -> l.copy(tracks = l.tracks.toMutableList().apply { if (i in 1 until size) add(i - 1, removeAt(i)) }) }
                }
                DockIcon(Icons.Outlined.Close, stringResource(R.string.action_delete), size = 44.dp) { edit { l -> l.copy(tracks = l.tracks.filterNot { it.id == t.id }) } }
            }
            HairlineDivider()
        }
        ListRow(title = stringResource(R.string.playlist_add), icon = Icons.Outlined.Add, onClick = { picker.launch(MEDIA_TYPES) })
    }
    RowGroup {
        ToggleRow(stringResource(R.string.playlist_loop), layer.loop, { on -> edit { it.copy(loop = on) } })
        HairlineDivider()
        ToggleRow(stringResource(R.string.playlist_shuffle), layer.shuffle, { on -> edit { it.copy(shuffle = on) } })
        HairlineDivider()
        ToggleRow(stringResource(R.string.playlist_fill), layer.fill, { on -> scenes.update(layer.id) { it.copy(fill = on) } }, subtitle = stringResource(R.string.playlist_fill_hint))
    }
    if (layer.tracks.any { !it.video }) LabeledSlider(
        stringResource(R.string.playlist_photo_seconds), stringResource(R.string.seconds_short, layer.slideSeconds), layer.slideSeconds.toFloat(),
        { v -> edit { it.copy(slideSeconds = v.roundToInt().coerceIn(2, 60)) } }, valueRange = 2f..60f,
    )
}

internal val MEDIA_TYPES = arrayOf("image/*", "video/*")
