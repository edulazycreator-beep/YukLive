package com.yuklive.app.feature.studio

import com.yuklive.app.feature.license.proLabel
import com.yuklive.app.feature.license.LocalLicense
import com.yuklive.app.core.license.ProFeature
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.core.settings.StreamSettings
import com.yuklive.app.audio.MixerState
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.Scene
import com.yuklive.app.overlay.canSeePeople
import com.yuklive.app.stream.gl.Cutout
import com.yuklive.app.subtitle.RecognizerStatus
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.SectionHeader
import com.yuklive.app.ui.components.ToggleRow
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import kotlinx.coroutines.delay

/** Tab Kontrol, bagian Otomatis & AI: asisten AI, pindah scene otomatis, dan perintah suara. */
@Composable
fun AutomationSection(vm: StudioViewModel, s: StreamSettings, scenes: List<Scene>, onOpenAi: () -> Unit) {
    val voice by vm.voice.collectAsStateWithLifecycle()
    val recognizer by vm.recognizer.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().background(YukColors.Surface)) {
        ListRow(
            title = stringResource(R.string.ai_title), subtitle = stringResource(R.string.ai_open_hint),
            icon = Icons.Outlined.AutoAwesome, showChevron = true, onClick = onOpenAi,
        )
        HairlineDivider()
        ToggleRow(
            stringResource(R.string.auto_scene_title), s.autoScene && scenes.size > 1,
            { on -> setAutoScene(vm, scenes, on) },
            subtitle = stringResource(if (scenes.size > 1) R.string.auto_scene_hint else R.string.auto_scene_need_two),
            enabled = scenes.size > 1,
        )
        if (s.autoScene && scenes.size > 1) {
            val names = scenes.map { it.name }
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                Label(stringResource(R.string.auto_scene_talk))
                ScrollPills(names, scenes.indexOfFirst { it.id == s.autoTalkScene }, { i -> vm.updateSettings { it.copy(autoTalkScene = scenes[i].id) } })
                Label(stringResource(R.string.auto_scene_quiet))
                ScrollPills(names, scenes.indexOfFirst { it.id == s.autoQuietScene }, { i -> vm.updateSettings { it.copy(autoQuietScene = scenes[i].id) } })
                Label(stringResource(R.string.auto_scene_after))
                ScrollPills(
                    StreamSettings.AutoQuietOptions.map { stringResource(R.string.auto_seconds, it) },
                    StreamSettings.AutoQuietOptions.indexOf(s.autoQuietSec), { i -> vm.updateSettings { it.copy(autoQuietSec = StreamSettings.AutoQuietOptions[i]) } },
                )
                if (s.autoTalkScene == s.autoQuietScene) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.auto_scene_same), style = YukType.BodySmall, color = YukColors.Warning)
                }
            }
        }
        HairlineDivider()
        ToggleRow(stringResource(R.string.voice_title), voice.first, vm::setVoiceCommands, subtitle = stringResource(R.string.voice_hint))
        if (voice.first) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                var wake by remember(voice.second) { mutableStateOf(voice.second) }
                YukTextField(wake, { wake = it.take(20) }, label = stringResource(R.string.voice_wake))
                LaunchedEffect(wake) {
                    delay(800)
                    if (wake.isNotBlank() && wake.trim() != voice.second) vm.setVoiceWake(wake)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.voice_examples, voice.second, scenes.lastOrNull()?.name.orEmpty()),
                    style = YukType.BodySmall, color = YukColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                val listening = recognizer.status == RecognizerStatus.Listening
                Text(
                    when {
                        recognizer.partial.isNotBlank() -> "“${recognizer.partial.takeLast(80)}”"
                        recognizer.status == RecognizerStatus.Error -> stringResource(R.string.voice_error)
                        listening -> stringResource(R.string.voice_listening)
                        else -> stringResource(R.string.voice_starting)
                    },
                    style = YukType.BodySmall,
                    color = if (recognizer.status == RecognizerStatus.Error) YukColors.Warning else YukColors.TextPrimary,
                )
            }
        }
    }
}

private fun setAutoScene(vm: StudioViewModel, scenes: List<Scene>, on: Boolean) = vm.updateSettings {
    // Isi pilihan pertama supaya langsung jalan; bisa diganti di tab Kontrol.
    val ids = scenes.map { scene -> scene.id }
    val talk = it.autoTalkScene.takeIf { id -> id in ids } ?: ids.first()
    val quiet = it.autoQuietScene.takeIf { id -> id in ids && id != talk } ?: ids.first { id -> id != talk }
    it.copy(autoScene = on, autoTalkScene = talk, autoQuietScene = quiet)
}

/** Isi tab Mode di sheet AI: semua fitur AI yang jalan di HP, tinggal nyala/mati. */
@Composable
fun AiModeSection(
    vm: StudioViewModel, editor: SceneEditorViewModel, s: StreamSettings, scenes: List<Scene>, scene: Scene, mixer: MixerState,
) {
    val voice by vm.voice.collectAsStateWithLifecycle()
    val license = LocalLicense.current
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        // Input yang bisa berisi orang di scene yang sedang diedit; yang sama cukup sekali.
        val people = scene.layers.filter { it.type == LayerType.Video && it.visible && it.videoSource.canSeePeople }
        people.forEach { l ->
            RowGroup {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(l.name, style = YukType.Body, color = YukColors.TextPrimary)
                    Label(proLabel(stringResource(R.string.cutout_title)))
                    ScrollPills(
                        listOf(stringResource(R.string.cutout_off), stringResource(R.string.cutout_remove), stringResource(R.string.cutout_blur)),
                        l.cutout.ordinal,
                        { i ->
                            val use = { editor.update(l.id) { it.copy(cutout = Cutout.entries[i]) } }
                            if (i == 0) use() else license.need(ProFeature.AiCamera, use)
                        },
                    )
                }
                HairlineDivider()
                ToggleRow(proLabel(stringResource(R.string.follow_title)), l.followFace, { on ->
                    if (on) license.need(ProFeature.AiCamera) { editor.setFollowFace(l.id, true, verticalFeed = false) }
                    else editor.setFollowFace(l.id, false, verticalFeed = false)
                })
            }
        }
        if (people.isEmpty()) Text(stringResource(R.string.ai_mode_no_camera), style = YukType.BodySmall, color = YukColors.TextSecondary)
        RowGroup {
            if (vm.noiseAiAvailable) {
                ToggleRow(stringResource(R.string.ai_mode_noise), mixer.noiseAi, { on -> vm.setNoiseMode(native = false, ai = on) },
                    subtitle = stringResource(R.string.audio_noise_ai_hint))
                HairlineDivider()
            }
            ToggleRow(
                stringResource(R.string.auto_scene_title), s.autoScene && scenes.size > 1, { on -> setAutoScene(vm, scenes, on) },
                subtitle = stringResource(if (scenes.size > 1) R.string.auto_scene_hint else R.string.auto_scene_need_two), enabled = scenes.size > 1,
            )
            HairlineDivider()
            ToggleRow(stringResource(R.string.voice_title), voice.first, vm::setVoiceCommands, subtitle = stringResource(R.string.voice_hint))
        }
        Text(stringResource(R.string.ai_mode_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

@Composable
private fun Label(text: String) {
    Spacer(Modifier.height(Dimens.S1))
    Text(text, style = YukType.LabelSmall, color = YukColors.TextSecondary)
    Spacer(Modifier.height(6.dp))
}
