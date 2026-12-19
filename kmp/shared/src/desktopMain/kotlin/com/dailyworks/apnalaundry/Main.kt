package com.dailyworks.apnalaundry

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

/**
 * Development only: the iOS app's screens in a phone-sized desktop window
 * (`./gradlew :shared:run`), against the production backend like the app. Data goes to
 * ~/.mylaundry-dev (or MYLAUNDRY_DATA_DIR).
 */
fun main() {
    // MYLAUNDRY_DEMO=1: a signed-in sample shop on this computer only (no server), to look at the screens.
    if (System.getenv("MYLAUNDRY_DEMO") == "1") kotlinx.coroutines.runBlocking {
        appGraph.repo.ensureSeeded("9000000000")
        appGraph.prefs.edit { it.copy(loggedIn = true, setupDone = true, userPhone = "9000000000", language = "en", assistantOn = true) }
    }
    // MYLAUNDRY_DEMO_LEADS=1 (with MYLAUNDRY_DEMO): Get customers turned on, with sample leads.
    if (System.getenv("MYLAUNDRY_DEMO") == "1" && System.getenv("MYLAUNDRY_DEMO_LEADS") == "1") seedDemoLeads()
    // MYLAUNDRY_OPEN=<link>: open the app on a link, as iOS's .onOpenURL does (e.g. mylaundry://leads).
    System.getenv("MYLAUNDRY_OPEN")?.let { com.dailyworks.apnalaundry.push.DeepLinks.offer(it) }
    runApp()
}

private fun seedDemoLeads() {
    appGraph.prefs.edit { it.copy(leadsEnabled = true) }
    val now = System.currentTimeMillis()
    fun iso(ms: Long) = kotlin.time.Instant.fromEpochMilliseconds(ms).toString()
    appGraph.leads.seedForDemo(
        com.dailyworks.apnalaundry.data.leads.LeadsScreenWire(
            success = true,
            wallet = com.dailyworks.apnalaundry.data.leads.WalletWire(balancePaise = 25000),
            config = com.dailyworks.apnalaundry.data.leads.LeadsConfigWire(razorpayConfigured = true),
            gbp = com.dailyworks.apnalaundry.data.leads.GbpWire(status = "maps_link", mapsUrl = "https://maps.app.goo.gl/demo"),
            leads = listOf(
                com.dailyworks.apnalaundry.data.leads.LeadWire(
                    id = "demo1", status = "offered", customerName = "", customerPhone = "******3210", area = "Sector 21",
                    service = "Dry clean · 2 suits", note = "Wants pickup today evening", pricePaise = 6000,
                    expiresAt = iso(now + 42 * 60_000L), createdAt = iso(now - 5 * 60_000L),
                ),
                com.dailyworks.apnalaundry.data.leads.LeadWire(
                    id = "demo2", status = "paid", customerName = "Priya", customerPhone = "9876543210", area = "Green Park",
                    service = "Wash & iron", pricePaise = 5500, paidAt = iso(now - 26 * 3_600_000L), createdAt = iso(now - 27 * 3_600_000L),
                ),
                com.dailyworks.apnalaundry.data.leads.LeadWire(
                    id = "demo3", status = "expired", area = "Model Town", service = "Saree polish", pricePaise = 7000,
                    expiresAt = iso(now - 50 * 3_600_000L), createdAt = iso(now - 51 * 3_600_000L),
                ),
            ),
        ),
    )
}

private fun runApp() = application {
    Window(onCloseRequest = ::exitApplication, title = "MyLaundry (dev)", state = rememberWindowState(width = 400.dp, height = 860.dp)) {
        App()
    }
}
