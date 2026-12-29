package com.yuklive.app.ai

import com.yuklive.app.core.license.ProFeature
import com.yuklive.app.core.license.LicenseManager
import android.content.Context
import com.yuklive.app.core.security.CryptoManager
import com.yuklive.app.core.settings.enumOr
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class AiSettings(
    val loaded: Boolean = false,
    val active: AiProvider = AiProvider.DeepSeek,
    val profiles: Map<AiProvider, AiProfile> = emptyMap(),
    /** Paket Gratis tidak mendapat AI. Pilihan dan API key yang tersimpan tidak dihapus, jadi kembali setelah lisensi aktif. */
    val allowed: Boolean = false,
) {
    fun target(p: AiProvider = active) = AiTarget(p, profiles[p] ?: AiProfile())
    val ready: Boolean get() = allowed && target().let { it.missing == null && it.model.isNotEmpty() }
}

/**
 * Penyedia AI pilihan pengguna. Setiap penyedia menyimpan API key-nya sendiri, terenkripsi dengan kunci
 * di Android Keystore. Tidak pernah ikut ke file cadangan.
 */
@Singleton
class AiSettingsRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val crypto: CryptoManager,
    private val license: LicenseManager,
) {
    private val prefs = context.getSharedPreferences("ai", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _settings = MutableStateFlow(AiSettings())
    val settings: StateFlow<AiSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            val s = runCatching { decode(crypto.decrypt(prefs.getString(KEY, "").orEmpty())) }.getOrDefault(AiSettings())
            _settings.value = s.copy(loaded = true)
            // AI bawaan memakai kode lisensi yang sedang aktif.
            license.state.collect {
                val code = AiProfile(key = license.code().orEmpty())
                _settings.update { now -> now.copy(profiles = now.profiles + (AiProvider.OPhoneLive to code), allowed = license.allows(ProFeature.Assistant)) }
            }
        }
    }

    fun setActive(p: AiProvider) = change { it.copy(active = p) }

    fun edit(p: AiProvider, f: (AiProfile) -> AiProfile) =
        change { it.copy(profiles = it.profiles + (p to f(it.profiles[p] ?: AiProfile()))) }

    private fun change(f: (AiSettings) -> AiSettings) {
        if (!_settings.value.loaded) return
        _settings.update(f)
        // Selalu menulis keadaan terbaru, jadi urutan penulisnya tidak penting.
        scope.launch { synchronized(prefs) { runCatching { prefs.edit().putString(KEY, crypto.encrypt(encode(_settings.value))).apply() } } }
    }

    private fun encode(s: AiSettings): String {
        val list = JSONObject()
        s.profiles.forEach { (p, v) -> if (p != AiProvider.OPhoneLive) list.put(p.name, JSONObject().put("key", v.key).put("model", v.model).put("url", v.baseUrl)) }
        return JSONObject().put("active", s.active.name).put("list", list).toString()
    }

    private fun decode(json: String): AiSettings {
        if (json.isBlank()) return AiSettings(active = AiProvider.shown.first())
        val o = JSONObject(json)
        val list = o.optJSONObject("list")
        return AiSettings(
            active = enumOr(o.optString("active"), AiProvider.DeepSeek).takeIf { it in AiProvider.shown } ?: AiProvider.DeepSeek,
            profiles = AiProvider.entries.mapNotNull { p ->
                list?.optJSONObject(p.name)?.let { p to AiProfile(it.optString("key"), it.optString("model"), it.optString("url")) }
            }.toMap(),
        )
    }

    private companion object {
        const val KEY = "profiles"
    }
}
