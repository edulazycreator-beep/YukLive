package com.yuklive.app.subtitle

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Bentuk teks transkrip untuk disimpan pengguna. */
object TranscriptFormat {
    fun srt(list: List<TranscriptEntry>): String = buildString {
        list.forEachIndexed { i, e ->
            append(i + 1).append('\n')
            append(srtTime(e.startMs)).append(" --> ").append(srtTime(maxOf(e.endMs, e.startMs + 500))).append('\n')
            append(e.text).append("\n\n")
        }
    }

    fun txt(list: List<TranscriptEntry>): String = buildString {
        list.forEach { e -> append('[').append(hms(e.startMs)).append("] ").append(e.text).append('\n') }
    }

    fun hms(ms: Long): String =
        String.format(Locale.US, "%02d:%02d:%02d", ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60)

    private fun srtTime(ms: Long): String =
        String.format(Locale.US, "%02d:%02d:%02d,%03d", ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60, ms % 1000)
}

/** Transkrip tiap sesi live, satu file per sesi. Umurnya mengikuti riwayat live. */
@Singleton
class TranscriptStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val dir = File(context.filesDir, "transcripts").apply { mkdirs() }

    private fun file(startedAt: Long) = File(dir, "$startedAt.json")

    fun has(startedAt: Long): Boolean = file(startedAt).exists()

    fun save(startedAt: Long, entries: List<TranscriptEntry>) {
        if (entries.isEmpty()) return
        runCatching {
            val arr = JSONArray()
            entries.forEach { arr.put(JSONArray().put(it.startMs).put(it.endMs).put(it.text)) }
            file(startedAt).writeText(arr.toString())
        }
    }

    fun load(startedAt: Long): List<TranscriptEntry> = runCatching {
        val arr = JSONArray(file(startedAt).readText())
        List(arr.length()) { i -> arr.getJSONArray(i).let { TranscriptEntry(it.getLong(0), it.getLong(1), it.getString(2)) } }
    }.getOrDefault(emptyList())

    /** Buang transkrip sesi yang sudah tidak ada di riwayat. */
    fun keepOnly(sessions: Set<Long>) {
        dir.listFiles()?.filter { it.nameWithoutExtension.toLongOrNull() !in sessions }?.forEach { it.delete() }
    }
}
