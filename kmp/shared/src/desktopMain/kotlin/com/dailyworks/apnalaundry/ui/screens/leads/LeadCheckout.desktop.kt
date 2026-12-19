package com.dailyworks.apnalaundry.ui.screens.leads

/** Desktop (development only): no payment UI; the sheets show "Payments aren't available". */
actual object LeadCheckout {
    actual val available: Boolean = false
    actual fun launchOrder(keyId: String, orderId: String, amountPaise: Int, description: String, contact: String?, onResult: (LeadCheckoutResult) -> Unit) {
        onResult(LeadCheckoutResult.Failure(2, "not available on desktop"))
    }
}
