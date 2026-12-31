package com.yuklive.app.core.device

import com.yuklive.app.core.settings.Resolution
import com.yuklive.app.core.settings.StreamSettings

/** Hasil tes HP. Kecepatan = gambar per detik yang sanggup digambar GPU dan dikompres encoder; 0 = tidak bisa. */
data class DeviceReport(
    val hd: Int = 0,
    val fullHd: Int = 0,
    val uhd: Int = 0,
    /** Kamera belakang sanggup 1080p 60 gambar per detik. */
    val camera60: Boolean = false,
    /** null = internet belum terukur. */
    val uploadKbps: Int? = null,
    val pingMs: Int? = null,
    val testedAt: Long = 0L,
) {
    val measured: Boolean get() = hd > 0 || fullHd > 0

    fun speed(r: Resolution): Int = when (r) {
        Resolution.HD720 -> hd
        Resolution.FHD1080 -> fullHd
        Resolution.UHD4K -> uhd
    }
}

/** Setelan yang disarankan untuk HP dan internet ini. */
data class SettingsAdvice(
    val resolution: Resolution,
    val fps: Int,
    val videoKbps: Int,
    val recordKbps: Int,
    /** Alasan yang perlu diketahui pengguna. */
    val notes: Set<Note>,
    /** Setelan tertinggi yang juga sanggup dipakai HP ini, kalau lebih tinggi dari saran. */
    val upTo: Pair<Resolution, Int>? = null,
) {
    enum class Note { Warm, NoInternet, SlowInternet, WeakPhone }

    fun applyTo(s: StreamSettings): StreamSettings =
        s.copy(resolution = resolution, fps = fps, videoBitrateKbps = videoKbps, recordBitrateKbps = recordKbps, adaptiveBitrate = true)

    /** Setelan yang sedang dipakai sudah sama dengan saran. */
    fun matches(s: StreamSettings): Boolean =
        resolution == s.resolution && fps == s.fps && videoKbps == s.videoBitrateKbps && recordKbps == s.recordBitrateKbps
}

/**
 * Pilih setelan dari hasil tes. Setelan yang sedang dipakai dipertahankan selama HP dan internetnya sanggup; kalau tidak,
 * dicari yang terbaik di bawahnya. Selalu ada cadangan tenaga, karena preview, kamera, dan overlay juga memakai HP, dan
 * encoder yang bekerja santai tidak cepat panas.
 * @param warm HP sudah hangat sebelum live dimulai.
 * @param targets berapa platform yang dituju sekaligus; semuanya berbagi upload yang sama.
 * @param local tujuannya di jaringan sendiri, jadi internet memang tidak diukur.
 */
fun DeviceReport.advice(s: StreamSettings, warm: Boolean, local: Boolean = false, targets: Int = 1): SettingsAdvice {
    // Satu untuk siaran, lalu masing-masing satu lagi untuk output kedua dan rekaman bersih.
    val streams = 1 + (if (s.dualOutput) 1 else 0) + (if (s.cleanRecord) 1 else 0)
    // Tes yang gagal bukan bukti HP-nya lemah.
    fun eases(r: Resolution, fps: Int, margin: Float = if (warm) 3f else 2f) = !measured || speed(r) >= fps * streams * margin
    val net = uploadKbps?.let { (it * 0.65f / (targets + if (s.dualOutput) 1 else 0) - s.audioBitrateKbps).toInt() }
    fun carries(r: Resolution, fps: Int) = net == null || net >= leastBitrate(r, fps)

    val fhd = Resolution.FHD1080
    val hd720 = Resolution.HD720
    val (r, fps) = when {
        eases(s.resolution, s.fps) && carries(s.resolution, s.fps) && !(warm && s.fps > 30) -> s.resolution to s.fps
        eases(fhd, 30) && carries(fhd, 30) -> fhd to minOf(s.fps, 30)
        eases(hd720, 30, 1.6f) -> hd720 to minOf(s.fps, 30)
        else -> hd720 to minOf(s.fps, 24)
    }

    // Bitrate yang diatur sendiri dipertahankan kalau formatnya tidak berubah dan internetnya cukup.
    val same = r == s.resolution && fps == s.fps
    val wanted = if (same) s.videoBitrateKbps else StreamSettings.recommendedBitrate(r, fps)
    val video = if (net == null || net >= wanted) wanted else (net / 100 * 100).coerceAtLeast(MIN_KBPS)
    // Rekaman bermutu sendiri butuh satu encoder lagi.
    val spare = !measured || speed(r) >= fps * (streams + 1) * (if (warm) 2.4f else 1.6f)
    val record = if (same) s.recordBitrateKbps else StreamSettings.recommendedRecordBitrate(r, fps)

    val best = listOf(Resolution.UHD4K to 30, fhd to 60, fhd to 30).takeIf { measured }.orEmpty()
        .firstOrNull { (br, bf) -> (bf <= 30 || camera60) && eases(br, bf) && carries(br, bf) }
    return SettingsAdvice(
        r, fps, video, if (spare || record <= video) record else video,
        notes = buildSet {
            if (warm) add(SettingsAdvice.Note.Warm)
            if (net == null) {
                if (!local) add(SettingsAdvice.Note.NoInternet)
            } else if (video < wanted || !carries(s.resolution, s.fps)) add(SettingsAdvice.Note.SlowInternet)
            if (!eases(s.resolution, s.fps, 2f)) add(SettingsAdvice.Note.WeakPhone)
        },
        upTo = best?.takeIf { (br, bf) -> br.height * bf > r.height * fps && br.height >= r.height },
    )
}

/** Bitrate terkecil yang masih layak dilihat untuk ukuran ini. */
private fun leastBitrate(r: Resolution, fps: Int): Int {
    val base = when (r) {
        Resolution.HD720 -> 1_200
        Resolution.FHD1080 -> 3_000
        Resolution.UHD4K -> 12_000
    }
    return if (fps > 30) base * 3 / 2 else base
}

private const val MIN_KBPS = 600
