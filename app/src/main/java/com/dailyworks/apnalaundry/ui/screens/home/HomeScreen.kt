package com.dailyworks.apnalaundry.ui.screens.home

import com.dailyworks.apnalaundry.ui.components.FitText
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import org.koin.compose.koinInject
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.LaundryMath
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import com.dailyworks.apnalaundry.domain.HomePickups
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.BottomNav
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.NavTab
import com.dailyworks.apnalaundry.ui.components.OrderCard
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.SectionLabel
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.screens.paywall.ShopLoader
import com.dailyworks.apnalaundry.ui.sheets.ActiveSheet
import com.dailyworks.apnalaundry.ui.sheets.SheetHost
import com.dailyworks.apnalaundry.ui.theme.Tokens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import com.dailyworks.apnalaundry.ui.components.showDatePicker
import com.dailyworks.apnalaundry.ui.tour.Spotlight
import com.dailyworks.apnalaundry.ui.tour.TourStage
import com.dailyworks.apnalaundry.ui.tour.TourSteps
import com.dailyworks.apnalaundry.ui.tour.rememberSpotlightTargets
import com.dailyworks.apnalaundry.ui.tour.spotlightTarget

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(shopVm: ShopViewModel, navigator: AppNavigator) {
    val state by shopVm.state.collectAsStateWithLifecycle()
    val hidden by shopVm.hideAmounts.collectAsStateWithLifecycle()
    val loaded by shopVm.loaded.collectAsStateWithLifecycle()
    val tour by shopVm.tour.collectAsStateWithLifecycle()
    val tourPaused by shopVm.tourPaused.collectAsStateWithLifecycle()
    val waPrompt by shopVm.waPrompt.collectAsStateWithLifecycle()
    val demoUrl by koinInject<com.dailyworks.apnalaundry.data.AppConfigRepository>().demoVideoUrl
        .collectAsStateWithLifecycle(initialValue = com.dailyworks.apnalaundry.data.AppConfigRepository.DEFAULT_DEMO_VIDEO)
    // A mylaundry://demo link opens the video straight away.
    var demoOpen by remember { mutableStateOf(com.dailyworks.apnalaundry.push.DeepLinks.takeHint("demo") != null).also { if (it.value) Analytics.demoVideoOpened("push") } }
    val targets = rememberSpotlightTargets()
    val context = LocalContext.current

    // The database hasn't answered yet: the state is a placeholder, and its zero
    // orders would flash "Your shop is ready!" for a second. Keep the gate's loader.
    if (!loaded) { ShopLoader(); return }

    // Saveable: Back from an order (opened from search results) lands on the same view.
    var tabPickup by rememberSaveable { mutableStateOf(true) }
    var selDate by rememberSaveable { mutableStateOf(AppDate.TODAY) }
    // Past midnight (app left open overnight): move "Today" to the new day.
    LaunchedEffect(Unit) {
        var today = AppDate.TODAY
        while (true) {
            kotlinx.coroutines.delay(60_000)
            val now = AppDate.TODAY
            if (now != today) {
                if (selDate == today) selDate = now
                today = now
            }
        }
    }
    var filter by rememberSaveable { mutableStateOf("all") }
    // Search (all dates). The bottom nav clears it, so coming back starts empty.
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    // Tapping search on a short phone: the dashboard, dates and filters fold away
    // while the keyboard is up, so the field (and the results) stay in sight.
    var searchFocused by remember { mutableStateOf(false) }
    @OptIn(ExperimentalLayoutApi::class)
    val compact = searching || (searchFocused && WindowInsets.isImeVisible)
    val listState = rememberLazyListState()
    // The sales / orders-today cards fold with the finger: scrolling the orders up shrinks
    // them first (the list waits), pulling down at the top of the list grows them back;
    // let go half-way and they settle open or shut. Only their height changes per frame
    // (a layout-phase read, no recomposition) — the tabs, dates and filters stay.
    var dashMax by remember { mutableIntStateOf(0) } // their full height, px
    var dashOffset by remember { mutableFloatStateOf(0f) } // 0 = open … -dashMax = folded
    val collapseOnScroll = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            private fun fold(dy: Float): Float {
                if (dashMax == 0) return 0f
                val next = (dashOffset + dy).coerceIn(-dashMax.toFloat(), 0f)
                val used = next - dashOffset
                dashOffset = next
                return used
            }

            // Up: the cards fold before the list moves.
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) =
                if (available.y < 0f) androidx.compose.ui.geometry.Offset(0f, fold(available.y)) else androidx.compose.ui.geometry.Offset.Zero

            // Down past the top of the list: they unfold.
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) =
                if (available.y > 0f) androidx.compose.ui.geometry.Offset(0f, fold(available.y)) else androidx.compose.ui.geometry.Offset.Zero

            // Never left half-way.
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                val max = dashMax.toFloat()
                if (max > 0f && dashOffset < 0f && dashOffset > -max) {
                    val target = if (dashOffset < -max / 2) -max else 0f
                    androidx.compose.animation.core.animate(dashOffset, target, animationSpec = androidx.compose.animation.core.tween(160)) { v, _ -> dashOffset = v }
                }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    // All-dates search: once per change of the query or the data, not on every redraw.
    val results = remember(state.orders, state.customers, query, tabPickup) {
        if (query.isBlank()) emptyList() else searchResults(state, query, tabPickup)
    }
    // "Home pickup" (Pickups tab): all dates, so the date strip folds away while it is on.
    val homePickups = remember(state.orders) { HomePickups.byMonth(state.orders) }
    val homeCount = homePickups.values.sumOf { it.size }
    val homeOnly = tabPickup && filter == FILTER_HOME
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val typeQuery: (String) -> Unit = { v ->
        if (!searching && v.isNotBlank()) Analytics.orderSearchOpened()
        query = v
    }
    var active by remember { mutableStateOf<ActiveSheet?>(null) }

    val startNewOrder: (String) -> Unit = { from -> navigator.openNewOrder(from = from) }

    // The guide, parts 2–3: bring its order's card on screen (tab + day), so the
    // arrow can point at the card's button.
    val tourOrder = if (tour == TourStage.STATUS && !tourPaused) shopVm.tourOrder(state) else null
    LaunchedEffect(tourOrder?.id, tourOrder?.status) {
        val o = tourOrder ?: return@LaunchedEffect
        val today = AppDate.TODAY
        query = ""; filter = "all"
        if (o.status == OrderStatus.READY) {
            tabPickup = false
            selDate = if (o.deliveryDate.isBlank() || o.deliveryDate < today) today else o.deliveryDate
        } else {
            tabPickup = true
            selDate = if (o.status == OrderStatus.CREATED && o.pickupDate < today) today else o.pickupDate
        }
    }
    // ...and scroll to its card when it's off screen (the list shows ~1 card on a small phone).
    LaunchedEffect(tourOrder?.id, tourOrder?.status, selDate, tabPickup, filter, searching) {
        val o = tourOrder ?: return@LaunchedEffect
        if (searching) return@LaunchedEffect
        val i = cardIndex(state, o.id, selDate, tabPickup, filter) ?: return@LaunchedEffect
        val info = listState.layoutInfo
        val card = info.visibleItemsInfo.firstOrNull { it.index == i }
        if (card == null || card.offset + card.size > info.viewportEndOffset) listState.animateScrollToItem(i)
    }
    // Saved without opening its bill (or back from it): on to the order's status.
    LaunchedEffect(tour) { if (tour == TourStage.BILL) shopVm.setTour(TourStage.STATUS) }
    fun actTarget(o: Order): Modifier = if (o.id == tourOrder?.id) Modifier.spotlightTarget(targets, "tour_act") else Modifier

    LaunchedEffect(Unit) { Analytics.screen("home") }

    fun act(o: Order) {
        when (o.status) {
            OrderStatus.CREATED -> if (o.lines.isEmpty()) active = ActiveSheet.Count(o.id, OrderStatus.RECEIVED) else shopVm.markPickedUp(o.id)
            OrderStatus.RECEIVED -> if (o.lines.isEmpty()) active = ActiveSheet.Count(o.id, OrderStatus.READY) else active = ActiveSheet.Ready(o.id) // asks the delivery date
            OrderStatus.READY -> active = ActiveSheet.Pay(o.id)
            else -> Unit
        }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
        // Header
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Shop name ▾: the shops sheet — switch shop, edit this shop, add a shop (paid).
            Row(Modifier.weight(1f).tap { active = ActiveSheet.Shops("home") }, verticalAlignment = Alignment.CenterVertically) {
                Text(state.shop.name, style = bric(22, FontWeight.Bold), modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Filled.KeyboardArrowDown, tr("Switch shop"), tint = Tokens.Ink, modifier = Modifier.size(24.dp))
            }
            // Demo: the how-to video, played in the app (link from the server, saved; built-in fallback).
            if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.isOwner) Row(
                Modifier.height(44.dp).rounded(999.dp).background(Tokens.Card).border(1.dp, Tokens.CardBorder, RoundedCornerShape(999.dp))
                    .tap { demoOpen = true; Analytics.demoVideoOpened("home") }.padding(start = 12.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                com.dailyworks.apnalaundry.ui.components.YouTubeMark()
                Text(tr("Demo"), style = fig(14, FontWeight.Bold))
            }
        }
        if (demoOpen) com.dailyworks.apnalaundry.ui.components.DemoVideoDialog(demoUrl) { demoOpen = false }
        // Staff (1.0.20): "Ramesh · staff at Sharma Laundry", and the once-only welcome.
        com.dailyworks.apnalaundry.ui.screens.staff.StaffHomeTop()
        // Get customers (1.0.22): a lead waiting for the owner — the "ride request" card.
        com.dailyworks.apnalaundry.ui.screens.leads.LeadsHomeCard(navigator)

        val noOrders = state.orders.isEmpty()

        if (!noOrders) {
            // While searching only the tabs stay, so switching tab re-runs the search there.
            // The sales / orders-today cards fold as the orders scroll (owner, 2026-10-25):
            // drawn at full size, shown only as tall as dashOffset leaves, slid up and faded.
            if (!compact) {
                Box(
                    Modifier
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            val p = measurable.measure(constraints)
                            val shift = dashOffset.roundToInt().coerceAtLeast(-p.height)
                            layout(p.width, p.height + shift) { p.placeRelative(0, shift) }
                        }
                        .graphicsLayer { alpha = if (dashMax > 0) (1f + dashOffset / dashMax).coerceIn(0f, 1f) else 1f },
                ) {
                    Box(Modifier.onSizeChanged { s ->
                        dashMax = s.height
                        dashOffset = dashOffset.coerceIn(-s.height.toFloat(), 0f)
                    }) {
                        DashboardStrip(state, selDate, hidden, onEye = shopVm::toggleHideAmounts, onOpen = { navigator.openEarnings() })
                    }
                }
            }
            TabRow(state, tabPickup, selDate) { tabPickup = it; filter = "all" }
            if (!compact) {
                if (!homeOnly) DateStrip(state, tabPickup, selDate) { selDate = it }
                FilterTabs(state, tabPickup, selDate, filter, homeCount) {
                    // Another list: start at its top.
                    if (it != filter) scope.launch { listState.scrollToItem(0) }
                    filter = it
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (noOrders) {
                EmptyHome(Modifier.spotlightTarget(targets, "new_order")) { startNewOrder("empty_home") }
                return@Box
            }
            LazyColumn(Modifier.fillMaxSize().nestedScroll(collapseOnScroll), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Sticky: stays on screen while scrolling orders.
                stickyHeader(key = "search") {
                    Box(Modifier.fillMaxWidth().background(Tokens.Bg).padding(top = 4.dp, bottom = 2.dp)) {
                        SearchBar(query, typeQuery) { searchFocused = it }
                    }
                }
                if (searching) {
                    item(key = "count") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (tabPickup) {
                                    if (results.size == 1) tr("{n} order in Pickups · all dates", "n" to results.size) else tr("{n} orders in Pickups · all dates", "n" to results.size)
                                } else {
                                    if (results.size == 1) tr("{n} order in Deliveries · all dates", "n" to results.size) else tr("{n} orders in Deliveries · all dates", "n" to results.size)
                                },
                                style = fig(14, color = Tokens.Muted), modifier = Modifier.weight(1f),
                            )
                            Text(tr("Clear search"), style = fig(14, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { query = "" }.padding(vertical = 8.dp))
                        }
                    }
                    if (results.isEmpty()) {
                        item(key = "none") {
                            val q = query.trim()
                            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(tr("No order found for “{query}”", "query" to q), style = fig(16, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                Text(tr("Check the spelling, or take a new order for them."), style = fig(14, color = Tokens.Muted), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS)) Row(
                                    Modifier.padding(top = 4.dp).height(48.dp).rounded(12.dp).background(Tokens.Blue)
                                        .tap { navigator.openNewOrder(from = "home", query = q) }.padding(horizontal = 20.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Filled.Add, null, tint = Tokens.OnDark, modifier = Modifier.size(20.dp))
                                    Text(tr("New order for “{query}”", "query" to q), style = fig(15, FontWeight.Bold, Tokens.OnDark), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    items(results, key = { "s${it.id}" }) { o -> OrderCard(state, o, tabPickup, false, { navigator.openOrder(o.id) }, { act(o) }, { active = ActiveSheet.Menu(o.id) }, { dial(context, o, state) }, showDate = true, actionModifier = actTarget(o)) }
                    return@LazyColumn
                }

                if (homeOnly) {
                    homePickups.forEach { (month, orders) ->
                        item(key = "m$month") {
                            val n = if (orders.size == 1) tr("{n} order", "n" to orders.size) else tr("{n} orders", "n" to orders.size)
                            SectionLabel("${AppDate.month(orders.first().pickupDate)} · $n", modifier = Modifier.padding(top = 6.dp))
                        }
                        items(orders, key = { "h${it.id}" }) { o -> OrderCard(state, o, true, false, { navigator.openOrder(o.id) }, { act(o) }, { active = ActiveSheet.Menu(o.id) }, { dial(context, o, state) }, showDate = true, actionModifier = actTarget(o)) }
                    }
                    if (homePickups.isEmpty()) item(key = "nohome") {
                        Text(tr("No pickups"), style = fig(16, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(40.dp))
                    }
                    return@LazyColumn
                }

                // Pending group (today only)
                if (selDate == AppDate.TODAY) {
                    val pending = pendingOf(state, tabPickup).filter { pass(state, it, tabPickup, filter) }.sortedWith(byTodo())
                    if (pending.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                                Box(Modifier.size(7.dp).rounded(999.dp).background(Tokens.Orange))
                                SectionLabel(if (tabPickup) tr("Pending from earlier · {n}", "n" to pending.size) else tr("Late or no delivery date · {n}", "n" to pending.size), color = Tokens.OrangeText)
                            }
                        }
                        items(pending, key = { "p${it.id}" }) { o -> OrderCard(state, o, tabPickup, true, { navigator.openOrder(o.id) }, { act(o) }, { active = ActiveSheet.Menu(o.id) }, { dial(context, o, state) }, actionModifier = actTarget(o)) }
                    }
                }

                val list = dayOrders(state, selDate, tabPickup).filter { pass(state, it, tabPickup, filter) }.sortedWith(byTodo())
                item { SectionLabel(AppDate.long(selDate), modifier = Modifier.padding(top = 6.dp)) }
                if (list.isEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (tabPickup) tr("No pickups") else tr("No deliveries"), style = fig(16, FontWeight.Bold))
                            Text(tr("Nothing here for {date}.", "date" to AppDate.long(selDate)), style = fig(14, color = Tokens.Muted))
                        }
                    }
                }
                items(list, key = { "d${it.id}" }) { o -> OrderCard(state, o, tabPickup, false, { navigator.openOrder(o.id) }, { act(o) }, { active = ActiveSheet.Menu(o.id) }, { dial(context, o, state) }, actionModifier = actTarget(o)) }
            }

        }

        // New order lives in the bottom bar now (with Ask); the guide's arrow points there.
        // The empty Home has its own big button, so its bar is the other tabs' one: Ask in
        // the middle, no New order (owner, 2026-10-25).
        BottomNav(
            NavTab.ORDERS, itemModifier = { Modifier.spotlightTarget(targets, "nav_${it.name}") },
            newOrderModifier = Modifier.spotlightTarget(targets, "new_order"),
            onNewOrder = if (noOrders) null else ({ startNewOrder("home") }),
            onAsk = { start -> navigator.openAssistant("nav", start) },
        ) { query = ""; navigator.selectTab(it) }
    }

    // The guide on Home: New order (part 1), the order's card (2–3), then the
    // Customers and Earnings tabs (4–5). Hidden while a sheet or the WhatsApp
    // question is open — those carry their own tip.
    if (active == null && waPrompt == null) when (tour) {
        TourStage.ORDER -> {
            LaunchedEffect(Unit) { shopVm.tourAutoStart() }
            val first = state.orders.isEmpty()
            val step = TourSteps.homeNewOrder(if (first) tr("Create New Order") else tr("New order"), firstOrder = first)
            Spotlight(targets, "new_order", step, onSkip = { shopVm.tourSkip(step) })
        }
        TourStage.STATUS -> tourOrder?.let { o ->
            val step = when (o.status) {
                OrderStatus.CREATED -> TourSteps.pickedUp
                OrderStatus.RECEIVED -> TourSteps.markReady
                else -> TourSteps.markDelivered
            }
            Spotlight(targets, "tour_act", step, alt = tr("Later"), onAlt = { shopVm.tourLater(step) }, onSkip = { shopVm.tourSkip(step) })
        }
        TourStage.KHATA -> Spotlight(targets, "nav_CUSTOMERS", TourSteps.khataTab, onSkip = { shopVm.tourSkip(TourSteps.khataTab) })
        TourStage.EARNINGS -> Spotlight(targets, "nav_EARNINGS", TourSteps.earningsTab, onSkip = { shopVm.tourSkip(TourSteps.earningsTab) })
        else -> Unit
    }

    SheetHost(active, state, shopVm, navigator, onOpen = { active = it }, onDismiss = { active = null })
}

// ---------- search ----------
/** Search bar above the order cards: 48dp, white, blue border while a search is active. */
@Composable
private fun SearchBar(value: String, onChange: (String) -> Unit, onFocus: (Boolean) -> Unit) {
    val on = value.isNotBlank()
    Row(
        Modifier.fillMaxWidth().height(48.dp).rounded(14.dp).background(Tokens.Card)
            .border(1.5.dp, if (on) Tokens.Blue else Tokens.FieldBorder, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Search, null, tint = if (on) Tokens.Blue else Tokens.Muted, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(tr("Search name, phone or order no."), style = fig(16, color = Tokens.Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = fig(16, FontWeight.SemiBold),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Tokens.Blue),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                modifier = Modifier.fillMaxWidth().onFocusChanged { onFocus(it.isFocused) },
            )
        }
        if (value.isNotEmpty()) {
            Box(Modifier.size(44.dp).tap { onChange("") }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(24.dp).rounded(999.dp).background(Tokens.NeutralFill), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, tr("Clear search"), tint = Tokens.InkSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

// ---------- empty state (brand-new shop) ----------
@Composable
private fun EmptyHome(buttonModifier: Modifier = Modifier, onNewOrder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().rounded(16.dp).background(Tokens.Card).border(1.dp, Tokens.CardBorder, RoundedCornerShape(16.dp)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(84.dp).rounded(999.dp).background(Tokens.BlueLight), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Checkroom, null, tint = Tokens.Blue, modifier = Modifier.size(40.dp))
            }
            Text(tr("Your shop is ready!"), style = bric(28, FontWeight.Bold))
            Text(
                tr("No orders yet. Take your first one — it takes less than a minute."),
                style = fig(15, color = Tokens.Muted), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS)) PrimaryButton(tr("Create New Order"), buttonModifier, height = 56.dp, onClick = onNewOrder)
        }

        Column(
            Modifier.fillMaxWidth().rounded(16.dp).background(Tokens.Card).border(1.dp, Tokens.CardBorder, RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionLabel(tr("How it works"))
            HowStep(1, tr("Take the order"), tr("Pick the customer and clothes. The bill is made for you."))
            HowStep(2, tr("Mark it ready"), tr("The customer gets a WhatsApp that clothes are ready."))
            HowStep(3, tr("Hand over and collect money"), tr("Cash, UPI or khata — it all adds up in Earnings."))
        }

        Text(
            tr("Your prices are already set. Change them anytime from Services at the top."),
            style = fig(13, color = Tokens.Muted), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun HowStep(n: Int, title: String, desc: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).rounded(999.dp).background(Tokens.Ink), contentAlignment = Alignment.Center) {
            Text("$n", style = fig(14, FontWeight.Bold, Tokens.OnDark))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = fig(16, FontWeight.Bold))
            Text(desc, style = fig(13, color = Tokens.Muted))
        }
    }
}

// ---------- header pieces ----------
@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, cd: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).rounded(999.dp).background(Tokens.Card).border(1.dp, Tokens.CardBorder, RoundedCornerShape(999.dp)).tap(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, cd, tint = Tokens.Ink, modifier = Modifier.size(20.dp))
    }
}

/**
 * Two tiles for the picked day, from live orders only (a deleted or
 * cancelled order never counts): how many orders are dated that day — the
 * order's own date (pickup / drop-off), same as the lists, not the day it
 * was typed in — and their sales, the total of those bills. Both open Earnings.
 */
@Composable
private fun DashboardStrip(state: LaundryState, selDate: String, hidden: Boolean, onEye: () -> Unit, onOpen: () -> Unit) {
    if (!com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.SEE_EARNINGS)) return // staff (1.0.20): sales are the owner's
    val day = state.orders.filter { it.pickupDate == selDate && it.status != OrderStatus.CANCELLED }
    val newOrders = day.size
    val sales = day.sumOf { LaundryMath.amtOf(it) }
    // Whole phrases per day (today / tomorrow / yesterday / a date), so each translates as one.
    val df = AppDate.daysBetween(AppDate.TODAY, selDate)
    val date = AppDate.plain(selDate)
    val one = newOrders == 1
    val ordersText = when (df) {
        0 -> if (one) tr("Order today") else tr("Orders today")
        1 -> if (one) tr("Order tomorrow") else tr("Orders tomorrow")
        -1 -> if (one) tr("Order yesterday") else tr("Orders yesterday")
        else -> if (one) tr("Order on {date}", "date" to date) else tr("Orders on {date}", "date" to date)
    }
    val salesText = when (df) {
        0 -> tr("Sales today")
        1 -> tr("Sales tomorrow")
        -1 -> tr("Sales yesterday")
        else -> tr("Sales on {date}", "date" to date)
    }
    Row(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp).fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // New orders — white card
        Column(
            Modifier.weight(1f).fillMaxHeight().rounded(18.dp).background(Tokens.Card)
                .border(1.dp, Tokens.CardBorder, RoundedCornerShape(18.dp)).tap(onClick = onOpen).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(34.dp).rounded(10.dp).background(Tokens.BlueLight), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.ReceiptLong, null, tint = Tokens.Blue, modifier = Modifier.size(20.dp))
            }
            Column {
                Text("$newOrders", style = bric(28, FontWeight.Bold))
                Text(ordersText, style = fig(12, FontWeight.SemiBold, Tokens.Muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        // Sales — solid blue card
        Column(
            Modifier.weight(1.3f).fillMaxHeight().rounded(18.dp).background(Tokens.Blue).tap(onClick = onOpen).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).rounded(10.dp).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text("₹", style = fig(18, FontWeight.Bold, Tokens.OnDark))
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(34.dp).rounded(999.dp).tap(onClick = onEye), contentAlignment = Alignment.Center) {
                    Icon(if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, tr("Show or hide amounts"), tint = Tokens.OnDark.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
                }
            }
            Column {
                FitText(if (hidden) "₹ ••••" else Money.rupees(sales), style = bric(28, FontWeight.Bold, Tokens.OnDark))
                Text(salesText, style = fig(12, FontWeight.SemiBold, Tokens.OnDark.copy(alpha = 0.8f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TabRow(state: LaundryState, pickup: Boolean, selDate: String, onSelect: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 0.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(true, false).forEach { pk ->
            val on = pickup == pk
            val n = tabTodo(state, pk, selDate)
            Row(
                Modifier.weight(1f).height(48.dp).rounded(14.dp).background(if (on) Tokens.Ink else Tokens.Card).border(1.5.dp, if (on) Tokens.Ink else Tokens.CardBorder, RoundedCornerShape(14.dp)).tap { onSelect(pk) }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Icon(if (pk) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, null, tint = if (on) Tokens.OnDark else Tokens.Ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (pk) tr("Pickups") else tr("Deliveries"), style = fig(16, FontWeight.Bold, if (on) Tokens.OnDark else Tokens.Ink),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.height(22.dp).widthIn(min = 22.dp).rounded(999.dp).background(if (n > 0) Tokens.Orange else if (on) Tokens.DarkChipTrack else Tokens.NeutralFill).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (n > 99) "99+" else "$n", style = fig(12, FontWeight.Bold, if (n > 0) Tokens.OnDark else if (on) Tokens.OnDark else Tokens.InkSecondary), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Days the strip shows around today (orders can be dated in the past). */
private const val STRIP_BACK = 60
private const val STRIP_AHEAD = 30

@Composable
private fun DateStrip(state: LaundryState, pickup: Boolean, selDate: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val today = AppDate.TODAY
    // Stretch the range when the date picker jumps outside it.
    val back = maxOf(STRIP_BACK, -AppDate.daysBetween(today, selDate))
    val ahead = maxOf(STRIP_AHEAD, AppDate.daysBetween(today, selDate))
    val days = (-back..ahead).toList()
    val list = rememberLazyListState()
    val density = LocalDensity.current
    var first by remember { mutableStateOf(true) }
    // Keep the selected day in view: centred on open, smoothly after a pick.
    LaunchedEffect(selDate, back) {
        val idx = days.indexOf(AppDate.daysBetween(today, selDate)).coerceAtLeast(0)
        val half = list.layoutInfo.viewportSize.width / 2
        val cell = with(density) { 52.dp.roundToPx() }
        val offset = -(half - cell / 2).coerceAtLeast(0)
        if (first) list.scrollToItem(idx, offset) else list.animateScrollToItem(idx, offset)
        first = false
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            state = list,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(days, key = { it }) { i ->
                val iso = AppDate.add(today, i)
                val on = selDate == iso
                val n = state.orders.count { onDate(it, iso, pickup) && it.status != OrderStatus.CANCELLED }
                Column(
                    Modifier.width(50.dp).height(58.dp).rounded(12.dp).background(if (on) Tokens.Ink else Color.Transparent).border(1.5.dp, if (on) Tokens.Ink else Color.Transparent, RoundedCornerShape(12.dp)).tap { onPick(iso) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(if (i == 0) tr("Today") else if (AppDate.dayOfMonth(iso) == 1) AppDate.plain(iso).split(" ").last() else AppDate.dayName(iso), style = fig(11, FontWeight.Bold, if (on) Tokens.OnDarkMuted else if (i == 0) Tokens.Blue else Tokens.Muted))
                    Text("${AppDate.dayOfMonth(iso)}", style = fig(16, FontWeight.Bold, if (on) Tokens.OnDark else Tokens.Ink))
                    Text(if (n > 0) "$n" else "", style = fig(11, FontWeight.Bold, if (on) Tokens.BlueBar else Tokens.Blue))
                }
            }
        }
        // Jump to any date (past orders included).
        Box(
            Modifier.padding(end = 8.dp).size(44.dp).rounded(12.dp).tap { showDatePicker(context, selDate, null, onPick) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.CalendarMonth, tr("Pick a date"), tint = Tokens.Blue, modifier = Modifier.size(22.dp))
        }
    }
}

private const val FILTER_HOME = "home"

@Composable
private fun FilterTabs(state: LaundryState, pickup: Boolean, selDate: String, filter: String, homeCount: Int, onSelect: (String) -> Unit) {
    // Home pickup sits second, in sight on a small phone; only for shops that collect from homes.
    val defs = if (pickup) listOfNotNull("all" to tr("All"), if (homeCount > 0 || filter == FILTER_HOME) FILTER_HOME to tr("Home pickup") else null, "created" to tr("To pick up"), "received" to tr("Received"), "cancelled" to tr("Cancelled"))
    else listOf("all" to tr("All"), "notready" to tr("Not ready"), "ready" to tr("Ready"), "delivered" to tr("Delivered"))
    val day = dayOrders(state, selDate, pickup)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        defs.forEach { (key, label) ->
            val on = filter == key
            val n = if (key == FILTER_HOME) homeCount else if (key == "all") day.count { it.status != OrderStatus.CANCELLED } else day.count { groupOf(it, pickup) == key }
            Column(Modifier.tap { onSelect(key) }.height(44.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(label, style = fig(14, FontWeight.Bold, if (on) Tokens.Ink else Tokens.Muted))
                    Text("$n", style = fig(14, FontWeight.SemiBold, Tokens.Faint))
                }
                Box(Modifier.padding(top = 4.dp).height(2.5.dp).width(if (on) 40.dp else 0.dp).background(Tokens.Ink))
            }
        }
    }
}

// ---------- pure home logic (ported from prototype vHome) ----------
// Ready and delivered orders are past pickup: they live under Deliveries only.
private fun onDate(o: Order, iso: String, pickup: Boolean): Boolean =
    if (pickup) o.pickupDate == iso && o.status != OrderStatus.READY && o.status != OrderStatus.DELIVERED
    else (o.deliveryDate == iso && o.status != OrderStatus.CANCELLED)

private fun isTodo(o: Order, pickup: Boolean): Boolean =
    if (pickup) o.status == OrderStatus.CREATED else o.status in listOf(OrderStatus.CREATED, OrderStatus.RECEIVED, OrderStatus.READY)

private fun groupOf(o: Order, pickup: Boolean): String =
    if (pickup) when (o.status) { OrderStatus.CREATED -> "created"; OrderStatus.CANCELLED -> "cancelled"; else -> "received" }
    else if (o.status == OrderStatus.CREATED || o.status == OrderStatus.RECEIVED) "notready" else o.status.name.lowercase()

private fun rank(s: OrderStatus) = when (s) {
    OrderStatus.CREATED -> 0; OrderStatus.RECEIVED -> 1; OrderStatus.READY -> 2; OrderStatus.DELIVERED -> 3; OrderStatus.CANCELLED -> 4
}

private fun byTodo(): Comparator<Order> = compareBy<Order> { rank(it.status) }.thenByDescending { it.express }.thenBy { it.id }

private fun pendingOf(state: LaundryState, pickup: Boolean): List<Order> = state.orders.filter { o ->
    if (pickup) o.status == OrderStatus.CREATED && o.pickupDate < AppDate.TODAY
    else o.status in listOf(OrderStatus.CREATED, OrderStatus.RECEIVED, OrderStatus.READY) && ((o.deliveryDate.isNotBlank() && o.deliveryDate < AppDate.TODAY) || o.deliveryDate.isBlank())
}

private fun dayOrders(state: LaundryState, iso: String, pickup: Boolean): List<Order> =
    state.orders.filter { onDate(it, iso, pickup) }

private fun pass(state: LaundryState, o: Order, pickup: Boolean, filter: String): Boolean =
    if (filter == "all") o.status != OrderStatus.CANCELLED else groupOf(o, pickup) == filter

private fun tabTodo(state: LaundryState, pickup: Boolean, selDate: String): Int {
    val base = state.orders.count { onDate(it, selDate, pickup) && isTodo(it, pickup) }
    return base + if (selDate == AppDate.TODAY) pendingOf(state, pickup).size else 0
}

/** Deliveries: ready first, then not ready, not picked up, delivered. */
private fun delRank(s: OrderStatus) = when (s) {
    OrderStatus.READY -> 0; OrderStatus.RECEIVED -> 1; OrderStatus.CREATED -> 2; OrderStatus.DELIVERED -> 3; OrderStatus.CANCELLED -> 4
}

/**
 * Search across all dates: name (any part), phone (3+ digits), order no.
 * (2+ digits, "#" optional). Pickups: to-do first, then newest pickup.
 * Deliveries: no cancelled; ready first, then earliest delivery date.
 */
private fun searchResults(state: LaundryState, query: String, pickup: Boolean): List<Order> {
    val qs = query.trim().lowercase()
    if (qs.isEmpty()) return emptyList()
    val qd = qs.filter { it.isDigit() }
    val qn = qs.removePrefix("#").trim()
    val byId = state.customers.associateBy { it.id }
    return state.orders.filter { o ->
        if (!pickup && o.status == OrderStatus.CANCELLED) return@filter false
        val c = byId[o.custId] ?: Selectors.customer(state, o.custId)
        c.name.lowercase().contains(qs) || (qd.length >= 3 && c.phone.contains(qd)) ||
            (qd.length >= 2 && (o.id.toString().contains(qn) || o.no().lowercase().contains(qn)))
    }.sortedWith(
        if (pickup) compareBy<Order> { rank(it.status) }.thenByDescending { it.pickupDate }.thenByDescending { it.id }
        else compareBy<Order> { delRank(it.status) }.thenBy { it.deliveryDate.ifBlank { "9999" } }.thenBy { it.id },
    )
}

private fun dial(context: android.content.Context, o: Order, state: LaundryState) {
    val c = Selectors.customer(state, o.custId)
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:+91${c.phone}"))) }
}

/** Where [id]'s card sits in the list as Home builds it (search bar, pending, day), or null if it's not there. */
private fun cardIndex(state: LaundryState, id: Int, selDate: String, pickup: Boolean, filter: String): Int? {
    var i = 1 // the sticky search bar
    if (selDate == AppDate.TODAY) {
        val pending = pendingOf(state, pickup).filter { pass(state, it, pickup, filter) }.sortedWith(byTodo())
        if (pending.isNotEmpty()) {
            val p = pending.indexOfFirst { it.id == id }
            if (p >= 0) return i + 1 + p
            i += 1 + pending.size
        }
    }
    i += 1 // the day's label
    val d = dayOrders(state, selDate, pickup).filter { pass(state, it, pickup, filter) }.sortedWith(byTodo()).indexOfFirst { it.id == id }
    return if (d >= 0) i + d else null
}
