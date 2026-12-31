package com.yuklive.app.stream

import android.view.KeyEvent
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.core.settings.SourceKind
import com.yuklive.app.overlay.LayerType
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.video.deck.DeckStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Ganti scene tanpa menyentuh layar: tombol volume HP, remote Bluetooth
 * (presenter / shutter / media). Aktif hanya saat layar Studio terbuka dan
 * opsi "Hotkey scene" dinyalakan di Pengaturan.
 */
@Singleton
class HotkeyController @Inject constructor(
    settings: SettingsRepository,
    private val engine: StreamEngine,
    private val overlayRepo: OverlayRepository,
    private val decks: DeckStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val enabled = settings.settings.map { it.hotkeys }.stateIn(scope, SharingStarted.Eagerly, false)

    @Volatile var studioVisible = false

    /** Presentasi yang sedang tayang, yang paling depan. */
    private fun deckOnAir(): String? = engine.programScene.value.layers
        .lastOrNull { it.type == LayerType.Video && it.visible && it.videoSource == SourceKind.Deck && it.mediaUri != null }?.mediaUri

    /** @return true kalau tombol dipakai (jangan diteruskan ke sistem). */
    fun onKey(event: KeyEvent): Boolean {
        // Remote presentasi memindahkan slide selama ada presentasi yang tayang, tanpa perlu pengaturan apa pun.
        if (studioVisible) {
            val by = when (event.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT -> -1
                else -> 0
            }
            if (by != 0) deckOnAir()?.let { id ->
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) decks.step(id, by)
                return true
            }
        }
        if (!enabled.value || !studioVisible) return false
        val dir = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MEDIA_NEXT -> 1
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1
            else -> return false
        }
        // Telan juga ACTION_UP supaya volume tidak ikut berubah.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) cycle(dir)
        return true
    }

    private fun cycle(dir: Int) {
        val scenes = overlayRepo.document.value.scenes
        if (scenes.size < 2) return
        val current = scenes.indexOfFirst { it.id == engine.programScene.value.id }.coerceAtLeast(0)
        val next = scenes[(current + dir + scenes.size) % scenes.size]
        engine.transitionToScene(next.id)
    }
}
