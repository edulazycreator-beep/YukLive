package com.yuklive.app.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.yuklive.app.R

/** Satu tema: semua warna yang dipakai layar aplikasi. Warna video dan overlay siaran tidak ikut berubah. */
class Palette(
    val id: String,
    val label: Int,
    val background: Color,
    val surface: Color,
    val border: Color,
    val borderStrong: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val textPrimary: Color = Color.White,
    val live: Color = Color(0xFFFF3B30),
    val success: Color = Color(0xFF34C759),
    val warning: Color = Color(0xFFFFCC00),
    val light: Boolean = false,
)

object Palettes {
    /** Tema bawaan, mengikuti logo N4 "Lapisan Scene": #14080E, #FFFFFF, #519D48. */
    val Green = Palette(
        "green", R.string.theme_green, Color(0xFF14080E), Color(0xFF20131A), Color(0xFF34242C), Color(0xFF503D47),
        Color(0xFFB0A3A9), Color(0xFF6F5F67), Color(0xFF519D48), Color(0xFF9BD192), Color(0xFF14080E),
    )
    private val Black = Palette(
        "black", R.string.theme_black, Color(0xFF000000), Color(0xFF121212), Color(0xFF262626), Color(0xFF444444),
        Color(0xFFABABAB), Color(0xFF6B6B6B), Color(0xFFFFFFFF), Color(0xFFD6D6D6), Color(0xFF000000),
    )
    private val Blue = Palette(
        "blue", R.string.theme_blue, Color(0xFF08101C), Color(0xFF121D2E), Color(0xFF22314A), Color(0xFF3C5274),
        Color(0xFFA6B4C9), Color(0xFF62728C), Color(0xFF4A9EFF), Color(0xFFA9D0FF), Color(0xFF06101D),
    )
    private val Purple = Palette(
        "purple", R.string.theme_purple, Color(0xFF110B1B), Color(0xFF1C142B), Color(0xFF302547), Color(0xFF4E3D70),
        Color(0xFFB3A8C8), Color(0xFF6F6289), Color(0xFFA97BFF), Color(0xFFD5C2FF), Color(0xFF140A26),
    )
    private val Orange = Palette(
        "orange", R.string.theme_orange, Color(0xFF160F09), Color(0xFF231A12), Color(0xFF3A2C1F), Color(0xFF5C4734),
        Color(0xFFC0B1A2), Color(0xFF7D6D5E), Color(0xFFFF9A3D), Color(0xFFFFCFA1), Color(0xFF1C0F03),
    )
    private val Light = Palette(
        "light", R.string.theme_light, Color(0xFFF5F3F4), Color(0xFFFFFFFF), Color(0xFFE2DCDF), Color(0xFFB9AFB5),
        Color(0xFF675B61), Color(0xFFA2979D), Color(0xFF3B8033), Color(0xFF2F6B28), Color(0xFFFFFFFF),
        textPrimary = Color(0xFF1B1216), live = Color(0xFFD42A20), success = Color(0xFF1E8E3E), warning = Color(0xFF9A6200), light = true,
    )

    val All = listOf(Green, Black, Blue, Purple, Orange, Light)
    fun of(id: String?): Palette = All.firstOrNull { it.id == id } ?: Green
}

/**
 * Warna aplikasi sesuai tema yang dipilih. Hijau merek = tombol dan pilihan aktif. Di daftar scene
 * hijau berarti Preview, jadi Program ditandai putih dan LIVE merah. Warna status tetap khusus untuk status.
 */
object YukColors {
    /** Tema sekarang. Layar yang membaca warnanya ikut berganti sendiri. */
    var palette: Palette by mutableStateOf(Palettes.Green)
        private set

    // Dasar (nama "Black" dipertahankan: latar utama aplikasi)
    val Black: Color get() = palette.background
    val Surface: Color get() = palette.surface
    val Border: Color get() = palette.border
    val BorderStrong: Color get() = palette.borderStrong

    // Teks
    val TextPrimary: Color get() = palette.textPrimary
    val TextSecondary: Color get() = palette.textSecondary
    val TextDisabled: Color get() = palette.textDisabled

    // Aksen
    val Accent: Color get() = palette.accent          // tombol utama, pilihan aktif
    val AccentSoft: Color get() = palette.accentSoft  // sorotan kedua
    val OnAccent: Color get() = palette.onAccent      // teks di atas aksen

    // Status
    val Live: Color get() = palette.live        // LIVE / REC / error
    val OnLive: Color = Color.White             // teks di atas merah
    val Success: Color get() = palette.success  // tersambung / sukses / Preview
    val Warning: Color get() = palette.warning  // peringatan / reconnect

    // Lapisan semi-transparan di atas preview (bukan gradien)
    val Overlay: Color get() = palette.background.copy(alpha = if (palette.light) 0.86f else 0.7f)

    private const val PREFS = "ui"
    private const val KEY = "theme"

    /** Dipanggil sebelum layar pertama muncul, supaya tidak berkedip ke tema lain. */
    fun load(context: Context) {
        palette = Palettes.of(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
    }

    fun choose(context: Context, next: Palette) {
        palette = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.id).apply()
    }
}
