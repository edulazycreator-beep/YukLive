package com.yuklive.app.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yuklive.app.core.security.CryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "stream_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val crypto: CryptoManager,
) {
    private object Keys {
        val Resolution = stringPreferencesKey("resolution")
        val Orientation = stringPreferencesKey("orientation")
        val Fps = intPreferencesKey("fps")
        val VideoBitrate = intPreferencesKey("video_bitrate")
        val Adaptive = booleanPreferencesKey("adaptive")
        val AudioBitrate = intPreferencesKey("audio_bitrate")
        val SampleRate = intPreferencesKey("sample_rate")
        val Stereo = booleanPreferencesKey("stereo")
        val Keyframe = intPreferencesKey("keyframe")
        val Codec = stringPreferencesKey("codec")
        val Record = booleanPreferencesKey("record")
        val Transition = stringPreferencesKey("transition")
        val TransitionMs = intPreferencesKey("transition_ms")
        val HiddenWarnings = stringSetPreferencesKey("hidden_warnings")
        val Hotkeys = booleanPreferencesKey("hotkeys")
        /** Versi lama, belum terenkripsi. */
        val YoutubeKeyPlain = stringPreferencesKey("youtube_key")
        val YoutubeKey = stringPreferencesKey("youtube_key_v2")
        val Countdown = booleanPreferencesKey("countdown")
        val SafeArea = booleanPreferencesKey("safe_area")
        val WatermarkAt = stringPreferencesKey("watermark_corner")
        val Stinger = stringPreferencesKey("stinger")
        val StingerPoint = intPreferencesKey("stinger_point")
        val DualOutput = booleanPreferencesKey("dual_output")
        val VerticalDest = stringPreferencesKey("vertical_dest")
        val MinBitrate = intPreferencesKey("min_bitrate")
        val Replay = intPreferencesKey("replay_seconds")
        val CleanRecord = booleanPreferencesKey("clean_record")
        val CleanBitrate = intPreferencesKey("clean_bitrate")
        val FallbackScene = stringPreferencesKey("fallback_scene")
        val ReplaySpeed = intPreferencesKey("replay_speed")
        val ReplayPlay = intPreferencesKey("replay_play_seconds")
        val RecordBitrate = intPreferencesKey("record_bitrate")
        val QualityV2 = booleanPreferencesKey("quality_v2")
        val AutoScene = booleanPreferencesKey("auto_scene")
        val AutoTalk = stringPreferencesKey("auto_talk_scene")
        val AutoQuiet = stringPreferencesKey("auto_quiet_scene")
        val AutoQuietSec = intPreferencesKey("auto_quiet_seconds")
    }

    val settings: Flow<StreamSettings> = context.settingsStore.data.map { it.toSettings() }

    suspend fun current(): StreamSettings = settings.first()

    suspend fun update(transform: (StreamSettings) -> StreamSettings) {
        context.settingsStore.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs[Keys.Resolution] = next.resolution.name
            prefs[Keys.Orientation] = next.orientation.name
            prefs[Keys.Fps] = next.fps
            prefs[Keys.VideoBitrate] = next.videoBitrateKbps
            prefs[Keys.RecordBitrate] = next.recordBitrateKbps
            prefs[Keys.QualityV2] = true
            prefs[Keys.Adaptive] = next.adaptiveBitrate
            prefs[Keys.AudioBitrate] = next.audioBitrateKbps
            prefs[Keys.SampleRate] = next.sampleRate
            prefs[Keys.Stereo] = next.stereo
            prefs[Keys.Keyframe] = next.keyframeSec
            prefs[Keys.Codec] = next.codec.name
            prefs[Keys.Record] = next.recordLocally
            prefs[Keys.Transition] = next.transition.name
            prefs[Keys.TransitionMs] = next.transitionMs
            prefs[Keys.HiddenWarnings] = next.hiddenWarnings.mapTo(HashSet()) { it.name }
            prefs[Keys.Hotkeys] = next.hotkeys
            if (next.youtubeApiKey != youtubeKey(prefs)) {
                prefs[Keys.YoutubeKey] = crypto.encrypt(next.youtubeApiKey)
                prefs.remove(Keys.YoutubeKeyPlain)
            } else prefs[Keys.YoutubeKeyPlain]?.let { plain ->
                prefs[Keys.YoutubeKey] = crypto.encrypt(plain)
                prefs.remove(Keys.YoutubeKeyPlain)
            }
            prefs[Keys.Countdown] = next.countdown
            prefs[Keys.SafeArea] = next.safeArea
            prefs[Keys.WatermarkAt] = next.watermark.name
            prefs[Keys.Stinger] = next.stingerUri
            prefs[Keys.StingerPoint] = next.stingerPointMs
            prefs[Keys.DualOutput] = next.dualOutput
            prefs[Keys.VerticalDest] = next.verticalDestinationId
            prefs[Keys.MinBitrate] = next.minBitrateKbps
            prefs[Keys.Replay] = next.replaySeconds
            prefs[Keys.CleanRecord] = next.cleanRecord
            prefs[Keys.CleanBitrate] = next.cleanBitrateKbps
            prefs[Keys.FallbackScene] = next.fallbackSceneId
            prefs[Keys.ReplaySpeed] = next.replaySpeed
            prefs[Keys.ReplayPlay] = next.replayPlaySeconds
            prefs[Keys.AutoScene] = next.autoScene
            prefs[Keys.AutoTalk] = next.autoTalkScene
            prefs[Keys.AutoQuiet] = next.autoQuietScene
            prefs[Keys.AutoQuietSec] = next.autoQuietSec
        }
    }

    /** Hasil dekripsi terakhir: setelan dibaca ulang tiap kali ada yang berubah, kuncinya hampir tidak pernah. */
    @Volatile private var opened: Pair<String, String>? = null

    private fun youtubeKey(prefs: Preferences): String {
        val stored = prefs[Keys.YoutubeKey] ?: return prefs[Keys.YoutubeKeyPlain].orEmpty()
        opened?.let { (locked, plain) -> if (locked == stored) return plain }
        return crypto.decrypt(stored).also { opened = stored to it }
    }

    private fun Preferences.toSettings(): StreamSettings {
        val d = StreamSettings()
        val resolution = enumOr(this[Keys.Resolution], d.resolution)
        val fps = this[Keys.Fps] ?: d.fps
        // Sekali saja: bitrate bawaan lama terlalu rendah. Yang diatur sendiri oleh pengguna tidak diubah.
        val stored = this[Keys.VideoBitrate]
        val outdated = this[Keys.QualityV2] != true && stored == StreamSettings.oldDefaultBitrate(resolution, fps)
        return StreamSettings(
            resolution = resolution,
            orientation = enumOr(this[Keys.Orientation], d.orientation),
            fps = fps,
            videoBitrateKbps = if (stored == null || outdated) StreamSettings.recommendedBitrate(resolution, fps) else stored,
            recordBitrateKbps = this[Keys.RecordBitrate] ?: StreamSettings.recommendedRecordBitrate(resolution, fps),
            adaptiveBitrate = this[Keys.Adaptive] ?: d.adaptiveBitrate,
            audioBitrateKbps = this[Keys.AudioBitrate] ?: d.audioBitrateKbps,
            sampleRate = this[Keys.SampleRate] ?: d.sampleRate,
            stereo = this[Keys.Stereo] ?: d.stereo,
            keyframeSec = this[Keys.Keyframe] ?: d.keyframeSec,
            codec = enumOr(this[Keys.Codec], d.codec),
            recordLocally = this[Keys.Record] ?: d.recordLocally,
            transition = enumOr(this[Keys.Transition], d.transition),
            transitionMs = (this[Keys.TransitionMs] ?: d.transitionMs).coerceIn(StreamSettings.TransitionRange),
            hiddenWarnings = this[Keys.HiddenWarnings].orEmpty().mapNotNullTo(HashSet()) { n -> Warn.entries.firstOrNull { it.name == n } },
            hotkeys = this[Keys.Hotkeys] ?: d.hotkeys,
            youtubeApiKey = youtubeKey(this),
            countdown = this[Keys.Countdown] ?: d.countdown,
            safeArea = this[Keys.SafeArea] ?: d.safeArea,
            watermark = enumOr(this[Keys.WatermarkAt], d.watermark),
            stingerUri = this[Keys.Stinger] ?: d.stingerUri,
            stingerPointMs = this[Keys.StingerPoint] ?: d.stingerPointMs,
            dualOutput = this[Keys.DualOutput] ?: d.dualOutput,
            verticalDestinationId = this[Keys.VerticalDest] ?: d.verticalDestinationId,
            minBitrateKbps = this[Keys.MinBitrate] ?: d.minBitrateKbps,
            replaySeconds = this[Keys.Replay] ?: d.replaySeconds,
            cleanRecord = this[Keys.CleanRecord] ?: d.cleanRecord,
            cleanBitrateKbps = this[Keys.CleanBitrate] ?: d.cleanBitrateKbps,
            fallbackSceneId = this[Keys.FallbackScene] ?: d.fallbackSceneId,
            replaySpeed = this[Keys.ReplaySpeed] ?: d.replaySpeed,
            replayPlaySeconds = this[Keys.ReplayPlay] ?: d.replayPlaySeconds,
            autoScene = this[Keys.AutoScene] ?: d.autoScene,
            autoTalkScene = this[Keys.AutoTalk] ?: d.autoTalkScene,
            autoQuietScene = this[Keys.AutoQuiet] ?: d.autoQuietScene,
            autoQuietSec = this[Keys.AutoQuietSec] ?: d.autoQuietSec,
        )
    }
}

inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
