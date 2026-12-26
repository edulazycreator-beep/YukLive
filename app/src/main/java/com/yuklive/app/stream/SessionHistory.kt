package com.yuklive.app.stream

import android.content.Context
import com.yuklive.app.subtitle.TranscriptEntry
import com.yuklive.app.subtitle.TranscriptStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Riwayat ringkasan live (maks 30 terakhir) beserta transkripnya, disimpan sebagai JSON. */
@Singleton
class SessionHistory @Inject constructor(
    @ApplicationContext context: Context,
    private val transcripts: TranscriptStore,
) {
    private val file = File(context.filesDir, "sessions.json")
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<SessionSummary>> = _items.asStateFlow()

    /** Rekaman yang selesai sebelum live-nya berakhir: disimpan sampai sesinya masuk riwayat. */
    private val early = HashMap<Long, Pair<String, Long>>()

    fun add(s: SessionSummary, transcript: List<TranscriptEntry>) {
        transcripts.save(s.startedAt, transcript)
        val item = early.remove(s.startedAt)?.let { (uri, offset) -> s.copy(recordUri = uri, recordOffsetMs = offset) } ?: s
        _items.value = (listOf(item) + _items.value).take(MAX)
        transcripts.keepOnly(_items.value.map { it.startedAt }.toSet())
        save()
    }

    fun attachRecording(startedAt: Long, uri: String, offsetMs: Long) {
        if (_items.value.none { it.startedAt == startedAt }) {
            early[startedAt] = uri to offsetMs
            return
        }
        _items.value = _items.value.map { if (it.startedAt == startedAt) it.copy(recordUri = uri, recordOffsetMs = offsetMs) else it }
        save()
    }

    fun clear() {
        _items.value = emptyList()
        transcripts.keepOnly(emptySet())
        save()
    }

    private fun save() = runCatching {
        val arr = JSONArray()
        _items.value.forEach {
            arr.put(
                JSONObject().put("start", it.startedAt).put("dur", it.durationMs).put("dest", it.destination)
                    .put("avg", it.avgKbps).put("min", it.minKbps).put("rc", it.reconnects)
                    .put("drop", it.droppedFrames).put("rec", it.recorded)
                    .put("marks", JSONArray(it.markers)).put("uri", it.recordUri).put("off", it.recordOffsetMs),
            )
        }
        file.writeText(arr.toString())
    }

    private fun load(): List<SessionSummary> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val start = o.optLong("start")
            SessionSummary(
                startedAt = start, durationMs = o.optLong("dur"), destination = o.optString("dest"),
                avgKbps = o.optInt("avg"), minKbps = o.optInt("min"), reconnects = o.optInt("rc"),
                droppedFrames = o.optLong("drop"), recorded = o.optBoolean("rec"), hasTranscript = transcripts.has(start),
                markers = o.optJSONArray("marks")?.let { m -> List(m.length()) { m.getString(it) } }.orEmpty(),
                recordUri = o.optString("uri"), recordOffsetMs = o.optLong("off"),
            )
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val MAX = 30
    }
}
