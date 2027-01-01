package com.wartamimi.opgdesigner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wartamimi.opgdesigner.R
import kotlin.math.roundToInt

enum class Kind { Main, Quiet, Danger }

@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: Kind = Kind.Main, icon: ImageVector? = null, enabled: Boolean = true, height: Dp = 48.dp) {
    val ink = when {
        !enabled -> C.TextOff
        kind == Kind.Main -> C.OnAccent
        kind == Kind.Danger -> C.Bad
        else -> C.Text
    }
    Row(
        modifier.height(height).clip(Pill).background(if (!enabled) C.Line else if (kind == Kind.Main) C.Accent else Color.Transparent)
            .then(if (kind == Kind.Main || !enabled) Modifier else Modifier.border(1.dp, C.LineStrong, Pill))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = if (height < 44.dp) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = ink)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = T.Button, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Tombol ikon; area sentuhnya 44 dp. */
@Composable
fun IconTap(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, tint: Color = C.Text) = Box(
    modifier.size(44.dp).clip(Pill).background(if (on) C.Accent else Color.Transparent).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, Modifier.size(22.dp), tint = if (!enabled) C.TextOff else if (on) C.OnAccent else tint) }

/** Pilihan berbentuk pill yang turun ke baris berikutnya kalau tidak muat. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Choices(options: List<String>, chosen: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == chosen
            Box(
                Modifier.height(40.dp).clip(Pill).background(if (on) C.Accent else Color.Transparent).border(1.dp, if (on) C.Accent else C.LineStrong, Pill)
                    .clickable(role = Role.RadioButton) { onPick(i) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = T.Button, color = if (on) C.OnAccent else C.Text, maxLines = 1) }
        }
    }

@Composable
fun Label(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = T.Label, color = C.TextSoft)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = T.Small, color = C.TextSoft)

/** Judul kecil dan isinya. */
@Composable
fun Field(label: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Label(label)
    content()
}

@Composable
fun TextInput(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String? = null, placeholder: String = "", lines: Int = 1, keyboard: KeyboardType = KeyboardType.Text,
) = Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (label != null) Label(label)
    val focus = LocalFocusManager.current
    Box(Modifier.fillMaxWidth().background(C.Surface).border(1.dp, C.LineStrong).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(placeholder, style = T.Body, color = C.TextOff)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().semantics { if (label != null) contentDescription = label }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 5,
            textStyle = T.Body.copy(color = C.Text), cursorBrush = SolidColor(C.Accent),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    }
}

@Composable
fun SwitchRow(text: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f).padding(end = 12.dp), style = T.Body)
    Box(Modifier.size(44.dp, 24.dp).clip(Pill).background(if (on) C.Accent else C.LineStrong)) {
        Box(Modifier.offset(x = if (on) 23.dp else 3.dp, y = 3.dp).size(18.dp).clip(Pill).background(if (on) C.OnAccent else C.TextSoft))
    }
}

/** Penggeser dengan nama dan nilainya. Garisnya tipis, tetapi area sentuhnya setinggi 36 dp. */
@Composable
fun SlideRow(label: String, valueText: String, value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, center: Boolean = false) = Column(modifier.fillMaxWidth()) {
    val change by rememberUpdatedState(onChange)
    Row {
        Label(label, Modifier.weight(1f))
        Text(valueText, style = T.Number, color = C.Text)
    }
    val thumb = 16.dp
    val px = with(LocalDensity.current) { thumb.toPx() }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(36.dp).semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value, range)
            setProgress { change(it.coerceIn(range)); true }
        },
    ) {
        val wide = constraints.maxWidth.toFloat()
        fun at(x: Float) = change(range.start + ((x - px / 2) / (wide - px).coerceAtLeast(1f)).coerceIn(0f, 1f) * (range.endInclusive - range.start))
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(wide, range) { detectTapGestures { at(it.x) } }
                .pointerInput(wide, range) {
                    detectHorizontalDragGestures(onDragStart = { at(it.x) }) { c, _ ->
                        c.consume()
                        at(c.position.x)
                    }
                },
        ) {
            fun x(v: Float) = px / 2 + ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f) * (size.width - px)
            val y = size.height / 2
            drawLine(C.LineStrong, Offset(px / 2, y), Offset(size.width - px / 2, y), 2.dp.toPx())
            drawLine(C.Accent, Offset(x(if (center) 0f else range.start), y), Offset(x(value), y), 2.dp.toPx())
            drawCircle(C.Text, px / 2, Offset(x(value), y))
        }
    }
}

/** Angka yang bisa diketik atau dinaikturunkan satu langkah. */
@Composable
fun NumberInput(label: String, value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, range: IntRange, step: Int = 1) = Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Label(label)
    var text by remember { mutableStateOf("$value") }
    LaunchedEffect(value) { if (text.toIntOrNull() != value) text = "$value" }
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().height(44.dp).background(C.Surface).border(1.dp, C.LineStrong), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp, 44.dp).clickable { onChange((value - step).coerceIn(range)) }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Remove, "$label −", Modifier.size(18.dp)) }
        BasicTextField(
            text, { v ->
                text = v.filterIndexed { i, c -> c.isDigit() || c == '-' && i == 0 }.take(5)
                text.toIntOrNull()?.takeIf { it in range }?.let(onChange)
            },
            Modifier.weight(1f).semantics { contentDescription = label }, singleLine = true, textStyle = T.Number.copy(color = C.Text, textAlign = TextAlign.Center), cursorBrush = SolidColor(C.Accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
        Box(Modifier.size(38.dp, 44.dp).clickable { onChange((value + step).coerceIn(range)) }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "$label +", Modifier.size(18.dp)) }
    }
}

/** Lembar dari bawah layar. */
@Composable
fun Sheet(shown: Boolean, title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(shown, onClose)
    AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(shown, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            Column(
                Modifier.padding(top = 56.dp).widthIn(max = 640.dp).fillMaxWidth().background(C.Ground).border(1.dp, C.Line)
                    .clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding(),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = T.Title)
                    IconTap(Icons.Outlined.Close, stringResource(R.string.close), onClose)
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            }
        }
    }
}

/** Kotak tanya di tengah layar. */
@Composable
fun Ask(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = androidx.compose.ui.window.Dialog(onClose) {
    Column(Modifier.widthIn(max = 420.dp).background(C.Ground).border(1.dp, C.LineStrong).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, style = T.Title)
        content()
    }
}

fun percent(v: Float) = "${(v * 100).roundToInt()}%"
