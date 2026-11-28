package com.yuklive.app.stream

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Riwayat ringkasan live (maks 30 terakhir), disimpan sebagai JSON. */
@Singleton
class SessionHistory @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val file = File(context.filesDir, "sessions.json")
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<SessionSummary>> = _items.asStateFlow()

    fun add(s: SessionSummary) {
        _items.value = (listOf(s) + _items.value).take(30)
        save()
    }

    fun clear() {
        _items.value = emptyList()
        save()
    }

    private fun save() = runCatching {
        val arr = JSONArray()
        _items.value.forEach {
            arr.put(
                JSONObject().put("start", it.startedAt).put("dur", it.durationMs).put("dest", it.destination)
                    .put("avg", it.avgKbps).put("min", it.minKbps).put("rc", it.reconnects)
                    .put("drop", it.droppedFrames).put("rec", it.recorded),
            )
        }
        file.writeText(arr.toString())
    }

    private fun load(): List<SessionSummary> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SessionSummary(
                startedAt = o.optLong("start"), durationMs = o.optLong("dur"), destination = o.optString("dest"),
                avgKbps = o.optInt("avg"), minKbps = o.optInt("min"), reconnects = o.optInt("rc"),
                droppedFrames = o.optLong("drop"), recorded = o.optBoolean("rec"), hasTranscript = false,
            )
        }
    }.getOrDefault(emptyList())
}
