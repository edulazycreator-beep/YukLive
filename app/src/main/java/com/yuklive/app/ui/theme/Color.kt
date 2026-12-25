package com.yuklive.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Palet OPhoneLive, mengikuti logo N4 "Lapisan Scene": #14080E, #FFFFFF, #519D48.
 * Hijau merek = tombol dan pilihan aktif. Di daftar scene hijau berarti Preview, jadi Program
 * ditandai putih dan LIVE merah. Warna status tetap khusus untuk status.
 */
object YukColors {
    // Dasar (nama "Black" dipertahankan: latar utama aplikasi)
    val Black = Color(0xFF14080E)
    val Surface = Color(0xFF20131A)
    val Border = Color(0xFF34242C)
    val BorderStrong = Color(0xFF503D47)

    // Teks
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB0A3A9)
    val TextDisabled = Color(0xFF6F5F67)

    // Aksen merek
    val Accent = Color(0xFF519D48)      // tombol utama, pilihan aktif
    val AccentSoft = Color(0xFF9BD192)  // hijau muda: sorotan kedua
    val OnAccent = Color(0xFF14080E)    // teks di atas hijau (putih kurang kontras)

    // Status
    val Live = Color(0xFFFF3B30)      // LIVE / REC / error
    val Success = Color(0xFF34C759)   // tersambung / sukses / Preview
    val Warning = Color(0xFFFFCC00)   // peringatan / reconnect

    // Lapisan semi-transparan di atas preview (bukan gradien)
    val Overlay = Color(0xB314080E)
}
