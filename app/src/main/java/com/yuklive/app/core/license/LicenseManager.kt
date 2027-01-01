package com.yuklive.app.core.license

import com.yuklive.app.core.Edition
import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.yuklive.app.core.settings.Resolution
import com.yuklive.app.core.settings.StreamSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LicenseState(
    /** Penanda HP ini di server; di aplikasi ditulis sebagai nomor pelanggan. */
    val device: String,
    val plan: Plan = Plan.Free,
    /** Hari terakhir berlaku (hari sejak 1970); null = tanpa batas waktu atau paket Gratis. */
    val lastDay: Long? = null,
    /** Lisensi yang dulu aktif dan sudah habis masa berlakunya. */
    val ended: Plan? = null,
    /** Lisensinya dicabut: kodenya dipindah ke HP lain atau dimatikan penjual. */
    val removed: Boolean = false,
    /** Didapat dari kode promo. */
    val promo: Boolean = false,
    /** Penjualan belum dibuka: semua fitur PRO terbuka untuk semua orang. */
    val open: Boolean = false,
    /** Dibeli lewat Google Play. */
    val store: Boolean = false,
    /** Langganannya diperpanjang otomatis. */
    val renews: Boolean = false,
    /** Langganan yang lama paketnya tidak diketahui; [plan] hanya menandai bahwa PRO aktif. */
    val unnamed: Boolean = false,
    /** Selamanya sudah dibeli, tapi langganan lamanya masih ditagih. */
    val doubled: Boolean = false,
    /** PRO dari uji coba; [plan] hanya menandai bahwa PRO aktif. */
    val trial: Boolean = false,
    /** Uji cobanya sudah habis. */
    val trialEnded: Boolean = false,
    /** HP ini belum pernah memakai PRO, sejauh yang diketahui aplikasi. Yang memutuskan tetap server. */
    val canTry: Boolean = false,
) {
    val pro: Boolean get() = plan != Plan.Free

    /** Siaran dan rekamannya memakai watermark. */
    val marked: Boolean get() = !pro && !open

    /** PRO yang dibeli, bukan dari uji coba atau kode promo. */
    val bought: Boolean get() = pro && !trial && !promo

    /** Daftar paket disembunyikan setelah membeli, lalu muncul lagi menjelang habis supaya bisa diperpanjang. */
    fun showsPlans(today: Long): Boolean = !bought || lastDay?.let { it - today < RENEW_DAYS } == true

    private companion object {
        const val RENEW_DAYS = 7
    }
}

/** Jawaban saat uji coba PRO dimulai. */
enum class TrialResult { Done, Used, Full, Off, Blocked, Wait, Offline, Server }

enum class RedeemResult { Done, NotCode, OtherPhone, Ended, NotOpenYet, Used, Blocked, Forever, Offline, Server, NotPromo, PromoOver, PromoFull, PromoUsed, Wait }

/**
 * Lisensi aplikasi. Kodenya ditandatangani pengembang. Kode biasa ditukarkan lewat server sekali, supaya hanya dipakai
 * di satu HP, lalu berlaku tanpa internet. Kode yang memuat ID HP ini diperiksa di HP saja.
 */
@Singleton
class LicenseManager @Inject constructor(@ApplicationContext private val context: Context, val prices: PriceList, val shop: Shop) {
    private val prefs = context.getSharedPreferences("license", Context.MODE_PRIVATE)

    /** Berubah kalau HP disetel ulang pabrik, atau kalau aplikasi ditandatangani dengan kunci lain. */
    @SuppressLint("HardwareIds")
    private val device = DeviceCode.of(Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty())
    private val key = LICENSE_PUBLIC_KEY.takeIf { it.isNotBlank() }?.let { runCatching { LicenseCode.publicKey(it) }.getOrNull() }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<LicenseState> = _state.asStateFlow()

    private val _asked = MutableStateFlow<ProFeature?>(null)
    /** Fitur PRO yang baru saja disentuh tanpa lisensi. */
    val asked: StateFlow<ProFeature?> = _asked.asStateFlow()

    /** Sedang live atau merekam: lisensi yang habis di tengah jalan tidak boleh mematikan apa pun. */
    @Volatile var busy = false
        set(on) {
            field = on
            if (!on) refresh()
        }

    @Suppress("UNUSED_PARAMETER")
    fun allows(f: ProFeature): Boolean = _state.value.let { it.open || it.pro }

    /** Jalankan [then] kalau fiturnya terbuka; kalau tidak, tawarkan lisensi. */
    fun need(f: ProFeature, then: () -> Unit) {
        if (allows(f)) then() else _asked.value = f
    }

    fun dismissAsk() {
        _asked.value = null
    }

    /** Setelan yang boleh dipakai sekarang. Pilihan PRO yang tersimpan tidak dihapus, jadi kembali setelah lisensi aktif. */
    fun limit(s: StreamSettings): StreamSettings {
        val r = if (s.resolution == Resolution.UHD4K && !allows(ProFeature.Uhd)) s.withFormat(Resolution.FHD1080, s.fps) else s
        return r.copy(dualOutput = r.dualOutput && allows(ProFeature.Both), cleanRecord = r.cleanRecord && allows(ProFeature.CleanRecord))
    }

    /** Periksa lagi masa berlakunya; dipanggil saat aplikasi dibuka dan setelah live selesai. */
    fun refresh() {
        if (busy) return
        _state.value = read()
        if (Edition.WEB) verify() else shop.refresh()
    }

    init {
        if (!Edition.WEB) shop.start(::bought)
    }

    /** Jawaban terbaru dari Google Play. Langganan yang habis saat live baru berakhir setelah live-nya selesai. */
    private fun bought(o: Owned?) {
        if (o == null && busy) return
        val note = o?.let { OwnedNote.write(it, System.currentTimeMillis()) }
        prefs.edit().putString("play", note).apply()
        _state.value = read()
    }

    /** HP ini di mata server, dikirim bersama kode lisensinya. */
    val phone: String get() = device

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex()

    /**
     * Pastikan kodenya masih milik HP ini, paling sering dua kali sehari. Tanpa internet lisensinya tetap berlaku.
     * @param now true = tidak menunggu, karena server baru saja menolak kodenya.
     */
    fun verify(now: Boolean = false) {
        if (!Edition.WEB) {
            if (now) shop.refresh()
            return
        }
        val message = prefs.getString("code", null) ?: return verifyTrial(now)
        if (busy || prefs.getString("bound", null) == null) return
        val last = prefs.getLong("checked", 0L)
        val time = System.currentTimeMillis()
        if (!now && time - last in 0 until CHECK_EVERY_MS) return
        scope.launch {
            if (!gate.tryLock()) return@launch
            try {
                val code = LicenseCode.find(message)?.let { "${LicenseCode.PREFIX}-$it" } ?: return@launch
                var a = LicenseServer.redeem(code, device, check = true) ?: return@launch
                // Catatan server hilang (mis. dipasang ulang): kodenya dikunci lagi ke HP ini.
                if (a.problem == "new") a = LicenseServer.redeem(code, device, check = false) ?: return@launch
                if (prefs.getString("code", null) != message) return@launch
                when (a.problem) {
                    null -> prefs.edit().putString("bound", bound(a)).putLong("checked", time).apply()
                    "used", "blocked" -> if (!busy) prefs.edit().remove("code").remove("bound").putBoolean("removed", true).apply()
                    else -> return@launch
                }
                if (!busy) _state.value = read()
            } finally {
                gate.unlock()
            }
        }
    }

    /** Uji coba yang berjalan ditanyakan lagi ke server, paling sering dua kali sehari. */
    private fun verifyTrial(now: Boolean) {
        if (busy || !_state.value.trial) return
        val time = System.currentTimeMillis()
        if (!now && time - prefs.getLong("trialChecked", 0L) in 0 until CHECK_EVERY_MS) return
        scope.launch {
            val a = LicenseServer.trial(device, check = true) ?: return@launch
            val edit = prefs.edit().putLong("trialChecked", time)
            when (a.problem) {
                null -> edit.putString("trial", bound(a))
                // Habis, diblokir, atau tidak pernah tercatat di server.
                "ended", "blocked", "license" -> edit.putString("trial", "$device|${a.start}|0")
                else -> return@launch
            }
            edit.apply()
            if (!busy) _state.value = read()
        }
    }

    /** Mulai uji coba PRO. Satu HP hanya sekali; setelah aplikasi dipasang ulang, sisa harinya kembali. */
    suspend fun startTrial(): TrialResult {
        if (_state.value.pro) return TrialResult.Done
        val a = gate.withLock { LicenseServer.trial(device, check = false) } ?: return TrialResult.Offline
        when (a.problem) {
            null -> {
                // Jam HP yang tertinggal tidak memperpanjang uji cobanya.
                prefs.edit().putString("trial", bound(a)).putLong("trialChecked", System.currentTimeMillis()).putLong("seen", maxOf(prefs.getLong("seen", 0L), a.start)).apply()
                _state.value = read()
                return if (_state.value.pro) TrialResult.Done else TrialResult.Used
            }
            "trialUsed", "ended" -> {
                prefs.edit().putBoolean("tried", true).apply()
                _state.value = read()
                return TrialResult.Used
            }
            "trialFull" -> return TrialResult.Full
            "trialOff" -> return TrialResult.Off
            "blocked" -> return TrialResult.Blocked
            "wait" -> return TrialResult.Wait
            else -> return TrialResult.Server
        }
    }

    private fun bound(a: LicenseServer.Answer) = "$device|${a.start}|${a.days}"

    /** Kode lisensi yang sedang berlaku, tanpa isi pesan di sekitarnya; null = paket Gratis. */
    fun code(): String? =
        if (!Edition.WEB) OwnedNote.read(prefs.getString("play", null), System.currentTimeMillis())?.pass
        else if (_state.value.trial) TRIAL_CODE
        else if (_state.value.pro) prefs.getString("code", null)?.let(LicenseCode::find)?.let { "${LicenseCode.PREFIX}-$it" } else null

    /** @param message kode, atau seluruh isi pesan yang memuat kodenya. */
    suspend fun redeem(message: String): RedeemResult {
        val text = LicenseCode.find(message) ?: return RedeemResult.NotCode
        val k = key ?: return RedeemResult.NotOpenYet
        val code = LicenseCode.read(message, k) ?: return RedeemResult.NotCode
        val now = _state.value
        val same = prefs.getString("code", null)?.let(LicenseCode::find) == text
        if (now.pro && now.lastDay == null && code.days != 0 && !same) return RedeemResult.Forever
        val save = prefs.edit().putString("code", message).remove("removed").remove("promo")
        if (code.voucher) {
            val a = gate.withLock { LicenseServer.redeem("${LicenseCode.PREFIX}-$text", device, check = false) } ?: return RedeemResult.Offline
            when (a.problem) {
                null -> save.putString("bound", bound(a)).putLong("checked", System.currentTimeMillis())
                "used" -> return RedeemResult.Used
                "blocked" -> return RedeemResult.Blocked
                "forever" -> return RedeemResult.Forever
                "ended" -> return RedeemResult.Ended
                "license" -> return RedeemResult.NotCode
                else -> return RedeemResult.Server
            }
        } else {
            if (code.device != DeviceCode.parse(device)) return RedeemResult.OtherPhone
            if (code.endDay?.let { it <= today() } == true) return RedeemResult.Ended
            save.remove("bound")
        }
        save.apply()
        _state.value = read()
        return RedeemResult.Done
    }

    /** Kode promo singkat, mis. 2027_baru. Satu HP hanya bisa memakainya sekali. */
    suspend fun redeemPromo(text: String): RedeemResult {
        if (LicenseCode.find(text) != null) return redeem(text) // yang ditempel ternyata kode lisensi
        val k = key ?: return RedeemResult.NotOpenYet
        val name = PromoCode.clean(text) ?: return RedeemResult.NotPromo
        val now = _state.value
        if (now.pro && now.lastDay == null) return RedeemResult.Forever
        val a = gate.withLock { LicenseServer.promo(name, device) } ?: return RedeemResult.Offline
        when (a.problem) {
            null -> Unit
            "promo" -> return RedeemResult.NotPromo
            "promoOver" -> return RedeemResult.PromoOver
            "promoFull" -> return RedeemResult.PromoFull
            "promoUsed", "used", "ended" -> return RedeemResult.PromoUsed
            "blocked" -> return RedeemResult.Blocked
            "forever" -> return RedeemResult.Forever
            "wait" -> return RedeemResult.Wait
            else -> return RedeemResult.Server
        }
        val message = a.code ?: return RedeemResult.Server
        if (LicenseCode.read(message, k)?.voucher != true) return RedeemResult.Server
        // Ditukarkan lagi setelah membeli lisensi yang lebih lama: yang dibeli tidak boleh tertimpa.
        if (now.lastDay != null && !now.trial && a.days != 0 && prefs.getString("code", null) != message && a.start + a.days <= now.lastDay + 1) return RedeemResult.PromoUsed
        prefs.edit().putString("code", message).remove("removed").putBoolean("promo", true)
            .putString("bound", bound(a)).putLong("checked", System.currentTimeMillis()).apply()
        _state.value = read()
        return RedeemResult.Done
    }

    private fun read(): LicenseState {
        if (!Edition.WEB) {
            val o = OwnedNote.read(prefs.getString("play", null), System.currentTimeMillis()) ?: return LicenseState(device)
            return LicenseState(device, o.plan ?: Plan.Month, store = true, renews = o.renews, unnamed = o.plan == null, doubled = o.doubled)
        }
        val tried = prefs.getString("trial", null)?.split('|')?.takeIf { it.size == 3 && it[0] == device }
        val fresh = tried == null && !prefs.getBoolean("tried", false) && prefs.getString("code", null) == null && !prefs.getBoolean("removed", false)
        val trialEnd = tried?.let { (it[1].toLongOrNull() ?: 0L) + (it[2].toIntOrNull() ?: 0) }
        val none = LicenseState(device, open = key == null, removed = prefs.getBoolean("removed", false), canTry = fresh && key != null)
        val free = when {
            trialEnd == null -> none
            trialEnd > today() -> none.copy(plan = Plan.Month, lastDay = trialEnd - 1, trial = true, removed = false)
            else -> none.copy(trialEnded = true)
        }
        val code = prefs.getString("code", null)?.let { m -> key?.let { LicenseCode.read(m, it) } }?.let(::mine) ?: return free
        val end = code.endDay
        return if (end != null && end <= today()) none.copy(ended = code.plan) else none.copy(plan = code.plan, lastDay = end?.minus(1), promo = prefs.getBoolean("promo", false))
    }

    /** Kode dengan masa berlakunya di HP ini; null = bukan untuk HP ini. */
    private fun mine(code: LicenseCode): LicenseCode? {
        if (!code.voucher) return code.takeIf { it.device == DeviceCode.parse(device) }
        val (phone, start, days) = prefs.getString("bound", null)?.split('|')?.takeIf { it.size == 3 } ?: return null
        if (phone != device) return null
        return code.copy(startDay = start.toLongOrNull() ?: return null, days = days.toIntOrNull() ?: return null)
    }

    /** Hari ini. Jam yang dimundurkan tidak memperpanjang lisensi: hari terakhir yang pernah terlihat tetap dipakai. */
    private fun today(): Long {
        val now = dayOf(System.currentTimeMillis())
        val seen = prefs.getLong("seen", 0L)
        if (now < seen) checkClock()
        if (now > seen) prefs.edit().putLong("seen", now).apply()
        return maxOf(now, seen)
    }

    private fun dayOf(ms: Long) = TimeUnit.MILLISECONDS.toDays(ms + TimeZone.getDefault().getOffset(ms))

    private var clockChecked = false

    /**
     * Jam HP lebih awal dari yang pernah terlihat. Bisa jadi dulu tidak sengaja disetel ke masa depan, jadi tanggal yang
     * benar ditanyakan ke internet supaya lisensi yang masih berlaku tidak hilang.
     */
    private fun checkClock() {
        if (clockChecked) return
        clockChecked = true
        Thread({
            val real = runCatching {
                val c = URL("https://www.google.com/generate_204").openConnection() as HttpURLConnection
                c.connectTimeout = 8_000
                c.readTimeout = 8_000
                try {
                    c.responseCode
                    c.date
                } finally {
                    c.disconnect()
                }
            }.getOrDefault(0L)
            if (real <= 0L) return@Thread
            prefs.edit().putLong("seen", dayOf(real)).apply()
            refresh()
        }, "LicenseClock").start()
    }

    private companion object {
        const val CHECK_EVERY_MS = 12 * 3_600_000L

        /** Pengganti kode lisensi selama uji coba; server mencocokkan ID HP-nya. */
        const val TRIAL_CODE = "TRY1"
    }
}
