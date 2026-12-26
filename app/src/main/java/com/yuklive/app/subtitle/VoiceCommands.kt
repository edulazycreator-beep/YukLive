package com.yuklive.app.subtitle

sealed interface VoiceCommand {
    /** Scene ke-[index] (mulai 0). */
    data class Scene(val index: Int) : VoiceCommand
    data object NextScene : VoiceCommand
    data object PreviousScene : VoiceCommand
    data object StartRecording : VoiceCommand
    data object StopRecording : VoiceCommand
    data object Replay : VoiceCommand
    data object Marker : VoiceCommand
    data object Mute : VoiceCommand
    data object Unmute : VoiceCommand
    /** Studio Mode: tayangkan Preview. */
    data object Take : VoiceCommand
}

/**
 * Mengenali perintah di hasil speech-to-text: kata pembuka lalu perintahnya, mis. "studio scene dua".
 * Mulai dan akhiri live sengaja tidak ada, karena salah dengar bisa memutus siaran.
 */
object VoiceCommands {
    /** Perintah di kata ke-[from] sampai sebelum [to] (termasuk kata pembuka). */
    data class Match(val command: VoiceCommand, val from: Int, val to: Int)

    private val scene = setOf("scene", "sin", "sen", "sine", "seen", "cin", "siin", "adegan", "layar")
    private val next = setOf("berikutnya", "selanjutnya", "lanjut", "next")
    private val previous = setOf("sebelumnya", "previous")
    private val start = setOf("mulai", "start")
    private val stop = setOf("stop", "setop", "berhenti", "hentikan", "selesai")
    private val record = setOf("rekam", "merekam", "rekaman", "record", "recording")
    private val mic = setOf("mikrofon", "microphone", "mikropon", "mik", "mic", "suara")
    private val numbers = listOf(
        setOf("satu", "pertama", "one"), setOf("dua", "kedua", "two"), setOf("tiga", "ketiga", "three"),
        setOf("empat", "keempat", "four"), setOf("lima", "kelima", "five"), setOf("enam", "keenam", "six"),
        setOf("tujuh", "ketujuh", "seven"), setOf("delapan", "kedelapan", "eight"),
        setOf("sembilan", "kesembilan", "nine"), setOf("sepuluh", "kesepuluh", "ten"), setOf("sebelas", "eleven"),
    )

    private fun norm(w: String) = w.lowercase().filter { it.isLetterOrDigit() }

    /** @return angka mulai 1 dan jumlah kata yang dipakai. */
    private fun number(w: List<String>, at: Int): Pair<Int, Int>? {
        val first = w.getOrNull(at) ?: return null
        first.toIntOrNull()?.let { return if (it in 1..99) it to 1 else null }
        val n = numbers.indexOfFirst { first in it } + 1
        if (n == 0) return null
        return if (n in 2..9 && w.getOrNull(at + 1) == "belas") n + 10 to 2 else n to 1
    }

    fun parse(text: String, wake: String, scenes: List<String>): Match? {
        val w = words(text).map(::norm)
        val key = words(wake).map(::norm).filter { it.isNotEmpty() }
        if (key.isEmpty()) return null
        val from = (0..w.size - key.size).lastOrNull { i -> key.indices.all { w[i + it] == key[it] } } ?: return null
        val s = from + key.size
        fun at(i: Int) = w.getOrNull(s + i).orEmpty()
        fun hit(c: VoiceCommand, used: Int) = Match(c, from, s + used)

        // Nama scene lebih dulu; yang paling panjang menang ("kamera depan" sebelum "kamera").
        for (skip in if (at(0) in scene) listOf(1, 0) else listOf(0)) {
            scenes.withIndex().map { (i, n) -> i to words(n).map(::norm).filter { it.isNotEmpty() } }
                .filter { (_, n) -> n.isNotEmpty() && n.indices.all { at(skip + it) == n[it] } }
                .maxByOrNull { it.second.size }?.let { (i, n) -> return hit(VoiceCommand.Scene(i), skip + n.size) }
        }
        if (at(0) in scene) {
            if (at(1) in next) return hit(VoiceCommand.NextScene, 2)
            if (at(1) in previous) return hit(VoiceCommand.PreviousScene, 2)
            val n = number(w, s + 1) ?: return null
            return if (n.first <= scenes.size) hit(VoiceCommand.Scene(n.first - 1), 1 + n.second) else null
        }
        return when {
            at(0) in next -> hit(VoiceCommand.NextScene, 1)
            at(0) in previous -> hit(VoiceCommand.PreviousScene, 1)
            at(0) in start && at(1) in record -> hit(VoiceCommand.StartRecording, 2)
            at(0) in stop && at(1) in record -> hit(VoiceCommand.StopRecording, 2)
            at(0) == "putar" && at(1) == "ulang" -> hit(VoiceCommand.Replay, 2)
            at(0) == "replay" -> hit(VoiceCommand.Replay, 1)
            at(0) in setOf("tandai", "marker", "penanda") -> hit(VoiceCommand.Marker, 1)
            at(0) == "unmute" -> hit(VoiceCommand.Unmute, 1)
            at(0) == "mute" -> hit(VoiceCommand.Mute, 1)
            at(0) in setOf("matikan", "bisukan") && at(1) in mic -> hit(VoiceCommand.Mute, 2)
            at(0) in setOf("nyalakan", "hidupkan") && at(1) in mic -> hit(VoiceCommand.Unmute, 2)
            at(0) in setOf("tayangkan", "potong", "cut", "take") -> hit(VoiceCommand.Take, 1)
            else -> null
        }
    }

    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotBlank() }

    /**
     * Teks yang boleh tampil sebagai subtitle: tanpa perintah, dan tanpa ujung kalimat yang kelihatannya
     * awal sebuah perintah selama ucapannya belum selesai.
     */
    fun visible(text: String, wake: String, m: Match?, final: Boolean): String {
        if (m != null) return strip(text, m)
        val w = words(text)
        val key = words(wake)
        if (final || key.isEmpty()) return text
        val from = ((w.size - key.size - 2).coerceAtLeast(0)..w.size - key.size).firstOrNull { i ->
            key.indices.all { norm(w[i + it]) == norm(key[it]) }
        } ?: return text
        return w.take(from).joinToString(" ")
    }

    /** Teks tanpa perintahnya, supaya perintah tidak muncul di subtitle. */
    fun strip(text: String, m: Match): String {
        val w = words(text)
        return (w.take(m.from) + w.drop(m.to)).joinToString(" ")
    }
}

/**
 * Menjalankan tiap perintah sekali per ucapan. Hasil sementara baru dipercaya setelah tidak berubah
 * sebentar, supaya "scene dua" tidak keburu jalan saat maksudnya "scene dua belas".
 */
class VoiceCommandDetector {
    private var candidate: VoiceCommand? = null
    private var since = 0L
    private var fired = false

    @Synchronized
    fun reset() {
        candidate = null
        fired = false
    }

    @Synchronized
    fun onSpeech(now: Long, command: VoiceCommand?, final: Boolean): VoiceCommand? {
        if (command != candidate) {
            candidate = command
            since = now
            if (command == null) fired = false
        }
        val out = if (final && command != null && !fired) command else null
        if (final) reset()
        return out
    }

    /** Dipanggil berkala, karena hasil sementara yang sama tidak selalu dikirim ulang. */
    @Synchronized
    fun tick(now: Long): VoiceCommand? {
        val c = candidate ?: return null
        if (fired || now - since < STABLE) return null
        fired = true
        return c
    }

    private companion object {
        const val STABLE = 700L
    }
}
