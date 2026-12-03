package com.artesoft.brasspawn.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import java.time.Period
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryPurchasesAsync
import com.android.billingclient.api.BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Google Play sells individual access. Monthly and yearly share a subscription product. */
enum class Plan(val productId: String, val basePlan: String?, val titleKey: String) {
    MONTHLY("brasspawn_pro", "monthly", "Monthly"),
    YEARLY("brasspawn_pro", "yearly", "Yearly"),
    LIFETIME("brasspawn_pro_lifetime", null, "Lifetime");
    val isLifetime get() = basePlan == null
    val key get() = productId + ":" + (basePlan ?: "")
}

/** Each entry before renewal is charged in order, including a trial followed by a paid intro. */
internal data class PlayOffer<T>(val source: T, val offerId: String?, val phases: List<TariffPhase>) {
    val renewal get() = phases.last()
    val introductory get() = phases.dropLast(1)
    val promoted get() = offerId != null && introductory.any {
        it.amountMicros != renewal.amountMicros || it.period != renewal.period
    }

    companion object {
        fun <T> select(offers: List<PlayOffer<T>>): PlayOffer<T>? {
            val priced = offers.filter { it.phases.isNotEmpty() }
            val promotions = priced.filter { it.promoted }
            return promotions.firstOrNull { it.phases.first().amountMicros == 0L }
                ?: promotions.firstOrNull() ?: priced.firstOrNull { it.offerId == null } ?: priced.firstOrNull()
        }
    }
}

internal data class TariffPhase(val amountMicros: Long, val price: String, val period: String, val cycles: Int, val currencyCode: String) {
    constructor(phase: ProductDetails.PricingPhase) : this(
        phase.priceAmountMicros, phase.formattedPrice, phase.billingPeriod, phase.billingCycleCount, phase.priceCurrencyCode,
    )
}

class PlanOffer internal constructor(
    val plan: Plan,
    val details: ProductDetails,
    val price: String,
    val offerToken: String?,
    private val pricing: PlayOffer<ProductDetails.SubscriptionOfferDetails>? = null,
    private val lifetimeDetails: ProductDetails.OneTimePurchaseOfferDetails? = null,
) {
    val promoted get() = pricing?.promoted == true || lifetimeReference != null
    val monthlyEquivalent: String? get() {
        val annual = pricing?.renewal?.takeIf { plan == Plan.YEARLY } ?: return null
        val currency = java.util.Currency.getInstance(annual.currencyCode)
        val digits = currency.defaultFractionDigits.coerceAtLeast(0)
        val monthly = java.math.BigDecimal.valueOf(annual.amountMicros, 6)
            .divide(java.math.BigDecimal.valueOf(12), digits, java.math.RoundingMode.HALF_UP)
        return java.text.NumberFormat.getCurrencyInstance().apply {
            this.currency = currency
            minimumFractionDigits = digits
            maximumFractionDigits = digits
        }.format(monthly)
    }
    private val lifetimeReference: String? get() {
        val option = lifetimeDetails ?: return null
        val regular = option.fullPriceMicros?.takeIf { it > option.priceAmountMicros } ?: return null
        val code = java.util.Currency.getInstance(option.priceCurrencyCode)
        return java.text.NumberFormat.getCurrencyInstance().apply {
            currency = code
            minimumFractionDigits = code.defaultFractionDigits.coerceAtLeast(0)
            maximumFractionDigits = minimumFractionDigits
        }.format(java.math.BigDecimal.valueOf(regular, 6))
    }
    val trial get() = promoted && pricing?.phases?.firstOrNull()?.amountMicros == 0L
    val initialPrice get() = if (trial) t("store.free", "Free")
        else pricing?.takeIf { it.promoted }?.phases?.first()?.price ?: price
    val referencePrice: String? get() = lifetimeReference ?: price.takeIf {
        pricing?.let { offer -> offer.promoted && (trial || (offer.phases.first().period == offer.renewal.period &&
            offer.phases.first().amountMicros < offer.renewal.amountMicros)) } == true
    }

    private fun duration(phase: TariffPhase, cycles: Int = 1): String {
        val period = Period.parse(phase.period)
        val measure = when {
            period.years > 0 -> Measure(period.years * cycles, MeasureUnit.YEAR)
            period.months > 0 -> Measure(period.months * cycles, MeasureUnit.MONTH)
            phase.period.endsWith("W") -> Measure(period.days / 7 * cycles, MeasureUnit.WEEK)
            else -> Measure(period.days * cycles, MeasureUnit.DAY)
        }
        return MeasureFormat.getInstance(java.util.Locale.getDefault(), MeasureFormat.FormatWidth.WIDE).format(measure)
    }

    fun terms(): String {
        val offer = pricing ?: return t("store.noRenewal", "No renewal")
        val period = duration(offer.renewal)
        if (offer.introductory.isEmpty()) return t("store.recurringPrice", "%@ every %@. Auto-renews. Cancel anytime.", price, period)
        val stages = offer.introductory.map { phase ->
            val total = duration(phase, phase.cycles.coerceAtLeast(1))
            when {
                phase.amountMicros == 0L -> t("store.offerFree", "%@ free", total)
                phase.cycles > 1 -> t("store.offerInstallments", "%@ every %@ for %@", phase.price, duration(phase), total)
                else -> t("store.offerUpfront", "%@ for %@", phase.price, total)
            }
        }
        return (stages + t("store.offerRenewal", "Then %@ every %@. Auto-renews. Cancel anytime.", price, period)).joinToString(". ")
    }


}

internal data class IndividualAccess(val products: Set<String> = emptySet()) {
    val lifetime get() = Plan.LIFETIME.productId in products
    val subscription get() = Plan.MONTHLY.productId in products
    fun canPurchase(plan: Plan, current: Plan? = null): Boolean {
        if (lifetime) return false
        if (!subscription || plan.isLifetime) return true
        return current != null && !current.isLifetime && plan != current
    }
}

class Billing(private val context: Context) : PurchasesUpdatedListener {
    companion object {
        @Volatile private var instance: Billing? = null
        fun shared(context: Context): Billing = instance ?: synchronized(this) {
            instance ?: Billing(context.applicationContext).also { instance = it }
        }
    }
    var purchaseToken by mutableStateOf<String?>(null); private set
    var ownedProduct: String? = null; private set
    var offers by mutableStateOf<List<PlanOffer>>(emptyList()); private set
    private var access by mutableStateOf(IndividualAccess())
    var autoRenewing by mutableStateOf<Set<String>>(emptySet()); private set
    var isLoading by mutableStateOf(false); private set
    var isPurchasing by mutableStateOf(false); private set
    var hasChecked by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    private val scope = MainScope()
    private val connectionMutex = Mutex()
    private val purchasesMutex = Mutex()
    var isRestoring by mutableStateOf(false); private set

    private val client = BillingClient.newBuilder(context).setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection().build()

    val hasLifetime: Boolean get() = access.lifetime
    val hasSubscription: Boolean get() = access.subscription

    internal var subscriptionPeriod by mutableStateOf<SubscriptionPeriod?>(null)
        private set
    var receiptRevision by mutableStateOf(0)
        private set

    internal suspend fun refreshPeriod(token: String) {
        val period = readSubscriptionPeriod(token) ?: return
        if (purchaseToken == token && hasSubscription && !hasLifetime) subscriptionPeriod = period
    }

    val currentPlan: Plan? get() = if (hasLifetime) Plan.LIFETIME else subscriptionPeriod
        ?.takeIf { it.end.isAfter(java.time.Instant.now()) }?.plan

    fun canPurchase(plan: Plan): Boolean = access.canPurchase(plan, currentPlan)

    private suspend fun connect(): Boolean = connectionMutex.withLock {
        if (client.isReady) return@withLock true
        withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { continuation ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                            Log.w("BrassPawnBilling", "Play Billing setup: code=${result.responseCode}")
                        }
                        if (continuation.isActive) continuation.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                    }
                    override fun onBillingServiceDisconnected() {
                        if (continuation.isActive) continuation.resume(false)
                    }
                })
            }
        } ?: false
    }

    private suspend fun queryProduct(productId: String, type: String): List<ProductDetails> {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(productId)
            .setProductType(type)
            .build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        return suspendCancellableCoroutine { continuation ->
            client.queryProductDetailsAsync(params) { result, catalog ->
                if (result.responseCode != BillingClient.BillingResponseCode.OK || catalog.productDetailsList.isEmpty()) {
                    Log.w("BrassPawnBilling", "Play catalog $productId: code=${result.responseCode}, unfetched=${catalog.unfetchedProductList.map { it.statusCode }}")
                }
                if (continuation.isActive) continuation.resume(catalog.productDetailsList)
            }
        }
    }

    fun reload() = scope.launch {
        if (isLoading) return@launch
        isLoading = true
        try {
            if (!connect()) {
                offers = emptyList()
                return@launch
            }
            val subs = queryProduct(Plan.MONTHLY.productId, BillingClient.ProductType.SUBS)
            val once = queryProduct(Plan.LIFETIME.productId, BillingClient.ProductType.INAPP)
            offers = Plan.entries.mapNotNull { plan ->
                if (plan.isLifetime) {
                    val details = once.firstOrNull { it.productId == plan.productId } ?: return@mapNotNull null
                    val options = details.oneTimePurchaseOfferDetailsList ?: listOfNotNull(details.oneTimePurchaseOfferDetails)
                    val price = options.filter { it.rentalDetails == null && it.preorderDetails == null }
                        .minByOrNull { it.priceAmountMicros } ?: return@mapNotNull null
                    PlanOffer(plan, details, price.formattedPrice, price.offerToken, lifetimeDetails = price)
                } else {
                    val details = subs.firstOrNull { it.productId == plan.productId } ?: return@mapNotNull null
                    val candidates = details.subscriptionOfferDetails.orEmpty().filter { it.basePlanId == plan.basePlan }
                    val offer = PlayOffer.select(candidates.map { candidate ->
                        PlayOffer(candidate, candidate.offerId, candidate.pricingPhases.pricingPhaseList.map(::TariffPhase))
                    }) ?: return@mapNotNull null
                    PlanOffer(plan, details, offer.renewal.price, offer.source.offerToken, offer)
                }
            }
            refreshPurchases()
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            offers = emptyList()
            message = t("store.unavailable", "The store is unavailable right now. Please try again.")
        } finally { isLoading = false; hasChecked = true }
    }

    private suspend fun refreshPurchases(): Boolean = purchasesMutex.withLock {
        if (!connect()) return@withLock false
        val purchases = mutableListOf<Purchase>()
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build())
            if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return@withLock false
            purchases += result.purchasesList
        }
        val owned = mutableSetOf<String>()
        val renewing = mutableSetOf<String>()
        for (purchase in purchases) {
            if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED || purchase.isSuspended) continue
            val known = purchase.products.filter { id -> Plan.entries.any { it.productId == id } }
            if (known.isEmpty()) continue
            owned += known
            if (purchase.isAutoRenewing) renewing += known
            if (!purchase.isAcknowledged) {
                client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build())
            }
        }
        val verified = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isSuspended }
        val product = listOf(Plan.LIFETIME.productId, Plan.MONTHLY.productId).firstOrNull { it in owned }
        ownedProduct = product
        val token = verified.firstOrNull { product in it.products }?.purchaseToken
        if (purchaseToken != token) subscriptionPeriod = null
        purchaseToken = token
        access = IndividualAccess(owned)
        autoRenewing = renewing
        hasChecked = true
        true
    }

    val hasAccess: Boolean get() = hasLifetime || hasSubscription || com.artesoft.brasspawn.online.ReviewSession.access != null

    fun purchase(activity: Activity, offer: PlanOffer) {
        if (isLoading || isPurchasing || isRestoring || offer !in offers || !canPurchase(offer.plan)) return
        val params = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(offer.details)
        offer.offerToken?.let(params::setOfferToken)
        val flow = BillingFlowParams.newBuilder()
        if (hasSubscription && !offer.plan.isLifetime) {
            val token = purchaseToken ?: return
            flow.setSubscriptionUpdateParams(BillingFlowParams.SubscriptionUpdateParams.newBuilder().setOldPurchaseToken(token).build())
            params.setSubscriptionProductReplacementParams(SubscriptionProductReplacementParams.newBuilder()
                .setOldProductId(offer.plan.productId)
                .setReplacementMode(SubscriptionProductReplacementParams.ReplacementMode.WITHOUT_PRORATION).build())
        }
        isPurchasing = true
        val result = client.launchBillingFlow(activity, flow.setProductDetailsParamsList(listOf(params.build())).build())
        if (result.responseCode != BillingClient.BillingResponseCode.OK) { isPurchasing = false; message = result.debugMessage.ifEmpty { null } }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        isPurchasing = false
        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
            subscriptionPeriod = null
            receiptRevision++
        }
        refreshOnResume()
    }

    fun refreshOnResume() = scope.launch {
        try { refreshPurchases() }
        catch (error: kotlinx.coroutines.CancellationException) { throw error }
        catch (_: Exception) { /* Retain the last successful entitlement check. */ }
    }

    fun restore() = scope.launch {
        if (isRestoring || isPurchasing) return@launch
        isRestoring = true
        try {
            val restored = refreshPurchases()
            message = if (restored && hasAccess) t("store.restored", "Purchases restored.") else if (restored) t("store.playNothingToRestore", "No purchases found in Google Play.") else t("store.unavailable", "The store is unavailable right now. Please try again.")
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            message = t("store.unavailable", "The store is unavailable right now. Please try again.")
        } finally {
            isRestoring = false
        }
    }

    fun manageIntent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions?package=${context.packageName}"))
    fun redeemIntent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/redeem"))
}
