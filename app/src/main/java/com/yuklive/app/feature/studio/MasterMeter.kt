package com.yuklive.app.feature.studio

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yuklive.app.R
import com.yuklive.app.ui.util.VisibleEffect
import kotlinx.coroutines.delay
import kotlin.math.log10

/** Level suara (0..1) menjadi panjang batang: -60 dB = kosong, 0 dB = penuh. */
internal fun meterFraction(level: Float): Float = if (level <= 0.001f) 0f else ((20f * log10(level) + 60f) / 60f).coerceIn(0f, 1f)

/** Gerak batang meter: naik seketika, turun perlahan, dengan penanda puncak yang bertahan sebentar. */
internal class MeterMotion {
    val level = FloatArray(2)
    val peak = FloatArray(2)
    private val peakAt = LongArray(2)
    private val raw = FloatArray(2)

    /** @return true = ada yang berubah, perlu digambar lagi. */
    fun step(now: Long, read: (FloatArray) -> Unit): Boolean {
        read(raw)
        var changed = false
        for (i in 0..1) {
            val next = maxOf(meterFraction(raw[i]), level[i] - FALL)
            if (next != level[i]) {
                level[i] = next
                changed = true
            }
            if (next >= peak[i]) {
                if (next != peak[i]) changed = true
                peak[i] = next
                peakAt[i] = now
            } else if (now - peakAt[i] > HOLD_MS) {
                peak[i] = maxOf(next, peak[i] - FALL)
                changed = true
            }
        }
        return changed
    }

    private companion object {
        /** Turun 1,2 dB per langkah 50 ms. */
        const val FALL = 0.02f
        const val HOLD_MS = 1_200L
    }
}

/**
 * Meter suara keluar (kiri dan kanan): tipis dan panjang. Hanya kanvas kecil ini yang digambar ulang, dan hanya
 * saat levelnya berubah.
 */
@Composable
internal fun MasterMeter(read: (FloatArray) -> Unit, vertical: Boolean, modifier: Modifier) {
    val motion = remember { MeterMotion() }
    val tick = remember { mutableLongStateOf(0L) }
    VisibleEffect(motion) {
        while (true) {
            delay(50)
            val now = SystemClock.elapsedRealtime()
            if (motion.step(now, read)) tick.longValue = now
        }
    }
    val name = stringResource(R.string.master_meter)
    Canvas(modifier.semantics { contentDescription = name }) {
        @Suppress("UNUSED_VARIABLE") val again = tick.longValue
        val gap = 1.dp.toPx()
        val thick = ((if (vertical) size.width else size.height) - gap) / 2
        for (i in 0..1) bar(i * (thick + gap), thick, vertical, motion.level[i], motion.peak[i])
    }
}

/** Meter satu kanal di tab Audio dan properti input. Hanya batangnya yang digambar ulang, bukan seluruh panel. */
@Composable
internal fun ChannelMeter(read: () -> Float, modifier: Modifier = Modifier) {
    val latest by rememberUpdatedState(read)
    val motion = remember { MeterMotion() }
    val tick = remember { mutableLongStateOf(0L) }
    VisibleEffect(motion) {
        while (true) {
            delay(100)
            val now = SystemClock.elapsedRealtime()
            if (motion.step(now) { it.fill(latest()) }) tick.longValue = now
        }
    }
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        @Suppress("UNUSED_VARIABLE") val again = tick.longValue
        bar(0f, size.height, vertical = false, level = motion.level[0], peak = motion.peak[0])
    }
}

// Batas warna sama seperti OBS: hijau sampai -20 dB, kuning sampai -9 dB, lalu merah.
private const val YELLOW_FROM = 40f / 60f
private const val RED_FROM = 51f / 60f
private val Track = Color(0xFF2B2B2B)
private val Green = Color(0xFF34C759)
private val Yellow = Color(0xFFFFCC00)
private val Red = Color(0xFFFF3B30)

private fun DrawScope.bar(at: Float, thick: Float, vertical: Boolean, level: Float, peak: Float) {
    val length = if (vertical) size.height else size.width
    fun part(from: Float, to: Float, color: Color) {
        if (to <= from) return
        val a = from * length
        val b = to * length
        if (vertical) drawRect(color, Offset(at, length - b), Size(thick, b - a)) else drawRect(color, Offset(a, at), Size(b - a, thick))
    }
    part(0f, 1f, Track)
    part(0f, minOf(level, YELLOW_FROM), Green)
    part(YELLOW_FROM, minOf(level, RED_FROM), Yellow)
    part(RED_FROM, level, Red)
    if (peak > 0.01f) part((peak - 2.dp.toPx() / length).coerceAtLeast(0f), peak, if (peak > RED_FROM) Red else Color.White)
}
