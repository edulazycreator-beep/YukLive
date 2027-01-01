package com.yuklive.app.feature.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

/** Tombol TRANSISI dan T-Bar di sampingnya, sama tinggi. Di layar sempit T-Bar yang mengalah. */
@Composable
fun TransitionBar(label: String, onTransition: () -> Unit, at: () -> Float, onPull: (Float) -> Unit, onRelease: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
) {
    PillButton(label, onClick = onTransition, height = BAR)
    TBar(at, onPull, onRelease, Modifier.weight(1f, fill = false).width(184.dp).height(BAR))
}

/**
 * Tuas transisi seperti di switcher: gambar Preview masuk mengikuti jari. Dilepas di tengah, keduanya tetap bercampur;
 * digeser balik sampai awal, perpindahannya batal.
 */
@Composable
private fun TBar(at: () -> Float, onPull: (Float) -> Unit, onRelease: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(at)
    val pull by rememberUpdatedState(onPull)
    val release by rememberUpdatedState(onRelease)
    val hint = stringResource(R.string.tbar)
    Canvas(
        modifier.semantics {
            contentDescription = hint
            progressBarRangeInfo = ProgressBarRangeInfo(now(), 0f..1f)
        }.pointerInput(Unit) {
            val travel = (size.width - KNOB.toPx()).coerceAtLeast(1f)
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                // Dihitung dari titik sentuh pertama, supaya gagangnya tidak tertinggal dari jari.
                val start = now() * travel
                fun to(x: Float) = pull(((start + x - down.position.x) / travel).coerceIn(0f, 1f))
                try {
                    to(first.position.x)
                    horizontalDrag(first.id) {
                        it.consume()
                        to(it.position.x)
                    }
                } finally {
                    release()
                }
            }
        },
    ) {
        val knob = KNOB.toPx()
        val travel = size.width - knob
        val t = now().coerceIn(0f, 1f)
        val mid = size.height / 2
        val line = 4.dp.toPx()
        val x = knob / 2 + travel * t
        // Tanda awal, tengah, dan ujung.
        for (i in 0..4) {
            val tx = knob / 2 + travel * i / 4f
            val tall = (if (i % 2 == 0) 10.dp else 6.dp).toPx()
            drawLine(YukColors.BorderStrong, Offset(tx, mid - tall), Offset(tx, mid + tall), 1.dp.toPx())
        }
        drawRoundRect(YukColors.BorderStrong, Offset(knob / 2, mid - line / 2), Size(travel, line), CornerRadius(line / 2))
        if (t > 0f) drawRoundRect(YukColors.Accent, Offset(knob / 2, mid - line / 2), Size(travel * t, line), CornerRadius(line / 2))
        // Gagangnya berbentuk T: batang tipis dengan pegangan lebar.
        val r = CornerRadius(3.dp.toPx())
        drawRoundRect(YukColors.TextPrimary, Offset(x - knob / 2, 2.dp.toPx()), Size(knob, size.height - 4.dp.toPx()), r)
        val groove = if (t > 0f) YukColors.Accent else YukColors.Black
        for (i in -1..1) drawLine(groove, Offset(x - knob * 0.24f, mid + i * 4.dp.toPx()), Offset(x + knob * 0.24f, mid + i * 4.dp.toPx()), 1.5.dp.toPx())
    }
}

/** Lama transisi: pilihan siap pakai, atau ketik sendiri dalam detik. */
@Composable
internal fun TransitionLength(ms: Int, onChange: (Int) -> Unit) {
    val options = StreamSettings.TransitionOptions
    var own by remember { mutableStateOf(ms !in options) }
    var text by remember { mutableStateOf(seconds(ms)) }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(ms) { if (!typed) text = seconds(ms) }
    val value = text.replace(',', '.').toFloatOrNull()?.let { (it * 1000).roundToInt() }
    val valid = value != null && value in StreamSettings.TransitionRange
    LaunchedEffect(text) {
        if (!typed) return@LaunchedEffect
        delay(500)
        if (valid) {
            typed = false
            if (value != ms) onChange(value!!)
        }
    }
    Column {
        Text(stringResource(R.string.transition_length), style = YukType.Body, color = YukColors.TextPrimary)
        Spacer(Modifier.height(6.dp))
        ScrollPills(
            options.map { stringResource(R.string.transition_seconds, seconds(it)) } + stringResource(R.string.transition_custom),
            if (own) options.size else options.indexOf(ms),
            { i ->
                own = i == options.size
                typed = false
                if (!own) onChange(options[i])
            },
        )
        if (own) {
            Spacer(Modifier.height(8.dp))
            YukTextField(
                text,
                { v ->
                    text = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5)
                    typed = true
                },
                keyboardType = KeyboardType.Decimal, suffix = stringResource(R.string.transition_unit),
                error = if (valid) null else stringResource(R.string.transition_range),
            )
        }
    }
}

private fun seconds(ms: Int): String = String.format(Locale.getDefault(), if (ms % 100 == 0) "%.1f" else "%.2f", ms / 1000f)

private val BAR = 36.dp
private val KNOB = 18.dp
