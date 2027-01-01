package com.wartamimi.opgdesigner.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.wartamimi.opgdesigner.AppModel
import com.wartamimi.opgdesigner.R
import com.wartamimi.opgdesigner.core.Design
import com.wartamimi.opgdesigner.core.Images
import com.wartamimi.opgdesigner.core.OpgFile
import com.wartamimi.opgdesigner.still
import java.io.File
import kotlinx.coroutines.delay

/** Gambar kecil sebuah rancangan, digambar langsung dari isinya. */
@Composable
fun Thumb(model: AppModel, design: Design, modifier: Modifier = Modifier) {
    val graphic = remember(design) { model.graphicOf(design.copy(layers = design.layers.map { it.still() })) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(graphic) {
        // Hapus latar gambar dihitung di latar belakang: gambar ulang sampai hasilnya siap.
        while (graphic.parts.any { l -> l.imagePath?.let { Images.pending(l, it) } == true }) {
            tick++
            delay(80)
        }
        tick++
    }
    Canvas(modifier.fillMaxWidth().aspectRatio(16f / 9f).clipToBounds()) {
        tick
        backdrop(Backdrop.Camera)
        // Saat yang dipakai selalu sama, supaya grafis yang bergerak terlihat miring tetapi tidak berubah-ubah.
        drawIntoCanvas { model.renderer.draw(it.nativeCanvas, size.width, size.height, graphic, 700L) }
    }
}

@Composable
fun ExportSheet(model: AppModel, shown: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { u -> model.design?.let { model.saveOpg(u, it) } } }
    val painter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> uri?.let { u -> model.design?.let { model.savePng(u, it) } } }
    Sheet(shown, stringResource(R.string.export), onClose) {
        val d = model.design ?: return@Sheet
        Box(Modifier.fillMaxWidth(0.6f).border(1.dp, C.Line)) { Thumb(model, d) }
        PillButton(stringResource(R.string.save_opg), {
            saver.launch(OpgFile.fileName(d.name, OpgFile.EXTENSION))
            onClose()
        }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Save)
        PillButton(stringResource(R.string.share_opg), {
            model.shareOpg(d) { share(context, it) }
            onClose()
        }, Modifier.fillMaxWidth(), Kind.Quiet, Icons.Outlined.Share)
        PillButton(stringResource(R.string.save_png), {
            painter.launch(OpgFile.fileName(d.name, "png"))
            onClose()
        }, Modifier.fillMaxWidth(), Kind.Quiet, Icons.Outlined.Image)
        Hint(stringResource(R.string.export_hint))
        if (d.layers.any { !it.visible }) Hint(stringResource(R.string.hidden_hint))
    }
}

fun share(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, uri)
    context.startActivity(Intent.createChooser(send, file.name))
}
