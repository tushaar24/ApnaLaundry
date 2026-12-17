package com.dailyworks.apnalaundry.ui.screens.customers

import com.dailyworks.apnalaundry.ui.components.FitText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.Customer
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.BottomNav
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.NavTab
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.sheets.ActiveSheet
import com.dailyworks.apnalaundry.ui.sheets.SheetHost
import com.dailyworks.apnalaundry.ui.theme.Tokens
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.dailyworks.apnalaundry.ui.tour.Spotlight
import com.dailyworks.apnalaundry.ui.tour.TourStage
import com.dailyworks.apnalaundry.ui.tour.TourSteps
import com.dailyworks.apnalaundry.ui.tour.rememberSpotlightTargets
import com.dailyworks.apnalaundry.ui.tour.spotlightTarget

@Composable
fun CustomersScreen(shopVm: ShopViewModel, navigator: AppNavigator, initialFilter: String) {
    val state by shopVm.state.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf(initialFilter.ifBlank { "all" }) }
    var query by remember { mutableStateOf("") }
    var active by remember { mutableStateOf<ActiveSheet?>(null) }

    // The guide, part 4: the Khata tile, then a customer's row; then the Earnings tab.
    val tour by shopVm.tour.collectAsStateWithLifecycle()
    val targets = rememberSpotlightTargets()
    var khataStep by rememberSaveable { mutableIntStateOf(0) }
    val tourOrderId by shopVm.tourOrderId.collectAsStateWithLifecycle()
    val tourCustId = state.orders.firstOrNull { it.id == tourOrderId }?.custId

    LaunchedEffect(Unit) { Analytics.screen("customers") }

    val withBal = remember(state) { state.customers.map { it to Selectors.balance(state, it.id) } }
    val owe = withBal.filter { it.second > 0 }
    val adv = withBal.filter { it.second < 0 }
    val sumOwe = owe.sumOf { it.second }
    val sumAdv = adv.sumOf { it.second }

    val q = query.trim()
    val qd = q.filter { it.isDigit() }
    var list = withBal.filter { (_, b) -> when (filter) { "baaki" -> b > 0; "advance" -> b < 0; else -> true } }
    if (q.isNotEmpty()) list = list.filter { (c, _) -> c.name.contains(q, true) || (qd.length >= 3 && c.phone.contains(qd)) }
    list = when (filter) {
        "baaki" -> list.sortedByDescending { it.second }
        "advance" -> list.sortedBy { it.second }
        else -> list.sortedBy { it.first.agoRank }
    }

    // No customers yet: no search, ₹0 tiles or floating button — just one clear way to add the first one.
    val noCustomers = state.customers.isEmpty()
    // trigger "list" = the bottom bar's Add customer (the old floating button); "list_empty" = the empty screen's button.
    fun addCustomer(trigger: String = "list") { active = ActiveSheet.CustomerForm(editId = null, ctx = "list", trigger = trigger) }

    Column(Modifier.fillMaxSize().background(Tokens.Bg).windowInsetsPadding(WindowInsets.systemBars.only(androidx.compose.foundation.layout.WindowInsetsSides.Top + androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Customers"), style = bric(24, FontWeight.Bold), maxLines = 1)
                Text(if (state.customers.size == 1) tr("{n} customer", "n" to state.customers.size) else tr("{n} customers", "n" to state.customers.size), style = fig(13, color = Tokens.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 3.dp))
            }
            if (!noCustomers) {
                FieldBox(query, { query = it }, placeholder = tr("Search name or phone"), height = 48.dp, leading = {
                    Icon(Icons.Outlined.Search, null, tint = Tokens.Muted, modifier = Modifier.size(20.dp))
                })
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterTile(tr("All"), Money.grouping(state.customers.size.toLong()), tr("customers"), Tokens.Ink, filter == "all", Modifier.weight(1f).fillMaxHeight()) { filter = "all" }
                    FilterTile(tr("Khata"), Money.rupees(sumOwe), tr("{n} to collect", "n" to owe.size), Tokens.OrangeText, filter == "baaki", Modifier.weight(1f).fillMaxHeight().spotlightTarget(targets, "khata_tile")) { filter = if (filter == "baaki") "all" else "baaki" }
                    FilterTile(tr("Advance"), Money.rupees(sumAdv), tr("{n} paid extra", "n" to adv.size), Tokens.BlueText, filter == "advance", Modifier.weight(1f).fillMaxHeight()) { filter = if (filter == "advance") "all" else "advance" }
                }
            }
        }
        if (noCustomers) {
            NoCustomers(Modifier.weight(1f), onAdd = { addCustomer("list_empty") })
        } else Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.first.id }) { (c, bal) ->
                    // The guide points at the customer of its order (else the first row).
                    val pointed = c.id == (tourCustId ?: list.firstOrNull()?.first?.id)
                    Box(if (pointed) Modifier.spotlightTarget(targets, "khata_row") else Modifier) {
                        CustomerRow(state, c, bal) {
                            if (pointed && tour == TourStage.KHATA && khataStep == 1) shopVm.tourKhataDone()
                            navigator.openCustomer(c.id, "customers")
                        }
                    }
                }
                if (list.isEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (q.isNotEmpty()) tr("No customer found for “{query}”", "query" to q) else tr("No customers here"), style = fig(16, FontWeight.SemiBold), textAlign = TextAlign.Center)
                            val label = if (q.isNotEmpty()) (if (qd.length >= 3) tr("Add customer with this number") else tr("Add “{name}” as customer", "name" to q.replaceFirstChar { it.uppercase() })) else tr("Add customer")
                            if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS)) Box(Modifier.rounded(12.dp).background(Tokens.Blue).tap {
                                active = ActiveSheet.CustomerForm(editId = null, ctx = "list", trigger = "list_with_query", prefillName = if (qd.length >= 3) "" else q.replaceFirstChar { it.uppercase() }, prefillPhone = if (qd.length >= 3) qd.takeLast(10) else "")
                            }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                                Text(label, style = fig(15, FontWeight.Bold, Tokens.OnDark), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        // Ask + "Add customer" in the bottom bar (owner, 2026-10-25), like New order on Orders.
        // No customers yet: the empty screen has its own button, so just Ask in the middle.
        BottomNav(
            current = NavTab.CUSTOMERS, itemModifier = { Modifier.spotlightTarget(targets, "nav_${it.name}") },
            onNewOrder = if (noCustomers) null else ({ addCustomer() }), primaryLabel = tr("Add customer"),
            primaryIcon = androidx.compose.material.icons.Icons.Outlined.PersonAdd,
            onSelect = navigator::selectTab,
        )
    }

    if (active == null) when (tour) {
        TourStage.KHATA -> when {
            noCustomers || khataStep == 0 -> Spotlight(
                targets, "khata_tile", TourSteps.khataTile,
                next = tr("Next"), onNext = { if (noCustomers) shopVm.tourKhataDone() else khataStep = 1 },
                onSkip = { shopVm.tourSkip(TourSteps.khataTile) },
            )
            else -> Spotlight(
                targets, "khata_row", TourSteps.khataCustomer,
                next = tr("Next"), onNext = { shopVm.tourKhataDone() },
                onSkip = { shopVm.tourSkip(TourSteps.khataCustomer) },
            )
        }
        TourStage.EARNINGS -> Spotlight(targets, "nav_EARNINGS", TourSteps.earningsTab, onSkip = { shopVm.tourSkip(TourSteps.earningsTab) })
        else -> Unit
    }

    SheetHost(active, state, shopVm, navigator, onOpen = { active = it }, onDismiss = { active = null })
}

/** Empty Customers tab: icon, one line of what to do, one big button. */
@Composable
private fun NoCustomers(modifier: Modifier, onAdd: () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(88.dp).rounded(999.dp).background(Tokens.BlueLight), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Groups, null, tint = Tokens.Blue, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(tr("You have no customers added"), style = bric(22, FontWeight.Bold), textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            tr("Add your customer's name and phone number once. Next time, just search and take their order."),
            style = fig(15, color = Tokens.Muted), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS)) PrimaryButton(tr("Add customers"), height = 56.dp, onClick = onAdd)
    }
}

@Composable
private fun FilterTile(label: String, value: String, sub: String, tone: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (selected) Tokens.Ink else Tokens.Card
    Column(
        modifier.heightIn(min = 74.dp).rounded(14.dp).background(bg).border(1.dp, if (selected) Tokens.Ink else Tokens.CardBorder, RoundedCornerShape(14.dp)).tap(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.Start,
    ) {
        Text(label, style = fig(12, FontWeight.Bold, if (selected) Tokens.OnDarkMuted else tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
        FitText(value, style = bric(18, FontWeight.Bold, if (selected) Tokens.OnDark else tone))
        Text(sub, style = fig(11, color = if (selected) Tokens.OnDarkMuted else Tokens.Muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CustomerRow(state: com.dailyworks.apnalaundry.domain.LaundryState, c: Customer, bal: Int, onClick: () -> Unit) {
    val avBg = if (bal > 0) Tokens.OrangeLight else if (bal < 0) Tokens.BlueLight else Tokens.NeutralFill
    val avFg = if (bal > 0) Tokens.OrangeText else if (bal < 0) Tokens.BlueText else Tokens.InkSecondary
    val count = Selectors.orderCount(state, c)
    AppCard {
        Row(Modifier.fillMaxWidth().tap(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(42.dp).rounded(999.dp).background(avBg), contentAlignment = Alignment.Center) {
                Text(Selectors.initials(c.name), style = fig(14, FontWeight.Bold, avFg))
            }
            Column(Modifier.weight(1f)) {
                Text(c.name, style = fig(16, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // The phone first: on a narrow phone it's the order history that gets cut.
                Text(
                    (if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.SEE_PHONES)) Selectors.fmtPhone(c.phone) + " · " else "") +
                        (if (count > 0) tr("Last order {when} · {n} orders", "when" to lastLabel(c), "n" to count) else tr("New customer")),
                    style = fig(13, color = Tokens.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                if (bal != 0) Text(Money.rupees(bal), style = fig(16, FontWeight.Bold, avFg), maxLines = 1, softWrap = false)
                Text(if (bal > 0) tr("khata") else if (bal < 0) tr("advance") else tr("All clear"), style = fig(12, color = avFg), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The stored "Last order …" label: "Today" is the app's word (shown in the app's language); a date stays as stored. */
private fun lastLabel(c: Customer): String = if (c.lastLabel == "Today") tr("Today") else c.lastLabel
