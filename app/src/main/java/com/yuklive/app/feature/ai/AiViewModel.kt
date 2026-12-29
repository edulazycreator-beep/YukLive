package com.yuklive.app.feature.ai

import com.yuklive.app.ai.BuiltInAi
import com.yuklive.app.overlay.isSound
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuklive.app.R
import com.yuklive.app.ai.AiClient
import com.yuklive.app.ai.AiException
import com.yuklive.app.ai.AiProblem
import com.yuklive.app.ai.AiProfile
import com.yuklive.app.ai.AiProtocol
import com.yuklive.app.ai.AiProvider
import com.yuklive.app.ai.AiSettingsRepository
import com.yuklive.app.ai.AiTasks
import com.yuklive.app.ai.ChatDigest
import com.yuklive.app.ai.ClipIdea
import com.yuklive.app.ai.Prompt
import com.yuklive.app.ai.TitleIdeas
import com.yuklive.app.core.common.UiText
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.overlay.chat.YouTubeChat
import com.yuklive.app.stream.ClipCutter
import com.yuklive.app.stream.SessionHistory
import com.yuklive.app.stream.SessionSummary
import com.yuklive.app.subtitle.SubtitleEngine
import com.yuklive.app.subtitle.TranscriptEntry
import com.yuklive.app.subtitle.TranscriptFormat
import com.yuklive.app.subtitle.TranscriptStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject

/** Satu permintaan ke AI. */
sealed interface AiWork<out T> {
    data object Idle : AiWork<Nothing>
    data object Running : AiWork<Nothing>
    data class Done<T>(val value: T) : AiWork<T>
    data class Failed(val reason: UiText) : AiWork<Nothing>
}

enum class CutState { Working, Saved, Failed }

@HiltViewModel
class AiViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: AiSettingsRepository,
    private val client: AiClient,
    val builtIn: BuiltInAi,
    private val transcripts: TranscriptStore,
    private val subtitles: SubtitleEngine,
    private val cutter: ClipCutter,
    private val chat: YouTubeChat,
    history: SessionHistory,
) : ViewModel() {
    val settings = repo.settings
    val sessions = history.items
    val chatState = chat.state
    val spokenLines = subtitles.transcriptCount

    /** Jalankan satu pekerjaan; menekan lagi membatalkan yang lama. */
    private inner class Task<T> {
        val state = MutableStateFlow<AiWork<T>>(AiWork.Idle)
        private var job: Job? = null

        fun run(block: suspend () -> T) {
            job?.cancel()
            state.value = AiWork.Running
            job = viewModelScope.launch {
                state.value = try {
                    AiWork.Done(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AiException) {
                    AiWork.Failed(explain(e))
                } catch (_: Exception) {
                    AiWork.Failed(UiText.res(R.string.ai_err_answer))
                }
            }
        }

        fun reset() {
            job?.cancel()
            state.value = AiWork.Idle
        }
    }

    private fun explain(e: AiException): UiText = when (e.problem) {
        AiProblem.NoLicense -> UiText.res(R.string.builtin_hint)
        AiProblem.NoKey -> UiText.res(R.string.ai_err_no_key)
        AiProblem.NoAddress -> UiText.res(R.string.ai_err_no_address)
        AiProblem.NotHttps -> UiText.res(R.string.ai_err_https)
        AiProblem.NoModel -> UiText.res(R.string.ai_err_no_model)
        AiProblem.BadKey -> UiText.res(R.string.ai_err_key, e.detail)
        AiProblem.NoCredit -> UiText.res(R.string.ai_err_credit)
        AiProblem.NoBuiltInCredit -> UiText.res(R.string.builtin_empty)
        AiProblem.Rejected -> UiText.res(R.string.builtin_rejected, e.detail)
        AiProblem.TooMany -> UiText.res(R.string.ai_err_busy)
        AiProblem.NotFound -> UiText.res(R.string.ai_err_model, e.detail)
        AiProblem.Server -> UiText.res(R.string.ai_err_server, e.detail)
        AiProblem.Network -> UiText.res(R.string.ai_err_network)
        AiProblem.Refused -> UiText.res(R.string.ai_err_refused)
        AiProblem.TooLong -> UiText.res(R.string.ai_err_long)
        AiProblem.BadAnswer -> UiText.res(R.string.ai_err_answer)
    }

    private suspend fun askJson(p: Prompt): JSONObject {
        val t = repo.settings.value.target()
        if (t.provider != AiProvider.OPhoneLive) return AiProtocol.json(client.ask(t, p))
        try {
            return AiProtocol.json(client.ask(t, p))
        } catch (e: AiException) {
            throw when (e.problem) {
                AiProblem.NoCredit -> AiException(AiProblem.NoBuiltInCredit)
                AiProblem.BadKey -> AiException(AiProblem.Rejected, e.detail)
                else -> e
            }
        } finally {
            builtIn.refresh()
        }
    }

    // ---------------------------------------------------------------- Penyedia

    private val modelTask = Task<List<String>>()
    private val testTask = Task<String>()
    val models: StateFlow<AiWork<List<String>>> = modelTask.state.asStateFlow()
    val test: StateFlow<AiWork<String>> = testTask.state.asStateFlow()

    fun setProvider(p: AiProvider) {
        if (p == settings.value.active) return
        repo.setActive(p)
        modelTask.reset()
        testTask.reset()
    }

    fun edit(f: (AiProfile) -> AiProfile) {
        repo.edit(settings.value.active, f)
        testTask.reset()
    }

    fun loadModels() = modelTask.run { client.models(settings.value.target()) }

    fun runTest() = testTask.run {
        val t = settings.value.target()
        client.ask(t, Prompt("Reply with the single word OK.", "Test"))
        t.model
    }

    // ---------------------------------------------------------------- Judul

    private val titleTask = Task<TitleIdeas>()
    val titles: StateFlow<AiWork<TitleIdeas>> = titleTask.state.asStateFlow()

    /** @param startedAt sesi yang dipakai, atau null = yang sudah diucapkan sejauh ini. */
    fun makeTitles(topic: String, startedAt: Long?) = titleTask.run {
        val said = if (startedAt == null) subtitles.transcriptSnapshot() else load(startedAt)
        AiTasks.readTitles(askJson(AiTasks.titles(topic, said)))
    }

    private suspend fun load(startedAt: Long): List<TranscriptEntry> = withContext(Dispatchers.IO) { transcripts.load(startedAt) }

    // ---------------------------------------------------------------- Klip

    private val clipTask = Task<List<ClipIdea>>()
    val clips: StateFlow<AiWork<List<ClipIdea>>> = clipTask.state.asStateFlow()
    private val _cuts = MutableStateFlow<Map<ClipIdea, CutState>>(emptyMap())
    val cuts: StateFlow<Map<ClipIdea, CutState>> = _cuts.asStateFlow()

    fun findClips(startedAt: Long) {
        _cuts.value = emptyMap()
        clipTask.run {
            val parts = AiTasks.clipParts(load(startedAt))
            val found = ArrayList<ClipIdea>()
            var last: AiException? = null
            parts.forEach { part ->
                // Satu bagian yang gagal tidak membuang hasil bagian lain.
                try {
                    found += AiTasks.readClips(askJson(AiTasks.clips(part)), part)
                } catch (e: AiException) {
                    last = e
                }
            }
            last?.let { if (found.isEmpty()) throw it }
            found
        }
    }

    fun cut(session: SessionSummary, clip: ClipIdea) {
        if (_cuts.value[clip] == CutState.Working) return
        _cuts.update { it + (clip to CutState.Working) }
        viewModelScope.launch {
            val from = session.recordOffsetMs + clip.startMs - PAD_MS
            val to = session.recordOffsetMs + clip.endMs + PAD_MS
            val length = cutter.length(session.recordUri) ?: 0L
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
            // Bagian yang diucapkan sebelum rekaman dimulai tidak ada di file.
            val ok = to > 1_000 && from < length && cutter.cut(session.recordUri, from.coerceAtLeast(0), to, "OPhoneLive_Klip_$stamp")
            _cuts.update { it + (clip to if (ok) CutState.Saved else CutState.Failed) }
        }
    }

    fun resetSession() {
        titleTask.reset()
        clipTask.reset()
        _cuts.value = emptyMap()
    }

    fun saveTranscript(startedAt: Long, uri: Uri, srt: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val list = transcripts.load(startedAt)
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write((if (srt) TranscriptFormat.srt(list) else TranscriptFormat.txt(list)).toByteArray())
                }
            }
        }
    }

    // ---------------------------------------------------------------- Chat

    private val chatTask = Task<ChatDigest>()
    val digest: StateFlow<AiWork<ChatDigest>> = chatTask.state.asStateFlow()

    fun readChat() = chatTask.run {
        val messages = chat.state.value.log.map { it.author to it.text }
        AiTasks.readChat(askJson(AiTasks.chat(messages, subtitles.transcriptSnapshot().takeLast(120))))
    }

    // ---------------------------------------------------------------- Overlay

    private val overlayTask = Task<List<OverlayLayer>>()
    val overlay: StateFlow<AiWork<List<OverlayLayer>>> = overlayTask.state.asStateFlow()

    fun makeOverlay(request: String, ratio: Float, current: List<OverlayLayer>) = overlayTask.run {
        val taken = current.filter { it.visible && it.type != com.yuklive.app.overlay.LayerType.Video && !it.type.isSound }
            .map { "${it.type.name} at x=${"%.2f".format(java.util.Locale.US, it.x)}, y=${"%.2f".format(java.util.Locale.US, it.y)}" }
        AiTasks.readOverlay(askJson(AiTasks.overlay(request, ratio, taken))) { type ->
            context.getString(com.yuklive.app.feature.studio.SceneEditorViewModel.layerTypeName(type))
        }
    }

    fun clearOverlay() = overlayTask.reset()

    private companion object {
        const val PAD_MS = 400L
    }
}
