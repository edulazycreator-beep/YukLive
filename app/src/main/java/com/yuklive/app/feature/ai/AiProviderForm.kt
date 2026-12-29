package com.yuklive.app.feature.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.yuklive.app.ai.AiProvider
import com.yuklive.app.core.common.asString
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.ListRow
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillToggle
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType

/** Pilih penyedia AI, isi API key dan model. Dipakai di Pengaturan dan saat Asisten AI belum disiapkan. */
@Composable
fun AiProviderForm(vm: AiViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val test by vm.test.collectAsStateWithLifecycle()
    if (!settings.loaded) return
    if (!settings.allowed) {
        AiOffer()
        return
    }
    val provider = settings.active
    val profile = settings.target().profile
    val custom = provider == AiProvider.Custom

    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        ScrollPills(AiProvider.shown.map { it.label }, AiProvider.shown.indexOf(provider), { vm.setProvider(AiProvider.shown[it]) })
        if (provider == AiProvider.OPhoneLive) {
            AiQuotaCard(vm.builtIn)
            Note(stringResource(R.string.builtin_privacy))
            return@Column
        }
        // Isian disimpan sendiri di layar supaya kursor tidak melompat, lalu disimpan setelah berhenti mengetik.
        if (custom) SavedField(provider, profile.baseUrl, R.string.ai_base_url, "https://…/v1") { v -> vm.edit { it.copy(baseUrl = v) } }
        SavedField(provider, profile.key, R.string.ai_key, if (custom) stringResource(R.string.ai_key_optional) else null, password = true) { v ->
            vm.edit { it.copy(key = v) }
        }
        SavedField(provider, profile.model, R.string.ai_model, provider.defaultModel.ifEmpty { stringResource(R.string.ai_model_pick) }) { v ->
            vm.edit { it.copy(model = v) }
        }
        val canCall = settings.target().missing == null
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            PillButton(stringResource(R.string.ai_models_load), onClick = vm::loadModels, variant = PillVariant.Secondary, height = 40.dp,
                enabled = canCall && models !is AiWork.Running, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.ai_test), onClick = vm::runTest, variant = PillVariant.Secondary, height = 40.dp,
                enabled = settings.ready && test !is AiWork.Running, modifier = Modifier.weight(1f))
        }
        when (val t = test) {
            is AiWork.Running -> Note(stringResource(R.string.ai_working))
            is AiWork.Done -> Text(stringResource(R.string.ai_test_ok, t.value), style = YukType.BodySmall, color = YukColors.Success)
            is AiWork.Failed -> Text(t.reason.asString(), style = YukType.BodySmall, color = YukColors.Live)
            AiWork.Idle -> Unit
        }
        when (val m = models) {
            is AiWork.Running -> Note(stringResource(R.string.ai_working))
            is AiWork.Failed -> Text(m.reason.asString(), style = YukType.BodySmall, color = YukColors.Live)
            is AiWork.Done -> RowGroup {
                m.value.take(40).forEachIndexed { i, name ->
                    if (i > 0) HairlineDivider()
                    val pick = { vm.edit { it.copy(model = name) } }
                    ListRow(title = name, onClick = pick, trailing = { PillToggle(name == settings.target().model, { pick() }) })
                }
            }
            AiWork.Idle -> Unit
        }
        Note(stringResource(R.string.ai_privacy))
    }
}

@Composable
private fun SavedField(provider: AiProvider, saved: String, label: Int, placeholder: String?, password: Boolean = false, onSave: (String) -> Unit) {
    var text by remember(provider, label) { mutableStateOf(saved) }
    var typed by remember(provider, label) { mutableStateOf(false) }
    // Berubah dari luar (mis. memilih model di daftar) saat tidak sedang diketik.
    LaunchedEffect(saved) { if (!typed) text = saved }
    YukTextField(text, {
        text = it.trim()
        typed = true
    }, Modifier.fillMaxWidth(), label = stringResource(label), placeholder = placeholder, password = password)
    LaunchedEffect(text) {
        if (!typed) return@LaunchedEffect
        kotlinx.coroutines.delay(350)
        if (text != saved) onSave(text)
        typed = false
    }
}

@Composable
internal fun Note(text: String) = Text(text, style = YukType.BodySmall, color = YukColors.TextSecondary)

@Composable
internal fun Gap() = Spacer(Modifier.height(Dimens.S1))
