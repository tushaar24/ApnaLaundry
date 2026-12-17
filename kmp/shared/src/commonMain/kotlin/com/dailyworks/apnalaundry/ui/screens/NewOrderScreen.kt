package com.dailyworks.apnalaundry.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.Gst
import com.dailyworks.apnalaundry.domain.ItemSearch
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.domain.Service
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.Divider
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.KeyValueRow
import com.dailyworks.apnalaundry.ui.components.LabeledField
import com.dailyworks.apnalaundry.ui.components.PillChip
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.SectionLabel
import com.dailyworks.apnalaundry.ui.components.Segmented
import com.dailyworks.apnalaundry.ui.components.Stepper
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlin.math.roundToInt

/**
 * New order (and edit): customer, pickup / delivery, clothes from the rate card (pieces or
 * by weight, or one lump amount), express, discount, GST and a note — then the total and
 * Save. The money is worked out by the same LaundryMath / Gst as the Android app and the bill.
 */
@Composable
fun NewOrderScreen(app: AppState, editId: Int?, presetCustId: String?) {
    val state by app.graph.store.state.collectAsStateCompat()
    val editing: Order? = remember(editId) { editId?.let { id -> state.orders.firstOrNull { it.id == id } } }
    val shop = state.shop

    var custId by remember { mutableStateOf(editing?.custId ?: presetCustId) }
    var custQuery by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }
    var addingCustomer by remember { mutableStateOf(false) }

    var pickup by remember { mutableStateOf(editing?.pickup ?: Route.SHOP) }
    var delivery by remember { mutableStateOf(editing?.delivery ?: Route.SHOP) }
    var pickupDate by remember { mutableStateOf(editing?.pickupDate?.ifBlank { null } ?: AppDate.TODAY) }
    var pickupTime by remember { mutableStateOf(editing?.pickupTime?.let { AppDate.to24h(it) } ?: "") }
    val readyIn = state.services.mapNotNull { it.readyInDays }.maxOrNull() ?: 2
    var deliveryDate by remember { mutableStateOf(editing?.deliveryDate ?: AppDate.add(AppDate.TODAY, readyIn)) }
    var fee by remember { mutableStateOf(editing?.fee?.takeIf { it > 0 }?.toString() ?: "") }

    // Clothes: (serviceId, item) → qty; serviceId → kg (text); one lump amount.
    val qty = remember { mutableStateMapOf<Pair<String, String>, Int>() }
    val price = remember { mutableStateMapOf<Pair<String, String>, Int>() }
    val kg = remember { mutableStateMapOf<String, String>() }
    var quick by remember { mutableStateOf("") }
    var quickPieces by remember { mutableStateOf(0) }
    remember(editing) {
        editing?.lines?.forEach { l ->
            when {
                l.isQuick -> { quick = l.amt.toString(); quickPieces = l.qty }
                l.kg > 0 -> kg[l.serviceId] = Selectors.trimKg(l.kg)
                else -> { qty[l.serviceId to l.itemName] = l.qty; price[l.serviceId to l.itemName] = l.price }
            }
        }
        0
    }
    var svcId by remember { mutableStateOf(state.services.firstOrNull()?.id ?: "") }
    var itemQuery by remember { mutableStateOf("") }

    var express by remember { mutableStateOf(editing?.express ?: false) }
    var discount by remember { mutableStateOf(editing?.discount?.takeIf { it > 0 }?.toString() ?: "") }
    var gstOn by remember { mutableStateOf(editing?.gstOn ?: shop.gstOn) }
    var gstPct by remember { mutableStateOf(editing?.gstPct?.takeIf { it > 0 } ?: shop.gstPct) }
    var gstMode by remember { mutableStateOf(editing?.gstMode ?: shop.gstMode) }
    var note by remember { mutableStateOf(editing?.note ?: "") }

    // ---- the order as it stands ----
    val lines: List<OrderLine> = buildLines(state.services, qty, price, kg)
    val quickAmt = quick.toIntOrNull() ?: 0
    val anyHome = pickup == Route.HOME || delivery == Route.HOME
    val draft = draftOrder(
        editing, custId ?: "", pickup, delivery, lines + listOfNotNull(quickLine(quickAmt, quickPieces)),
        if (anyHome) fee.toIntOrNull() ?: 0 else 0, express, shop.expressPct, discount.toIntOrNull() ?: 0, gstOn, gstPct, gstMode,
    )
    val total = LaundryMath.amtOf(draft)
    val canSave = custId != null && (lines.isNotEmpty() || quickAmt > 0 || pickup == Route.HOME || editing != null)

    Column(Modifier.fillMaxSize()) {
        TopBar(if (editing != null) tr("Edit order #{no}", "no" to editing.no()) else tr("New order"), onBack = { app.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // ---- customer ----
            SectionLabel(tr("Customer"))
            val chosen = custId?.let { id -> state.customers.firstOrNull { it.id == id } }
            if (chosen != null) {
                AppCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(chosen.name, style = fig(16, FontWeight.Bold))
                            Text("+91 " + Selectors.fmtPhone(chosen.phone), style = fig(13, FontWeight.Medium, Tokens.Muted))
                        }
                        if (editing == null) Text(tr("Change"), style = fig(14, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { custId = null })
                    }
                }
            } else if (addingCustomer) {
                LabeledField(tr("Name"), newName, { newName = it.take(40) }, capitalization = KeyboardCapitalization.Words)
                LabeledField(tr("Mobile number"), newPhone, { newPhone = PhoneInput.normalize(it, newPhone) }, keyboardType = KeyboardType.Phone, prefix = "+91")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(tr("Add customer"), Modifier.weight(1f), enabled = newName.trim().length >= 2 && (newPhone.isEmpty() || newPhone.length == 10), height = 48.dp) {
                        app.launch {
                            val (id, _) = app.graph.repo.saveCustomer(null, newName.trim(), newPhone, "", 0)
                            custId = id; addingCustomer = false; newName = ""; newPhone = ""
                        }
                    }
                    Text(tr("Cancel"), style = fig(15, FontWeight.Bold, Tokens.Muted), modifier = Modifier.align(Alignment.CenterVertically).tap { addingCustomer = false })
                }
            } else {
                FieldBox(custQuery, { custQuery = it }, Modifier.fillMaxWidth(), placeholder = tr("Search name or phone"))
                val matches = remember(state.customers, custQuery) {
                    val q = custQuery.trim().lowercase()
                    state.customers.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.phone.contains(q) }
                        .sortedWith(compareBy({ it.agoRank }, { it.name })).take(6)
                }
                matches.forEach { c ->
                    Row(Modifier.fillMaxWidth().tap { custId = c.id }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, style = fig(15, FontWeight.Bold), modifier = Modifier.weight(1f))
                        Text(Selectors.fmtPhone(c.phone), style = fig(13, FontWeight.Medium, Tokens.Muted))
                    }
                }
                PillChip("+ " + tr("New customer"), false) {
                    addingCustomer = true
                    if (custQuery.any { it.isDigit() }) newPhone = PhoneInput.normalize(custQuery) else newName = custQuery
                }
            }

            // ---- pickup / delivery ----
            SectionLabel(tr("Pickup & delivery"))
            Text(tr("Clothes come"), style = fig(14, FontWeight.Bold, Tokens.InkSecondary))
            Segmented(listOf(tr("At shop") to (pickup == Route.SHOP), tr("Pickup from home") to (pickup == Route.HOME))) {
                pickup = if (it == 0) Route.SHOP else Route.HOME
            }
            if (pickup == Route.HOME) {
                DateChips(pickupDate, from = AppDate.TODAY) { pickupDate = it }
                LabeledField(tr("Pickup time (optional)"), pickupTime, { pickupTime = it.take(5) }, placeholder = "17:00", keyboardType = KeyboardType.Number)
            }
            Text(tr("Clothes go back"), style = fig(14, FontWeight.Bold, Tokens.InkSecondary))
            Segmented(listOf(tr("Customer collects") to (delivery == Route.SHOP), tr("Home delivery") to (delivery == Route.HOME))) {
                delivery = if (it == 0) Route.SHOP else Route.HOME
            }
            Text(tr("Ready by"), style = fig(14, FontWeight.Bold, Tokens.InkSecondary))
            DateChips(deliveryDate, from = pickupDate.ifBlank { AppDate.TODAY }) { deliveryDate = it }
            if (anyHome) LabeledField(tr("Pickup / delivery charge"), fee, { v -> fee = v.filter { it.isDigit() }.take(5) }, keyboardType = KeyboardType.Number, prefix = "₹")

            // ---- clothes ----
            SectionLabel(tr("Clothes"))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.services.forEach { s ->
                    val n = s.items.sumOf { qty[s.id to it.name] ?: 0 } + (if ((kg[s.id]?.toDoubleOrNull() ?: 0.0) > 0) 1 else 0)
                    PillChip(s.name + if (n > 0) " · $n" else "", svcId == s.id) { svcId = s.id; itemQuery = "" }
                }
            }
            state.services.firstOrNull { it.id == svcId }?.let { s ->
                if (s.mode == PricingMode.WEIGHT) {
                    LabeledField(
                        tr("Weight") + " · " + tr("{rate}/kg", "rate" to Money.rupees(s.ratePerKg ?: 0)) +
                            (s.minKg?.let { " · " + tr("min {kg} kg", "kg" to Selectors.trimKg(it)) } ?: ""),
                        kg[s.id] ?: "", { v -> kg[s.id] = v.filter { it.isDigit() || it == '.' }.take(6) },
                        keyboardType = KeyboardType.Decimal, placeholder = "0",
                    )
                }
                val priced = s.items.filter { (it.price ?: 0) > 0 }
                if (priced.size > ItemSearch.SHOW_FROM) FieldBox(itemQuery, { itemQuery = it }, Modifier.fillMaxWidth(), placeholder = tr("Search clothes"))
                ItemSearch.filter(priced, itemQuery, { it.name }, { (qty[s.id to it.name] ?: 0) > 0 }).forEach { item ->
                    val key = s.id to item.name
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = fig(15, FontWeight.Bold))
                            Text(Money.rupees(price[key] ?: item.price ?: 0), style = fig(13, FontWeight.Medium, Tokens.Muted))
                        }
                        Stepper(qty[key] ?: 0, { n -> if (n == 0) qty.remove(key) else { qty[key] = n; if (key !in price) price[key] = item.price ?: 0 } })
                    }
                }
            }
            Text(tr("Or one amount for all the clothes"), style = fig(14, FontWeight.Bold, Tokens.InkSecondary))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FieldBox(quick, { v -> quick = v.filter { it.isDigit() }.take(6) }, Modifier.weight(1f), prefix = "₹", keyboardType = KeyboardType.Number, placeholder = "0")
                Text(tr("pieces"), style = fig(14, FontWeight.Medium, Tokens.Muted))
                Stepper(quickPieces, { quickPieces = it })
            }

            // ---- extras ----
            SectionLabel(tr("Extras"))
            ToggleRow(tr("Express (+{pct}%)", "pct" to shop.expressPct), express) { express = it }
            LabeledField(tr("Discount"), discount, { v -> discount = v.filter { it.isDigit() }.take(5) }, keyboardType = KeyboardType.Number, prefix = "₹")
            ToggleRow(tr("GST"), gstOn) { gstOn = it; app.quiet { app.graph.repo.setGstDefaults(it, gstPct, gstMode) } }
            if (gstOn) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Gst.RATE_CHIPS.forEach { p -> PillChip("${Gst.fmtPct(p)}%", gstPct == p) { gstPct = p; app.quiet { app.graph.repo.setGstDefaults(gstOn, p, gstMode) } } }
                }
                Segmented(listOf(tr("Added on top") to (gstMode == Gst.EXCL), tr("Already in price") to (gstMode == Gst.INCL))) {
                    gstMode = if (it == 0) Gst.EXCL else Gst.INCL
                    app.quiet { app.graph.repo.setGstDefaults(gstOn, gstPct, gstMode) }
                }
                Text(Gst.hint(true, gstPct, gstMode), style = fig(13, FontWeight.Medium, Tokens.Muted))
            }
            LabeledField(tr("Note (optional)"), note, { note = it.take(500) }, placeholder = tr("e.g. starch the shirts"), singleLine = false)

            // ---- total ----
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    KeyValueRow(tr("Clothes"), Money.rupees(LaundryMath.clothesOf(draft)))
                    if (draft.express && draft.exAmt > 0) KeyValueRow(tr("Express"), "+ " + Money.rupees(draft.exAmt))
                    if (draft.fee > 0) KeyValueRow(tr("Pickup / delivery"), "+ " + Money.rupees(draft.fee))
                    if (draft.discount > 0) KeyValueRow(tr("Discount"), "− " + Money.rupees(draft.discount))
                    val g = LaundryMath.gstOf(draft)
                    if (g.on && g.mode == Gst.EXCL) KeyValueRow(Gst.rowLabel(g, markRounded = true), Gst.rowValue(g))
                    Divider(Modifier.padding(vertical = 6.dp))
                    KeyValueRow(tr("Total"), Money.rupees(total), bold = true)
                    if (g.on && g.mode == Gst.INCL) Text(Gst.inclusiveLine(g), style = fig(12, FontWeight.Medium, Tokens.Muted))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryButton(
            if (editing != null) tr("Save changes") else if (lines.isEmpty() && quickAmt == 0 && pickup == Route.HOME) tr("Book pickup") else tr("Save · {amount}", "amount" to Money.rupees(total)),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), enabled = canSave,
        ) {
            val cust = custId ?: return@PrimaryButton
            app.launch {
                val r = app.graph.repo.saveOrder(
                    editId = editing?.id, custId = cust, pickup = pickup, delivery = delivery,
                    pickupDate = if (pickup == Route.HOME) pickupDate else AppDate.TODAY, pickupTime24 = if (pickup == Route.HOME) pickupTime else "",
                    deliveryDate = deliveryDate, deliveryTime24 = "", ddAuto = false,
                    fee = fee.toIntOrNull() ?: 0, express = express, exAmt = draft.exAmt, discount = discount.toIntOrNull() ?: 0,
                    lines = lines, quickAmount = quickAmt, quickPieces = quickPieces,
                    exPct = if (express) shop.expressPct else 0, gstOn = gstOn, gstPct = gstPct, gstMode = gstMode, note = note,
                )
                r.toast?.let { app.showToast(it, r.undo) }
                app.graph.requestSync()
                app.back()
                if (!r.edited) app.open(Screen.OrderDetail(r.orderId))
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = fig(15, FontWeight.Bold), modifier = Modifier.weight(1f))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Tokens.Blue))
    }
}

/** Today, tomorrow and the next days as chips (the date an order is ready / picked up). */
@Composable
fun DateChips(selected: String, from: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (0..6).forEach { d ->
            val iso = AppDate.add(from, d)
            PillChip(AppDate.short(iso), selected == iso) { onPick(iso) }
        }
        if (selected.isNotBlank() && AppDate.isIso(selected) && (AppDate.daysBetween(from, selected) !in 0..6)) {
            PillChip(AppDate.short(selected), true) {}
        }
    }
}

private fun buildLines(
    services: List<Service>,
    qty: Map<Pair<String, String>, Int>,
    price: Map<Pair<String, String>, Int>,
    kg: Map<String, String>,
): List<OrderLine> = buildList {
    for (s in services) {
        val k = kg[s.id]?.toDoubleOrNull() ?: 0.0
        if (s.mode == PricingMode.WEIGHT && k > 0) {
            val rate = s.ratePerKg ?: 0
            add(OrderLine(s.id, s.name, "By weight", 0, rate, rate, k, LaundryMath.weightAmount(k, rate, s.minKg ?: 0.0)))
        }
        for (item in s.items) {
            val n = qty[s.id to item.name] ?: 0
            if (n <= 0) continue
            val p = price[s.id to item.name] ?: item.price ?: 0
            add(OrderLine(s.id, s.name, item.name, n, p, item.price ?: p, 0.0, n * p))
        }
    }
}

private fun quickLine(amount: Int, pieces: Int): OrderLine? = if (amount <= 0) null else OrderLine(
    serviceId = "quick", serviceName = "Not itemised", itemName = "Clothes (not itemised)",
    qty = pieces, price = 0, base = 0, kg = 0.0, amt = amount, isQuick = true,
)

private fun draftOrder(
    editing: Order?, custId: String, pickup: Route, delivery: Route, lines: List<OrderLine>, fee: Int,
    express: Boolean, expressPct: Int, discount: Int, gstOn: Boolean, gstPct: Double, gstMode: String,
): Order {
    val clothes = lines.sumOf { it.amt }
    val base = editing ?: Order(
        0, custId, pickup, delivery, "", "", "", "", false, OrderStatus.RECEIVED, "", 0, false, 0, 0, 0, 0, "", "", "", false, 0, emptyList(),
    )
    return base.copy(
        pickup = pickup, delivery = delivery, lines = lines, fee = fee, express = express,
        exAmt = if (express) (clothes * expressPct / 100.0).roundToInt() else 0, exPct = if (express) expressPct else 0,
        discount = discount, discPct = 0, gstOn = gstOn && gstPct > 0, gstPct = gstPct, gstMode = gstMode,
    )
}

