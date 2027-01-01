package com.yuklive.app.core.license

import android.content.Context
import com.yuklive.app.core.Edition
import com.yuklive.app.ai.AI_SERVER
import com.yuklive.app.ai.BuiltInAi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** @param was harga coret untuk promo; null = tidak ada. */
data class Price(val rupiah: Int, val dollars: Double, val was: Int? = null)

/** Jatah AI satu paket. Paket 1 Tahun mendapatkannya tiap bulan, Selamanya hanya sekali. */
data class PlanQuota(val credits: Int, val minutes: Int)

/**
 * Harga yang tampil di layar Lisensi. Bisa diubah di server tanpa memperbarui aplikasi: online, lalu yang terakhir
 * tersimpan. Sebelum pernah tersambung harganya tidak ditampilkan (null), supaya tidak ada harga lama. Hanya harga yang dibaca dari internet; lama paket, nomor penjual, dan kunci
 * publik tetap di aplikasi, jadi berkas yang diubah orang lain tidak bisa mengalihkan pembayaran.
 */
@Singleton
class PriceList @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("prices", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _prices = MutableStateFlow(prefs.getString(KEY, null)?.let(::parse))
    val prices: StateFlow<Map<Plan, Price>?> = _prices.asStateFlow()
    private val _trial = MutableStateFlow(prefs.getString(KEY, null)?.let(::trialOf) ?: 0)
    /** Lama uji coba PRO yang ditawarkan server (hari); 0 = tidak ada. */
    val trial: StateFlow<Int> = _trial.asStateFlow()
    private val _quotas = MutableStateFlow(prefs.getString(KEY, null)?.let(::quotasOf).orEmpty())
    /** Kredit AI dan subtitle AI yang didapat tiap paket; kosong = server belum menyebutnya. */
    val quotas: StateFlow<Map<Plan, PlanQuota>> = _quotas.asStateFlow()
    @Volatile private var asking = false

    private val _failed = MutableStateFlow(false)
    /** Pengambilan terakhir gagal, biasanya karena tidak ada internet. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    fun refresh() {
        if (!Edition.WEB || !BuiltInAi.offered || asking) return
        asking = true
        scope.launch {
            try {
                val body = runCatching { read("$AI_SERVER/v1/prices") }.getOrNull()
                val fresh = body?.let(::parse)
                _failed.value = fresh == null
                if (fresh == null) return@launch
                prefs.edit().putString(KEY, body).apply()
                _prices.value = fresh
                _trial.value = trialOf(body)
                _quotas.value = quotasOf(body)
            } finally {
                asking = false
            }
        }
    }

    private fun read(address: String): String? {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.instanceFollowRedirects = false
            if (c.responseCode != 200) return null
            return c.inputStream.use { s -> s.readBytes().takeIf { it.size <= 16_384 }?.decodeToString() }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val KEY = "last"

        /** Yang kosong atau tidak masuk akal tidak ditampilkan. */
        fun quotasOf(body: String): Map<Plan, PlanQuota> = runCatching {
            val all = JSONObject(body).getJSONObject("quota")
            Plan.Paid.mapNotNull { p ->
                val o = all.optJSONObject(p.id.toString()) ?: return@mapNotNull null
                val q = PlanQuota(o.optInt("credits"), o.optInt("minutes"))
                if (q.credits in 0..100_000 && q.minutes in 0..100_000 && q.credits + q.minutes > 0) p to q else null
            }.toMap()
        }.getOrDefault(emptyMap())

        /** Server lama tidak menyebutnya: uji cobanya tidak ditawarkan. */
        fun trialOf(body: String): Int = runCatching { JSONObject(body).optInt("trial").takeIf { it in 1..30 } }.getOrNull() ?: 0

        /** @return null kalau ada harga yang kurang atau tidak masuk akal; semuanya diabaikan, bukan sebagian. */
        fun parse(body: String): Map<Plan, Price>? = runCatching {
            val all = JSONObject(body).getJSONObject("prices")
            Plan.Paid.associateWith { p ->
                val o = all.getJSONObject(p.id.toString())
                val rupiah = o.getInt("rupiah")
                val dollars = o.getDouble("usd")
                require(rupiah in 1_000..10_000_000 && dollars in 0.1..10_000.0)
                Price(rupiah, dollars, o.optInt("was").takeIf { it > rupiah })
            }
        }.getOrNull()
    }
}
