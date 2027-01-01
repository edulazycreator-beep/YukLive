package com.wartamimi.opgdesigner.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Wallpaper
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.wartamimi.opgdesigner.AppModel
import com.wartamimi.opgdesigner.R
import com.wartamimi.opgdesigner.core.ClockMode
import com.wartamimi.opgdesigner.core.Design
import com.wartamimi.opgdesigner.core.LayerType
import com.wartamimi.opgdesigner.core.OverlayLayer
import com.wartamimi.opgdesigner.core.ShapeKind
import com.wartamimi.opgdesigner.core.paletteOf

@Composable
fun EditorScreen(model: AppModel) {
    val design = model.design ?: return
    val view = remember(design.id) { StageView() }
    var adding by rememberSaveable { mutableStateOf(false) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (model.selected != null) model.pick(null) else model.close() }

    Box(Modifier.fillMaxSize().background(C.Ground)) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val side = maxWidth > maxHeight && maxWidth >= 600.dp
            val top: @Composable () -> Unit = { TopBar(model, design, onExport = { exporting = true }) }
            if (side) Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    top()
                    Stage(model, view, Modifier.weight(1f).fillMaxWidth())
                    Tools(model, view, onAdd = { adding = true })
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(C.Line))
                Properties(model, Modifier.width(if (this@BoxWithConstraints.maxWidth > 900.dp) 380.dp else 320.dp).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                top()
                // Setinggi frame selebar layar. Saat keyboard terbuka dikecilkan, supaya kotak isiannya tetap terlihat.
                val full = this@BoxWithConstraints.maxWidth * 9 / 16 + 12.dp
                val room = this@BoxWithConstraints.maxHeight - 56.dp - 52.dp
                Stage(model, view, Modifier.fillMaxWidth().height(minOf(full, room * 0.55f).coerceAtLeast(80.dp)))
                Tools(model, view, onAdd = { adding = true })
                Box(Modifier.height(1.dp).fillMaxWidth().background(C.Line))
                Properties(model, Modifier.weight(1f).fillMaxWidth())
            }
        }
        AddSheet(model, adding) { adding = false }
        ExportSheet(model, exporting) { exporting = false }
    }
}

@Composable
private fun TopBar(model: AppModel, design: Design, onExport: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    val (undo, redo) = model.undoState
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), model::close)
        Text(
            design.name, Modifier.weight(1f).clickable { renaming = true }.padding(horizontal = 4.dp, vertical = 12.dp), style = T.Item, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        IconTap(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.undo), { model.undo() }, enabled = undo)
        IconTap(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.redo), { model.redo() }, enabled = redo)
        IconTap(Icons.Outlined.PlayArrow, stringResource(R.string.preview), { model.previewing = true }, enabled = design.layers.isNotEmpty())
        PillButton(stringResource(R.string.export), onExport, Modifier.padding(start = 4.dp, end = 8.dp), height = 40.dp, enabled = design.layers.any { it.visible })
    }
    if (renaming) RenameDialog(design.name, { model.rename(design.id, it) }) { renaming = false }
}

/** Alat di bawah kanvas: umum kalau tidak ada yang dipilih, atau untuk bagian yang dipilih. */
@Composable
private fun Tools(model: AppModel, view: StageView, onAdd: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    PillButton(stringResource(R.string.add), onAdd, kind = Kind.Quiet, icon = Icons.Outlined.Add, height = 36.dp)
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(), reverseScrolling = true), horizontalArrangement = Arrangement.End) {
        if (view.zoom > 1.01f) IconTap(Icons.Outlined.FitScreen, stringResource(R.string.zoom_reset), view::reset)
        if (model.selected == null) {
            IconTap(Icons.Outlined.Wallpaper, stringResource(R.string.backdrop, stringResource(model.backdrop.label)), model::nextBackdrop)
            IconTap(Icons.Outlined.GridOn, stringResource(R.string.snap), model::toggleSnap, tint = if (model.snapping) C.AccentSoft else C.TextOff)
        } else {
            IconTap(Icons.Outlined.FlipToFront, stringResource(R.string.to_front), { model.shiftLayer(true) })
            IconTap(Icons.Outlined.FlipToBack, stringResource(R.string.to_back), { model.shiftLayer(false) })
            IconTap(Icons.Outlined.ContentCopy, stringResource(R.string.duplicate), model::duplicateLayer)
            IconTap(Icons.Outlined.DeleteOutline, stringResource(R.string.delete), { model.deleteLayer() })
        }
    }
}

@Composable
private fun Properties(model: AppModel, modifier: Modifier) = Column(modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(model.tab, model.selected) { scroll.scrollTo(0) }
    // Di atas isi yang digulir, supaya tabnya tidak dianggap tertutup oleh pembaca layar.
    Row(Modifier.fillMaxWidth().zIndex(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        PropTab.entries.forEach { t ->
            val on = t == model.tab
            val enabled = !t.needsLayer || model.selected != null
            Column(Modifier.clickable(enabled = enabled, role = Role.Tab) { model.tab = t }.padding(horizontal = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(42.dp), contentAlignment = Alignment.Center) { Text(stringResource(t.label), style = T.Button, color = if (on) C.Text else if (enabled) C.TextSoft else C.TextOff, maxLines = 1) }
                Box(Modifier.size(20.dp, 2.dp).background(if (on) C.Accent else Color.Transparent))
            }
        }
    }
    Box(Modifier.height(1.dp).fillMaxWidth().background(C.Line))
    Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { Panel(model, model.tab) }
}

@Composable
fun RenameDialog(name: String, onDone: (String) -> Unit, onClose: () -> Unit) = Ask(stringResource(R.string.rename), onClose) {
    var text by remember { mutableStateOf(name) }
    TextInput(text, { text = it.take(Design.MAX_NAME) }, label = stringResource(R.string.graphic_name))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(R.string.cancel), onClose, Modifier.weight(1f), Kind.Quiet)
        PillButton(stringResource(R.string.save), {
            onDone(text)
            onClose()
        }, Modifier.weight(1f), enabled = text.isNotBlank())
    }
}

// =============================================================== Tambah

private class New(val label: Int, val icon: ImageVector, val make: (name: (Int) -> String, accent: Int) -> OverlayLayer?)

private fun shape(kind: ShapeKind) = { _: (Int) -> String, accent: Int -> OverlayLayer(type = LayerType.Shape, name = "", w = if (kind == ShapeKind.Oval) 0.18f else 0.4f, h = if (kind == ShapeKind.Oval) 0.32f else 0.16f, shape = kind, fillColor = accent) }

private val Parts = listOf(
    New(R.string.type_text, iconOf(LayerType.Text)) { t, _ -> OverlayLayer(type = LayerType.Text, name = "", text = t(R.string.new_text), textSize = 0.09f, fontWeight = 800) },
    New(R.string.shape_box, iconOf(LayerType.Shape), shape(ShapeKind.Box)),
    New(R.string.shape_oval, iconOf(LayerType.Shape, ShapeKind.Oval), shape(ShapeKind.Oval)),
    New(R.string.shape_slant, iconOf(LayerType.Shape, ShapeKind.Slant), shape(ShapeKind.Slant)),
    // Gambar dipilih dulu dari galeri.
    New(R.string.type_image, iconOf(LayerType.Image)) { _, _ -> null },
    New(R.string.type_lower, iconOf(LayerType.LowerThird)) { t, _ -> OverlayLayer(type = LayerType.LowerThird, name = "", text = t(R.string.new_name), subText = t(R.string.new_role), x = 0.28f, y = 0.8f, textSize = 0.05f, bgEnabled = true) },
    New(R.string.type_ticker, iconOf(LayerType.Ticker)) { t, _ -> OverlayLayer(type = LayerType.Ticker, name = "", text = t(R.string.new_ticker), y = 0.95f, textSize = 0.04f, bgEnabled = true) },
    New(R.string.type_clock, iconOf(LayerType.Clock)) { _, _ -> OverlayLayer(type = LayerType.Clock, name = "", x = 0.88f, y = 0.08f, textSize = 0.045f, bgEnabled = true) },
    New(R.string.type_countdown, iconOf(LayerType.Clock)) { _, _ -> OverlayLayer(type = LayerType.Clock, name = "", clockMode = ClockMode.Countdown, countdownSeconds = 300, textSize = 0.18f) },
    New(R.string.type_badge, iconOf(LayerType.LiveBadge)) { _, _ ->
        OverlayLayer(type = LayerType.LiveBadge, name = "", text = "LIVE", x = 0.08f, y = 0.08f, textSize = 0.04f, fontWeight = 800, bgEnabled = true, bgColor = 0xFFFF3B30.toInt())
    },
    New(R.string.type_qr, iconOf(LayerType.QrCode)) { _, _ ->
        OverlayLayer(type = LayerType.QrCode, name = "", text = "https://", x = 0.88f, y = 0.78f, scale = 0.6f, textColor = 0xFF000000.toInt(), bgColor = 0xFFFFFFFF.toInt(), corner = 0.06f)
    },
)

@Composable
private fun AddSheet(model: AppModel, shown: Boolean, onClose: () -> Unit) {
    var templates by remember(shown) { mutableStateOf(false) }
    val imageName = stringResource(R.string.type_image)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { model.addImage(it, imageName) } }
    val names = Names()
    Sheet(shown, stringResource(if (templates) R.string.add_template else R.string.add_title), onClose) {
        if (templates) {
            Hint(stringResource(R.string.add_template_hint))
            TemplateGallery(model) { t, id ->
                model.addLayers(model.designOf(t, id).layers)
                onClose()
            }
            return@Sheet
        }
        Parts.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    Column(
                        Modifier.weight(1f).height(92.dp).background(C.Surface).border(1.dp, C.Line).clickable(role = Role.Button) {
                            // Warna yang paling sering dipakai di grafis ini, supaya bentuk barunya langsung serasi.
                            val accent = paletteOf(model.design?.layers.orEmpty().filter { it.type == LayerType.Shape }).firstOrNull() ?: 0xFF519D48.toInt()
                            val made = n.make(names, accent)
                            if (made != null) model.addLayer(made) else picker.launch("image/*")
                            onClose()
                        }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(n.icon, null, Modifier.size(24.dp), tint = C.AccentSoft)
                        Text(stringResource(n.label), Modifier.padding(top = 8.dp), style = T.Label, color = C.Text, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        PillButton(stringResource(R.string.add_template), { templates = true }, Modifier.fillMaxWidth(), Kind.Quiet)
    }
}

/** Teks awal bagian baru dalam bahasa aplikasi. */
@Composable
private fun Names(): (Int) -> String {
    val all = listOf(R.string.new_text, R.string.new_name, R.string.new_role, R.string.new_ticker).associateWith { stringResource(it) }
    return { all[it].orEmpty() }
}
