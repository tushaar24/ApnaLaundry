package com.dailyworks.apnalaundry.ui.components

import com.dailyworks.apnalaundry.core.urlEncode
import com.dailyworks.apnalaundry.platform.Context
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.ui.screens.bill.openWhatsApp

/**
 * MyLaundry support (owner, 10 Nov 2026): calls go to the Vobiz number (it rings the support
 * team's phones), WhatsApp stays on the MyLaundry WhatsApp number. The two differ, so the app
 * shows neither — just "Call us" / "WhatsApp us".
 */
const val SUPPORT_CALL_PHONE = "9240954178"
const val SUPPORT_WHATSAPP_PHONE = "9886788977"

/** Opens the dialer with the support number typed in. */
fun callSupport(context: Context) {
    context.dial("+91$SUPPORT_CALL_PHONE")
}

/** Opens a WhatsApp chat with support, a "need help" message typed in. */
fun whatsAppSupport(context: Context, shopName: String) {
    val text = if (shopName.isNotBlank()) tr("Hi, I need help with the MyLaundry app. Shop: {shop}", "shop" to shopName)
    else tr("Hi, I need help with the MyLaundry app.")
    openWhatsApp(context, "https://wa.me/91$SUPPORT_WHATSAPP_PHONE?text=" + urlEncode(text))
}
