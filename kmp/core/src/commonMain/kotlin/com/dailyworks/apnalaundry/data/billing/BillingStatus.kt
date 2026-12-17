package com.dailyworks.apnalaundry.data.billing

import com.dailyworks.apnalaundry.data.DEFAULT_FREE_ORDERS
import kotlinx.serialization.Serializable

// The part of GET /api/laundry/billing/status the iOS app reads (port of the Android app's
// BillingModels). Buying a plan isn't in the iOS app yet (an App Store app must sell it
// through Apple's In-App Purchase): it only respects the free-order allowance and a plan
// bought on Android or the website.

@Serializable
data class BillingSubscriptionDto(
    val status: String = "",
    val rawStatus: String? = null,
    val currentEnd: String? = null,
    val chargeAt: String? = null,
    /** "annual" | "monthly" (Settings shows which plan). */
    val plan: String? = null,
    val trialAmount: Int = 0,
    val paidCount: Int = 0,
) {
    /** The day a cancelled plan stops working (Android's accessUntil). */
    val accessUntil: String?
        get() = if (trialAmount > 0 && paidCount == 0) chargeAt ?: currentEnd else currentEnd ?: chargeAt

    val stopped: Boolean
        get() = status == "cancelled" || status == "paused" || rawStatus == "cancelled" || rawStatus == "paused"
}

@Serializable
data class BillingStatus(
    val success: Boolean = false,
    val paywallDue: Boolean = false,
    val hasActiveSubscription: Boolean = false,
    val freeOrders: Int = DEFAULT_FREE_ORDERS,
    val subscription: BillingSubscriptionDto? = null,
) {
    /** Cancelled (or paused) but still inside the period it already paid for. */
    val inCancelGrace: Boolean get() = subscription?.stopped == true && !paywallDue

    /** May make orders: an active plan, or a cancelled one still in its paid period. */
    val hasAccess: Boolean get() = hasActiveSubscription || inCancelGrace
}
