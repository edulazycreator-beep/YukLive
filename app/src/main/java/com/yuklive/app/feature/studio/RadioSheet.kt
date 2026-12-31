package com.yuklive.app.feature.studio

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yuklive.app.R
import com.yuklive.app.audio.AudioMixer
import com.yuklive.app.audio.radio.RadioBrowser
import com.yuklive.app.audio.radio.RadioHub
import com.yuklive.app.audio.radio.RadioStation
import com.yuklive.app.audio.radio.RadioStatus
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.stream.StreamEngine
import com.yuklive.app.ui.components.HairlineDivider
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.RowGroup
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.components.YukTextField
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

fun radioStatusText(s: RadioStatus?): Int = when (s) {
    RadioStatus.Connecting -> R.string.radio_connecting
    RadioStatus.Playing -> R.string.radio_playing
    RadioStatus.Paused -> R.string.radio_paused
    RadioStatus.Error -> R.string.radio_error
    RadioStatus.Idle, null -> R.string.radio_idle
}

@HiltViewModel
class RadioViewModel @Inject constructor(
    private val browser: RadioBrowser,
    val hub: RadioHub,
    private val engine: StreamEngine,
    private val mixer: AudioMixer,
) : ViewModel() {
    data class Ui(
        val query: String = "", val country: String = "", val tag: String = "",
        val loading: Boolean = false, val failed: Boolean = false, val list: List<RadioStation> = emptyList(),
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()
    private var job: Job? = null

    /** Negara yang paling mungkin dicari di depan; negara HP ini paling awal. */
    val countries: List<String> = (listOf(Locale.getDefault().country) + COMMON).filter { it.length == 2 }.distinct()

    /** Suara dari speaker akan masuk ke mikrofon selama siaran. */
    val canListen: Boolean get() = engine.state.value.let { !it.isActive && !it.recording } || mixer.hasHeadset()

    fun set(change: (Ui) -> Ui) {
        val before = _ui.value
        _ui.update(change)
        val now = _ui.value
        if (before.query != now.query || before.country != now.country || before.tag != now.tag || (now.list.isEmpty() && !now.loading)) search(if (before.query != now.query) 450L else 0L)
    }

    private fun search(wait: Long) {
        job?.cancel()
        job = viewModelScope.launch {
            delay(wait)
            val u = _ui.value
            // Stasiun yang tidak ada di direktori: alamat siarannya ditempel langsung.
            val address = u.query.trim().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            if (address != null) {
                _ui.update { it.copy(loading = false, failed = false, list = listOf(RadioStation("", Uri.parse(address).host ?: address, address))) }
                return@launch
            }
            _ui.update { it.copy(loading = true, failed = false) }
            try {
                val found = browser.search(u.query, u.country, u.tag)
                _ui.update { it.copy(loading = false, list = found) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ui.update { it.copy(loading = false, failed = true, list = emptyList()) }
            }
        }
    }

    override fun onCleared() = hub.listen(null)

    private companion object {
        val COMMON = listOf("ID", "BN", "MY", "SG", "TH", "PH", "IN", "JP", "KR", "SA", "TR", "GB", "US", "AU", "DE", "FR", "NL", "BR")
    }
}

private val Genres = listOf(
    "" to R.string.radio_tag_popular, "news" to R.string.radio_tag_news, "pop" to R.string.radio_tag_pop, "dangdut" to R.string.radio_tag_dangdut,
    "islamic" to R.string.radio_tag_islamic, "lofi" to R.string.radio_tag_lofi, "jazz" to R.string.radio_tag_jazz, "rock" to R.string.radio_tag_rock,
    "classical" to R.string.radio_tag_classical, "dance" to R.string.radio_tag_dance, "chillout" to R.string.radio_tag_chill, "kpop" to R.string.radio_tag_kpop,
)

/** Cari dan pilih stasiun dari direktori radio dunia. */
@Composable
fun RadioPicker(current: String?, onPick: (RadioStation) -> Unit) {
    val vm: RadioViewModel = hiltViewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val favorites by vm.hub.favorites.collectAsStateWithLifecycle()
    val trying by vm.hub.trying.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        if (vm.ui.value.list.isEmpty()) vm.set { it }
        onDispose { vm.hub.listen(null) }
    }
    val pick: (RadioStation) -> Unit = {
        vm.hub.listen(null)
        vm.hub.chosen(it)
        onPick(it)
    }
    YukTextField(ui.query, { q -> vm.set { it.copy(query = q.take(500)) } }, placeholder = stringResource(R.string.radio_search))
    Spacer(Modifier.height(Dimens.S1))
    ScrollPills(Genres.map { stringResource(it.second) }, Genres.indexOfFirst { it.first == ui.tag }, { i -> vm.set { it.copy(tag = Genres[i].first) } })
    Spacer(Modifier.height(6.dp))
    val language = LocalConfiguration.current.locales[0]
    ScrollPills(
        listOf(stringResource(R.string.radio_all_countries)) + vm.countries.map { Locale.Builder().setRegion(it).build().getDisplayCountry(language) },
        vm.countries.indexOf(ui.country) + 1, { i -> vm.set { it.copy(country = if (i == 0) "" else vm.countries[i - 1]) } },
    )
    Spacer(Modifier.height(Dimens.S2))

    val plain = ui.query.isBlank() && ui.tag.isEmpty() && ui.country.isEmpty()
    if (plain && favorites.isNotEmpty()) {
        YukLabel(stringResource(R.string.radio_favorites))
        Spacer(Modifier.height(6.dp))
        Stations(favorites, current, favorites, trying, vm, pick)
        Spacer(Modifier.height(Dimens.S2))
        YukLabel(stringResource(R.string.radio_tag_popular))
        Spacer(Modifier.height(6.dp))
    }
    when {
        ui.loading && ui.list.isEmpty() -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = YukColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
        ui.failed -> {
            StatusBanner(stringResource(R.string.radio_failed), YukColors.Warning)
            Spacer(Modifier.height(Dimens.S1))
            PillButton(stringResource(R.string.action_retry), onClick = { vm.set { it } }, variant = PillVariant.Secondary, height = 40.dp)
        }
        ui.list.isEmpty() -> Text(stringResource(R.string.radio_none), style = YukType.Body, color = YukColors.TextSecondary)
        else -> Stations(ui.list, current, favorites, trying, vm, pick)
    }
    Spacer(Modifier.height(Dimens.S2))
    Text(stringResource(R.string.radio_note), style = YukType.BodySmall, color = YukColors.TextSecondary)
}

@Composable
private fun Stations(
    list: List<RadioStation>, current: String?, favorites: List<RadioStation>, trying: Pair<String, RadioStatus>?, vm: RadioViewModel, onPick: (RadioStation) -> Unit,
) = RowGroup {
    list.forEachIndexed { i, s ->
        if (i > 0) HairlineDivider()
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(s) }.padding(start = Dimens.S2, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(s.name, style = YukType.Body, color = if (s.url == current) YukColors.AccentSoft else YukColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val info = listOfNotNull(
                    s.country.ifBlank { null }, s.tags.joinToString(", ").ifBlank { null }, if (s.bitrate > 0) "${s.bitrate} kbps" else null,
                    if (trying?.first == s.url && trying.second != RadioStatus.Playing) stringResource(radioStatusText(trying.second)) else null,
                )
                Text(info.joinToString(" · "), style = YukType.BodySmall, color = YukColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val on = trying?.first == s.url
            if (vm.canListen) DockIcon(if (on) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, stringResource(if (on) R.string.radio_stop_trying else R.string.radio_try), size = 44.dp) {
                vm.hub.listen(if (on) null else s)
            }
            val star = favorites.any { it.url == s.url }
            DockIcon(if (star) Icons.Outlined.Star else Icons.Outlined.StarBorder, stringResource(if (star) R.string.radio_unstar else R.string.radio_star), size = 44.dp) { vm.hub.toggleFavorite(s) }
        }
    }
}

/** Properti input Radio Online: stasiun, lagu yang sedang diputar, dan tombol putar. */
@Composable
fun RadioProperties(layer: OverlayLayer, vm: StudioViewModel, onChange: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
    val states by vm.radio.states.collectAsStateWithLifecycle()
    val st = states[layer.mediaUri]
    StatusBanner(
        layer.text.ifBlank { layer.name } + " · " + stringResource(radioStatusText(st?.status)),
        when (st?.status) {
            RadioStatus.Playing -> YukColors.Success
            RadioStatus.Error -> YukColors.Warning
            else -> YukColors.TextSecondary
        },
    )
    if (!st?.title.isNullOrBlank()) Text(stringResource(R.string.radio_now, st!!.title), style = YukType.Body, color = YukColors.TextPrimary)
    if (layer.subText.isNotBlank()) Text(layer.subText, style = YukType.BodySmall, color = YukColors.TextSecondary)
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        val on = st?.status == RadioStatus.Playing || st?.status == RadioStatus.Connecting
        PillButton(
            stringResource(if (on) R.string.media_pause else R.string.media_play), onClick = { vm.toggleRadio(layer) }, enabled = st != null,
            icon = if (on) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, height = 40.dp, modifier = Modifier.weight(1f),
        )
        PillButton(stringResource(R.string.radio_change), onClick = onChange, variant = PillVariant.Secondary, height = 40.dp, modifier = Modifier.weight(1f))
    }
    Text(stringResource(R.string.radio_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
}
