package com.wartamimi.opgdesigner.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wartamimi.opgdesigner.R

/** Palet gelap OPhoneLive: #14080E, #FFFFFF, #519D48. */
object C {
    val Ground = Color(0xFF14080E)
    /** Di luar frame kanvas: sedikit lebih gelap, supaya tepi frame terlihat. */
    val Pit = Color(0xFF0C0408)
    val Surface = Color(0xFF20131A)
    val Line = Color(0xFF34242C)
    val LineStrong = Color(0xFF503D47)
    val Text = Color.White
    val TextSoft = Color(0xFFB0A3A9)
    val TextOff = Color(0xFF6F5F67)
    val Accent = Color(0xFF519D48)
    val AccentSoft = Color(0xFF9BD192)
    val OnAccent = Color(0xFF14080E)
    val Bad = Color(0xFFFF6B61)
}

val Pill = RoundedCornerShape(percent = 50)

@OptIn(ExperimentalTextApi::class)
private fun host(weight: FontWeight) = Font(R.font.host_grotesk, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val Host = FontFamily(host(FontWeight.Normal), host(FontWeight.Medium), host(FontWeight.SemiBold), host(FontWeight.Bold))

object T {
    val Headline = TextStyle(fontFamily = Host, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.015).em)
    val Title = TextStyle(fontFamily = Host, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
    val Item = TextStyle(fontFamily = Host, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val Body = TextStyle(fontFamily = Host, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val Small = TextStyle(fontFamily = Host, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val Label = TextStyle(fontFamily = Host, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val Button = TextStyle(fontFamily = Host, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
    val Number = TextStyle(fontFamily = Host, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
}

@Composable
fun DesignerTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = C.Accent, onPrimary = C.OnAccent, background = C.Ground, onBackground = C.Text, surface = C.Ground, onSurface = C.Text,
        surfaceVariant = C.Surface, onSurfaceVariant = C.TextSoft, surfaceContainer = C.Surface, surfaceContainerHigh = C.Surface, outline = C.LineStrong, outlineVariant = C.Line, error = C.Bad,
    ),
) { CompositionLocalProvider(LocalContentColor provides C.Text, content = content) }
