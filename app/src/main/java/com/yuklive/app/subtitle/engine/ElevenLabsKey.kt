package com.yuklive.app.subtitle.engine

import com.yuklive.app.core.license.ProFeature
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.Flow
import com.yuklive.app.ai.BuiltInAi
import com.yuklive.app.ai.AI_SERVER
import com.yuklive.app.core.license.LicenseManager
import android.content.Context
import com.yuklive.app.core.security.CryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Ke mana suara dikirim: ElevenLabs langsung dengan API key pengguna, atau lewat server AI bawaan dengan kode lisensi. */
data class ElevenAccess(val server: String, val token: String, val builtIn: Boolean)

/** API key ElevenLabs milik pengguna: terenkripsi di HP ini, tidak pernah ikut cadangan atau project. */
@Singleton
class ElevenLabsKey @Inject constructor(@ApplicationContext context: Context, private val crypto: CryptoManager, private val license: LicenseManager) {
    private val prefs = context.getSharedPreferences("elevenlabs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _key = MutableStateFlow<String?>(null)

    /** null = belum dibaca, kosong = belum diisi. */
    val key: StateFlow<String?> = _key.asStateFlow()

    private val _builtIn = MutableStateFlow(BuiltInAi.offered && prefs.getBoolean(BUILT_IN, prefs.getString(KEY, "").isNullOrEmpty()))
    /** Memakai kuota AI bawaan, bukan API key sendiri. */
    val builtIn: StateFlow<Boolean> = _builtIn.asStateFlow()

    /** Subtitle AI hanya untuk PRO, dengan kuota OPhoneLive maupun API key sendiri. */
    val allowed: Boolean get() = license.allows(ProFeature.Assistant)

    /** null = belum dibaca; token kosong = belum bisa dipakai. */
    val access: Flow<ElevenAccess?> = combine(_key, _builtIn, license.state) { _, _, _ -> current() }.distinctUntilChanged()

    fun current(): ElevenAccess? =
        if (!allowed) ElevenAccess("", "", false)
        else if (_builtIn.value) ElevenAccess(AI_SERVER, license.code().orEmpty(), true)
        else _key.value?.let { ElevenAccess(ElevenLabsEngine.server, it, false) }

    fun setBuiltIn(on: Boolean) {
        _builtIn.value = on
        prefs.edit().putBoolean(BUILT_IN, on).apply()
    }

    init {
        scope.launch { _key.value = runCatching { crypto.decrypt(prefs.getString(KEY, "").orEmpty()) }.getOrDefault("") }
    }

    fun set(value: String) {
        val clean = value.trim()
        _key.value = clean
        scope.launch { runCatching { prefs.edit().putString(KEY, if (clean.isEmpty()) "" else crypto.encrypt(clean)).apply() } }
    }

    private companion object {
        const val KEY = "key"
        const val BUILT_IN = "builtin"
    }
}
