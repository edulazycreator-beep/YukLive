package com.yuklive.app.feature.intro

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.yuklive.app.ui.theme.HostGrotesk
import com.yuklive.app.ui.theme.YukColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Animasi pembuka hanya sekali per proses: tidak diulang saat layar diputar atau bahasa diganti. */
object LogoIntro {
    private var shown = false

    fun shouldShow(): Boolean {
        if (shown) return false
        shown = true
        // Pengguna yang mematikan animasi di pengaturan HP langsung masuk ke Beranda.
        return ValueAnimator.areAnimatorsEnabled()
    }
}

// Waktu (ms)
private const val APPEAR = 160      // hanya di bawah Android 12 (tanpa splash bawaan sistem)
private const val OPEN_START = 120
private const val OPEN_END = 680
private const val CORE_START = 380
private const val CORE_END = 760
private const val TEXT_START = 700
private const val TEXT_END = 1240
private const val HOLD_END = 1800
private const val TOTAL = 2020

private val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private fun phase(ms: Float, from: Int, to: Int, easing: Easing = Emphasized): Float =
    easing.transform(((ms - from) / (to - from)).coerceIn(0f, 1f))

/**
 * Pembuka: kotak putih (sama persis dengan splash bawaan Android 12+) membuka menjadi tiga lapisan
 * logo N4, titik temunya menyala hijau, lalu nama OPhoneLive keluar dari balik logo.
 * Tap untuk melewati.
 */
@Composable
fun LogoIntroOverlay(onFinished: () -> Unit) {
    val finished by rememberUpdatedState(onFinished)
    val clock = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        delay(80) // beri waktu Beranda di belakangnya selesai disusun supaya gerakannya mulus
        clock.animateTo(TOTAL.toFloat(), tween(TOTAL, easing = LinearEasing))
        finished()
    }

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val name = remember(density.density) {
        measurer.measure(
            text = buildAnnotatedString {
                append("OPhone")
                withStyle(SpanStyle(color = YukColors.Accent)) { append("Live") }
            },
            // Ukuran tetap (dp), tidak ikut skala huruf sistem: ini logo, bukan teks bacaan.
            style = with(density) {
                TextStyle(
                    fontFamily = HostGrotesk, fontWeight = FontWeight.Bold, fontSize = 40.dp.toSp(),
                    letterSpacing = (-0.035).em, color = YukColors.TextPrimary,
                )
            },
            softWrap = false, maxLines = 1,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - phase(clock.value, HOLD_END, TOTAL, LinearEasing) }
            .background(YukColors.Black)
            .semantics { contentDescription = "OPhoneLive" }
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                scope.launch {
                    if (clock.value < HOLD_END) clock.snapTo(HOLD_END.toFloat())
                    clock.animateTo(TOTAL.toFloat(), tween(150, easing = LinearEasing))
                    finished()
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ms = clock.value
            val move = phase(ms, TEXT_START, TEXT_END)
            // Satuan logo: 100 = satu bidang logo penuh.
            val startUnit = 1.2f.dp.toPx()
            val endUnit = 0.74f.dp.toPx()
            val unit = startUnit + (endUnit - startUnit) * move
            val markW = 72f * endUnit // bagian logo yang terlihat (14..86)
            val gap = 14.dp.toPx()
            val lockupW = markW + gap + name.size.width
            val fromX = size.width / 2
            val toX = (size.width - lockupW) / 2 + markW / 2
            val markX = fromX + (toX - fromX) * move
            val center = Offset(markX, size.height / 2)

            if (move > 0f) {
                // Nama bergeser keluar dari tepi kanan logo.
                val edge = markX + 36f * unit + gap * 0.5f
                val textX = toX + markW / 2 + gap - (1f - move) * 48.dp.toPx()
                clipRect(left = edge) {
                    drawText(name, topLeft = Offset(textX, center.y - name.size.height / 2f), alpha = phase(ms, TEXT_START, TEXT_START + 260, LinearEasing))
                }
            }
            val appear = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 1f else phase(ms, 0, APPEAR)
            drawMark(center, unit * (0.7f + 0.3f * appear), 12f * phase(ms, OPEN_START, OPEN_END), phase(ms, CORE_START, CORE_END, LinearEasing), appear)
        }
    }
}

/** Logo N4 dengan jarak lapisan [offset] (0 = satu kotak, 12 = logo jadi) dan titik temu [core] 0..1 hijau. */
private fun DrawScope.drawMark(center: Offset, unit: Float, offset: Float, core: Float, alpha: Float) {
    val half = 24f * unit
    val radius = CornerRadius(12f * unit)
    fun box(d: Float): Path {
        val c = center + Offset(d * unit, d * unit)
        return Path().apply { addRoundRect(RoundRect(Rect(c.x - half, c.y - half, c.x + half, c.y + half), radius)) }
    }
    val back = box(-offset)
    val middle = box(0f)
    val front = box(offset)
    val meet = Path.combine(PathOperation.Intersect, back, front)
    // Bagian yang tertumpuk genap jadi kosong; titik temu ketiganya dikosongkan lalu diisi warna sendiri.
    val layers = Path().apply {
        fillType = PathFillType.EvenOdd
        addPath(back)
        addPath(middle)
        addPath(front)
        addPath(meet)
    }
    drawPath(layers, YukColors.TextPrimary, alpha = alpha)
    drawPath(meet, lerp(YukColors.TextPrimary, YukColors.Accent, core), alpha = alpha)
}
