package com.dailyworks.apnalaundry.ui.screens.widget

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.theme.Tokens
import com.dailyworks.apnalaundry.widget.WidgetUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

// Adding the home screen widget (1.0.38): a card on Orders once, a row in Settings always, and the steps by hand where
// the phone can't ask by itself.

private val Wallpaper = Color(0xFF24534C)
private const val CARD_AFTER_ORDERS = 3

/** Is the widget there for this owner? It comes with the new Ask. */
@Composable
private fun widgetOn(): Boolean {
    val prefs: Prefs = koinInject()
    val ask by prefs.assistantOn.collectAsStateWithLifecycle(initialValue = false)
    val server by prefs.askServer.collectAsStateWithLifecycle(initialValue = false)
    return ask && server && com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.isOwner
}

/**
 * Lets the phone ask "Add to home screen?". Where nothing opens (some phones say they can and then show nothing:
 * Redmi without its "Home screen shortcuts" permission) the steps by hand open instead.
 */
@Composable
private fun rememberAdder(where: String, onSteps: () -> Unit): () -> Unit {
    val widget: WidgetUpdater = koinInject()
    val scope = rememberCoroutineScope()
    val focused by rememberUpdatedState(LocalWindowInfo.current.isWindowFocused)
    val steps by rememberUpdatedState(onSteps)
    return {
        scope.launch {
            val asked = widget.ask()
            Analytics.widgetOffer(where, if (asked) "asked" else "steps")
            if (!asked) steps()
            else {
                // The phone's question takes the focus away from the app within a moment.
                repeat(8) { delay(250); if (!focused) return@launch }
                widget.look()
                if (!widget.placed.value) { Analytics.widgetOffer(where, "steps"); steps() }
            }
        }
    }
}

/** On Orders, once: after the third order, until it is added or "Not now". */
@Composable
fun WidgetHomeCard(orders: Int, navigator: AppNavigator) {
    val prefs: Prefs = koinInject()
    val widget: WidgetUpdater = koinInject()
    val scope = rememberCoroutineScope()
    val answered by prefs.widgetCardDone.collectAsStateWithLifecycle(initialValue = true)
    val placed by widget.placed.collectAsStateWithLifecycle()
    val add = rememberAdder("orders") { navigator.openWidget("orders") }
    if (answered || placed || orders < CARD_AFTER_ORDERS || !widgetOn()) return
    LaunchedEffect(Unit) { Analytics.widgetOffer("orders", "shown") }
    AppCard(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TinyWidget()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("Today's work on your home screen"), style = bric(18, FontWeight.Bold))
                    Text(tr("See it and speak without opening the app."), style = fig(14, color = Tokens.InkSecondary))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton(tr("Not now"), Modifier.weight(1f), height = 48.dp, border = Tokens.FieldBorder, fg = Tokens.Ink) {
                    Analytics.widgetOffer("orders", "not_now")
                    scope.launch { prefs.setWidgetCardDone(true) }
                }
                PrimaryButton(tr("Add it"), Modifier.weight(1f), height = 48.dp, onClick = add)
            }
        }
    }
}

/** Settings: always there. */
@Composable
fun WidgetSettingsRow(navigator: AppNavigator) {
    if (!widgetOn()) return
    val widget: WidgetUpdater = koinInject()
    val placed by widget.placed.collectAsStateWithLifecycle()
    val add = rememberAdder("settings") { navigator.openWidget("settings") }
    AppCard {
        Row(
            Modifier.fillMaxWidth().tap(enabled = !placed, onClick = add).padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Home screen widget"), style = fig(16, FontWeight.Bold))
                Text(tr("Today's work and a mic, without opening the app"), style = fig(13, color = Tokens.Muted))
            }
            Text(if (placed) tr("Added") else tr("Add"), style = fig(15, FontWeight.Bold, if (placed) Tokens.GreenText else Tokens.Blue))
        }
    }
}

/** "It is on your home screen", over whatever screen the owner added it from; and the microphone, if it isn't allowed yet. */
@Composable
fun WidgetAddedSheet() {
    val widget: WidgetUpdater = koinInject()
    val prefs: Prefs = koinInject()
    val context = LocalContext.current
    val added by widget.justAdded.collectAsStateWithLifecycle()
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { widget.addedSeen() }
    if (!added) return
    LaunchedEffect(Unit) { Analytics.widgetOffer("", "added"); prefs.setWidgetCardDone(true) }
    val allowed = remember { ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
    AppBottomSheet(
        tr("It is on your home screen"), onDismiss = widget::addedSeen,
        leading = {
            Box(Modifier.size(44.dp).rounded(999.dp).background(Tokens.GreenLight), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, null, tint = Tokens.GreenText, modifier = Modifier.size(24.dp)) }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (allowed) {
                Text(tr("Tap its mic and speak. Hold it to move it or make it bigger."), style = fig(15, color = Tokens.InkSecondary))
                PrimaryButton(tr("OK"), Modifier.fillMaxWidth(), height = 52.dp, onClick = widget::addedSeen)
            } else {
                Row(Modifier.fillMaxWidth().rounded(14.dp).background(Tokens.NeutralFill).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Filled.Mic, null, tint = Tokens.Blue, modifier = Modifier.size(26.dp))
                    Text(tr("To speak from it, allow the microphone once. It listens only when you tap the mic."), style = fig(15), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton(tr("Later"), Modifier.weight(1f), height = 52.dp, border = Tokens.FieldBorder, fg = Tokens.Ink, onClick = widget::addedSeen)
                    PrimaryButton(tr("Allow microphone"), Modifier.weight(1.6f), height = 52.dp) { mic.launch(Manifest.permission.RECORD_AUDIO) }
                }
            }
        }
    }
}

/** What the widget is and how to add it by hand; with "Add it" where the phone can do it (mylaundry://widget opens here). */
@Composable
fun WidgetScreen(from: String, navigator: AppNavigator) {
    val widget: WidgetUpdater = koinInject()
    val context = LocalContext.current
    // Here because the phone's own question did not come (or can't): the steps are the way, no second try.
    var byHand by remember { mutableStateOf(from != "link" || !widget.canAsk) }
    val add = rememberAdder(from) { byHand = true }
    BackHandler { navigator.back() }
    LaunchedEffect(Unit) { Analytics.screen("widget"); if (from == "link") Analytics.widgetOffer("link", "shown") }
    Column(Modifier.fillMaxSize().background(Tokens.Bg).windowInsetsPadding(WindowInsets.systemBars)) {
        TopBar(tr("Home screen widget"), onBack = { navigator.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (byHand) {
                Text(tr("On this phone you add it by hand. It takes three steps."), style = fig(16, color = Tokens.InkSecondary))
                Step(1, tr("Hold your finger on an empty place on the home screen")) { StepIcon(Icons.Outlined.TouchApp) }
                Step(2, tr("Tap “Widgets”")) { StepIcon(Icons.Outlined.Widgets) }
                Step(3, tr("Find MyLaundry, hold it and drop it on the home screen")) { TinyWidget(Modifier.size(width = 84.dp, height = 60.dp)) }
            } else {
                Box(Modifier.fillMaxWidth().rounded(20.dp).background(Wallpaper).padding(vertical = 32.dp), contentAlignment = Alignment.Center) { TinyWidget(Modifier.size(width = 200.dp, height = 120.dp), big = true) }
                Text(tr("Today's work on your home screen"), style = bric(24, FontWeight.Bold))
                Text(tr("See today's orders, pickups and deliveries, and ask or save by speaking, without opening the app."), style = fig(16, color = Tokens.InkSecondary))
            }
        }
        Box(Modifier.fillMaxWidth().padding(16.dp)) {
            if (byHand) PrimaryButton(tr("Go to the home screen"), Modifier.fillMaxWidth()) {
                runCatching { context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else PrimaryButton(tr("Add it"), Modifier.fillMaxWidth(), onClick = add)
        }
    }
}

@Composable
private fun Step(n: Int, text: String, picture: @Composable () -> Unit) = AppCard {
    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(92.dp).height(84.dp).rounded(14.dp).background(Wallpaper), contentAlignment = Alignment.Center) { picture() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Step {n}", "n" to n), style = fig(14, FontWeight.SemiBold, Tokens.Muted))
            Text(text, style = fig(17, FontWeight.Bold))
        }
    }
}

@Composable
private fun StepIcon(icon: ImageVector) = Icon(icon, null, tint = Color.White, modifier = Modifier.size(40.dp))

/** The widget in little: three numbers and the blue bar with the mic. */
@Composable
private fun TinyWidget(modifier: Modifier = Modifier.size(width = 112.dp, height = 84.dp), big: Boolean = false) {
    val k = if (big) 2 else 1
    Column(
        modifier.rounded((12 * k).dp).background(Color.White).border(1.dp, Tokens.CardBorder, RoundedCornerShape((12 * k).dp)).padding((8 * k).dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { listOf("12", "3", "5").forEach { Text(it, style = bric(14 * k, FontWeight.Bold)) } }
        Row(
            Modifier.fillMaxWidth().height((20 * k).dp).rounded(999.dp).background(Tokens.Blue).padding(end = (2 * k).dp),
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size((16 * k).dp).rounded(999.dp).background(Color.White), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Mic, null, tint = Tokens.Blue, modifier = Modifier.size((12 * k).dp)) }
        }
    }
}
