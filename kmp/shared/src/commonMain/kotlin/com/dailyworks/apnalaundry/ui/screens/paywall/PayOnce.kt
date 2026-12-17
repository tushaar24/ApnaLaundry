package com.dailyworks.apnalaundry.ui.screens.paywall

import com.dailyworks.apnalaundry.platform.Context

// iOS port: Android's "Pay once — no AutoPay" link (the website's payment page) is gone —
// an iPhone app may not point to paying elsewhere (App Store rule 3.1.1). Only the
// browser helper Settings uses stays.

/** Opens [url] in the phone's browser (nothing happens if it can't). */
internal fun openInBrowser(context: Context, url: String) {
    context.openUrl(url)
}
