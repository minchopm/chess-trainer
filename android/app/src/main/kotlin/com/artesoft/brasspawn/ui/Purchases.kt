package com.artesoft.brasspawn.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.*

private fun Plan.label() = when (this) {
    Plan.MONTHLY -> t("store.monthly", "Monthly")
    Plan.YEARLY -> t("store.yearly", "Yearly")
    Plan.LIFETIME -> t("store.lifetimeUnlock", "One-off unlock")
}

@Composable
fun Purchases(navigator: Navigator) {
    val context = LocalContext.current
    val store = Billing.shared(context)
    var choice by rememberSaveable { mutableStateOf(Plan.YEARLY) }
    LaunchedEffect(Unit) { store.reload() }
    val offer = store.offers.firstOrNull { it.plan == choice } ?: store.offers.firstOrNull()
    fun launch(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { store.message = t("store.unavailable", "The store is unavailable right now. Please try again.") }
    }
    Screen(t("store.purchases", "Purchases"), navigator::back, maxWidth = readingWidth) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (store.hasAccess) Panel(Modifier.fillMaxWidth()) {
                Label(t("store.currentPlan", "Current plan"))
                Body(if (store.hasLifetime) Plan.LIFETIME.label() else t("store.title", "Brass Pawn Pro"), size = 20)
                if (store.hasSubscription && Plan.MONTHLY.productId in store.autoRenewing)
                    Body(t("store.renews", "Renews automatically"), size = 13, color = Theatre.ivoryDim)
            }
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Body(t("store.support", "Support Brass Pawn"), Modifier.weight(1f), size = 21)
                    offer?.let { OfferPrice(it, selected = true) }
                }
                offer?.let { Body(it.plan.label(), color = Theatre.brass) }
                if (offer?.promoted == true) Body(offer.terms(), color = Theatre.brassHot)
                Spacer(Modifier.height(8.dp))
                Body(t("store.supportBody", "Pro unlocks the training and supports Brass Pawn."), size = 13, color = Theatre.ivoryDim)
                Spacer(Modifier.height(10.dp))
                listOf(
                    "infinity" to t("store.unlimitedPuzzles", "Unlimited tactics puzzles"),
                    "timer" to t("store.unlimitedRush", "Unlimited Rush runs"),
                    "square.grid.3x3.middle.filled" to t("store.unlimitedRest", "Unlimited positional, endgame and Guess the Elo training"),
                    "camera.viewfinder" to t("store.aiBoardScans", "Up to 100 AI board scans a day from camera or photos"),
                    "doc.text" to t("store.premiumArticles", "Full Premium Articles archive"),
                    "play.rectangle" to t("store.playOnStories", "Play on from any story in Today"),
                ).forEach { (symbol, text) ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BrassIcon(symbol, 20.dp)
                        Body(text, size = 14)
                    }
                }
            }
            for (item in store.offers) {
                val shape = CutCornerShape(12.dp)
                Panel(Modifier.fillMaxWidth().border(1.dp, if (offer == item) Theatre.brass else Theatre.rule, shape)
                    .selectable(offer == item, role = Role.RadioButton) { choice = item.plan }) {
                    Row(Modifier.fillMaxWidth()) {
                        Body(item.plan.label(), Modifier.weight(1f), size = 16)
                        OfferPrice(item, selected = offer == item)
                    }
                    if (item.details.description.isNotBlank()) Body(item.details.description, size = 13, color = Theatre.ivoryDim)
                    Body(item.terms(), size = 13, color = if (item.promoted) Theatre.brassHot else Theatre.ivoryDim)
                }
            }
            if (offer != null && store.canPurchase(offer.plan)) {
                val label = if (offer.plan.isLifetime) t("store.unlock", "Unlock forever") else t("store.subscribe", "Subscribe")
                ChipButton(label + " · " + offer.initialPrice, Modifier.fillMaxWidth(), primary = true, enabled = !store.isPurchasing) {
                    store.purchase(context as Activity, offer)
                }
            } else if (store.offers.isEmpty()) {
                Body(if (store.isLoading) t("store.loadingPrices", "Loading prices…") else t("store.unavailable", "The store is unavailable right now. Please try again."))
                ChipButton(t("store.tryAgain", "Try again"), enabled = !store.isLoading) { store.reload() }
            }
            ChipButton(t("store.redeemCode", "Redeem Offer Code"), Modifier.fillMaxWidth()) { launch(store.redeemIntent()) }
            Panel(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton(t("store.restore", "Restore purchases"), Modifier.weight(1f), icon = "arrow.counterclockwise", enabled = !store.isRestoring) { store.restore() }
                    ChipButton(t("store.manage", "Manage subscription"), Modifier.weight(1f), icon = "creditcard") { launch(store.manageIntent()) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton(t("store.privacy", "Privacy Policy"), Modifier.weight(1f), icon = "lock.shield") { launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://brasspawn.com/privacy"))) }
                    ChipButton(t("store.terms", "Terms of Use"), Modifier.weight(1f), icon = "doc.text") { launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/intl/en_us/about/play-terms/"))) }
                }
                Spacer(Modifier.height(8.dp))
                ChipButton(t("settings.about", "About & licence"), Modifier.fillMaxWidth(), icon = "doc.text") { navigator.open(Destination.ABOUT) }
            }
            store.message?.let { Body(it) }
        }
    }
}

@Composable
private fun OfferPrice(offer: PlanOffer, selected: Boolean) {
    Column(horizontalAlignment = Alignment.End) {
        offer.referencePrice?.let { regular ->
            Body(regular, style = LocalFaces.current.figures(12, Theatre.ivoryDim).copy(
                textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough))
        }
        Body(offer.initialPrice, size = 18, color = if (selected || offer.promoted) Theatre.brassHot else Theatre.ivory)
    }
}

@Composable
fun ScanButton(navigator: Navigator) {
    val billing = Billing.shared(LocalContext.current)
    ChipButton(t("board.scanPhoto", "Scan board")) {
        navigator.open(if (billing.hasAccess) Destination.SCAN else Destination.PURCHASES)
    }
}
