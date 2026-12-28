package com.yuklive.app.ui.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yuklive.app.ui.theme.Motion
import com.yuklive.app.ui.theme.PillShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

enum class PillVariant { Primary, Secondary }

/** Modifier "ditekan = scale 0.98", tanpa ripple. */
@Composable
private fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = tween(Motion.Fast),
        label = "press-scale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Tombol sekelompok memakai ukuran teks yang sama, mengikuti yang paling sempit. */
class FitGroup {
    internal var scale by mutableFloatStateOf(1f)
}

@Composable
fun rememberFitGroup(vararg keys: Any?): FitGroup {
    val width = LocalConfiguration.current.screenWidthDp
    return remember(width, *keys) { FitGroup() }
}

/** Teks satu baris yang mengecil sendiri kalau tempatnya sempit, supaya tidak turun ke baris kedua. */
@Composable
fun FitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, group: FitGroup = rememberFitGroup(text)) {
    var ready by remember(text, group) { mutableStateOf(false) }
    val scale = group.scale
    Text(
        text, modifier.drawWithContent { if (ready) drawContent() },
        style = style.copy(fontSize = style.fontSize * scale), color = color,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        onTextLayout = { r ->
            if (r.hasVisualOverflow && scale > MIN_TEXT_SCALE) group.scale = minOf(group.scale, (scale * 0.94f).coerceAtLeast(MIN_TEXT_SCALE))
            else ready = true
        },
    )
}

private const val MIN_TEXT_SCALE = 0.68f

/**
 * Tombol pill.
 * - Primary: putih, teks hitam.
 * - Secondary: transparan, border #333.
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: PillVariant = PillVariant.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 48.dp,
    leading: (@Composable () -> Unit)? = null,
    /** Kelompok tombol yang ukuran teksnya disamakan. */
    fit: FitGroup? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val background: Color
    val content: Color
    val border: Color?
    when {
        !enabled -> {
            background = YukColors.Border; content = YukColors.TextDisabled; border = null
        }
        variant == PillVariant.Primary -> {
            background = YukColors.Accent; content = YukColors.OnAccent; border = null
        }
        else -> {
            background = Color.Transparent; content = YukColors.TextPrimary; border = YukColors.BorderStrong
        }
    }

    Row(
        modifier = modifier
            .pressScale(interaction)
            .height(height)
            .clip(PillShape)
            .background(background)
            .then(if (border != null) Modifier.border(1.dp, border, PillShape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (height < 48.dp) 14.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        val label = text.uppercase()
        FitText(label, YukType.Button, content, group = fit ?: rememberFitGroup(label))
    }
}

/** Sepasang tombol Rekam dan Go Live yang ukurannya selalu persis sama. */
@Composable
fun RecordLiveButtons(
    recording: Boolean,
    recordText: String,
    onRecord: () -> Unit,
    isLive: Boolean,
    liveText: String,
    onLive: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
) {
    val fit = rememberFitGroup(recordText.length, liveText.length)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(
            recordText, onRecord, Modifier.weight(1f), PillVariant.Secondary, height = height, fit = fit,
            leading = { if (recording) BlinkingDot(YukColors.Live, 10.dp) else Box(Modifier.size(10.dp).background(YukColors.Live, PillShape)) },
        )
        PillButton(
            liveText, onLive, Modifier.weight(1f), height = height, fit = fit,
            leading = if (isLive) ({ BlinkingDot(YukColors.Live, 10.dp) }) else null,
        )
    }
}

/** Tombol ikon bulat (pill) untuk toolbar Studio. Aktif = putih. */
@Composable
fun PillIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    size: Dp = 44.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressScale(interaction)
            .size(size)
            .clip(PillShape)
            .background(if (active) YukColors.Accent else Color.Transparent)
            .border(1.dp, if (active) YukColors.Accent else YukColors.BorderStrong, PillShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) YukColors.OnAccent else YukColors.TextPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Tombol yang bekerja selama ditahan. */
@Composable
fun HoldButton(text: String, label: String, outline: Boolean = true, onHold: (Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(48.dp).clip(PillShape)
            .background(if (pressed) YukColors.Accent else if (outline) YukColors.Black else Color.Transparent)
            .then(if (outline) Modifier.border(1.dp, if (pressed) YukColors.Accent else YukColors.BorderStrong, PillShape) else Modifier)
            .semantics {
                contentDescription = label
                role = Role.Button
                // Pembaca layar tidak bisa menahan tombol: satu ketukan = satu dorongan pendek.
                onClick {
                    hold(true)
                    hold(false)
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    hold(true)
                    try {
                        awaitRelease()
                    } finally {
                        pressed = false
                        hold(false)
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) { Text(text, style = YukType.Title, color = if (pressed) YukColors.OnAccent else YukColors.TextPrimary) }
}
