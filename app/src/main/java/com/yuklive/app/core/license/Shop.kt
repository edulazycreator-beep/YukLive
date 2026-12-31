package com.yuklive.app.core.license

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Harga dari toko, sudah berbentuk teks dalam mata uang pembeli. @param micros angkanya, untuk menghitung hemat berapa persen. */
data class Offer(val price: String, val micros: Long, val currency: String)

/**
 * Pembelian yang sedang aktif.
 * @param plan null = langganan yang lamanya tidak diketahui (Google hanya memberi tahu produknya).
 * @param renews akan diperpanjang otomatis; tidak berlaku untuk Selamanya.
 * @param doubled Selamanya sudah dibeli, tapi langganan lama masih menagih.
 */
data class Owned(val lifetime: Boolean, val plan: Plan?, val token: String, val renews: Boolean, val doubled: Boolean) {
    /** Bukti pembelian untuk server AI dan remote online; diperiksa server langsung ke Google. */
    val pass: String get() = passOf(lifetime, token)

    companion object {
        fun passOf(lifetime: Boolean, token: String) = "GP1.${if (lifetime) "i" else "s"}.$token"
    }
}

enum class ShopNote { Bought, Pending, Offline, NoStore, NotReady, Failed, Restored, Nothing }

/** Toko tempat paket PRO dibeli: Google Play di edisi play, tidak ada di edisi web (yang memakai kode lisensi). */
interface Shop {
    /** null = belum terbaca. Paket yang belum dibuat di Play Console tidak ada di dalamnya. */
    val offers: StateFlow<Map<Plan, Offer>?>
    val note: StateFlow<ShopNote?>
    val busy: StateFlow<Boolean>

    /** @param onOwned dipanggil di thread utama setiap kali toko menjawab; null = tidak ada pembelian yang aktif. */
    fun start(onOwned: (Owned?) -> Unit)

    /** @param told true = diminta pengguna, jadi hasilnya diberitahukan. */
    fun refresh(told: Boolean = false)

    /** @param customer penanda acak satu arah, supaya Google mengenali pembelian yang mencurigakan. */
    fun buy(activity: Activity, plan: Plan, customer: String)
    fun clearNote()
}

object NoShop : Shop {
    override val offers: StateFlow<Map<Plan, Offer>?> = MutableStateFlow(null)
    override val note: StateFlow<ShopNote?> = MutableStateFlow(null)
    override val busy: StateFlow<Boolean> = MutableStateFlow(false)
    override fun start(onOwned: (Owned?) -> Unit) = Unit
    override fun refresh(told: Boolean) = Unit
    override fun buy(activity: Activity, plan: Plan, customer: String) = Unit
    override fun clearNote() = Unit
}

/** ID produk di Play Console. Tidak bisa diganti setelah dibuat di sana. */
object PlayIds {
    const val PRO = "ophonelive_pro"
    const val LIFETIME = "ophonelive_pro_selamanya"

    /** ID paket dasar (base plan) di dalam langganan [PRO]. */
    val BasePlans = mapOf(Plan.Month to "1-bulan", Plan.Quarter to "3-bulan", Plan.Year to "1-tahun")
    fun planOf(basePlan: String?): Plan? = BasePlans.entries.firstOrNull { it.value == basePlan }?.key
}

/** Pembelian terakhir yang diketahui, supaya PRO tetap terbuka saat HP tidak tersambung. */
object OwnedNote {
    /** Langganan yang sudah selama ini tidak bisa ditanyakan ke Google dianggap berakhir. Selamanya tidak pernah. */
    const val OFFLINE_DAYS = 14
    private const val DAY_MS = 86_400_000L

    fun write(o: Owned, now: Long): String = listOf(if (o.lifetime) "i" else "s", o.plan?.id ?: 0, o.renews, o.doubled, now, o.token).joinToString("|")

    /** @return null = tidak ada, rusak, atau sudah terlalu lama tidak diperiksa. */
    fun read(text: String?, now: Long): Owned? {
        val p = text?.split('|', limit = 6)?.takeIf { it.size == 6 && it[5].isNotEmpty() } ?: return null
        val lifetime = p[0] == "i"
        val at = p[4].toLongOrNull() ?: return null
        // Jam yang dimundurkan lebih dari sehari juga dianggap tidak pasti.
        if (!lifetime && now - at !in -DAY_MS..OFFLINE_DAYS * DAY_MS) return null
        return Owned(lifetime, p[1].toIntOrNull()?.let(Plan::of)?.takeIf { it != Plan.Free }, p[5], p[2].toBoolean(), p[3].toBoolean())
    }
}
