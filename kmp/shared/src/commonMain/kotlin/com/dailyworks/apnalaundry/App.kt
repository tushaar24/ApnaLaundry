package com.dailyworks.apnalaundry

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.data.AppConfigRepository
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.LogoStore
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.platform.DatePickerHost
import com.dailyworks.apnalaundry.platform.Languages
import com.dailyworks.apnalaundry.platform.LocalContext
import com.dailyworks.apnalaundry.platform.ToastBus
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.ToastBar
import com.dailyworks.apnalaundry.ui.nav.AppNavGraph
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.screens.login.AuthViewModel
import com.dailyworks.apnalaundry.ui.screens.paywall.PaywallViewModel
import com.dailyworks.apnalaundry.ui.theme.ApnaLaundryTheme
import com.dailyworks.apnalaundry.ui.theme.Tokens
import com.dailyworks.apnalaundry.ui.tour.TourVoice
import org.koin.compose.Di

/** The one AppGraph of the running app (made on first use; iOS keeps the process alive). */
val appGraph: AppGraph by lazy { AppGraph() }

/** The Android app's Koin graph, as plain singletons ([Di]): made once, before the first screen. */
private val wired: Boolean by lazy {
    wiredGraph ?: wire(appGraph)
    true
}

/** The graph [wire] filled [Di] from (UI tests wire their own, in memory, before [App]). */
internal var wiredGraph: AppGraph? = null
    private set

internal fun wire(g: AppGraph): AppGraph {
    wiredGraph = g
    Di.put(g)
    Di.put<Prefs>(g.prefs)
    Di.put<LaundryRepository>(g.repo)
    Di.put(g.auth)
    Di.put(LogoStore(g.media))
    Di.put<AppConfigRepository>(g.appConfig)
    Di.put(g.experiments)
    Di.put(TourVoice(g.prefs))
    Di.put(ShopViewModel(g, Di.get()))
    Di.put(AuthViewModel(g.auth))
    Di.put(PaywallViewModel(g))
    // Multi-shop + staff (data/shops, data/staff).
    Di.put(g.shops)
    Di.put(g.shopsRepo)
    Di.put(g.staff)
    // Loaded once at app start so the first order has its sound (Android: MainActivity).
    com.dailyworks.apnalaundry.ui.components.OrderChime.preload(com.dailyworks.apnalaundry.platform.Context)
    // ---- Get customers (leads) + push links ----
    Di.put(g.leads)
    Di.put(g.deviceRegistrar)
    Di.put(com.dailyworks.apnalaundry.ui.screens.leads.LeadsViewModel(g.leads))
    return g
}

/** Same cap as Android's MainActivity: very large system text breaks the layouts. */
private const val MAX_FONT_SCALE = 1.3f
private const val ANDROID_WIDTH_DP = 411f

/** The whole app — the Android app's MainActivity + AppRoot. */
@Composable
fun App() {
    remember { wired }
    var langReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Languages.load(AppLanguage.of((wiredGraph ?: appGraph).prefs.current.language) ?: AppLanguage.EN)
        langReady = true
    }
    val d = LocalDensity.current
    // The Android screens were laid out for a ~411 dp wide phone; an iPhone is 375-393 pt wide, so the
    // same dp sizes looked 5-8% bigger there. Scale everything to the Android proportions (never up).
    val widthDp = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width / d.density
    val fit = if (widthDp > 0f) (widthDp / ANDROID_WIDTH_DP).coerceIn(0.85f, 1f) else 1f
    CompositionLocalProvider(LocalDensity provides Density(d.density * fit, d.fontScale.coerceAtMost(MAX_FONT_SCALE))) {
        ApnaLaundryTheme {
            if (langReady) {
                // A language switch redraws every screen in the new words.
                val lang by I18n.current.collectAsStateWithLifecycle()
                key(lang) { AppRoot() }
            } else Box(Modifier.fillMaxSize().background(Tokens.Bg))
            DatePickerHost()
        }
    }
}

@Composable
private fun AppRoot() {
    val shopVm: ShopViewModel = remember { Di.get() }
    val navController = rememberNavController()
    val navigator = AppNavigator(navController)
    val toast by shopVm.toast.collectAsStateWithLifecycle()
    val waPrompt by shopVm.waPrompt.collectAsStateWithLifecycle()
    val created by shopVm.orderCreated.collectAsStateWithLifecycle()
    val state by shopVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { ToastBus.sink = { shopVm.showInfo(it) } }

    Box(Modifier.fillMaxSize().background(Tokens.Bg)) {
        AppNavGraph(navController = navController, navigator = navigator, shopVm = shopVm)

        toast?.let { t ->
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    // Clears the New-order button and the bottom bar (a late "Undo" tap must not make an order).
                    .padding(start = 16.dp, end = 16.dp, bottom = 156.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                ToastBar(text = t.text, hasUndo = t.hasUndo, onUndo = shopVm::undo)
            }
        }
        waPrompt?.let { url ->
            com.dailyworks.apnalaundry.ui.components.WhatsAppPromptDialog(
                url = url,
                onSend = { com.dailyworks.apnalaundry.ui.screens.bill.openWhatsApp(context, url); shopVm.dismissWaPrompt() },
                onDismiss = shopVm::dismissWaPrompt,
            )
        }
        // Every new order: "Order created!" (owner, 2026-10-25).
        created?.let { id ->
            com.dailyworks.apnalaundry.ui.components.OrderCreatedDialog(state, id, onDismiss = shopVm::dismissOrderCreated)
        }
    }
}
