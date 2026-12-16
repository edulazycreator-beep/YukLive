package com.yuklive.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Palet YukLive "Lapisan Scene" (mengikuti icon W13):
 * dasar biru malam, aksen biru, merah muda dan kuning seperti tiga lapisan scene.
 * Merah/hijau/kuning status tetap khusus untuk status.
 */
object YukColors {
    // Dasar (nama "Black" dipertahankan: latar utama aplikasi)
    val Black = Color(0xFF0B1120)
    val Surface = Color(0xFF121B2F)
    val Border = Color(0xFF1E293B)
    val BorderStrong = Color(0xFF334155)

    // Teks
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF94A3B8)
    val TextDisabled = Color(0xFF475569)

    // Aksen merek (tiga lapisan icon)
    val Accent = Color(0xFF3B82F6)        // biru: tombol utama, pilihan aktif
    val AccentPink = Color(0xFFEC4899)    // merah muda: sorotan kedua
    val AccentYellow = Color(0xFFFACC15)  // kuning: penanda kecil
    val OnAccent = Color(0xFFFFFFFF)

    // Status
    val Live = Color(0xFFFF3B30)      // LIVE / REC / error
    val Success = Color(0xFF34C759)   // tersambung / sukses
    val Warning = Color(0xFFFFCC00)   // peringatan / reconnect

    // Lapisan semi-transparan di atas preview (bukan gradien)
    val Overlay = Color(0xB30B1120)
}
