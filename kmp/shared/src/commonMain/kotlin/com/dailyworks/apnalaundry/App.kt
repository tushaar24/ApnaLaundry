package com.dailyworks.apnalaundry

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.AuthRepository
import com.dailyworks.apnalaundry.resources.Res
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.components.ToastBar
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.screens.CustomerScreen
import com.dailyworks.apnalaundry.ui.screens.CustomersScreen
import com.dailyworks.apnalaundry.ui.screens.EarningsScreen
import com.dailyworks.apnalaundry.ui.screens.LanguageScreen
import com.dailyworks.apnalaundry.ui.screens.LoginScreen
import com.dailyworks.apnalaundry.ui.screens.NewOrderScreen
import com.dailyworks.apnalaundry.ui.screens.OrderDetailScreen
import com.dailyworks.apnalaundry.ui.screens.OrderLimitScreen
import com.dailyworks.apnalaundry.ui.screens.OrdersScreen
import com.dailyworks.apnalaundry.ui.screens.RatesScreen
import com.dailyworks.apnalaundry.ui.screens.SettingsScreen
import com.dailyworks.apnalaundry.ui.screens.SetupScreen
import com.dailyworks.apnalaundry.ui.screens.ShopDetailsScreen
import com.dailyworks.apnalaundry.ui.screens.WaitForShopScreen
import com.dailyworks.apnalaundry.ui.theme.ApnaLaundryTheme
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.launch

/** The one AppGraph of the running app (made on first use; iOS keeps the process alive). */
val appGraph: AppGraph by lazy { AppGraph() }

/** Loads [lang]'s word list (composeResources/files/i18n) and switches the app to it. */
suspend fun applyLanguage(lang: AppLanguage) {
    val text = if (lang == AppLanguage.EN) null
    else runCatching { Res.readBytes("files/i18n/${lang.code}.json").decodeToString() }.getOrNull()
    I18n.use(lang, text)
}

/**
 * The whole app: language (first run) → login → shop download / setup → the four tabs.
 * Same order of things as the Android app's AppNavGraph.
 */
@Composable
fun App(graph: AppGraph = appGraph) {
    ApnaLaundryTheme {
        val prefs by graph.prefs.data.collectAsState()
        val lang by I18n.current.collectAsState()
        var langReady by remember { mutableStateOf(false) }
        var waitForShop by remember { mutableStateOf(false) }
        val app = remember(graph) { AppState(graph) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            AppLanguage.of(prefs.language)?.let { applyLanguage(it) }
            langReady = true
        }
        // Sync while the app is open and logged in.
        LaunchedEffect(prefs.loggedIn, prefs.setupDone) {
            if (prefs.loggedIn) graph.startForegroundSync() else graph.stopForegroundSync()
        }

        CompositionLocalProvider(LocalTextStyle provides fig(16)) {
            Box(Modifier.fillMaxSize().background(Tokens.Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
                if (!langReady) return@Box
                // key(lang): every text is drawn again in the new language.
                key(lang) {
                    when {
                        prefs.language == null -> LanguageScreen(onPick = { l ->
                            scope.launch { applyLanguage(l); graph.prefs.edit { it.copy(language = l.code) } }
                        })
                        !prefs.loggedIn -> LoginScreen(graph) { outcome ->
                            waitForShop = outcome == AuthRepository.LoginOutcome.WAIT_FOR_SHOP
                            app.selectTab(Screen.Orders)
                        }
                        waitForShop -> WaitForShopScreen(graph) { waitForShop = false }
                        !prefs.setupDone -> SetupScreen(graph) { graph.prefs.edit { it.copy(setupDone = true) } }
                        else -> MainScreens(app)
                    }
                }
            }
        }
    }
}

@Composable
private fun MainScreens(app: AppState) {
    Box(Modifier.fillMaxSize().imePadding()) {
        AnimatedContent(app.current, transitionSpec = { fadeIn() togetherWith fadeOut() }) { screen ->
            when (screen) {
                Screen.Orders -> OrdersScreen(app)
                Screen.Customers -> CustomersScreen(app)
                Screen.Earnings -> EarningsScreen(app)
                Screen.Settings -> SettingsScreen(app)
                is Screen.NewOrder -> NewOrderScreen(app, screen.editId, screen.custId)
                is Screen.OrderDetail -> OrderDetailScreen(app, screen.id)
                is Screen.CustomerDetail -> CustomerScreen(app, screen.id)
                Screen.Rates -> RatesScreen(app)
                Screen.ShopDetails -> ShopDetailsScreen(app)
                Screen.OrderLimit -> OrderLimitScreen(app)
            }
        }
        app.toast?.let { t ->
            ToastBar(
                t.text, hasUndo = t.undo != null, onUndo = { app.undo() },
                actionLabel = if (t.wa != null) tr("WhatsApp") else null,
                onAction = t.wa?.let { link -> { Platform.openUrl(link); app.dismissToast() } },
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 84.dp),
            )
        }
    }
}

/** Centered message (loading, empty states). */
@Composable
fun CenterNote(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Text(text, style = fig(16, FontWeight.SemiBold, Tokens.Muted))
    }
}
