package com.yuklive.app.ai

import com.yuklive.app.BuildConfig
import com.yuklive.app.core.license.LicenseManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Alamat server AI milik pengembang (folder server/ di repo ini), mis. https://ai.namadomain.com.
 * Kosong = AI bawaan belum dibuka dan tidak tampil di mana pun. API key-nya hanya ada di server, tidak pernah di sini.
 */
const val AI_SERVER = "https://ai.wartamimi.web.id"

/** Isi ulang yang dijual; pilihannya diatur di server. */
data class AiPack(val credits: Int, val minutes: Int, val rupiah: Int)

/** Jatah AI bawaan. Semua angkanya datang dari server, jadi bisa diubah tanpa memperbarui aplikasi. */
data class AiQuota(
    val credits: Int,
    val creditsTotal: Int,
    val seconds: Int,
    val secondsTotal: Int,
    /** Hari kuota paketnya diisi lagi (hari sejak 1970); null = tidak diisi otomatis. */
    val renews: Long?,
    val cost: Map<String, Int>,
    val packs: List<AiPack>,
) {
    companion object {
        fun parse(body: String): AiQuota {
            val o = JSONObject(body)
            val left = o.getJSONObject("left")
            val cost = o.optJSONObject("cost")
            val packs = o.optJSONArray("packs")
            return AiQuota(
                left.getInt("credits"), left.getInt("creditsTotal"), left.getDouble("seconds").toInt(), left.getDouble("secondsTotal").toInt(),
                left.optLong("renews").takeIf { it > 0 },
                cost?.keys()?.asSequence()?.associateWith { cost.optInt(it) }.orEmpty(),
                (0 until (packs?.length() ?: 0)).mapNotNull { i -> packs!!.optJSONObject(i)?.let { AiPack(it.optInt("credits"), it.optInt("minutes"), it.optInt("rupiah")) } },
            )
        }
    }
}

data class BuiltInState(val quota: AiQuota? = null, val loading: Boolean = false, val problem: AiException? = null)

/** AI bawaan OPhoneLive: dipakai dengan kode lisensi, tanpa API key. */
@Singleton
class BuiltInAi @Inject constructor(private val license: LicenseManager, private val client: AiClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(BuiltInState())
    val state: StateFlow<BuiltInState> = _state.asStateFlow()
    private var job: Job? = null

    /** Kode lisensi yang aktif; kosong = belum ada. */
    val code: String get() = license.code().orEmpty()

    @Synchronized fun refresh() {
        val c = code
        if (!offered || c.isEmpty()) {
            job?.cancel()
            _state.value = BuiltInState()
            return
        }
        job?.cancel()
        _state.value = _state.value.copy(loading = true)
        job = scope.launch {
            _state.value = try {
                BuiltInState(client.quota(c))
            } catch (e: AiException) {
                // Angka terakhir tetap ditampilkan; yang gagal hanya pembaruannya.
                BuiltInState(_state.value.quota, problem = e)
            }
        }
    }

    companion object {
        /** Server uji di jaringan sendiri boleh tanpa https, tapi hanya di versi debug. */
        val offered: Boolean = AI_SERVER.startsWith("https://") || BuildConfig.DEBUG && AI_SERVER.isNotEmpty()
    }
}
