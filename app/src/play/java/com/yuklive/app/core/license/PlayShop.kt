package com.yuklive.app.core.license

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

@Module
@InstallIn(SingletonComponent::class)
interface ShopModule {
    @Binds fun shop(play: PlayShop): Shop
}

/** Pembelian lewat Google Play. Semua statusnya diubah di thread utama. */
@Singleton
class PlayShop @Inject constructor(@ApplicationContext context: Context) : Shop, PurchasesUpdatedListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = Mutex()
    private val client = BillingClient.newBuilder(context).setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection().build()

    private val _offers = MutableStateFlow<Map<Plan, Offer>?>(null)
    override val offers: StateFlow<Map<Plan, Offer>?> = _offers.asStateFlow()
    private val _note = MutableStateFlow<ShopNote?>(null)
    override val note: StateFlow<ShopNote?> = _note.asStateFlow()
    private val _busy = MutableStateFlow(false)
    override val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private var onOwned: (Owned?) -> Unit = {}
    private var details = emptyMap<Plan, Pair<ProductDetails, String?>>()
    /** Langganan yang sedang berjalan; diperlukan saat pindah paket. */
    private var subscription: Purchase? = null

    override fun start(onOwned: (Owned?) -> Unit) {
        this.onOwned = onOwned
        refresh()
    }

    override fun clearNote() {
        _note.value = null
    }

    override fun refresh(told: Boolean) {
        scope.launch {
            if (told) _busy.value = true
            try {
                val problem = gate.withLock { load() }
                // Belum ada harga sama sekali: penyebabnya ditulis, supaya layarnya tidak memuat tanpa akhir.
                if (!told && problem != null && _offers.value == null) _note.value = problem
                if (told) _note.value = problem ?: if (lastOwned != null) ShopNote.Restored else ShopNote.Nothing
            } finally {
                if (told) _busy.value = false
            }
        }
    }

    private var lastOwned: Owned? = null

    /** @return null = Google menjawab lengkap. */
    private suspend fun load(): ShopNote? {
        connect()?.let { return it }
        val problem = readPurchases()
        return products() ?: problem
    }

    private suspend fun connect(): ShopNote? {
        if (client.isReady) return null
        val r = withTimeoutOrNull(WAIT_MS) {
            suspendCancellableCoroutine<BillingResult> { c ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (c.isActive) c.resume(result)
                    }

                    override fun onBillingServiceDisconnected() = Unit
                })
            }
        } ?: return ShopNote.Offline
        return problem(r)
    }

    private suspend fun owned(type: String): Pair<BillingResult, List<Purchase>> = suspendCancellableCoroutine { c ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { r, list -> if (c.isActive) c.resume(r to list) }
    }

    /** Dua-duanya harus terjawab: satu jawaban saja bisa membuat pembeli Selamanya tampak tidak punya apa-apa. */
    private suspend fun readPurchases(): ShopNote? {
        val (r1, subs) = owned(ProductType.SUBS)
        problem(r1)?.let { return it }
        val (r2, items) = owned(ProductType.INAPP)
        problem(r2)?.let { return it }
        accept(subs + items)
        return null
    }

    private fun accept(all: List<Purchase>) {
        val paid = all.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        paid.filterNot { it.isAcknowledged }.forEach(::acknowledge)
        val forever = paid.firstOrNull { PlayIds.LIFETIME in it.products }
        val sub = paid.filter { PlayIds.PRO in it.products }.maxByOrNull { it.purchaseTime }
        subscription = sub
        val one = forever ?: sub
        val owned = one?.let {
            Owned(
                lifetime = forever != null,
                plan = if (forever != null) Plan.Lifetime else PlayIds.planOf(it.accountIdentifiers?.obfuscatedProfileId),
                token = it.purchaseToken, renews = sub?.isAutoRenewing == true, doubled = forever != null && sub?.isAutoRenewing == true,
            )
        }
        lastOwned = owned
        onOwned(owned)
    }

    /** Pembelian yang tidak dikonfirmasi dalam tiga hari dikembalikan Google. Kalau gagal, diulang saat aplikasi dibuka lagi. */
    private fun acknowledge(p: Purchase) {
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r ->
            if (r.responseCode != BillingResponseCode.OK) Log.w(TAG, "konfirmasi: ${r.responseCode} ${r.debugMessage}")
        }
    }

    private suspend fun ask(type: String, id: String): Pair<ShopNote?, ProductDetails?> = suspendCancellableCoroutine { c ->
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(type).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()) { r, found ->
            if (r.responseCode != BillingResponseCode.OK) Log.w(TAG, "harga $id: ${r.responseCode} ${r.debugMessage}")
            if (c.isActive) c.resume(problem(r) to found.productDetailsList.firstOrNull())
        }
    }

    /** @return null = harganya terbaca, walau mungkin belum ada paket yang dibuat. */
    private suspend fun products(): ShopNote? {
        val found = LinkedHashMap<Plan, Pair<ProductDetails, String?>>()
        val prices = LinkedHashMap<Plan, Offer>()
        val (p1, sub) = ask(ProductType.SUBS, PlayIds.PRO)
        val (p2, once) = ask(ProductType.INAPP, PlayIds.LIFETIME)
        sub?.let { d ->
            // Harga dasarnya saja; penawaran khusus dari Play Console tidak ditampilkan di sini.
            d.subscriptionOfferDetails.orEmpty().filter { it.offerId == null }.forEach { o ->
                val plan = PlayIds.planOf(o.basePlanId) ?: return@forEach
                val p = o.pricingPhases.pricingPhaseList.lastOrNull() ?: return@forEach
                found[plan] = d to o.offerToken
                prices[plan] = Offer(p.formattedPrice, p.priceAmountMicros, p.priceCurrencyCode)
            }
        }
        once?.let { d ->
            val o = d.oneTimePurchaseOfferDetails ?: d.oneTimePurchaseOfferDetailsList?.firstOrNull() ?: return@let
            found[Plan.Lifetime] = d to o.offerToken
            prices[Plan.Lifetime] = Offer(o.formattedPrice, o.priceAmountMicros, o.priceCurrencyCode)
        }
        // Jawaban yang gagal tidak menghapus harga yang sudah tampil, dan tidak dikira "belum ada paket".
        val problem = p1 ?: p2
        if (prices.isEmpty() && (problem != null || !_offers.value.isNullOrEmpty())) return problem
        details = found
        _offers.value = prices
        return null
    }

    override fun buy(activity: Activity, plan: Plan, customer: String) {
        if (_busy.value) return
        _note.value = null
        val (d, token) = details[plan] ?: run {
            _note.value = ShopNote.NotReady
            return refresh()
        }
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply { token?.let(::setOfferToken) }.build()
        val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).setObfuscatedAccountId(customer)
        PlayIds.BasePlans[plan]?.let(flow::setObfuscatedProfileId)
        val old = subscription
        if (plan != Plan.Lifetime && old != null) {
            // Pindah paket: langganan lama digantikan, jadi tidak ditagih dua kali. Sisa waktunya diperhitungkan Google.
            flow.setSubscriptionUpdateParams(
                BillingFlowParams.SubscriptionUpdateParams.newBuilder().setOldPurchaseToken(old.purchaseToken)
                    .setSubscriptionReplacementMode(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_FULL_PRICE).build(),
            )
        }
        val r = client.launchBillingFlow(activity, flow.build())
        if (r.responseCode != BillingResponseCode.OK) onPurchasesUpdated(r, null)
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        scope.launch {
            when (result.responseCode) {
                BillingResponseCode.OK -> {
                    val pending = purchases.orEmpty().any { it.purchaseState == Purchase.PurchaseState.PENDING }
                    // Ditanyakan lagi ke Google, supaya langganan yang digantikan ikut terbaca.
                    gate.withLock { if (readPurchases() != null) accept(purchases.orEmpty()) }
                    _note.value = if (pending) ShopNote.Pending else ShopNote.Bought
                }
                BillingResponseCode.USER_CANCELED -> Unit
                BillingResponseCode.ITEM_ALREADY_OWNED -> refresh(told = true)
                else -> {
                    Log.w(TAG, "beli: ${result.responseCode} ${result.debugMessage}")
                    _note.value = problem(result) ?: ShopNote.Failed
                }
            }
        }
    }

    private fun problem(r: BillingResult): ShopNote? = when (r.responseCode) {
        BillingResponseCode.OK -> null
        BillingResponseCode.BILLING_UNAVAILABLE, BillingResponseCode.FEATURE_NOT_SUPPORTED -> ShopNote.NoStore
        BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.SERVICE_DISCONNECTED, BillingResponseCode.NETWORK_ERROR -> ShopNote.Offline
        BillingResponseCode.ITEM_UNAVAILABLE -> ShopNote.NotReady
        else -> ShopNote.Failed
    }

    private companion object {
        const val TAG = "PlayShop"
        const val WAIT_MS = 15_000L
    }
}
