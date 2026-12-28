package com.yuklive.app.feature.studio

import com.yuklive.app.ui.components.rememberFitGroup
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuklive.app.R
import com.yuklive.app.overlay.OverlayLayer
import com.yuklive.app.ui.components.PillButton
import com.yuklive.app.ui.components.PillVariant
import com.yuklive.app.ui.components.ScrollPills
import com.yuklive.app.ui.components.StatusBanner
import com.yuklive.app.ui.components.YukLabel
import com.yuklive.app.ui.theme.Dimens
import com.yuklive.app.ui.theme.SharpShape
import com.yuklive.app.ui.theme.YukColors
import com.yuklive.app.ui.theme.YukType
import com.yuklive.app.video.deck.Deck
import com.yuklive.app.video.deck.DeckImport
import com.yuklive.app.video.deck.DeckPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val AUTO_SECONDS = listOf(0, 5, 10, 15, 20, 30, 60)

/** Kontrol lengkap satu presentasi: tombol maju / mundur, semua slide sebagai gambar kecil, dan pindah otomatis. */
@Composable
internal fun DeckControls(layer: OverlayLayer, vm: StudioViewModel) {
    val decks by vm.deckList.collectAsStateWithLifecycle()
    val places by vm.deckPlaces.collectAsStateWithLifecycle()
    val deck = decks[layer.mediaUri]
    if (deck == null) {
        StatusBanner(stringResource(R.string.deck_missing), YukColors.Warning)
        return
    }
    val place = places[deck.id] ?: DeckPlace()
    val fit = rememberFitGroup()
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.S1)) {
            PillButton(stringResource(R.string.deck_back), onClick = { vm.stepSlide(deck.id, -1) }, modifier = Modifier.weight(1f), fit = fit,
                variant = PillVariant.Secondary, enabled = place.page > 0, icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft)
            Text("${place.page + 1} / ${deck.pages}", style = YukType.Title, color = YukColors.TextPrimary)
            PillButton(stringResource(R.string.deck_forward), onClick = { vm.stepSlide(deck.id, 1) }, modifier = Modifier.weight(1f), fit = fit,
                enabled = place.page < deck.pages - 1, icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight)
        }
        Slides(deck, place, vm)
        YukLabel(stringResource(R.string.deck_auto))
        ScrollPills(
            AUTO_SECONDS.map { if (it == 0) stringResource(R.string.deck_auto_off) else stringResource(R.string.deck_seconds, it) },
            AUTO_SECONDS.indexOf(place.autoSeconds), { vm.setDeckAuto(deck.id, AUTO_SECONDS[it]) },
        )
        Text(stringResource(R.string.deck_hint), style = YukType.BodySmall, color = YukColors.TextSecondary)
    }
}

/** Deretan gambar kecil; slide yang tampil dibingkai dan selalu terlihat. */
@Composable
private fun Slides(deck: Deck, place: DeckPlace, vm: StudioViewModel) {
    val list = rememberLazyListState()
    LaunchedEffect(deck.id, place.page) { list.animateScrollToItem((place.page - 1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth(), state = list, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(deck.pages, key = { it }) { page ->
            val on = page == place.page
            Column(
                Modifier.width(124.dp).clickable(role = Role.Button) { vm.goToSlide(deck.id, page) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(deck.width / deck.height.toFloat())
                        .border(if (on) 3.dp else 1.dp, if (on) YukColors.Accent else YukColors.Border).background(YukColors.Border),
                ) {
                    thumb(vm, deck.id, page)?.let { Image(it, null, Modifier.fillMaxSize().padding(if (on) 3.dp else 1.dp), contentScale = ContentScale.Fit) }
                }
                Spacer(Modifier.height(2.dp))
                Text("${page + 1}", style = YukType.LabelSmall, color = if (on) YukColors.TextPrimary else YukColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun thumb(vm: StudioViewModel, id: String, page: Int): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, id, page) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(vm.deckThumb(id, page).path)?.asImageBitmap() }.getOrNull() }
    }
    return image
}

/** Muncul selama slide disiapkan; bisa dibatalkan. */
@Composable
internal fun DeckImportDialog(state: DeckImport, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        shape = SharpShape, containerColor = YukColors.Surface, tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.deck_preparing), style = YukType.Title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.S1)) {
                Text(state.name, style = YukType.Body, color = YukColors.TextSecondary)
                if (state.total > 0) {
                    LinearProgressIndicator({ state.done / state.total.toFloat() }, Modifier.fillMaxWidth(), color = YukColors.Accent, trackColor = YukColors.Border)
                    Text(stringResource(R.string.deck_progress, state.done, state.total), style = YukType.BodySmall, color = YukColors.TextSecondary)
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = YukColors.Accent, trackColor = YukColors.Border)
                    Text(stringResource(R.string.deck_opening), style = YukType.BodySmall, color = YukColors.TextSecondary)
                }
            }
        },
        confirmButton = { PillButton(stringResource(R.string.action_cancel), onClick = onCancel, variant = PillVariant.Secondary, height = 40.dp) },
    )
}
