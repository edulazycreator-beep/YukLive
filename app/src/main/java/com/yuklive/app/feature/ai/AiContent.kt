package com.yuklive.app.feature.ai

import com.yuklive.app.ai.AiProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.ai.ClipIdea
import com.yuklive.app.core.common.asString
import com.yuklive.app.feature.studio.SceneEditorViewModel
import com.yuklive.app.feature.studio.SessionSummaryView
import com.yuklive.app.feature.studio.chatStatusText
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.stream.SessionSummary
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.ui.util.formatDuration

/** Asisten AI di Studio: overlay dari perintah, chat, judul, dan pilihan penyedia. */
@Composable
fun AiStudioContent(vm: AiViewModel, ratio: Float, sceneName: String, current: List<OverlayLayer>, onAdd: (List<OverlayLayer>) -> Unit,
    /** Fitur AI yang jalan di HP; tidak memerlukan penyedia. */
    mode: @Composable () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        ScrollPills(
            // Sumber AI hanya ada gunanya bagi pemilik lisensi PRO.
            (listOf(R.string.ai_tab_mode, R.string.ai_tab_overlay, R.string.ai_tab_chat, R.string.ai_tab_title) +
                if (settings.allowed) listOf(R.string.ai_tab_provider) else emptyList()).map { stringResource(it) },
            tab, { tab = it },
        )
        if (tab == 0) {
            mode()
            return@Column
        }
        if (tab == 4) {
            AiProviderForm(vm)
            return@Column
        }
        if (settings.loaded && !settings.ready) {
            if (settings.allowed && settings.active != AiProvider.OPhoneLive) StatusBanner(stringResource(R.string.ai_setup_first), YukColors.Warning)
            AiProviderForm(vm)
            return@Column
        }
        when (tab) {
            1 -> OverlayMaker(vm, ratio, sceneName, current, onAdd)
            2 -> ChatHelper(vm)
            3 -> TitleMaker(vm, startedAt = null)
        }
    }
}

/** Tombol kerja + keadaan prosesnya. Isi hasilnya digambar [result]. */
@Composable
private fun <T> WorkArea(work: AiWork<T>, action: Int, enabled: Boolean, onRun: () -> Unit, result: @Composable (T) -> Unit) {
    PillButton(
        stringResource(if (work is AiWork.Running) R.string.ai_working else action), onClick = onRun,
        enabled = enabled && work !is AiWork.Running, modifier = Modifier.fillMaxWidth(), height = 44.dp,
    )
    when (work) {
        is AiWork.Failed -> StatusBanner(work.reason.asString(), YukColors.Live)
        is AiWork.Done -> result(work.value)
        else -> Unit
    }
}

// =============================================================== Overlay

@Composable
private fun OverlayMaker(vm: AiViewModel, ratio: Float, sceneName: String, current: List<OverlayLayer>, onAdd: (List<OverlayLayer>) -> Unit) {
    val work by vm.overlay.collectAsStateWithLifecycle()
    var ask by rememberSaveable { mutableStateOf("") }
    YukTextField(ask, { ask = it.take(500) }, label = stringResource(R.string.ai_overlay_ask), placeholder = stringResource(R.string.ai_overlay_example),
        singleLine = false, minLines = 3)
    WorkArea(work, R.string.ai_overlay_make, ask.isNotBlank(), { vm.makeOverlay(ask, ratio, current) }) { layers ->
        if (layers.isEmpty()) {
            Note(stringResource(R.string.ai_overlay_none))
            return@WorkArea
        }
        RowGroup {
            layers.forEachIndexed { i, l ->
                if (i > 0) HairlineDivider()
                ListRow(
                    title = l.name, value = stringResource(SceneEditorViewModel.layerTypeName(l.type)),
                    subtitle = listOf(l.text, l.subText).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
                )
            }
        }
        PillButton(stringResource(R.string.ai_overlay_add, sceneName), onClick = {
            onAdd(layers)
            vm.clearOverlay()
        }, modifier = Modifier.fillMaxWidth(), height = 44.dp)
        Note(stringResource(R.string.ai_overlay_undo))
    }
}

// =============================================================== Chat

@Composable
private fun ChatHelper(vm: AiViewModel) {
    val chat by vm.chatState.collectAsStateWithLifecycle()
    val work by vm.digest.collectAsStateWithLifecycle()
    if (chat.videoId == null) {
        StatusBanner(stringResource(R.string.ai_chat_no_layer), YukColors.TextSecondary)
        return
    }
    Note(stringResource(R.string.ai_chat_count, stringResource(chatStatusText(chat.status)), chat.log.size))
    WorkArea(work, R.string.ai_chat_read, chat.log.isNotEmpty(), vm::readChat) { d ->
        if (d.summary.isNotBlank()) Text(d.summary, style = YukType.Body, color = YukColors.TextPrimary)
        if (d.questions.isEmpty()) Note(stringResource(R.string.ai_chat_no_question))
        d.questions.forEach { q ->
            RowGroup {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (q.author.isNotBlank()) YukLabel(q.author)
                    Text(q.question, style = YukType.Body, color = YukColors.TextPrimary)
                    if (q.answer.isNotBlank()) Text(q.answer, style = YukType.BodySmall, color = YukColors.TextSecondary)
                }
            }
        }
        Note(stringResource(R.string.ai_check))
    }
}

// =============================================================== Judul

/** @param startedAt sesi di riwayat, atau null = siaran yang sedang disiapkan / berjalan. */
@Composable
private fun TitleMaker(vm: AiViewModel, startedAt: Long?) {
    val work by vm.titles.collectAsStateWithLifecycle()
    val spoken by vm.spokenLines.collectAsStateWithLifecycle()
    var topic by rememberSaveable(startedAt) { mutableStateOf("") }
    val hasWords = startedAt != null || spoken > 0
    YukTextField(topic, { topic = it.take(500) }, label = stringResource(R.string.ai_title_topic),
        placeholder = stringResource(R.string.ai_title_example), singleLine = false, minLines = 2)
    Note(stringResource(if (hasWords) R.string.ai_title_with_transcript else R.string.ai_title_no_transcript))
    WorkArea(work, R.string.ai_title_make, topic.isNotBlank() || hasWords, { vm.makeTitles(topic, startedAt) }) { t ->
        RowGroup {
            t.titles.forEachIndexed { i, title ->
                if (i > 0) HairlineDivider()
                CopyRow(title)
            }
        }
        if (t.description.isNotBlank()) {
            YukLabel(stringResource(R.string.ai_title_description))
            RowGroup { CopyRow(t.description) }
        }
        if (t.hashtags.isNotEmpty()) {
            YukLabel(stringResource(R.string.ai_title_tags))
            RowGroup { CopyRow(t.hashtags.joinToString(" ")) }
        }
        Note(stringResource(R.string.ai_copy_hint))
    }
}

@Composable
private fun CopyRow(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    ListRow(
        title = text, subtitle = if (copied) stringResource(R.string.ai_copied) else null, icon = Icons.Outlined.ContentCopy,
        onClick = {
            clipboard.setText(AnnotatedString(text))
            copied = true
        },
    )
}

// =============================================================== Sesi di riwayat

/** Isi satu sesi live yang sudah selesai: ringkasan, transkrip, judul, dan klip. */
@Composable
fun SessionContent(startedAt: Long, vm: AiViewModel) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = sessions.firstOrNull { it.startedAt == startedAt } ?: return
    var tab by rememberSaveable(startedAt) { mutableIntStateOf(0) }
    LaunchedEffect(startedAt) { vm.resetSession() }
    val srt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        uri?.let { vm.saveTranscript(startedAt, it, srt = true) }
    }
    val txt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { vm.saveTranscript(startedAt, it, srt = false) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        if (!s.hasTranscript) {
            SessionSummaryView(s)
            Note(stringResource(R.string.ai_session_no_transcript))
            return@Column
        }
        ScrollPills(listOf(R.string.ai_session_summary, R.string.ai_tab_title, R.string.ai_tab_clips).map { stringResource(it) }, tab, { tab = it })
        if (tab == 0) {
            SessionSummaryView(s)
            Gap()
            YukLabel(stringResource(R.string.ai_session_save))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                PillButton(".srt", onClick = { srt.launch("ophonelive-subtitle.srt") }, variant = PillVariant.Secondary, height = 40.dp, modifier = Modifier.weight(1f))
                PillButton(".txt", onClick = { txt.launch("ophonelive-transkrip.txt") }, variant = PillVariant.Secondary, height = 40.dp, modifier = Modifier.weight(1f))
            }
            return@Column
        }
        if (settings.loaded && !settings.ready) {
            if (settings.allowed && settings.active != AiProvider.OPhoneLive) StatusBanner(stringResource(R.string.ai_setup_first), YukColors.Warning)
            AiProviderForm(vm)
            return@Column
        }
        if (tab == 1) TitleMaker(vm, startedAt) else ClipFinder(vm, s)
    }
}

@Composable
private fun ClipFinder(vm: AiViewModel, s: SessionSummary) {
    val work by vm.clips.collectAsStateWithLifecycle()
    val cuts by vm.cuts.collectAsStateWithLifecycle()
    val hasVideo = s.recordUri.isNotBlank()
    Note(stringResource(if (hasVideo) R.string.ai_clip_hint else R.string.ai_clip_no_video))
    WorkArea(work, R.string.ai_clip_find, true, { vm.findClips(s.startedAt) }) { list ->
        if (list.isEmpty()) Note(stringResource(R.string.ai_clip_none))
        list.forEach { clip -> ClipCard(clip, hasVideo, cuts[clip]) { vm.cut(s, clip) } }
        if (list.isNotEmpty() && hasVideo) Note(stringResource(R.string.ai_clip_saved_hint))
    }
}

@Composable
private fun ClipCard(clip: ClipIdea, canCut: Boolean, state: CutState?, onCut: () -> Unit) {
    RowGroup {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(clip.title.ifBlank { formatDuration(clip.startMs) }, style = YukType.Body, color = YukColors.TextPrimary)
            Text("${formatDuration(clip.startMs)} – ${formatDuration(clip.endMs)}", style = YukType.Mono, color = YukColors.TextSecondary)
            if (clip.reason.isNotBlank()) Note(clip.reason)
            if (canCut) PillButton(
                stringResource(
                    when (state) {
                        CutState.Working -> R.string.ai_clip_cutting
                        CutState.Saved -> R.string.ai_clip_saved
                        CutState.Failed -> R.string.ai_clip_failed
                        null -> R.string.ai_clip_cut
                    },
                ),
                onClick = onCut, enabled = state == null || state == CutState.Failed, variant = PillVariant.Secondary, height = 36.dp,
            )
        }
    }
}
