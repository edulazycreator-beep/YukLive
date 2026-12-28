package com.yuklive.app.feature.studio

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayTemplate
import com.yuklive.app.overlay.SplitLayout
import com.yuklive.app.overlay.VideoInputs
import com.yuklive.app.ui.components.SegmentedPills
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Satu kotak pilihan di menu tambah. */
private class AddItem(
    val key: String,
    val icon: ImageVector,
    val label: String,
    /** Keterangan kecil, mis. "Dipakai". */
    val note: String? = null,
    val enabled: Boolean = true,
    val onPick: () -> Unit,
)

private enum class AddTab(val label: Int) {
    Video(R.string.add_tab_video), Overlay(R.string.add_tab_overlay), Template(R.string.add_section_template), Audio(R.string.add_tab_audio),
}

/** Perlu alamat, alat khusus, atau API key: disembunyikan di Mode Mudah. */
private val AdvancedVideo = setOf(SourceKind.Wifi, SourceKind.Ndi, SourceKind.Web, SourceKind.Color, SourceKind.ColorBar, SourceKind.SecondCamera)
private val AdvancedLayers = setOf(LayerType.Chat)

/** Isi awal "Sering dipakai" sebelum ada riwayat. */
private val DefaultFavorites = listOf("v:Camera", "l:Text", "l:Image", "l:Ticker")

/** Menghitung pilihan yang paling sering ditambahkan, supaya muncul paling atas. */
private class AddUsage(context: Context) {
    private val prefs = context.getSharedPreferences("add_menu", Context.MODE_PRIVATE)
    fun counts(): Map<String, Int> = prefs.all.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
    fun record(key: String) = prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
}

/** [n] kunci teratas: yang paling sering dipakai dulu, sisanya dari [defaults]. */
internal fun topUsed(counts: Map<String, Int>, defaults: List<String>, available: List<String>, n: Int): List<String> {
    val used = available.filter { (counts[it] ?: 0) > 0 }.sortedByDescending { counts[it] ?: 0 }
    return (used + defaults.filter { it in available }).distinct().take(n)
}

/**
 * Menu "+": kotak ikon yang dibagi per tab, dengan yang sering dipakai di atas.
 * [simple] = Mode Mudah: pilihan yang butuh alamat atau alat khusus tidak ditampilkan.
 */
@Composable
fun AddSourceSheet(
    usedVideo: (SourceKind) -> Boolean,
    onAddVideo: (SourceKind) -> Unit,
    onAddLayer: (LayerType) -> Unit,
    onAddTemplate: (OverlayTemplate) -> Unit,
    onDismiss: () -> Unit,
    showVideo: Boolean = true,
    usedLayer: (LayerType) -> Boolean = { false },
    outputRatio: Float = 16f / 9f,
    onSplit: (SplitLayout) -> Unit = {},
    simple: Boolean = false,
) {
    val context = LocalContext.current
    val usage = remember { AddUsage(context) }
    val counts = remember { usage.counts() }
    fun pick(key: String, action: () -> Unit): () -> Unit = {
        usage.record(key)
        action()
        onDismiss()
    }

    val video = if (showVideo) videoItems(usedVideo, simple) { k -> pick("v:${k.name}") { onAddVideo(k) }.invoke() } else emptyList()
    val layerTypes = listOf(LayerType.Text, LayerType.Image, LayerType.LowerThird, LayerType.Ticker, LayerType.Subtitle) +
        LayerType.entries.filter {
            it !in setOf(
                LayerType.Video, LayerType.Music, LayerType.Text, LayerType.Image, LayerType.LowerThird, LayerType.Ticker, LayerType.Subtitle,
            )
        }
    val overlay = layerTypes.filter { !simple || it !in AdvancedLayers }.map { t ->
        val used = usedLayer(t)
        AddItem(
            "l:${t.name}", layerIcon(t), stringResource(SceneEditorViewModel.layerTypeName(t)),
            note = if (used) stringResource(R.string.add_in_use) else null, enabled = !used, onPick = pick("l:${t.name}") { onAddLayer(t) },
        )
    }
    val templates = OverlayTemplate.entries.map { t ->
        AddItem("t:${t.name}", Icons.Outlined.AutoAwesome, stringResource(templateName(t)), onPick = pick("t:${t.name}") { onAddTemplate(t) })
    }
    val audio = listOf(
        AddItem("l:Music", layerIcon(LayerType.Music), stringResource(R.string.layer_music), onPick = pick("l:Music") { onAddLayer(LayerType.Music) }),
    )

    StudioSheet(stringResource(R.string.dock_add_source), onDismiss) {
        val all = (video + overlay + templates + audio).associateBy { it.key }
        val favorites = topUsed(counts, DefaultFavorites, all.filterValues { it.enabled }.keys.toList(), 4).mapNotNull { all[it] }
        YukLabel(stringResource(R.string.add_favorites))
        Spacer(Modifier.height(Dimens.S1))
        TileGrid(favorites, columns = 4)
        Spacer(Modifier.height(Dimens.S2))

        val tabs = AddTab.entries.filter { it != AddTab.Video || showVideo }
        var tabName by rememberSaveable { mutableStateOf(tabs.first().name) }
        val tab = tabs.firstOrNull { it.name == tabName } ?: tabs.first()
        SegmentedPills(tabs.map { stringResource(it.label) }, tabs.indexOf(tab), { tabName = tabs[it].name }, wrap = true)
        Spacer(Modifier.height(Dimens.S2))
        when (tab) {
            AddTab.Video -> {
                TileGrid(video)
                Spacer(Modifier.height(Dimens.S2))
                YukLabel(stringResource(R.string.split_title))
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.split_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
                Spacer(Modifier.height(Dimens.S1))
                SplitPicker(outputRatio) {
                    onSplit(it)
                    onDismiss()
                }
            }
            AddTab.Overlay -> TileGrid(overlay)
            AddTab.Template -> TileGrid(templates)
            AddTab.Audio -> TileGrid(audio)
        }
        if (simple) {
            Spacer(Modifier.height(Dimens.S2))
            Text(stringResource(R.string.add_simple_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
        }
    }
}

/** Pilihan input video. Input yang sudah tampil di scene ini boleh dipakai lagi di kotak lain. */
@Composable
fun VideoInputList(used: (SourceKind) -> Boolean, simple: Boolean = false, onPick: (SourceKind) -> Unit) = TileGrid(videoItems(used, simple, onPick))

@Composable
private fun videoItems(used: (SourceKind) -> Boolean, simple: Boolean, onPick: (SourceKind) -> Unit): List<AddItem> =
    VideoInputs.filter { !simple || it !in AdvancedVideo }.map { k ->
        AddItem(
            "v:${k.name}", videoIcon(k), stringResource(SceneEditorViewModel.sourceName(k)),
            note = if (used(k)) stringResource(R.string.add_used_short) else null, onPick = { onPick(k) },
        )
    }

/** Kotak ikon; jumlah kolom mengikuti lebar kecuali [columns] diisi. */
@Composable
private fun TileGrid(items: List<AddItem>, columns: Int? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = columns ?: (maxWidth / 108.dp).toInt().coerceIn(3, 6)
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            items.chunked(cols).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    row.forEach { Tile(it, Modifier.weight(1f)) }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Tile(item: AddItem, modifier: Modifier) {
    val color = if (item.enabled) YukColors.TextPrimary else YukColors.TextDisabled
    Column(
        modifier
            .height(92.dp)
            .background(YukColors.Black)
            .border(1.dp, YukColors.Border)
            .clickable(enabled = item.enabled, role = Role.Button, onClick = item.onPick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(item.icon, null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            item.label, style = YukType.BodySmall.copy(lineHeight = YukType.LabelSmall.lineHeight * 1.1f), color = color,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (item.note != null) {
            Text(item.note, style = YukType.LabelSmall, color = YukColors.AccentSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
