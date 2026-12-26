package com.yuklive.app.audio

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Menyimpan setelan mixer. Mute, monitor headset, dan pilihan mic sengaja tidak disimpan: mic yang
 * masih bisu dari sesi kemarin mudah terlewat, dan perangkatnya bisa sudah berganti.
 */
internal object MixerPrefs {
    private const val KEY = "state"

    fun save(prefs: SharedPreferences, s: MixerState) {
        val channels = JSONObject()
        s.channels.forEach { (ch, c) ->
            channels.put(
                ch.name,
                JSONObject().put("gain", c.gain.toDouble()).put("pan", c.pan.toDouble()).put("delay", c.delayMs)
                    .put("low", c.eqLow.toDouble()).put("mid", c.eqMid.toDouble()).put("high", c.eqHigh.toDouble()),
            )
        }
        val o = JSONObject().put("channels", channels)
            .put("usb", s.usbAudioEnabled).put("ns", s.noiseSuppression).put("nsAi", s.noiseAi).put("limiter", s.limiter)
            .put("ducking", s.ducking).put("comp", s.compressor).put("compDb", s.compThresholdDb.toDouble())
            .put("compRatio", s.compRatio.toDouble()).put("reverb", s.micReverb.toDouble())
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    fun load(prefs: SharedPreferences): MixerState {
        val d = MixerState()
        return runCatching {
            val o = JSONObject(prefs.getString(KEY, null) ?: return d)
            val channels = o.optJSONObject("channels")
            d.copy(
                channels = d.channels.mapValues { (ch, c) ->
                    val j = channels?.optJSONObject(ch.name) ?: return@mapValues c
                    c.copy(
                        gain = j.optDouble("gain", 1.0).toFloat().coerceIn(0f, 2f),
                        pan = j.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                        delayMs = j.optInt("delay", 0).coerceIn(0, 900),
                        eqLow = j.optDouble("low", 0.0).toFloat().coerceIn(-12f, 12f),
                        eqMid = j.optDouble("mid", 0.0).toFloat().coerceIn(-12f, 12f),
                        eqHigh = j.optDouble("high", 0.0).toFloat().coerceIn(-12f, 12f),
                    )
                },
                usbAudioEnabled = o.optBoolean("usb", d.usbAudioEnabled),
                noiseSuppression = o.optBoolean("ns", d.noiseSuppression),
                noiseAi = o.optBoolean("nsAi", d.noiseAi),
                limiter = o.optBoolean("limiter", d.limiter),
                ducking = o.optBoolean("ducking", d.ducking),
                compressor = o.optBoolean("comp", d.compressor),
                compThresholdDb = o.optDouble("compDb", d.compThresholdDb.toDouble()).toFloat().coerceIn(-40f, 0f),
                compRatio = o.optDouble("compRatio", d.compRatio.toDouble()).toFloat().coerceIn(1f, 10f),
                micReverb = o.optDouble("reverb", 0.0).toFloat().coerceIn(0f, 1f),
            )
        }.getOrDefault(d)
    }
}
