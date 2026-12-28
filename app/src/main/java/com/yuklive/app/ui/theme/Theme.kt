package com.yuklive.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.yuklive.app.ui.util.findActivity

private fun schemeOf(p: Palette): ColorScheme {
    val base = if (p.light) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.surface,
        onPrimaryContainer = p.textPrimary,
        secondary = p.accentSoft,
        onSecondary = p.onAccent,
        secondaryContainer = p.surface,
        onSecondaryContainer = p.textPrimary,
        tertiary = p.accentSoft,
        onTertiary = p.onAccent,
        background = p.background,
        onBackground = p.textPrimary,
        surface = p.background,
        onSurface = p.textPrimary,
        surfaceVariant = p.surface,
        onSurfaceVariant = p.textSecondary,
        surfaceTint = Color.Transparent,
        surfaceBright = p.surface,
        surfaceDim = p.background,
        surfaceContainerLowest = p.background,
        surfaceContainerLow = p.surface,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.surface,
        inverseSurface = p.textPrimary,
        inverseOnSurface = p.background,
        outline = p.borderStrong,
        outlineVariant = p.border,
        error = p.live,
        onError = Color.White,
        scrim = Color.Black,
    )
}

/** Grid 8dp. Padding layar 16–24dp. */
object Dimens {
    val Grid = 8.dp
    val S1 = 8.dp
    val S2 = 16.dp
    val S3 = 24.dp
    val S4 = 32.dp
    val Hairline = 1.dp
    val ScreenPadding = 24.dp
}

/** Durasi animasi UI: cepat dan halus. */
object Motion {
    const val Fast = 150
    const val Normal = 200
}

@Composable
fun YukLiveTheme(content: @Composable () -> Unit) {
    val palette = YukColors.palette
    val scheme = remember(palette) { schemeOf(palette) }
    // Ikon jam dan baterai harus tetap terbaca di tema terang.
    val view = LocalView.current
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = palette.light
            isAppearanceLightNavigationBars = palette.light
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = YukTypography,
        shapes = YukShapes,
    ) {
        CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
            content()
        }
    }
}
