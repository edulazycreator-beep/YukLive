package com.yuklive.app.feature.project

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.project.ProjectManager
import com.yuklive.app.core.project.ProjectState
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class ProjectViewModel @Inject constructor(val projects: ProjectManager) : ViewModel()

/** Tombol simpan dan buka project (.opl); dipakai di Studio dan Pengaturan. */
class ProjectFiles(val save: () -> Unit, val open: () -> Unit)

@Composable
fun rememberProjectFiles(vm: ProjectViewModel = hiltViewModel()): ProjectFiles {
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(vm.projects::save) }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm.projects::open) }
    return remember(saver, opener) {
        ProjectFiles(
            save = { saver.launch("OPhoneLive ${SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date())}.${ProjectManager.EXTENSION}") },
            open = { opener.launch(arrayOf("*/*")) },
        )
    }
}

/** Dialog project di atas layar mana pun: kemajuan, pilihan ganti atau tambah, dan hasilnya. */
@Composable
fun ProjectHost(vm: ProjectViewModel = hiltViewModel()) {
    val state by vm.projects.state.collectAsStateWithLifecycle()
    when (val s = state) {
        ProjectState.Idle -> Unit
        is ProjectState.Working -> ProjectDialog(if (s.saving) R.string.project_saving else R.string.project_opening, onDismiss = {}, text = {
            if (s.total > 0) LinearProgressIndicator({ (s.done / s.total.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = YukColors.Accent, trackColor = YukColors.Border)
            else LinearProgressIndicator(Modifier.fillMaxWidth(), color = YukColors.Accent, trackColor = YukColors.Border)
        }) {
            PillButton(stringResource(R.string.action_cancel), onClick = vm.projects::cancel, variant = PillVariant.Secondary, height = 40.dp)
        }
        is ProjectState.Ask -> AlertDialog(
            onDismissRequest = vm.projects::dismiss,
            shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
            title = { Text(s.info.name.ifBlank { stringResource(R.string.project_open) }, style = YukType.Title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                    Text(s.info.scenes.joinToString(" · "), style = YukType.Body, color = YukColors.TextPrimary)
                    Text(stringResource(R.string.project_ask), style = YukType.Body, color = YukColors.TextSecondary)
                    PillButton(stringResource(R.string.project_replace), onClick = { vm.projects.apply(s, replace = true) }, modifier = Modifier.fillMaxWidth())
                    PillButton(stringResource(R.string.project_add), onClick = { vm.projects.apply(s, replace = false) }, modifier = Modifier.fillMaxWidth(), variant = PillVariant.Secondary)
                }
            },
            confirmButton = {},
            dismissButton = { PillButton(stringResource(R.string.action_cancel), onClick = vm.projects::dismiss, variant = PillVariant.Secondary, height = 40.dp) },
        )
        is ProjectState.Done -> ProjectDialog(if (s.ok) R.string.project_title else R.string.project_failed_title, onDismiss = vm.projects::dismiss, text = {
            Text(if (s.count > 0) stringResource(s.message, s.count) else stringResource(s.message), style = YukType.Body, color = YukColors.TextSecondary)
        }) {
            PillButton(stringResource(R.string.action_close), onClick = vm.projects::dismiss, height = 40.dp)
        }
    }
}

@Composable
private fun ProjectDialog(title: Int, onDismiss: () -> Unit, text: @Composable () -> Unit, button: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
    title = { Text(stringResource(title), style = YukType.Title) },
    text = text, confirmButton = button,
)
