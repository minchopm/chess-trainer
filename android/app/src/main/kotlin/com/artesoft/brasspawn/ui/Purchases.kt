package com.artesoft.brasspawn.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.artesoft.brasspawn.data.*

private fun Plan.label() = when (this) {
    Plan.MONTHLY -> t("store.monthly", "Monthly")
    Plan.YEARLY -> t("store.yearly", "Yearly")
    Plan.LIFETIME -> t("store.lifetimeUnlock", "One-off unlock")
}

private fun Plan.period() = when (this) {
    Plan.MONTHLY -> t("store.perMonthShort", "per month")
    Plan.YEARLY -> t("store.perYearShort", "per year")
    Plan.LIFETIME -> t("store.onceShort", "once")
}

private fun Modifier.purchasePlate(cut: Dp, fill: Color, edge: Color, end: Color = fill): Modifier {
    val shape = BrassPlateShape(cut)
    return clip(shape).background(Brush.linearGradient(listOf(fill, end))).border(.85.dp, edge, shape)
}

@Composable
fun Purchases(navigator: Navigator, reason: String? = navigator.purchaseReason) {
    val context = LocalContext.current
    val store = Billing.shared(context)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var choice by rememberSaveable { mutableStateOf(Plan.YEARLY) }
    val offer = store.offers.firstOrNull { it.plan == choice }
    val token = store.purchaseToken.takeIf { store.hasSubscription && !store.hasLifetime }
    LaunchedEffect(store, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { store.reload().join() }
    }
    LaunchedEffect(token, lifecycle, store.receiptRevision) {
        if (token != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { store.refreshPeriod(token) }
    }
    LaunchedEffect(store.offers.map { it.plan }, store.currentPlan, store.hasSubscription) {
        if (offer == null || !store.canPurchase(choice)) {
            listOf(Plan.YEARLY, Plan.MONTHLY, Plan.LIFETIME).firstOrNull { plan ->
                store.canPurchase(plan) && store.offers.any { it.plan == plan }
            }?.let { choice = it }
        }
    }
    fun launch(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { store.message = t("store.unavailable", "The store is unavailable right now. Please try again.") }
    }
    val support = t("store.support", "Support Brass Pawn")
    val busy = store.isPurchasing || store.isRestoring
    Screen(t("store.purchases", "Purchases"), navigator::back, maxWidth = readingWidth, subtitle = support) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (store.hasAccess) {
                OwnedPlanCard(store.currentPlan, store.subscriptionPeriod?.end, Plan.MONTHLY.productId in store.autoRenewing)
            }
            OfferCard(reason ?: support, choice, offer)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Plan.entries.forEach { plan ->
                    PlanRow(plan, store.offers.firstOrNull { it.plan == plan }, selected = choice == plan,
                        current = plan == store.currentPlan) { choice = plan }
                }
            }
            if (offer == null && !store.hasLifetime) {
                if (store.isLoading) {
                    Body(t("store.loadingPrices", "Loading prices…"), size = 13, color = Theatre.ivoryDim)
                } else {
                    Body(t("store.unavailable", "The store is unavailable right now. Please try again."), size = 13, color = Theatre.ivoryDim)
                    ChipButton(t("store.tryAgain", "Try again"), Modifier.fillMaxWidth(), enabled = !busy) { store.reload() }
                }
            } else if (offer != null && store.canPurchase(choice)) {
                val action = when {
                    choice.isLifetime -> t("store.unlock", "Unlock forever")
                    store.hasSubscription -> t("store.changePlan", "Change plan")
                    else -> t("store.subscribe", "Subscribe")
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .brassButton(BrassPlateShape(10.dp), true, false, !busy && !store.isLoading) { store.purchase(context as Activity, offer) }
                    .padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(action, Modifier.weight(1f), size = 12, color = Theatre.brassHot, maxLines = 2)
                    Body(offer.initialPrice, style = LocalFaces.current.figures(14, Theatre.brassHot))
                }
            }
            StoreAction("giftcard", t("store.redeemCode", "Redeem Offer Code")) { launch(store.redeemIntent()) }
            if (store.hasSubscription && !store.hasLifetime && choice.isLifetime) {
                Body(t("store.lifetimeWhileSubscribed", "The one-off unlock does not cancel your subscription. Cancel it under Manage subscription."), size = 13, color = Theatre.ivoryDim)
            }
            store.message?.let { Body(it, size = 13, color = Theatre.ivoryDim) }
            Body(t("store.playRenewalTerms", "Monthly and yearly plans renew automatically until you cancel in Google Play. The one-off unlock is a single payment."), size = 12, color = Theatre.ivoryDim)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoreAction("arrow.counterclockwise", t("store.restore", "Restore purchases"), Modifier.weight(1f), enabled = !busy) { store.restore() }
                    StoreAction("creditcard", t("store.manage", "Manage subscription"), Modifier.weight(1f), enabled = !busy) { launch(store.manageIntent()) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoreAction("lock.shield", t("store.privacy", "Privacy Policy"), Modifier.weight(1f)) { launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://brasspawn.com/privacy"))) }
                    StoreAction("doc.text", t("store.terms", "Terms of Use"), Modifier.weight(1f)) { launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://brasspawn.com/terms"))) }
                }
            }
            StoreAction("doc.text", t("settings.about", "About & licence"), forward = true) { navigator.open(Destination.ABOUT) }
        }
    }
}

@Composable
private fun OfferCard(title: String, plan: Plan, offer: PlanOffer?) {
    Column(Modifier.fillMaxWidth().purchasePlate(14.dp, Theatre.ink4, Theatre.brassDeep.copy(alpha = .62f), Theatre.ink2).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Body(title, style = LocalFaces.current.body(20, weight = FontWeight.SemiBold))
                Body(plan.label(), size = 12, color = Theatre.brass)
                offer?.details?.description?.takeIf { it.isNotBlank() }?.let { Body(it, size = 11, color = Theatre.ivoryDim) }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (plan.isLifetime) offer?.referencePrice?.let {
                    Body(it, style = LocalFaces.current.figures(12, Theatre.ivoryDim).copy(
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough))
                }
                Body(offer?.price ?: "—", style = LocalFaces.current.figures(22, Theatre.brassHot).copy(fontWeight = FontWeight.SemiBold))
                Body(plan.period(), size = 11, color = Theatre.ivoryDim)
            }
        }
        if (offer?.promoted == true) OfferTerms(offer)
        Body(t("store.supportBody", "Pro unlocks the training and supports Brass Pawn."), size = 13, color = Theatre.ivoryDim)
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Theatre.ruleSoft))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                "infinity" to t("store.unlimitedPuzzles", "Unlimited tactics puzzles"),
                "timer" to t("store.unlimitedRush", "Unlimited Rush runs"),
                "square.grid.3x3.middle.filled" to t("store.unlimitedRest", "Unlimited positional, endgame and Guess the Elo training"),
                "camera.viewfinder" to t("store.aiBoardScans", "Up to 100 AI board scans a day from camera or photos"),
                "doc.text" to t("store.premiumArticles", "Full Premium Articles archive"),
                "play.rectangle" to t("store.playOnStories", "Play on from any story in Today"),
            ).forEach { (symbol, text) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BrassIcon(symbol, 22.dp)
                    Body(text, size = 15)
                }
            }
        }
    }
}

@Composable
private fun OfferTerms(offer: PlanOffer) {
    val terms = if (offer.plan.isLifetime) t("store.onceOnly", "%@ once. No subscription, no renewal.", offer.initialPrice)
        else t("store.introOffer", "Introductory offer") + " · " + offer.terms()
    Body(terms, size = 12, color = Theatre.brassHot)
}

@Composable
private fun PlanRow(plan: Plan, offer: PlanOffer?, selected: Boolean, current: Boolean, onSelect: () -> Unit) {
    val color = if (selected) Theatre.brassHot else Theatre.ivory
    val outline = when {
        current -> Theatre.good.copy(alpha = .8f)
        selected -> Theatre.brassHot.copy(alpha = .82f)
        else -> Theatre.brassDeep.copy(alpha = .42f)
    }
    Column(Modifier.fillMaxWidth().purchasePlate(9.dp, if (selected) Theatre.ink4 else Theatre.ink3, outline, Theatre.ink2)
        .selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Body(plan.label(), Modifier.weight(1f), style = LocalFaces.current.body(15, color, FontWeight.SemiBold))
            Column(horizontalAlignment = Alignment.End) {
                if (plan.isLifetime) offer?.referencePrice?.let {
                    Body(it, style = LocalFaces.current.figures(12, Theatre.ivoryDim).copy(
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough))
                }
                Body(offer?.price ?: "—", style = LocalFaces.current.figures(18, color).copy(fontWeight = FontWeight.SemiBold))
            }
        }
        offer?.details?.description?.takeIf { it.isNotBlank() }?.let { Body(it, size = 12, color = Theatre.ivoryDim) }
        val renewal = if (plan.isLifetime) t("store.noRenewal", "No renewal") else t("store.renews", "Renews automatically")
        val monthly = offer?.monthlyEquivalent
        Body(if (monthly == null) renewal else t("store.perMonthEquivalent", "%@ a month", monthly) + " · " + renewal, size = 11, color = Theatre.ivoryFaint)
        if (offer?.promoted == true) OfferTerms(offer)
        if (current) Body(t("store.currentPlan", "Current plan"), size = 11, color = Theatre.good)
    }
}

@Composable
private fun StoreAction(icon: String, title: String, modifier: Modifier = Modifier, enabled: Boolean = true, forward: Boolean = false, action: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp)
        .purchasePlate(if (forward) 9.dp else 7.dp, if (forward) Theatre.ink3 else Theatre.ink2, Theatre.brassDeep.copy(alpha = .42f))
        .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        BrassIcon(icon, 18.dp)
        Body(title, Modifier.weight(1f), size = if (forward) 15 else 12, color = if (forward) Theatre.ivory else Theatre.ivoryDim)
        if (forward) BrassIcon("chevron.forward", 12.dp)
    }
}

@Composable
internal fun OwnedPlanCard(plan: Plan?, end: java.time.Instant?, renews: Boolean) {
    val detail = when {
        plan == Plan.LIFETIME -> t("store.lifetimeOwned", "Yours for good. Thank you for supporting Brass Pawn.")
        end != null && end.isAfter(java.time.Instant.now()) -> {
            val locale = java.util.Locale.forLanguageTag(Strings.language)
            val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, locale).format(java.util.Date.from(end))
            if (renews) t("store.renewsOn", "Renews on %@", date) else t("store.endsOn", "Ends on %@", date)
        }
        renews -> t("store.renews", "Renews automatically")
        else -> null
    }
    Column(Modifier.fillMaxWidth().purchasePlate(12.dp, Theatre.ink3, Theatre.good.copy(alpha = .7f)).padding(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BrassIcon("checkmark.seal.fill", 22.dp)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Label(t("store.yourPlan", "Your plan"))
                Body(plan?.label() ?: t("store.title", "Brass Pawn Pro"), size = 20)
                detail?.let { Body(it, size = 13, color = Theatre.ivoryDim) }
            }
        }
    }
}

@Composable
fun ScanButton(navigator: Navigator, modifier: Modifier = Modifier, fromSetup: Boolean = false) {
    val context = LocalContext.current
    ChipButton(if (fromSetup) t("play.scanBoard", "Scan a board from photo") else t("board.scanPhoto", "Scan board"),
        modifier, primary = !fromSetup, icon = if (fromSetup) "camera.viewfinder" else null) {
        navigator.requestBoardScan(context)
    }
}
