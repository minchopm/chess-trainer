package com.artesoft.brasspawn.data

import org.junit.Assert.*
import org.junit.Test

class BillingTest {
    private fun phase(cents: Int, cycles: Int = 0) =
        TariffPhase(cents * 10_000L, cents.toString(), "P1M", cycles, "USD")

    @Test fun discountIsSelectedOverStandardRenewal() {
        val renewal = phase(399)
        val base = PlayOffer("base", null, listOf(renewal))
        val discounted = PlayOffer("discount", "intro", listOf(phase(199, 3), renewal))
        assertEquals(discounted, PlayOffer.select(listOf(base, discounted)))
        assertEquals(renewal, discounted.renewal)
        assertEquals(3, discounted.introductory.single().cycles)
    }

    @Test fun trialRetainsItsPaidIntroAndRenewalPhases() {
        val renewal = phase(399)
        val paid = PlayOffer("paid", "intro", listOf(phase(99, 1), renewal))
        val trial = PlayOffer("trial", "trial", listOf(phase(0, 1), phase(199, 2), renewal))
        assertEquals(trial, PlayOffer.select(listOf(paid, trial)))
        assertEquals(2, trial.introductory.size)
        assertNull(PlayOffer.select(listOf(PlayOffer("empty", null, emptyList()))))
    }

    @Test fun eitherProductUnlocksProAndLifetimeIsPermanent() {
        val owned = IndividualAccess(setOf(Plan.LIFETIME.productId))
        assertTrue(owned.lifetime)
        assertFalse(owned.canPurchase(Plan.YEARLY))
        val subscriber = IndividualAccess(setOf(Plan.MONTHLY.productId))
        assertTrue(subscriber.subscription)
        assertTrue(subscriber.canPurchase(Plan.LIFETIME))
        assertFalse(subscriber.canPurchase(Plan.YEARLY))
        assertFalse(subscriber.canPurchase(Plan.YEARLY, current = Plan.YEARLY))
        assertTrue(subscriber.canPurchase(Plan.MONTHLY, current = Plan.YEARLY))
        assertFalse(owned.canPurchase(Plan.MONTHLY, current = Plan.YEARLY))
    }
}
