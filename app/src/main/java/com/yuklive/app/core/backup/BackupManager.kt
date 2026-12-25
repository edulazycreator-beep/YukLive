package com.yuklive.app.core.backup

import android.content.Context
import android.net.Uri
import com.yuklive.app.core.destination.DestinationRepository
import com.yuklive.app.core.settings.SettingsRepository
import com.yuklive.app.overlay.OverlayRepository
import com.yuklive.app.subtitle.SubtitleRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ekspor/impor scene, overlay (dengan gambar), pengaturan stream, subtitle, dan daftar tujuan
 * ke satu file JSON. Stream key tidak ikut demi keamanan; file musik/video perlu dipilih ulang.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val overlay: OverlayRepository,
    private val settings: SettingsRepository,
    private val subtitle: SubtitleRepository,
    private val destinations: DestinationRepository,
) {
    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject()
                .put("app", "OPhoneLive")
                .put("version", 1)
                .put("overlay", overlay.exportJson())
                .put("settings", settings.exportJson())
                .put("subtitle", subtitle.exportJson())
                .put("destinations", destinations.exportJson())
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(root.toString().toByteArray()) }
        }.isSuccess
    }

    suspend fun import(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val root = JSONObject(text)
            // Cadangan lama dibuat saat aplikasi masih bernama YukLive.
            require(root.optString("app") in setOf("OPhoneLive", "YukLive"))
            root.optJSONObject("settings")?.let { settings.importJson(it) }
            root.optString("subtitle").takeIf { it.isNotBlank() }?.let { subtitle.importJson(it) }
            root.optJSONArray("destinations")?.let { destinations.importJson(it) }
            root.optJSONObject("overlay")?.let { o -> withContext(Dispatchers.Main) { overlay.importJson(o) } }
        }.isSuccess
    }
}
