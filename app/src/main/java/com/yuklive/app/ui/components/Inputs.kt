package com.yuklive.app.ui.components

import kotlin.math.roundToInt
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import com.yuklive.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Input teks bersudut tajam: latar #0A0A0A, border #1F1F1F (putih saat fokus diganti #333). */
@Composable
fun YukTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    error: String? = null,
    minLines: Int = 1,
    /** Satuan di ujung kanan, mis. "kbps". */
    suffix: String? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            YukLabel(label)
            Spacer(Modifier.height(6.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(YukColors.Surface)
                .border(Dimens.Hairline, if (error != null) YukColors.Live else YukColors.BorderStrong)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (suffix != null) Text(suffix, style = YukType.Body, color = YukColors.TextSecondary, modifier = Modifier.align(Alignment.CenterEnd))
            if (value.isEmpty() && placeholder != null) {
                Text(placeholder, style = YukType.Body, color = YukColors.TextDisabled)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                minLines = minLines,
                textStyle = YukType.Body.copy(color = YukColors.TextPrimary),
                cursorBrush = SolidColor(YukColors.Accent),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (error != null) {
            Spacer(Modifier.height(4.dp))
            Text(error, style = YukType.BodySmall, color = YukColors.Live)
        }
    }
}

/** "8000" → "8 Mbps", "4500" → "4,5 Mbps", "800" → "800 kbps". */
fun bitrateLabel(kbps: Int): String = when {
    kbps < 1000 -> "$kbps kbps"
    kbps % 1000 == 0 -> "${kbps / 1000} Mbps"
    else -> String.format(java.util.Locale.getDefault(), "%.1f Mbps", kbps / 1000f)
}

/** Bitrate bebas: ketik angkanya, naik-turunkan, atau pilih nilai siap pakai. [recommended] diberi tanda. */
@Composable
fun BitrateField(
    kbps: Int,
    onChange: (Int) -> Unit,
    options: List<Int>,
    range: IntRange,
    recommended: Int? = null,
    enabled: Boolean = true,
) {
    var text by remember { mutableStateOf("$kbps") }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(kbps) { if (!typed) text = "$kbps" }
    val number = text.toIntOrNull()
    val valid = number != null && number in range
    LaunchedEffect(text) {
        if (!typed) return@LaunchedEffect
        delay(700)
        if (valid && number != kbps) onChange(number!!)
        if (valid) typed = false
    }
    fun set(v: Int) {
        typed = false
        text = "$v"
        onChange(v)
    }
    val step = when {
        kbps < 2_000 -> 100
        kbps < 12_000 -> 500
        else -> 1_000
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepButton("−", enabled && kbps > range.first) { set((kbps - step).coerceIn(range)) }
            YukTextField(
                text,
                { v ->
                    if (enabled) {
                        text = v.filter { it.isDigit() }.take(6)
                        typed = true
                    }
                },
                Modifier.weight(1f), keyboardType = KeyboardType.Number, suffix = "kbps",
                error = if (valid) null else stringResource(R.string.bitrate_range, range.first, range.last),
            )
            StepButton("+", enabled && kbps < range.last) { set((kbps + step).coerceIn(range)) }
        }
        Spacer(Modifier.height(8.dp))
        val all = (options + listOfNotNull(recommended)).distinct().sorted()
        ScrollPills(
            all.map { if (it == recommended) stringResource(R.string.bitrate_recommended, bitrateLabel(it)) else bitrateLabel(it) },
            all.indexOf(kbps), { set(all[it]) }, enabled = enabled,
        )
    }
}

@Composable
private fun StepButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).border(1.dp, YukColors.BorderStrong, PillShape).clip(PillShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = YukType.Title, color = if (enabled) YukColors.TextPrimary else YukColors.TextDisabled) }
}

/** Baris berisi judul + toggle pill. */
@Composable
fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    ListRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        enabled = enabled,
        onClick = { onCheckedChange(!checked) },
        trailing = { PillToggle(checked, onCheckedChange, enabled = enabled) },
    )
}

/** Slider dengan label & nilai di atasnya. */
@Composable
fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
) {
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = YukType.Body, color = if (enabled) YukColors.TextPrimary else YukColors.TextDisabled, modifier = Modifier.weight(1f))
            Text(valueText, style = YukType.Mono, color = YukColors.TextSecondary)
        }
        YukSlider(value = value, onValueChange = onValueChange, valueRange = valueRange, enabled = enabled)
    }
}

/** Pilihan pill yang bisa digeser horizontal (untuk daftar panjang). */
@Composable
fun ScrollPills(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scroll = rememberScrollState()
    var spot by remember { mutableStateOf(IntRange.EMPTY) }
    var placed by remember { mutableStateOf(false) }
    val peek = with(LocalDensity.current) { 28.dp.roundToPx() }
    // Pilihan yang aktif digeser ke bagian yang terlihat, beserta sedikit tetangganya. Hanya ke samping.
    LaunchedEffect(spot, scroll.viewportSize) {
        if (spot.isEmpty() || scroll.viewportSize == 0) return@LaunchedEffect
        val to = when {
            spot.first - peek < scroll.value -> spot.first - peek
            spot.last + peek > scroll.value + scroll.viewportSize -> spot.last + peek - scroll.viewportSize
            else -> scroll.value
        }.coerceIn(0, scroll.maxValue)
        if (placed) scroll.animateScrollTo(to) else scroll.scrollTo(to)
        placed = true
    }
    Box(modifier.fillMaxWidth().horizontalScroll(scroll)) {
        SegmentedPills(
            options, selectedIndex, onSelect, enabled = enabled,
            active = Modifier.onPlaced { c -> c.positionInParent().x.roundToInt().let { spot = it..it + c.size.width } },
        )
    }
}

/** Kumpulan warna untuk teks/aksen di stream. */
val StreamColors = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFFCC00, 0xFFFF3B30, 0xFF34C759,
    0xFF0A84FF, 0xFFFF2D92, 0xFFFF9500, 0xFFAF52DE, 0xFF00C7BE,
).map { it.toInt() }

@Composable
fun ColorSwatches(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    colors: List<Int> = StreamColors,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        colors.forEach { c ->
            val isSel = (c or 0xFF000000.toInt()) == (selected or 0xFF000000.toInt())
            Box(
                Modifier
                    .size(32.dp)
                    .border(if (isSel) 2.dp else 1.dp, if (isSel) YukColors.Accent else YukColors.BorderStrong, PillShape)
                    .padding(4.dp)
                    .background(Color(c), PillShape)
                    .clickable { onSelect(c) },
            )
        }
    }
}

/** Meter VU horizontal (hijau normal, kuning tinggi, merah clipping). */
@Composable
fun VuMeter(level: Float, modifier: Modifier = Modifier) {
    val l = level.coerceIn(0f, 1f)
    val color = when {
        l > 0.95f -> YukColors.Live
        l > 0.75f -> YukColors.Warning
        else -> YukColors.Success
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(YukColors.Border),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(l)
                .background(color),
        )
    }
}

/** Banner status (warna hanya untuk status). */
@Composable
fun StatusBanner(text: String, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .background(YukColors.Surface)
            .border(Dimens.Hairline, color)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, PillShape))
        Spacer(Modifier.width(10.dp))
        Text(text, style = YukType.BodySmall, color = YukColors.TextPrimary)
    }
}
