package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.data.billing.BillingStatus
import com.dailyworks.apnalaundry.data.billing.BillingSubscriptionDto
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A paused AutoPay inside its paid period keeps access, like a cancelled one. */
class BillingGraceTest {

    private fun status(status: String, rawStatus: String? = null, paywallDue: Boolean = false) =
        BillingStatus(paywallDue = paywallDue, subscription = BillingSubscriptionDto(status = status, rawStatus = rawStatus))

    @Test fun cancelledIsGrace() = assertTrue(status("cancelled").hasAccess)

    @Test fun pausedIsGrace() = assertTrue(status("paused").hasAccess)

    @Test fun rawPausedIsGrace() = assertTrue(status("cancelled", rawStatus = "paused").inCancelGrace)

    // Older servers send no rawStatus: unchanged behaviour.
    @Test fun noRawStatusStillWorks() {
        assertTrue(status("cancelled", rawStatus = null).inCancelGrace)
        assertFalse(status("created", rawStatus = null).inCancelGrace)
    }

    @Test fun paywallDueEndsGrace() = assertFalse(status("paused", paywallDue = true).hasAccess)

    @Test fun otherStatusesAreNotGrace() = assertFalse(status("halted").inCancelGrace)
}
