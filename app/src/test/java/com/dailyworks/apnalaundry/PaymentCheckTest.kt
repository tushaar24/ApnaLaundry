package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.data.billing.BillingStatus
import com.dailyworks.apnalaundry.data.billing.activeWithin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checkout closed without a success: the server decides whether the payment failed. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentCheckTest {

    private val active = BillingStatus(hasActiveSubscription = true)
    private val notYet = BillingStatus(hasActiveSubscription = false)

    // Super Shine, 23 Dec 2026: the plan was active 4 s before the app said "didn't go through".
    @Test fun alreadyActiveIsAnsweredAtOnce() = runTest {
        assertEquals(active, activeWithin { active })
        assertEquals(0, currentTime)
    }

    // The slowest of the 11 full-price cases: active 6 s after Checkout closed.
    @Test fun activeSixSecondsLaterIsFound() = runTest {
        assertEquals(active, activeWithin { if (currentTime >= 6_000) active else notYet })
    }

    @Test fun neverActiveEndsAfterTenSeconds() = runTest {
        assertNull(activeWithin { notYet })
        assertEquals(10_000, currentTime)
    }

    @Test fun aFailedCallIsAskedAgain() = runTest {
        var calls = 0
        assertEquals(active, activeWithin { if (++calls == 1) error("no internet") else active })
    }

    @Test fun aHangingCallDoesNotHoldTheOwner() = runTest {
        assertNull(activeWithin { awaitCancellation() })
        assertTrue(currentTime <= 10_000)
    }
}
