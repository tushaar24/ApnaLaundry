package com.dailyworks.apnalaundry.ui.screens.paywall

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.dailyworks.apnalaundry.AppGraph
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.ui.theme.Tokens
import org.koin.compose.koinInject

private enum class Access { OPEN, LIMIT }

/**
 * Wraps the New order screen. Within the free orders, or with a plan, it's just [content];
 * after that, the "free orders are finished" page (iOS: no purchase — see [PaywallScreen]),
 * then [content] once a plan is found. ✕ / Back leave New order.
 *
 * Decides from the local DB + the plan saved in Prefs ([AppGraph.orderAllowed]) — no
 * network wait; when that says no, the saved plan is refreshed in the background in case
 * it was bought on Android or the website since.
 */
@Composable
fun OrderLimitGate(onBack: () -> Unit, content: @Composable () -> Unit) {
    // Staff: a shop worked as staff never shows the limit (the owner pays).
    if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.isStaff) { content(); return }
    val graph: AppGraph = koinInject()
    var access by remember { mutableStateOf<Access?>(null) }
    var made by remember { mutableIntStateOf(0) }
    var limit by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        made = graph.repo.freeLimitOrderCount()
        limit = graph.prefs.current.freeOrders
        if (graph.orderAllowed()) { access = Access.OPEN; return@LaunchedEffect }
        access = Access.LIMIT
        Analytics.freeOrdersOverShown(made)
        graph.refreshBilling()
        limit = graph.prefs.current.freeOrders
        if (graph.orderAllowed()) access = Access.OPEN
    }

    when (access) {
        // Local reads — a blink, not a loader.
        null -> Box(Modifier.fillMaxSize().background(Tokens.Bg))
        Access.OPEN -> content()
        Access.LIMIT -> PaywallScreen(
            onClose = onBack,
            onDone = { access = Access.OPEN },
            from = "free_orders",
            orders = made,
            freeOrders = limit,
        )
    }
}
