package com.dailyworks.apnalaundry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.NavTab
import com.dailyworks.apnalaundry.ui.components.NextStepButton
import com.dailyworks.apnalaundry.ui.components.PillChip
import com.dailyworks.apnalaundry.ui.components.TabScaffold
import com.dailyworks.apnalaundry.ui.components.Tag
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.launch

/** Which orders a Home filter shows. */
enum class OrderFilter(val label: String) {
    PICKUP("To pick up"), IN_SHOP("In shop"), READY("Ready"), DONE("Delivered");

    fun matches(o: Order): Boolean = when (this) {
        PICKUP -> o.status == OrderStatus.CREATED
        IN_SHOP -> o.status == OrderStatus.RECEIVED
        READY -> o.status == OrderStatus.READY
        DONE -> o.status == OrderStatus.DELIVERED || o.status == OrderStatus.CANCELLED
    }
}

/** Home: the shop's orders by stage, the next step on each card, search, and New order. */
@Composable
fun OrdersScreen(app: AppState) {
    val state by app.graph.store.state.collectAsStateCompat()
    val syncing by app.graph.syncing.collectAsStateCompat()
    var filter by rememberSaveable { mutableStateOf(OrderFilter.IN_SHOP) }
    var query by remember { mutableStateOf("") }

    TabScaffold(app, NavTab.ORDERS, primaryLabel = tr("New order"), onPrimary = { app.openNewOrder() }) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(state.shop.name, style = bric(24), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(AppDate.long(AppDate.TODAY), style = fig(13, FontWeight.SemiBold, Tokens.Muted))
                }
                if (syncing) CircularProgressIndicator(Modifier.size(20.dp), color = Tokens.Blue, strokeWidth = 2.dp)
                else Icon(
                    Icons.Filled.Refresh, tr("Sync"), tint = Tokens.Muted,
                    modifier = Modifier.size(40.dp).padding(8.dp).tap { app.graph.scope.launch { app.graph.syncOnce() } },
                )
            }
            FieldBox(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                placeholder = tr("Search name, phone or order no."),
                leading = { Icon(Icons.Filled.Search, null, tint = Tokens.Muted, modifier = Modifier.size(20.dp)) },
            )
            if (query.isBlank()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrderFilter.entries.forEach { f ->
                        val n = state.orders.count { f.matches(it) && (f != OrderFilter.DONE || it.doneDate == AppDate.TODAY || it.createdOn == AppDate.TODAY) }
                        PillChip("${tr(f.label)} $n", filter == f, Modifier.weight(1f)) { filter = f }
                    }
                }
            }
            val list = remember(state, filter, query) { ordersFor(state, filter, query) }
            if (list.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (query.isBlank()) tr("No orders here") else tr("Nothing found"), style = fig(16, FontWeight.Bold))
                    Spacer(Modifier.height(6.dp))
                    if (state.orders.isEmpty()) Text(tr("Tap New order to make your first bill"), style = fig(14, FontWeight.Medium, Tokens.Muted))
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.id }) { o -> OrderCard(app, state, o) }
            }
        }
    }
}

private fun ordersFor(state: LaundryState, filter: OrderFilter, query: String): List<Order> {
    if (query.isNotBlank()) {
        val q = query.trim().lowercase()
        return state.orders.filter { o ->
            val c = Selectors.customer(state, o.custId)
            o.no().lowercase().contains(q) || c.name.lowercase().contains(q) || c.phone.contains(q)
        }.sortedByDescending { it.id }
    }
    return state.orders.filter { filter.matches(it) }
        .filter { filter != OrderFilter.DONE || it.doneDate == AppDate.TODAY || it.createdOn == AppDate.TODAY }
        .sortedWith(compareBy<Order> { it.deliveryDate.ifBlank { "9999" } }.thenByDescending { it.id })
}

@Composable
fun OrderCard(app: AppState, state: LaundryState, o: Order) {
    val c = Selectors.customer(state, o.custId)
    val total = LaundryMath.amtOf(o)
    AppCard(Modifier.fillMaxWidth().tap { app.open(Screen.OrderDetail(o.id)) }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, style = fig(16, FontWeight.Bold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("#${o.no()}", style = fig(13, FontWeight.Bold, Tokens.Muted))
            }
            val items = Selectors.itemsLabel(o)
            val svc = Selectors.svcLabel(o)
            if (items.isNotBlank()) Text(listOf(items, svc).filter { it.isNotBlank() }.joinToString(" · "), style = fig(14, FontWeight.Medium, Tokens.InkSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    o.status == OrderStatus.CREATED -> Text(
                        tr("Pickup") + " · " + AppDate.short(o.pickupDate.ifBlank { AppDate.TODAY }) + (if (o.pickupTime.isNotBlank()) " · ${o.pickupTime}" else ""),
                        style = fig(13, FontWeight.SemiBold, Tokens.Muted),
                    )
                    o.status == OrderStatus.CANCELLED -> Tag(tr("Cancelled"), Tokens.NeutralFill, Tokens.Muted)
                    o.deliveryDate.isNotBlank() && o.status != OrderStatus.DELIVERED -> {
                        val late = o.deliveryDate < AppDate.TODAY
                        Text(
                            (if (o.delivery == Route.HOME) tr("Delivery") else tr("Ready by")) + " · " + AppDate.short(o.deliveryDate),
                            style = fig(13, FontWeight.SemiBold, if (late) Tokens.OrangeText else Tokens.Muted),
                        )
                    }
                    else -> {}
                }
                Spacer(Modifier.weight(1f))
                if (o.lines.isNotEmpty()) {
                    val paid = if (o.status == OrderStatus.DELIVERED) o.paid else o.pre
                    if (paid >= total && total > 0) Tag(tr("Paid"), Tokens.GreenLight, Tokens.GreenText)
                    Text(Money.rupees(total), style = fig(16, FontWeight.Bold))
                }
            }
            when (o.status) {
                OrderStatus.CREATED -> NextStepButton(tr("Picked up"), Modifier.fillMaxWidth()) { app.run { app.graph.repo.markPickedUp(o.id) } }
                OrderStatus.RECEIVED -> NextStepButton(tr("Mark ready"), Modifier.fillMaxWidth()) { app.run { app.graph.repo.markReady(o.id, o.deliveryDate) } }
                OrderStatus.READY -> NextStepButton(tr("Mark delivered"), Modifier.fillMaxWidth()) { app.open(Screen.OrderDetail(o.id)) }
                else -> {}
            }
        }
    }
}
