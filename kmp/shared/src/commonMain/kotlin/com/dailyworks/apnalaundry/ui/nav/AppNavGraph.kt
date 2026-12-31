package com.dailyworks.apnalaundry.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.currentBackStackEntryAsState
import com.dailyworks.apnalaundry.ui.screens.paywall.FirstOrderPaywall
import com.dailyworks.apnalaundry.ui.screens.paywall.HardTrialGate
import com.dailyworks.apnalaundry.ui.screens.paywall.PAYWALL_FREE1
import com.dailyworks.apnalaundry.ui.screens.paywall.PAYWALL_HARD_TRIAL
import com.dailyworks.apnalaundry.ui.tour.TourStage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.dailyworks.apnalaundry.data.AuthRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.screens.bill.BillScreen
import com.dailyworks.apnalaundry.ui.screens.customer.CombinedBillScreen
import com.dailyworks.apnalaundry.ui.screens.customer.CustomerScreen
import com.dailyworks.apnalaundry.ui.screens.customers.CustomersScreen
import com.dailyworks.apnalaundry.ui.screens.earnings.EarningsScreen
import com.dailyworks.apnalaundry.ui.screens.home.HomeScreen
import com.dailyworks.apnalaundry.ui.screens.login.LoginScreen
import com.dailyworks.apnalaundry.ui.screens.neworder.NewOrderScreen
import com.dailyworks.apnalaundry.ui.screens.order.OrderDetailScreen
import com.dailyworks.apnalaundry.ui.screens.onboarding.BillDesignScreen
import com.dailyworks.apnalaundry.ui.screens.paywall.OrderLimitGate
import com.dailyworks.apnalaundry.domain.StaffPermission
import com.dailyworks.apnalaundry.ui.screens.paywall.PaywallScreen
import com.dailyworks.apnalaundry.ui.screens.rates.RatesScreen
import com.dailyworks.apnalaundry.ui.screens.settings.SettingsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.push.DeepLinks
import com.dailyworks.apnalaundry.core.tr
import org.koin.compose.koinInject
import com.dailyworks.apnalaundry.AppGraph
import kotlinx.coroutines.delay
import androidx.savedstate.read

/**
 * The app's screens — the Android AppNavGraph, same routes and the same flow
 * (login → rates setup → home), without what iOS doesn't have yet
 * (leads, the assistant, push links, the paywall tests).
 */
private const val NAV_MS = 300
/** Back: linear so an edge-swipe tracks the finger 1:1 and the rest after release has no slow ease-out tail. */
private const val POP_MS = 250
/** Edge-swipe back: the finish after release takes (1 - progress) x this. */
private const val SWIPE_MS = 150

@Composable
fun AppNavGraph(navController: NavHostController, navigator: AppNavigator, shopVm: ShopViewModel) {
    val prefs: Prefs = koinInject()
    val graph: AppGraph = koinInject()
    val authRepo: AuthRepository = graph.auth
    val scope = rememberCoroutineScope()
    val loggedIn by prefs.loggedIn.collectAsStateWithLifecycle(initialValue = null)
    val setupDone by prefs.setupDone.collectAsStateWithLifecycle(initialValue = null)

    val li = loggedIn ?: return
    val sd = setupDone ?: return

    val start = remember {
        when {
            !li -> Routes.LOGIN
            !sd -> "rates/setup"
            else -> Routes.HOME
        }
    }

    // Keep the saved plan fresh (app start / login): the free-orders gate reads it.
    LaunchedEffect(li) { if (li) runCatching { graph.refreshBilling() } }
    // ---- A/B groups, contacts permission on the profile, the demo video link (Android AppNavGraph) ----
    // A/B groups (the guide, the first-customer flow): fetched at app start / right after login, while setup runs.
    LaunchedEffect(li) { if (li) { graph.experiments.restore(); graph.experiments.refresh() } }
    // Whether this phone lets the app read contacts, on the CleverTap profile (Contacts_Permission).
    LaunchedEffect(li) { if (li) Analytics.setContactsPermission(com.dailyworks.apnalaundry.platform.PhoneBook.granted()) }
    // The demo video link (server-set; saved, else the built-in one).
    LaunchedEffect(Unit) { graph.appConfig.refresh() }
    // ---- end ----
    // The assistant ("Ask" on Home): on only where the server says so (an older server: off).
    LaunchedEffect(li) { if (li) graph.assistantApi.refreshEnabled() }
    // Sync while the app is open.
    LaunchedEffect(li) { if (li) graph.startForegroundSync() else graph.stopForegroundSync() }
    // The session died (refresh token revoked): back to login. Local data is kept.
    LaunchedEffect(li) {
        if (!li && navController.currentDestination?.route?.let { it != Routes.LOGIN } == true) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
        }
    }

    // ---- multi-shop + staff (Android AppNavGraph) ----
    // Staff (1.0.20): a phone that is only staff has no account of its own — the owner's calls
    // (the shop list, experiments) would only get a 403.
    val shopsList by shopVm.shops.collectAsStateWithLifecycle()
    val staffOnly = shopsList.firstOrNull()?.staff != null
    // Where this phone works as staff (an owner can be added as staff too): app start / login.
    LaunchedEffect(li) { if (li) shopVm.refreshStaffContexts() }
    // The owner's shops from the server (and whether Staff is on for them): app start / login.
    LaunchedEffect(li) { if (li && !staffOnly) shopVm.refreshShops() }
    // Staff (1.0.20): a removed staff-only phone — its shop's data goes the moment the login ends.
    LaunchedEffect(li) { if (!li) authRepo.dropStaffShopIfLoggedOut() }
    // ---- end multi-shop + staff ----

    val shopState by shopVm.state.collectAsStateWithLifecycle()
    // An existing number whose shop didn't come down at login: wait for it, never the sample shop.
    var waitingForShop by remember { mutableStateOf(false) }
    val afterLogin: (AuthRepository.LoginOutcome?) -> Unit = { outcome ->
        scope.launch {
            if (outcome == AuthRepository.LoginOutcome.WAIT_FOR_SHOP) {
                waitingForShop = true
                while (authRepo.finishShopDownload() == null) delay(3_000)
                waitingForShop = false
            }
            if (prefs.setupDone.first()) navigator.toHomeAfterSetup() else navigator.toRatesSetup()
        }
    }
    val authVm: com.dailyworks.apnalaundry.ui.screens.login.AuthViewModel = koinInject()

    // ---- Get customers (leads) + links into the app (push / mylaundry://) — Android AppNavGraph ----
    // A push deep link (mylaundry://…): open its screen once the owner is in.
    val link by DeepLinks.pending.collectAsStateWithLifecycle()
    LaunchedEffect(link, li, sd) {
        if (link == null || !li || !sd) return@LaunchedEffect
        val t = DeepLinks.consume() ?: return@LaunchedEffect
        routeDeepLink(t, navigator, shopVm, prefs)
    }
    // The server's experiments.leads switch, this phone's push token, and a lead already waiting (Home's card).
    val leadsRepo: com.dailyworks.apnalaundry.data.leads.LeadsRepository = koinInject()
    val deviceRegistrar: com.dailyworks.apnalaundry.data.leads.DeviceRegistrar = koinInject()
    val leadsOn by prefs.leadsEnabled.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(li) { if (li) leadsRepo.refreshEnabled() }
    LaunchedEffect(li) { if (li) runCatching { deviceRegistrar.sync() } }
    LaunchedEffect(li, leadsOn) { if (li && leadsOn) leadsRepo.refresh() }
    LaunchedEffect(li) { if (!li) leadsRepo.clear() }
    // ---- end leads ----

    val access by shopVm.access.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess provides access) {
    Box(Modifier.fillMaxSize()) {
    // iOS-style push/pop: same 300 ms slide both ways, so the swipe-back finishes as fast as a tap forward
    // (the default 700 ms fade made the rest of a released back-swipe feel slow).
    NavHost(
        navController = navController,
        startDestination = start,
        enterTransition = { slideInHorizontally(tween(NAV_MS)) { it } },
        exitTransition = { slideOutHorizontally(tween(NAV_MS)) { -it / 3 } },
        popEnterTransition = { slideInHorizontally(tween(POP_MS, easing = LinearEasing)) { -it / 3 } },
        popExitTransition = { slideOutHorizontally(tween(POP_MS, easing = LinearEasing)) { it } },
        // The edge-swipe uses THESE (not popEnter/popExit): navigation-compose's iOS default is a 500 ms
        // linear slide, and after the finger lifts it plays the rest of that 500 ms at the same pace,
        // which is why the swipe finished slowly. Linear keeps the screen under the finger; the short
        // duration makes the finish after release (remaining fraction x SWIPE_MS) quick, like UIKit.
        predictivePopEnterTransition = { _ -> slideInHorizontally(tween(SWIPE_MS, easing = LinearEasing)) { -it / 3 } },
        predictivePopExitTransition = { _ -> slideOutHorizontally(tween(SWIPE_MS, easing = LinearEasing)) { it } },
    ) {
        composable(Routes.LOGIN) {
            LoginScreen(onLoggedIn = { afterLogin(authVm.ui.value.outcome) })
        }

        composable(
            Routes.RATES,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "setup" }),
        ) { entry ->
            val from = entry.str("from") ?: "setup"
            RatesScreen(
                shopVm = shopVm, from = from,
                onDone = {
                    if (from == "setup") {
                        scope.launch { prefs.setSetupDone(true) }
                        navigator.toHomeAfterSetup()
                    } else navigator.back()
                },
                onBack = { if (from == "setup") Unit else navigator.back() },
            )
        }

        composable(Routes.HOME) { HomeScreen(shopVm, navigator) }

        composable(
            Routes.ADD_SERVICE,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "new_order" }),
        ) {
            com.dailyworks.apnalaundry.ui.screens.rates.AddServiceSimplePage(
                existing = shopState.services,
                onAdd = { shopVm.upsertService(it); Analytics.serviceAdded(it.mode.name); navigator.back() },
                onBack = { navigator.back() },
            )
        }

        composable(
            Routes.CUSTOMERS,
            arguments = listOf(navArgument("filter") { type = NavType.StringType; defaultValue = "all" }),
        ) { entry ->
            CustomersScreen(shopVm, navigator, entry.str("filter") ?: "all")
        }

        composable(Routes.EARNINGS) { EarningsScreen(shopVm, navigator) }

        composable(Routes.SETTINGS) {
            SettingsScreen(shopVm, navigator, onLogout = { onFailed ->
                scope.launch {
                    // Pushes unsynced work first; refuses to log out (data would be lost) if that fails.
                    authRepo.logout()
                        .onSuccess { navigator.nav.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } } }
                        .onFailure { shopVm.showInfo(it.message ?: tr("Couldn't log out — try again")); onFailed() }
                }
            })
        }

        composable(
            Routes.NEW,
            arguments = listOf(
                navArgument("edit") { type = NavType.StringType; defaultValue = "-1" },
                navArgument("cust") { type = NavType.StringType; defaultValue = "" },
                navArgument("from") { type = NavType.StringType; defaultValue = "home" },
                navArgument("q") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val edit = entry.str("edit")?.toIntOrNull()?.takeIf { it > 0 }
            val cust = entry.str("cust")?.takeIf { it.isNotBlank() }
            val from = entry.str("from") ?: "home"
            val q = entry.str("q") ?: ""
            // Editing an existing order is never gated; a new one may need a plan.
            if (edit != null) NewOrderScreen(shopVm, navigator, editId = edit, presetCustId = cust, from = from, presetQuery = q)
            else OrderLimitGate(onBack = { navigator.back() }) {
                NewOrderScreen(shopVm, navigator, editId = null, presetCustId = cust, from = from, presetQuery = q)
            }
        }

        composable(
            Routes.BILL,
            arguments = listOf(
                navArgument("orderId") { type = NavType.IntType },
                navArgument("from") { type = NavType.StringType; defaultValue = "home" },
            ),
        ) { entry ->
            BillScreen(shopVm, navigator, orderId = entry.int("orderId"), from = entry.str("from") ?: "home")
        }

        composable(
            Routes.ORDER,
            arguments = listOf(
                navArgument("orderId") { type = NavType.IntType },
                navArgument("from") { type = NavType.StringType; defaultValue = "home" },
            ),
        ) { entry ->
            OrderDetailScreen(shopVm, navigator, orderId = entry.int("orderId"), from = entry.str("from") ?: "home")
        }

        composable(
            Routes.CUSTOMER,
            arguments = listOf(
                navArgument("custId") { type = NavType.StringType },
                navArgument("from") { type = NavType.StringType; defaultValue = "customers" },
            ),
        ) { entry ->
            CustomerScreen(shopVm, navigator, custId = entry.str("custId") ?: "", from = entry.str("from") ?: "customers")
        }

        composable(
            Routes.COMBINED_BILL,
            arguments = listOf(navArgument("custId") { type = NavType.StringType }),
        ) { entry ->
            CombinedBillScreen(shopVm, navigator, custId = entry.str("custId") ?: "")
        }

        composable(Routes.BILL_DESIGN) {
            BillDesignScreen(shopVm, editing = true, onBack = { navigator.back() }, onDone = { navigator.back() })
        }

        composable(
            Routes.EXPENSES,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "push" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.expenses.ExpensesScreen(shopVm, navigator, entry.str("from") ?: "push")
        }
        composable(
            Routes.EXPENSE,
            arguments = listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.expenses.ExpenseFormScreen(shopVm, navigator, entry.str("id").orEmpty())
        }

        // ---- multi-shop + staff routes (Android AppNavGraph) ----
        composable(
            Routes.ADD_SHOP,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "home" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.shops.AddShopScreen(shopVm, navigator, entry.str("from") ?: "home")
        }
        composable(
            Routes.STAFF,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "push" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.staff.StaffListScreen(navigator, entry.str("from") ?: "push")
        }
        composable(Routes.STAFF_MEMBER) { entry ->
            com.dailyworks.apnalaundry.ui.screens.staff.StaffMemberScreen(shopVm, navigator, entry.str("id").orEmpty())
        }
        composable(
            Routes.STAFF_FORM,
            arguments = listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.staff.StaffFormScreen(shopVm, navigator, entry.str("id").orEmpty())
        }
        // ---- end multi-shop + staff routes ----
        // ---- Get customers (leads) ----
        composable(
            Routes.LEADS,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "push" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.leads.LeadsScreen(shopVm, navigator, from = entry.str("from") ?: "push")
        }
        composable(
            Routes.LEAD,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("from") { type = NavType.StringType; defaultValue = "push" },
            ),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.leads.LeadsScreen(
                shopVm, navigator, from = entry.str("from") ?: "push", openLeadId = entry.str("id").orEmpty(),
            )
        }
        // ---- end leads ----
        composable(
            Routes.ASSISTANT,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "home" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.assistant.AssistantScreen(shopVm, navigator, entry.str("from") ?: "home")
        }

        composable(Routes.SUBSCRIPTION) {
            PaywallScreen(onClose = { navigator.back() }, onDone = { navigator.openHome() }, from = "settings")
        }
    }

    if (waitingForShop) com.dailyworks.apnalaundry.ui.components.LoadingShop()

    // ---- staff gates (Android AppNavGraph): "added you as staff" / "removed you", the owner's plan having ended ----
    com.dailyworks.apnalaundry.ui.screens.staff.StaffEventsHost(shopVm, onSwitched = { navigator.openHome() })
    com.dailyworks.apnalaundry.ui.screens.staff.StaffRenewGate(
        shopVm, active = li && access.isStaff && !access.ownerPlanActive,
        onSwitched = { navigator.openHome() },
        onLogout = {
            scope.launch {
                authRepo.logout()
                    .onSuccess { navigator.nav.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } } }
                    .onFailure { shopVm.showInfo(it.message ?: tr("Couldn't log out — try again")) }
            }
        },
    )
    val shopReady by shopVm.shopReady.collectAsStateWithLifecycle()
    com.dailyworks.apnalaundry.ui.screens.staff.StaffLoadingGate(shopVm, active = li && access.isStaff && access.ownerPlanActive && !shopReady)
    // ---- end staff gates ----
    }
    }
}

/**
 * Opens a link's screen (Android AppNavGraph's deep-link block, same rules). A screen this iOS
 * build has no route for yet (navigate throws) opens Home instead, like an older Android app.
 */
private suspend fun routeDeepLink(t: DeepLinks.Target, navigator: AppNavigator, shopVm: ShopViewModel, prefs: Prefs) {
    Analytics.deepLinkOpened(t.label)
    // Staff (1.0.20): a link to something this staff member can't do opens Home instead.
    val acc = shopVm.access.value
    val allowed = when (t.screen) {
        "new-order" -> acc.can(StaffPermission.TAKE_ORDERS)
        "earnings" -> acc.can(StaffPermission.SEE_EARNINGS)
        "rates", "add-service" -> acc.can(StaffPermission.EDIT_RATES)
        "expenses" -> acc.can(StaffPermission.EXPENSES)
        "subscription", "bill-design", "bill-details", "add-shop", "assistant", "demo", "leads", "lead" -> acc.isOwner
        else -> true
    }
    if (!allowed) { navigator.openHome(); return }
    val assistantOn = prefs.assistantOn.first()
    runCatching {
        when (t.screen) {
            "new-order" -> navigator.openNewOrder(custId = t.params["cust"], from = "push")
            "customers" -> navigator.openCustomers(t.params["filter"] ?: "all")
            "customer" -> navigator.openCustomer(t.id, "push")
            "combined-bill" -> navigator.openCombinedBill(t.id)
            "order" -> t.id.toIntOrNull()?.let { navigator.openOrder(it, "push") } ?: navigator.openHome()
            "bill" -> t.id.toIntOrNull()?.let { navigator.openBill(it, "push") } ?: navigator.openHome()
            "earnings" -> { DeepLinks.setHint("earnings_period", t.params["period"]?.takeIf { it in setOf("today", "week", "month", "all") }); navigator.openEarnings() }
            "demo" -> { DeepLinks.setHint("demo", "1"); navigator.openHome() }
            "bill-details" -> { DeepLinks.setHint("bill_details", "1"); navigator.openBillDesign() }
            "subscription" -> { DeepLinks.setPlanHint(t.params["plan"]); navigator.openSubscription() }
            "rates" -> navigator.openRates("push")
            "add-service" -> navigator.openAddService("push")
            "settings" -> navigator.openSettings()
            "bill-design" -> navigator.openBillDesign()
            "add-shop" -> navigator.openAddShop("push")
            "expenses" -> navigator.openExpenses("push")
            "leads" -> navigator.openLeads("push")
            "lead" -> navigator.openLead(t.id, "push")
            "assistant" -> if (assistantOn) navigator.openAssistant("push") else navigator.openHome()
            else -> navigator.openHome()
        }
    }.onFailure { navigator.openHome() }
}

private fun androidx.navigation.NavBackStackEntry.str(key: String): String? = arguments?.read { getStringOrNull(key) }
private fun androidx.navigation.NavBackStackEntry.int(key: String): Int = arguments?.read { getIntOrNull(key) } ?: 0
