package com.dailyworks.apnalaundry.ui.screens.paywall

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.billing.BillingSubscriptionDto
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import org.koin.compose.viewmodel.koinViewModel

// Month words for the paywall's dates: English, shown through tr() (the same words as AppDate's).
private val MONTHS = listOf(
    i18n("Jan"), i18n("Feb"), i18n("Mar"), i18n("Apr"), i18n("May"), i18n("Jun"),
    i18n("Jul"), i18n("Aug"), i18n("Sep"), i18n("Oct"), i18n("Nov"), i18n("Dec"),
)

/** "Oct", in the app's language. */
internal fun monthName(date: LocalDate): String = tr(MONTHS[date.month.number - 1])

/** What the page says, by why it opened. */
private data class OfferCopy(val tag: String?, val title: String)

private fun offerCopy(from: String, orders: Int?, freeOrders: Int?): OfferCopy = when (from) {
    "free_orders" -> OfferCopy(
        if (orders != null && freeOrders != null) tr("{used} of {free} free orders used", "used" to minOf(orders, freeOrders), "free" to freeOrders)
        else tr("Free orders used"),
        tr("Your free orders are finished"),
    )
    "plan_ended" -> OfferCopy(tr("Plan ended"), tr("Your plan has ended"))
    "add_shop" -> OfferCopy(null, tr("Add more shops"))
    else -> OfferCopy(null, tr("No plan on this number"))
}

/**
 * iOS port of the paywall. An iPhone app can't sell plans outside Apple's In-App Purchase
 * (App Store rule 3.1.1), so there's no plan picker, price, Pay button or link to pay
 * anywhere: with a plan (bought on Android or the website) it shows the plan, as Android's
 * Settings → Subscription does; without one, a page in the paywall's look saying plans
 * can't be bought in the iPhone app yet, with "I have a plan — check again".
 *
 * Same signature as Android so the callers stay. [hardGate] hides the ✕ and eats Back.
 * [onDone] fires once a plan is found (not when opened from Settings, which shows it).
 */
@Composable
fun PaywallScreen(
    onClose: () -> Unit,
    onDone: () -> Unit,
    from: String,
    hardGate: Boolean = false,
    orders: Int? = null,
    freeOrders: Int? = null,
    vm: PaywallViewModel = koinViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Settings → Subscription reuses one view model: read the plan fresh each time it opens.
    LaunchedEffect(Unit) { if (ui.loaded) vm.refresh() }
    BackHandler { if (!hardGate) onClose() }

    Box(Modifier.fillMaxSize().background(Tokens.Bg).windowInsetsPadding(WindowInsets.systemBars)) {
        when {
            ui.status == null && !ui.loaded || ui.status == null && ui.busy -> ShopLoader()
            ui.status == null -> CheckFailed(onRetry = vm::refresh)
            (ui.hasActive || ui.inGrace) && from == "settings" -> ActiveView(ui, onClose = onClose)
            ui.hasAccess -> LaunchedEffect(Unit) { onDone() }
            else -> NoPlanView(ui, from, orders, freeOrders, hardGate, onClose = onClose, onCheck = vm::checkAgain)
        }
    }
}

/** No plan and none to buy here: the order-limit page in the paywall's look. */
@Composable
private fun NoPlanView(
    ui: PaywallUiState, from: String, orders: Int?, freeOrders: Int?, hardGate: Boolean,
    onClose: () -> Unit, onCheck: () -> Unit,
) {
    val copy = offerCopy(from, orders, freeOrders)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!hardGate) {
                    Box(
                        Modifier.padding(top = 6.dp).offset(x = (-12).dp).size(44.dp).tap(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, tr("Close"), tint = Tokens.Ink, modifier = Modifier.size(24.dp)) }
                } else {
                    Spacer(Modifier.height(44.dp))
                }
            }
            copy.tag?.let {
                Text(
                    it,
                    style = fig(12, FontWeight.Bold, Tokens.OrangeDeep),
                    modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50))
                        .background(Tokens.OrangeLight).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(copy.title, style = bric(28, FontWeight.Bold))
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Plans can't be bought in the iPhone app yet. Your old orders and khata are safe."),
                style = fig(15, FontWeight.Normal, Tokens.InkSecondary),
            )
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tokens.BlueLight).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.Info, null, tint = Tokens.Blue, modifier = Modifier.size(22.dp))
                Text(
                    tr("Already have a plan on this number? Check again and keep taking orders."),
                    style = fig(14, FontWeight.SemiBold, Tokens.BlueText),
                    modifier = Modifier.weight(1f),
                )
            }
            ui.error?.let {
                Spacer(Modifier.height(12.dp))
                Text(tr(it), style = fig(13, FontWeight.SemiBold, Tokens.OrangeText), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(20.dp))
        }
        // Fixed bottom bar, as the Android paywall's.
        Column(
            Modifier.fillMaxWidth().background(Tokens.Card).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
                    .background(Tokens.Blue.copy(alpha = if (ui.busy) 0.6f else 1f))
                    .tap(enabled = !ui.busy, onClick = onCheck)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (ui.busy) tr("Checking…") else tr("I have a plan — check again"),
                    style = fig(16, FontWeight.Bold, Tokens.OnDark),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * The day a cancelled plan stops working: a ₹2 trial cancelled before its first
 * real charge runs to that charge date; a paid plan to its period end.
 */
internal fun accessUntilIso(sub: BillingSubscriptionDto?): String? = sub?.accessUntil

/** "2026-10-16T…" -> "16 Oct 2026" (blank when unparseable). */
internal fun fmtChargeDate(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    val date = runCatching { Instant.parse(iso).toLocalDateTime(TimeZone.currentSystemDefault()).date }
        .recoverCatching { LocalDate.parse(iso.take(10)) }
        .getOrNull() ?: return ""
    return "${date.day} ${monthName(date)} ${date.year}"
}

@Composable
private fun SummaryRow(k: String, v: String, last: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(k, style = fig(14, FontWeight.Normal, Tokens.Muted))
        Text(v, style = fig(14, FontWeight.Bold))
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.Divider))
}

/** The plan this number has (bought on Android or the website). No cancel or price on iPhone. */
@Composable
private fun ActiveView(ui: PaywallUiState, onClose: () -> Unit) {
    val sub = ui.status?.subscription
    val yearlyPlan = sub?.plan == "annual"
    val planName = if (yearlyPlan) tr("Yearly") else tr("Monthly")
    // Cancelled (or AutoPay paused), still inside the period it paid for: say until when.
    val cancelled = sub?.stopped == true
    val until = if (cancelled) fmtChargeDate(accessUntilIso(sub)) else ""
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.padding(start = 4.dp, top = 4.dp).size(48.dp).tap(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Close, contentDescription = tr("Close"), tint = Tokens.Ink, modifier = Modifier.size(24.dp)) }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(if (cancelled) Tokens.NeutralFill else Tokens.Blue),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Check, null, tint = if (cancelled) Tokens.InkSecondary else Tokens.OnDark, modifier = Modifier.size(34.dp)) }
            Spacer(Modifier.height(16.dp))
            Text(
                when {
                    cancelled && yearlyPlan -> tr("Yearly plan is cancelled")
                    cancelled -> tr("Monthly plan is cancelled")
                    yearlyPlan -> tr("Yearly plan is active")
                    else -> tr("Monthly plan is active")
                },
                style = bric(24, FontWeight.Bold), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    !cancelled -> tr("Unlimited orders. Nothing to do here.")
                    until.isNotEmpty() -> tr("It still works till {date}. You won't be charged again.", "date" to until)
                    else -> tr("It still works till the end of the period you paid for. You won't be charged again.")
                },
                style = fig(14, FontWeight.Normal, Tokens.Muted),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tokens.Card)
                    .border(1.dp, Tokens.CardBorder, RoundedCornerShape(16.dp)),
            ) {
                val next = fmtChargeDate(sub?.chargeAt)
                SummaryRow(tr("Plan"), planName)
                if (cancelled) { if (until.isNotEmpty()) SummaryRow(tr("Works till"), until) }
                else if (next.isNotEmpty()) SummaryRow(tr("Next charge"), next)
                SummaryRow(tr("Status"), if (cancelled) tr("Cancelled") else if (sub?.status == "pending") tr("Payment retrying") else tr("Active"), last = true)
            }
        }
    }
}
