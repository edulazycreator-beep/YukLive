package com.yuklive.app.ai

import com.yuklive.app.core.Edition
import com.yuklive.app.BuildConfig
import com.yuklive.app.core.license.LicenseManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Alamat server AI milik pengembang (folder server/ di repo ini), mis. https://ai.namadomain.com.
 * Kosong = AI bawaan belum dibuka dan tidak tampil di mana pun. API key-nya hanya ada di server, tidak pernah di sini.
 */
const val AI_SERVER = "https://ai.wartamimi.web.id"

/** Isi ulang yang dijual; pilihannya diatur di server. */
data class AiPack(val credits: Int, val minutes: Int, val rupiah: Int, val dollars: Double = 0.0)

/** Harga isi ulang yang jumlahnya dipilih sendiri: per 100 kredit dan per jam subtitle. Diatur di server. */
data class AiCustom(val creditRupiah: Int, val creditDollars: Double, val hourRupiah: Int, val hourDollars: Double) {
    /** Dibulatkan ke atas ke Rp500 dan 1 sen; halaman penjual menghitung dengan cara yang sama. */
    fun pack(credits: Int, hours: Int): AiPack {
        val rupiah = (credits.toLong() * creditRupiah + hours * 100L * hourRupiah + 49_999) / 50_000 * 500
        val dollars = ceil(credits * creditDollars + hours * 100 * hourDollars - 1e-6) / 100
        return AiPack(credits, hours * 60, rupiah.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), dollars)
    }
}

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
    /** null = penjual tidak menawarkan jumlah bebas. */
    val custom: AiCustom? = null,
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
                (0 until (packs?.length() ?: 0)).mapNotNull { i -> packs!!.optJSONObject(i)?.let { AiPack(it.optInt("credits"), it.optInt("minutes"), it.optInt("rupiah"), it.optDouble("usd", 0.0)) } },
                o.optJSONObject("custom")?.let { AiCustom(it.optInt("creditRupiah"), it.optDouble("creditUsd", 0.0), it.optInt("hourRupiah"), it.optDouble("hourUsd", 0.0)) }
                    ?.takeIf { it.creditRupiah > 0 || it.hourRupiah > 0 },
            )
        }
    }
}

data class BuiltInState(val quota: AiQuota? = null, val loading: Boolean = false, val problem: AiException? = null)

/** AI OPhoneLive: dipakai dengan lisensi PRO, tanpa API key. */
@Singleton
class BuiltInAi @Inject constructor(private val license: LicenseManager, private val client: AiClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(BuiltInState())
    val state: StateFlow<BuiltInState> = _state.asStateFlow()
    private var job: Job? = null

    /** null = belum ada lisensi yang aktif. */
    private val access: AiAccess? get() = license.code()?.let { AiAccess(it, license.phone) }

    suspend fun ask(p: Prompt): String = try {
        client.ask(access ?: throw AiException(AiProblem.NoLicense), p)
    } catch (e: AiException) {
        if (e.problem == AiProblem.Rejected) license.verify(now = true)
        throw e
    } finally {
        refresh()
    }

    @Synchronized fun refresh() {
        val a = access
        if (!offered || a == null) {
            job?.cancel()
            _state.value = BuiltInState()
            return
        }
        job?.cancel()
        _state.value = _state.value.copy(loading = true)
        job = scope.launch {
            _state.value = try {
                BuiltInState(client.quota(a))
            } catch (e: AiException) {
                if (e.problem == AiProblem.Rejected) license.verify(now = true)
                // Angka terakhir tetap ditampilkan; yang gagal hanya pembaruannya.
                BuiltInState(_state.value.quota, problem = e)
            }
        }
    }

    companion object {
        /** Server uji di jaringan sendiri boleh tanpa https, tapi hanya di versi debug. */
        val offered: Boolean = Edition.PRO && (AI_SERVER.startsWith("https://") || BuildConfig.DEBUG && AI_SERVER.isNotEmpty())
    }
}
