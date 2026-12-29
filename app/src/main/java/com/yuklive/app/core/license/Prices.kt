package com.yuklive.app.core.license

import android.content.Context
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
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** @param was harga coret untuk promo; null = tidak ada. */
data class Price(val rupiah: Int, val ringgitBrunei: String, val was: Int? = null)

/**
 * Harga yang tampil di layar Lisensi. Bisa diubah di server tanpa memperbarui aplikasi: online, lalu yang terakhir
 * tersimpan, lalu harga bawaan di [Plan]. Hanya harga yang dibaca dari internet; lama paket, nomor penjual, dan kunci
 * publik tetap di aplikasi, jadi berkas yang diubah orang lain tidak bisa mengalihkan pembayaran.
 */
@Singleton
class PriceList @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("prices", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _prices = MutableStateFlow(prefs.getString(KEY, null)?.let(::parse) ?: builtIn)
    val prices: StateFlow<Map<Plan, Price>> = _prices.asStateFlow()
    @Volatile private var asking = false

    fun refresh() {
        if (!BuiltInAi.offered || asking) return
        asking = true
        scope.launch {
            try {
                val body = runCatching { read("$AI_SERVER/v1/prices") }.getOrNull() ?: return@launch
                val fresh = parse(body) ?: return@launch
                prefs.edit().putString(KEY, body).apply()
                _prices.value = fresh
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

        val builtIn: Map<Plan, Price> = Plan.Paid.associateWith { Price(it.rupiah, it.ringgitBrunei) }

        /** @return null kalau ada harga yang kurang atau tidak masuk akal; semuanya diabaikan, bukan sebagian. */
        fun parse(body: String): Map<Plan, Price>? = runCatching {
            val all = JSONObject(body).getJSONObject("prices")
            Plan.Paid.associateWith { p ->
                val o = all.getJSONObject(p.id.toString())
                val rupiah = o.getInt("rupiah")
                val bnd = o.getDouble("bnd")
                require(rupiah in 1_000..10_000_000 && bnd in 0.1..10_000.0)
                Price(rupiah, amount(bnd), o.optInt("was").takeIf { it > rupiah })
            }
        }.getOrNull()

        /** 2.5 → "2,50", 16.0 → "16" */
        private fun amount(v: Double): String =
            if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.ROOT, "%.2f", v).replace('.', ',')
    }
}
