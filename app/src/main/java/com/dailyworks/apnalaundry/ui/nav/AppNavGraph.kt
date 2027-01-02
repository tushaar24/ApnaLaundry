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
import com.dailyworks.apnalaundry.data.billing.BillingRepository
import com.dailyworks.apnalaundry.data.experiments.ExperimentsRepository
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.push.DeepLinks
import com.dailyworks.apnalaundry.core.tr
import org.koin.compose.koinInject

@Composable
fun AppNavGraph(navController: NavHostController, navigator: AppNavigator, shopVm: ShopViewModel) {
    val prefs: Prefs = koinInject()
    val authRepo: AuthRepository = koinInject()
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

    // If the session dies mid-use (refresh token revoked/expired — TokenManager
    // flips loggedIn off), return to login. Local data is kept; logging back
    // into the same account merges cleanly.
    // A push deep link (mylaundry://…): open its screen once the owner is in.
    val link by DeepLinks.pending.collectAsStateWithLifecycle()
    LaunchedEffect(link, li, sd) {
        if (link == null || !li || !sd) return@LaunchedEffect
        val t = DeepLinks.consume() ?: return@LaunchedEffect
        Analytics.deepLinkOpened(t.label)
        // Staff (1.0.20): a link to something this staff member can't do opens Home instead.
        val acc = shopVm.access.value
        val allowed = when (t.screen) {
            "new-order" -> acc.can(StaffPermission.TAKE_ORDERS)
            "earnings" -> acc.can(StaffPermission.SEE_EARNINGS)
            "rates", "add-service" -> acc.can(StaffPermission.EDIT_RATES)
            "expenses" -> acc.can(StaffPermission.EXPENSES)
            "subscription", "bill-design", "bill-details", "add-shop", "assistant", "demo", "leads", "lead", "widget" -> acc.isOwner
            else -> true
        }
        if (!allowed) { navigator.openHome(); return@LaunchedEffect }
        val from = if (t.params["from"] == "widget") "widget" else "push"
        if (from == "widget") Analytics.widgetTapped(t.params["tab"] ?: t.screen)
        when (t.screen) {
            "home" -> { DeepLinks.homeTab.value = t.params["tab"]?.takeIf { it == "pickups" || it == "deliveries" }; navigator.openHome() }
            "widget" -> if (prefs.askServer.first()) navigator.openWidget("link") else navigator.openHome()
            "new-order" -> navigator.openNewOrder(custId = t.params["cust"], from = from)
            "customers" -> navigator.openCustomers(t.params["filter"] ?: "all")
            "customer" -> navigator.openCustomer(t.id, "push")
            "combined-bill" -> navigator.openCombinedBill(t.id)
            "order" -> t.id.toIntOrNull()?.let { navigator.openOrder(it, from) } ?: navigator.openHome()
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
            "assistant" -> if (prefs.assistantOn.first()) navigator.openAssistant(from, t.params["start"]?.takeIf { it == "mic" || it == "camera" }.orEmpty()) else navigator.openHome()
            else -> navigator.openHome()
        }
    }

    // Keep the saved subscription fresh in the background (app start / login):
    // the free-orders gate on New order reads it instead of waiting on the network.
    val billing: BillingRepository = koinInject()
    // Staff (1.0.20): a phone that is only staff has no account of its own — the owner's calls
    // (billing, experiments, attribution, the assistant, the shop list) would only get a 403.
    val shopDir: com.dailyworks.apnalaundry.data.shops.ShopDirectory = koinInject()
    val shopsList by shopDir.shops.collectAsStateWithLifecycle()
    val staffOnly = shopsList.firstOrNull()?.staff != null
    LaunchedEffect(li) { if (li && !staffOnly) billing.refreshSaved() }
    // Where this phone works as staff (an owner can be added as staff too): app start / login.
    LaunchedEffect(li) { if (li) shopVm.refreshStaffContexts() }
    // A/B groups (the guide, the first-customer flow): fetched at app start / right after login, while setup runs.
    val experiments: ExperimentsRepository = koinInject()
    LaunchedEffect(li) { if (li && !staffOnly) { experiments.restore(); experiments.refresh() } }
    // Whether this phone lets the app read contacts, on the CleverTap profile (Contacts_Permission).
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(li) {
        if (li) Analytics.setContactsPermission(
            androidx.core.content.ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.READ_CONTACTS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    // Which ad the install came from (Play's install referrer): sent to the server once per account.
    val installAttribution: com.dailyworks.apnalaundry.data.attribution.InstallAttributionRepository = koinInject()
    LaunchedEffect(li) { if (li && !staffOnly) installAttribution.reportIfNeeded() }
    // The assistant ("Ask" on Home): on only where the server says so (an older server: off).
    val assistantApi: com.dailyworks.apnalaundry.data.assistant.AssistantApi = koinInject()
    LaunchedEffect(li) { if (li && !staffOnly) assistantApi.refreshEnabled() }
    // The demo video link (server-set; saved, else the built-in one).
    val appConfig: com.dailyworks.apnalaundry.data.AppConfigRepository = koinInject()
    LaunchedEffect(Unit) { appConfig.refresh() }
    // The owner's shops (multi-shop): a shop added on another phone shows up here.
    LaunchedEffect(li) { if (li && !staffOnly) shopVm.refreshShops() }
    // Get customers (1.0.22): this phone's push token goes to the server (a new lead is pushed to it),
    // and a lead already waiting shows on Home — when the feature is on for this owner.
    val deviceRegistrar: com.dailyworks.apnalaundry.data.leads.DeviceRegistrar = koinInject()
    val leadsRepo: com.dailyworks.apnalaundry.data.leads.LeadsRepository = koinInject()
    val leadsOn by prefs.leadsEnabled.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(li) { if (li && !staffOnly) runCatching { deviceRegistrar.sync() } }
    LaunchedEffect(li, leadsOn) { if (li && !staffOnly && leadsOn) leadsRepo.refresh() }

    // Staff (1.0.20): a removed staff-only phone — its shop's data goes the moment the login ends.
    LaunchedEffect(li) { if (!li) authRepo.dropStaffShopIfLoggedOut() }
    LaunchedEffect(li) {
        if (!li && navController.currentDestination?.route?.let { it != Routes.LOGIN } == true) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
        }
    }

    // Paywall test (2026-10-14): only brand-new accounts whose first login was on
    // 1.0.12+ (server-decided, /billing/status paywallGroup). Everyone else: no
    // paywall after login (login -> setup -> app), and a shop pays only when its
    // free orders run out — OrderLimitGate on New order. Both gates draw over the
    // NavHost and draw nothing outside the test.
    val paywallGroup by prefs.paywallGroup.collectAsStateWithLifecycle(initialValue = null)
    val paywallPending by prefs.paywallCheckPending.collectAsStateWithLifecycle(initialValue = false)
    val tourStage by shopVm.tour.collectAsStateWithLifecycle()
    // The guide is on, or Ask is (it reads its answers out): start the voice engine and
    // load the language's voice now, so the first words play the moment they're due.
    val tourVoice: com.dailyworks.apnalaundry.ui.tour.TourVoice = koinInject()
    val askOn by prefs.assistantOn.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(tourStage, askOn) {
        if (askOn) tourVoice.warmUp(forAsk = true) else if (tourStage != TourStage.DONE) tourVoice.warmUp()
    }
    val shopState by shopVm.state.collectAsStateWithLifecycle()
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    // A brand-new login waits for the hard-trial check before moving on to setup.
    var navAfterGate by remember { mutableStateOf(false) }
    val afterLogin = {
        // An existing account restored from the server skips setup
        // (AuthRepository set setupDone after the initial pull).
        scope.launch { if (prefs.setupDone.first()) navigator.toHomeAfterSetup() else navigator.toRatesSetup() }
    }

    val access by shopVm.access.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess provides access) {
    Box(Modifier.fillMaxSize()) {
    NavHost(navController = navController, startDestination = start) {
        composable(Routes.LOGIN) {
            LoginScreen(onLoggedIn = {
                scope.launch { if (prefs.paywallCheckPending.first()) navAfterGate = true else afterLogin() }
            })
        }

        composable(
            Routes.RATES,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "setup" }),
        ) { entry ->
            val from = entry.arguments?.getString("from") ?: "setup"
            RatesScreen(
                shopVm = shopVm, from = from,
                onDone = {
                    if (from == "setup") {
                        // First-time setup of a new shop: the one time the guide starts by itself.
                        scope.launch { prefs.setGuideNewShop(true); prefs.setSetupDone(true) }
                        navigator.toHomeAfterSetup()
                    } else navigator.back()
                },
                onBack = { if (from == "setup") Unit else navigator.back() },
            )
        }

        composable(Routes.HOME) { HomeScreen(shopVm, navigator) }

        // Services-from-scratch variant: the first service, added from New order's empty state.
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
            CustomersScreen(shopVm, navigator, entry.arguments?.getString("filter") ?: "all")
        }

        composable(Routes.EARNINGS) { EarningsScreen(shopVm, navigator) }

        composable(Routes.SETTINGS) {
            SettingsScreen(shopVm, navigator, onLogout = { onFailed ->
                scope.launch {
                    // Pushes unsynced work first; refuses to log out (data
                    // would be lost) if that fails.
                    authRepo.logout()
                        .onSuccess {
                            navigator.nav.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
                        }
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
            val edit = entry.arguments?.getString("edit")?.toIntOrNull()?.takeIf { it > 0 }
            val cust = entry.arguments?.getString("cust")?.takeIf { it.isNotBlank() }
            val from = entry.arguments?.getString("from") ?: "home"
            val q = entry.arguments?.getString("q") ?: ""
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
            BillScreen(shopVm, navigator, orderId = entry.arguments?.getInt("orderId") ?: 0, from = entry.arguments?.getString("from") ?: "home")
        }

        composable(
            Routes.ORDER,
            arguments = listOf(
                navArgument("orderId") { type = NavType.IntType },
                navArgument("from") { type = NavType.StringType; defaultValue = "home" },
            ),
        ) { entry ->
            OrderDetailScreen(shopVm, navigator, orderId = entry.arguments?.getInt("orderId") ?: 0, from = entry.arguments?.getString("from") ?: "home")
        }

        composable(
            Routes.CUSTOMER,
            arguments = listOf(
                navArgument("custId") { type = NavType.StringType },
                navArgument("from") { type = NavType.StringType; defaultValue = "customers" },
            ),
        ) { entry ->
            CustomerScreen(shopVm, navigator, custId = entry.arguments?.getString("custId") ?: "", from = entry.arguments?.getString("from") ?: "customers")
        }

        // Customer → Combined bill: many orders of one customer on one bill.
        composable(
            Routes.COMBINED_BILL,
            arguments = listOf(navArgument("custId") { type = NavType.StringType }),
        ) { entry ->
            CombinedBillScreen(shopVm, navigator, custId = entry.arguments?.getString("custId") ?: "")
        }

        // Settings → Subscription: manage/cancel the active plan.
        // Settings → Bill design & details: onboarding "Your bill" in edit mode.
        composable(Routes.BILL_DESIGN) {
            BillDesignScreen(shopVm, editing = true, onBack = { navigator.back() }, onDone = { navigator.back() })
        }

        composable(
            Routes.ADD_SHOP,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "home" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.shops.AddShopScreen(shopVm, navigator, entry.arguments?.getString("from") ?: "home")
        }

        composable(
            Routes.ASSISTANT,
            arguments = listOf(
                navArgument("from") { type = NavType.StringType; defaultValue = "home" },
                navArgument("start") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val from = entry.arguments?.getString("from") ?: "home"; val startWith = entry.arguments?.getString("start").orEmpty()
            // On the WhatsApp assistant's engine where the server says so (1.0.38); read before anything is drawn.
            val onServer by prefs.askServer.collectAsStateWithLifecycle(initialValue = null)
            when (onServer) {
                true -> com.dailyworks.apnalaundry.ui.screens.assistant.AskScreen(shopVm, navigator, from, startWith)
                false -> com.dailyworks.apnalaundry.ui.screens.assistant.AssistantScreen(shopVm, navigator, from, startWith)
                null -> Box(Modifier.fillMaxSize())
            }
        }

        composable(
            Routes.EXPENSES,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "push" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.expenses.ExpensesScreen(shopVm, navigator, entry.arguments?.getString("from") ?: "push")
        }
        composable(
            Routes.STAFF,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "push" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.staff.StaffListScreen(navigator, entry.arguments?.getString("from") ?: "push")
        }
        composable(Routes.STAFF_MEMBER) { entry ->
            com.dailyworks.apnalaundry.ui.screens.staff.StaffMemberScreen(shopVm, navigator, entry.arguments?.getString("id").orEmpty())
        }
        composable(
            Routes.STAFF_FORM,
            arguments = listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.staff.StaffFormScreen(shopVm, navigator, entry.arguments?.getString("id").orEmpty())
        }
        composable(
            Routes.EXPENSE,
            arguments = listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.expenses.ExpenseFormScreen(shopVm, navigator, entry.arguments?.getString("id").orEmpty())
        }

        composable(
            Routes.WIDGET,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "link" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.widget.WidgetScreen(from = entry.arguments?.getString("from") ?: "link", navigator)
        }
        composable(
            Routes.LEADS,
            arguments = listOf(navArgument("from") { type = NavType.StringType; defaultValue = "push" }),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.leads.LeadsScreen(shopVm, navigator, from = entry.arguments?.getString("from") ?: "push")
        }
        composable(
            Routes.LEAD,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("from") { type = NavType.StringType; defaultValue = "push" },
            ),
        ) { entry ->
            com.dailyworks.apnalaundry.ui.screens.leads.LeadsScreen(
                shopVm, navigator, from = entry.arguments?.getString("from") ?: "push", openLeadId = entry.arguments?.getString("id").orEmpty(),
            )
        }

        composable(Routes.SUBSCRIPTION) {
            PaywallScreen(
                onClose = { navigator.back() },
                onDone = { navigator.openHome() },
                from = "settings",
            )
        }
    }

    // hard_trial: the no-close paywall right after login (before setup) until the trial is active.
    // Never in a shop worked as staff (staff don't pay; the owner's plan decides).
    HardTrialGate(
        active = li && !access.isStaff && (paywallPending || paywallGroup == PAYWALL_HARD_TRIAL),
        pending = paywallPending,
        onUnblocked = { if (navAfterGate) { navAfterGate = false; afterLogin() } },
    )
    // free1: the paywall once, after the first order + the guide finished or skipped.
    FirstOrderPaywall(
        eligible = li && !access.isStaff && paywallGroup == PAYWALL_FREE1 && tourStage == TourStage.DONE && shopState.orders.isNotEmpty(),
        onMainScreen = route == Routes.HOME || route == Routes.CUSTOMERS || route == Routes.EARNINGS || route == Routes.SETTINGS,
    )
    // Staff (1.0.20): "added you as staff" / "removed you", and the owner's plan having ended.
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
    // The home screen widget the owner just added (1.0.38): "It is on your home screen", and the microphone.
    com.dailyworks.apnalaundry.ui.screens.widget.WidgetAddedSheet()
    val shopReady by shopVm.shopReady.collectAsStateWithLifecycle()
    com.dailyworks.apnalaundry.ui.screens.staff.StaffLoadingGate(shopVm, active = li && access.isStaff && access.ownerPlanActive && !shopReady)
    // An existing number whose shop didn't come down at login: "Loading your shop…", never the sample shop.
    val downloadPending by prefs.shopDownloadPending.collectAsStateWithLifecycle(initialValue = false)
    com.dailyworks.apnalaundry.ui.screens.staff.ShopDownloadGate(
        active = li && downloadPending, shopReady = shopReady,
        finish = { authRepo.finishShopDownload() },
        onDone = { if (!prefs.setupDone.first()) navigator.toRatesSetup() },
    )
    }
    }
}
