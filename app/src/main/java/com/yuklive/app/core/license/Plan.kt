package com.yuklive.app.core.license

import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.R

/**
 * Paket lisensi. Harga di sini hanya bawaan; yang tampil bisa diubah di server, lihat [PriceList].
 * @param id nomor paket di dalam kode lisensi; jangan diubah setelah ada yang terjual.
 * @param days lama berlaku; 0 = tanpa batas waktu.
 */
enum class Plan(val id: Int, val days: Int, val rupiah: Int, val dollars: Double, val label: Int) {
    Free(0, 0, 0, 0.0, R.string.plan_free),
    Month(1, 30, 29_000, 1.99, R.string.plan_month),
    Year(2, 365, 199_000, 12.99, R.string.plan_year),
    Lifetime(3, 0, 399_000, 24.99, R.string.plan_lifetime);

    companion object {
        val Paid = listOf(Month, Year, Lifetime)
        fun of(id: Int): Plan? = entries.firstOrNull { it.id == id }
    }
}

/** Fitur yang memerlukan lisensi. Semua yang lain terbuka di paket Gratis. */
enum class ProFeature(val label: Int, val description: Int) {
    Both(R.string.pro_both, R.string.pro_both_desc),
    Uhd(R.string.pro_uhd, R.string.pro_uhd_desc),
    Ndi(R.string.pro_ndi, R.string.pro_ndi_desc),
    Call(R.string.pro_call, R.string.pro_call_desc),
    Replay(R.string.pro_replay, R.string.pro_replay_desc),
    CleanRecord(R.string.pro_clean, R.string.pro_clean_desc),
    /** AI yang memakai internet: asisten dan subtitle AI. AI yang jalan di HP tetap gratis. */
    Assistant(R.string.pro_ai, R.string.pro_ai_desc),
}

/** Lisensi yang diperlukan satu jenis input; null = terbuka di paket Gratis. */
fun proFeatureOf(kind: SourceKind): ProFeature? = when (kind) {
    SourceKind.Ndi -> ProFeature.Ndi
    SourceKind.Call -> ProFeature.Call
    else -> null
}

/** Nomor WhatsApp penjual, tanpa tanda + dan spasi. */
const val SELLER_WHATSAPP = "6737126597"

/** Nama pengguna Telegram penjual, tanpa tanda @. */
const val SELLER_TELEGRAM = "ophonelive"

/**
 * Kunci publik untuk memeriksa kode lisensi (SPKI, base64). Aman dibaca siapa saja; pasangan rahasianya hanya ada di
 * pembuat kode milik pengembang dan tidak pernah disimpan di sini.
 *
 * Kosong = penjualan belum dibuka: semua fitur PRO tetap terbuka dan kode belum bisa ditukarkan.
 */
const val LICENSE_PUBLIC_KEY =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEDW3Abmfo3ZGICzSTwCj/wf1Nklhtmp4IyJcOmXbCDiQ5U1qXcRjihg5mGkKb0FYEUQBFUGKcOR4AsLWnOI27lw=="
