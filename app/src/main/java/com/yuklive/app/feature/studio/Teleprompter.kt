package com.yuklive.app.feature.studio

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuklive.app.R
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Pengaturan teleprompter (hanya tampil di layar HP, tidak ikut ke stream). */
data class PrompterState(
    val visible: Boolean = false,
    val script: String = "",
    /** Kecepatan gulir (dp per detik). */
    val speed: Float = 40f,
    val fontSp: Float = 26f,
)

class PrompterStore(context: Context) {
    private val prefs = context.getSharedPreferences("teleprompter", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        PrompterState(
            script = prefs.getString("script", "").orEmpty(),
            speed = prefs.getFloat("speed", 40f),
            fontSp = prefs.getFloat("font", 26f),
        ),
    )
    val state: StateFlow<PrompterState> = _state.asStateFlow()

    fun update(f: (PrompterState) -> PrompterState) {
        _state.update(f)
        val s = _state.value
        prefs.edit().putString("script", s.script).putFloat("speed", s.speed).putFloat("font", s.fontSp).apply()
    }
}

/** Panel naskah bergulir di atas panggung. */
@Composable
fun TeleprompterPanel(
    state: PrompterState,
    onUpdate: ((PrompterState) -> PrompterState) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(playing, state.speed) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        var carry = 0f
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) {
                    carry += state.speed * density * (t - last) / 1_000_000_000f
                    val step = carry.toInt()
                    if (step > 0) {
                        carry -= step
                        scroll.dispatchRawDelta(step.toFloat())
                    }
                }
                last = t
            }
            if (scroll.value >= scroll.maxValue) playing = false
        }
    }
    Column(modifier.background(YukColors.Overlay)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.prompter_title).uppercase(), style = YukType.LabelSmall, color = YukColors.TextSecondary,
                modifier = Modifier.weight(1f).padding(start = Dimens.S1),
            )
            DockIcon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(R.string.music_play), size = 42.dp) { playing = !playing }
            DockIcon(Icons.Outlined.Replay, stringResource(R.string.timer_reset), size = 42.dp) {
                playing = false
                scope.launch { scroll.scrollTo(0) }
            }
            DockIcon(Icons.Outlined.Remove, stringResource(R.string.prompter_slower), size = 42.dp) { onUpdate { it.copy(speed = (it.speed - 10f).coerceAtLeast(10f)) } }
            DockIcon(Icons.Outlined.Add, stringResource(R.string.prompter_faster), size = 42.dp) { onUpdate { it.copy(speed = (it.speed + 10f).coerceAtMost(200f)) } }
            DockIcon(Icons.Outlined.Edit, stringResource(R.string.prompter_edit), size = 42.dp, onClick = onEdit)
            DockIcon(Icons.Outlined.Close, stringResource(R.string.action_close), size = 42.dp) { onUpdate { it.copy(visible = false) } }
        }
        Box(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(horizontal = Dimens.S2)) {
            Column {
                Spacer(Modifier.height(24.dp))
                Text(
                    state.script.ifBlank { stringResource(R.string.prompter_empty) },
                    style = YukType.Title.copy(fontSize = state.fontSp.sp, lineHeight = (state.fontSp * 1.35f).sp),
                    color = if (state.script.isBlank()) YukColors.TextSecondary else YukColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(200.dp))
            }
        }
    }
}

