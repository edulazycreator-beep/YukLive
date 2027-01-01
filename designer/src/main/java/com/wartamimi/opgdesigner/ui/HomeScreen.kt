package com.wartamimi.opgdesigner.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wartamimi.opgdesigner.AppModel
import com.wartamimi.opgdesigner.R
import com.wartamimi.opgdesigner.core.Design
import com.wartamimi.opgdesigner.core.Template
import com.wartamimi.opgdesigner.core.TemplateKind
import com.wartamimi.opgdesigner.core.Templates

@Composable
fun HomeScreen(model: AppModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::import) }
    val designs = model.designs
    Column(
        Modifier.fillMaxSize().background(C.Ground).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.ic_logo), null, Modifier.size(40.dp))
            Text(stringResource(R.string.app_name), style = T.Headline)
        }
        Text(stringResource(R.string.home_intro), style = T.Body, color = C.TextSoft)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.new_empty), model::createEmpty, Modifier.weight(1f), icon = Icons.Outlined.Add)
            PillButton(stringResource(R.string.open_opg), { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f), Kind.Quiet, Icons.Outlined.FolderOpen, enabled = !model.busy)
        }
        if (!designs.isNullOrEmpty()) {
            Text(stringResource(R.string.mine), Modifier.padding(top = 12.dp), style = T.Title)
            Grid(designs) { d, m -> DesignTile(model, d, m) }
        }
        if (designs != null) {
            Text(stringResource(R.string.start_template), Modifier.padding(top = 12.dp), style = T.Title)
            TemplateGallery(model, model::create)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Kotak-kotak selebar sekitar 160 dp. */
@Composable
private fun <E> Grid(items: List<E>, tile: @Composable (E, Modifier) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val columns = (maxWidth / 160.dp).toInt().coerceIn(2, 6)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tile(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DesignTile(model: AppModel, d: Design, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Column(modifier.border(1.dp, C.Line).clickable(role = Role.Button) { model.open(d.id) }) {
        Thumb(model, d)
        Row(Modifier.fillMaxWidth().background(C.Surface).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(d.name, Modifier.weight(1f), style = T.Label, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box {
                IconTap(Icons.Outlined.MoreVert, stringResource(R.string.more, d.name), { menu = true }, tint = C.TextSoft)
                DropdownMenu(menu, { menu = false }, containerColor = C.Surface) {
                    fun pick(act: () -> Unit): () -> Unit = {
                        menu = false
                        act()
                    }
                    DropdownMenuItem({ Text(stringResource(R.string.rename), style = T.Body) }, pick { renaming = true })
                    DropdownMenuItem({ Text(stringResource(R.string.duplicate), style = T.Body) }, pick { model.duplicate(d.id) })
                    DropdownMenuItem({ Text(stringResource(R.string.share_opg), style = T.Body) }, pick { model.shareOpg(d) { share(context, it) } }, enabled = d.layers.any { it.visible })
                    DropdownMenuItem({ Text(stringResource(R.string.delete), style = T.Body, color = C.Bad) }, pick { deleting = true })
                }
            }
        }
    }
    if (renaming) RenameDialog(d.name, { model.rename(d.id, it) }) { renaming = false }
    if (deleting) Ask(stringResource(R.string.delete_title, d.name), { deleting = false }) {
        Hint(stringResource(R.string.delete_hint))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.cancel), { deleting = false }, Modifier.weight(1f), Kind.Quiet)
            PillButton(stringResource(R.string.delete), {
                deleting = false
                model.delete(d.id)
            }, Modifier.weight(1f), Kind.Danger)
        }
    }
}

/** Template OPhoneLive per kategori. */
@Composable
fun TemplateGallery(model: AppModel, onPick: (Template, Boolean) -> Unit) {
    var kind by rememberSaveable { mutableIntStateOf(0) }
    val indonesian = stringResource(R.string.language_code) == "id"
    Choices(TemplateKind.entries.map { stringResource(it.label) }, kind, { kind = it })
    val items = remember(kind, indonesian) { Templates.All.filter { it.kind.ordinal == kind }.map { it to model.designOf(it, indonesian) } }
    Grid(items) { (t, d), m ->
        Column(m.border(1.dp, C.Line).clickable(role = Role.Button) { onPick(t, indonesian) }) {
            Thumb(model, d)
            Text(d.name, Modifier.fillMaxWidth().background(C.Surface).padding(12.dp), style = T.Label, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
