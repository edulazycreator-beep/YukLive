package com.yuklive.app.feature.studio

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Pilih scene tujuan untuk memindahkan atau menyalin satu layer. null = buat scene baru. */
@Composable
internal fun SendToSceneSheet(layer: OverlayLayer, move: Boolean, scenes: SceneEditorViewModel, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val targets = remember(layer.id) { scenes.targetsFor(layer) }
    val room = remember { scenes.canAddScene }
    StudioSheet(stringResource(if (move) R.string.move_to_scene else R.string.copy_to_scene), onDismiss) {
        Text(layer.name, style = YukType.Body, color = YukColors.TextSecondary)
        Spacer(Modifier.height(Dimens.S1))
        RowGroup {
            targets.forEachIndexed { i, s ->
                if (i > 0) HairlineDivider()
                ListRow(
                    s.name, icon = Icons.Outlined.Dashboard, subtitle = pluralStringResource(R.plurals.scene_layers, s.layers.size, s.layers.size),
                    onClick = { onPick(s.id) },
                )
            }
            if (room) {
                if (targets.isNotEmpty()) HairlineDivider()
                ListRow(stringResource(R.string.scene_new), icon = Icons.Outlined.Add, onClick = { onPick(null) })
            }
        }
    }
}
