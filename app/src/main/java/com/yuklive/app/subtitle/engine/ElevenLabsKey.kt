package com.yuklive.app.subtitle.engine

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

/** API key ElevenLabs milik pengguna: terenkripsi di HP ini, tidak pernah ikut cadangan atau project. */
@Singleton
class ElevenLabsKey @Inject constructor(@ApplicationContext context: Context, private val crypto: CryptoManager) {
    private val prefs = context.getSharedPreferences("elevenlabs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _key = MutableStateFlow<String?>(null)

    /** null = belum dibaca, kosong = belum diisi. */
    val key: StateFlow<String?> = _key.asStateFlow()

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
    }
}
