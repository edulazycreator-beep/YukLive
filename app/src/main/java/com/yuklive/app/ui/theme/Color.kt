package com.yuklive.app.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
    /** Tema gelap, mengikuti logo N4 "Lapisan Scene": #14080E, #FFFFFF, #519D48. */
    val Dark = Palette(
        "dark", R.string.theme_dark, Color(0xFF14080E), Color(0xFF20131A), Color(0xFF34242C), Color(0xFF503D47),
        Color(0xFFB0A3A9), Color(0xFF6F5F67), Color(0xFF519D48), Color(0xFF9BD192), Color(0xFF14080E),
    )
    val Light = Palette(
        "light", R.string.theme_light, Color(0xFFF5F3F4), Color(0xFFFFFFFF), Color(0xFFE2DCDF), Color(0xFFB9AFB5),
        Color(0xFF675B61), Color(0xFFA2979D), Color(0xFF3B8033), Color(0xFF2F6B28), Color(0xFFFFFFFF),
        textPrimary = Color(0xFF1B1216), live = Color(0xFFD42A20), success = Color(0xFF1E8E3E), warning = Color(0xFF9A6200), light = true,
    )

    val All = listOf(Dark, Light)

    /** Tema berwarna dari versi lama semuanya gelap. */
    fun of(id: String?): Palette = if (id == Light.id) Light else Dark
}

/**
 * Warna aplikasi sesuai tema yang dipilih. Hijau merek = tombol dan pilihan aktif. Di daftar scene
 * hijau berarti Preview, jadi Program ditandai putih dan LIVE merah. Warna status tetap khusus untuk status.
 */
object YukColors {
    /** Tema pilihan pengguna. */
    var chosen: Palette by mutableStateOf(Palettes.Dark)
        private set

    /** Banyaknya layar yang selalu gelap (mis. mode kamera) yang sedang terbuka. */
    internal var darkScreens by mutableIntStateOf(0)

    /** Tema yang sedang tampil. Layar yang membaca warnanya ikut berganti sendiri. */
    val palette: Palette get() = if (darkScreens > 0) Palettes.Dark else chosen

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
        chosen = Palettes.of(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
    }

    fun choose(context: Context, next: Palette) {
        chosen = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.id).apply()
    }
}
