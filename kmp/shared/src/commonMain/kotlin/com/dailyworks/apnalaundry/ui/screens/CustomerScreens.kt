package com.dailyworks.apnalaundry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.CenterNote
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LedgerEntry
import com.dailyworks.apnalaundry.domain.LedgerKind
import com.dailyworks.apnalaundry.domain.PayMethod
import com.dailyworks.apnalaundry.domain.PayTag
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.LabeledField
import com.dailyworks.apnalaundry.ui.components.NavTab
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PillChip
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.SectionLabel
import com.dailyworks.apnalaundry.ui.components.TabScaffold
import com.dailyworks.apnalaundry.ui.components.Tag
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens

/** Customers: everyone with their khata balance; filter to those with baaki; add one. */
@Composable
fun CustomersScreen(app: AppState) {
    val state by app.graph.store.state.collectAsStateCompat()
    var query by remember { mutableStateOf("") }
    var baakiOnly by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val balances = remember(state) { state.customers.associate { it.id to LaundryMath.balance(it.id, state.ledger, state.orders) } }
    val list = remember(state, query, baakiOnly) {
        val q = query.trim().lowercase()
        state.customers
            .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.phone.contains(q) }
            .filter { !baakiOnly || (balances[it.id] ?: 0) > 0 }
            .sortedWith(compareBy({ it.agoRank }, { it.name.lowercase() }))
    }
    val totalBaaki = balances.values.filter { it > 0 }.sum()

    TabScaffold(app, NavTab.CUSTOMERS, primaryLabel = tr("Add customer"), onPrimary = { adding = true }) {
        Column(Modifier.fillMaxSize()) {
            TopBar(tr("Customers"))
            if (adding) {
                AddCustomerCard(onCancel = { adding = false }) { name, phone, baaki ->
                    adding = false
                    app.launch {
                        val (_, res) = app.graph.repo.saveCustomer(null, name, phone, "", baaki)
                        res?.let { app.showToast(it.toast, it.undo) }
                        app.graph.requestSync()
                    }
                }
            }
            FieldBox(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), placeholder = tr("Search name or phone"),
                leading = { Icon(Icons.Filled.Search, null, tint = Tokens.Muted, modifier = Modifier.size(20.dp)) },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillChip(tr("All") + " ${state.customers.size}", !baakiOnly) { baakiOnly = false }
                PillChip(tr("Baaki") + " " + Money.rupees(totalBaaki), baakiOnly) { baakiOnly = true }
            }
            if (list.isEmpty()) CenterNote(tr("No customers yet"))
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.id }) { c ->
                    val bal = balances[c.id] ?: 0
                    AppCard(Modifier.fillMaxWidth().tap { app.open(Screen.CustomerDetail(c.id)) }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = fig(16, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Selectors.fmtPhone(c.phone), style = fig(13, FontWeight.Medium, Tokens.Muted))
                            }
                            BalanceTag(bal)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BalanceTag(bal: Int) {
    when {
        bal > 0 -> Tag(tr("{amount} baaki", "amount" to Money.rupees(bal)), Tokens.OrangeLight, Tokens.OrangeText)
        bal < 0 -> Tag(tr("{amount} advance", "amount" to Money.rupees(bal)), Tokens.GreenLight, Tokens.GreenText)
        else -> Tag(tr("All clear"), Tokens.NeutralFill, Tokens.Muted)
    }
}

@Composable
private fun AddCustomerCard(onCancel: () -> Unit, onSave: (String, String, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var baaki by remember { mutableStateOf("") }
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("New customer"), style = bric(20))
            LabeledField(tr("Name"), name, { name = it.take(40) }, capitalization = KeyboardCapitalization.Words)
            LabeledField(tr("Mobile number"), phone, { phone = PhoneInput.normalize(it, phone) }, keyboardType = KeyboardType.Phone, prefix = "+91")
            LabeledField(tr("Old baaki (optional)"), baaki, { v -> baaki = v.filter { it.isDigit() }.take(7) }, keyboardType = KeyboardType.Number, prefix = "₹")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton(tr("Cancel"), Modifier.weight(1f), height = 48.dp) { onCancel() }
                PrimaryButton(tr("Save"), Modifier.weight(1f), height = 48.dp, enabled = name.trim().length >= 2 && (phone.isEmpty() || phone.length == 10)) {
                    onSave(name.trim(), phone, baaki.toIntOrNull() ?: 0)
                }
            }
        }
    }
}

/** One customer: khata balance, receive payment, old baaki, their orders and khata history. */
@Composable
fun CustomerScreen(app: AppState, id: String) {
    val state by app.graph.store.state.collectAsStateCompat()
    val c = state.customers.firstOrNull { it.id == id }
    if (c == null) {
        Column(Modifier.fillMaxSize()) { TopBar(tr("Customer"), onBack = { app.back() }); CenterNote(tr("Customer not found")) }
        return
    }
    val bal = LaundryMath.balance(c.id, state.ledger, state.orders)
    var receiving by remember { mutableStateOf(false) }
    var addingBaaki by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var oldAmt by remember { mutableStateOf("") }
    val orders = state.orders.filter { it.custId == c.id }.sortedByDescending { it.id }
    val entries = state.ledger.filter { it.custId == c.id }.sortedByDescending { it.ts }

    Column(Modifier.fillMaxSize()) {
        TopBar(c.name, onBack = { app.back() }) {
            Text(tr("Edit"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { editing = !editing }.padding(10.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (editing) EditCustomerCard(c.name, c.phone, c.address, onCancel = { editing = false }) { n, p, a ->
                editing = false
                app.quiet { app.graph.repo.saveCustomer(c.id, n, p, a, 0) }
            }
            AppCard(Modifier.fillMaxWidth(), bg = if (bal > 0) Tokens.OrangeLight else Tokens.Card, borderColor = if (bal > 0) Tokens.OrangeBorder else Tokens.CardBorder) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        when { bal > 0 -> tr("Baaki"); bal < 0 -> tr("Advance"); else -> tr("All clear") },
                        style = fig(14, FontWeight.Bold, if (bal > 0) Tokens.OrangeText else Tokens.Muted),
                    )
                    Text(Money.rupees(bal), style = bric(34, color = if (bal > 0) Tokens.OrangeDeep else Tokens.Ink))
                    if (c.phone.isNotBlank()) Text("+91 " + Selectors.fmtPhone(c.phone), style = fig(14, FontWeight.Medium, Tokens.Muted))
                    if (c.address.isNotBlank()) Text(c.address, style = fig(13, FontWeight.Medium, Tokens.Muted))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(tr("Receive payment"), Modifier.weight(1f), height = 48.dp) { receiving = true; addingBaaki = false }
                OutlineButton(tr("New order"), Modifier.weight(1f), height = 48.dp) { app.openNewOrder(c.id) }
            }
            if (receiving) PaymentPanel(tr("Receive payment"), maxOf(0, bal), 0, onCancel = { receiving = false }) { cash, upi ->
                receiving = false
                if (cash > 0) app.run { app.graph.repo.receivePayment(c.id, cash, PayMethod.CASH) }
                if (upi > 0) app.run { app.graph.repo.receivePayment(c.id, upi, PayMethod.UPI) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(tr("Add old baaki"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { addingBaaki = !addingBaaki; receiving = false }.padding(vertical = 6.dp))
                if (c.phone.length == 10) Text(tr("Call"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { Platform.openUrl("tel:${c.phone}") }.padding(vertical = 6.dp))
                if (c.phone.length == 10 && bal > 0) Text(tr("Remind on WhatsApp"), style = fig(15, FontWeight.Bold, Tokens.GreenText), modifier = Modifier.tap {
                    val msg = tr("Hi {name}, your pending amount at *{shop}* is *{amount}*. Thank you!", "name" to Selectors.firstName(c.name), "shop" to state.shop.name, "amount" to Money.rupees(bal))
                    Platform.openUrl(com.dailyworks.apnalaundry.data.BillMessage.waLink(c.phone, msg))
                }.padding(vertical = 6.dp))
            }
            if (addingBaaki) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FieldBox(oldAmt, { v -> oldAmt = v.filter { it.isDigit() }.take(7) }, Modifier.weight(1f), prefix = "₹", keyboardType = KeyboardType.Number, placeholder = "0")
                PrimaryButton(tr("Add"), Modifier.weight(0.6f), height = 52.dp, enabled = (oldAmt.toIntOrNull() ?: 0) > 0) {
                    val a = oldAmt.toInt(); oldAmt = ""; addingBaaki = false
                    app.run { app.graph.repo.addOldBaaki(c.id, a) }
                }
            }

            if (orders.isNotEmpty()) {
                SectionLabel(tr("Orders"))
                orders.forEach { o ->
                    AppCard(Modifier.fillMaxWidth().tap { app.open(Screen.OrderDetail(o.id)) }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("#${o.no()} · " + AppDate.short(o.createdOn.ifBlank { AppDate.TODAY }), style = fig(14, FontWeight.Bold))
                                Text(Selectors.itemsLabel(o).ifBlank { tr("No clothes yet") }, style = fig(13, FontWeight.Medium, Tokens.Muted))
                            }
                            StatusTag(o.status)
                            Spacer(Modifier.size(8.dp))
                            Text(Money.rupees(LaundryMath.amtOf(o)), style = fig(15, FontWeight.Bold))
                        }
                    }
                }
            }
            if (entries.isNotEmpty()) {
                SectionLabel(tr("Khata"))
                entries.forEach { e -> KhataRow(e) { app.run { app.graph.repo.deleteKhataEntry(e.id) } } }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun KhataRow(e: LedgerEntry, onRemove: () -> Unit) {
    val removable = e.ref == null && (e.kind == LedgerKind.OLD || (e.kind == LedgerKind.GOT && e.tag == PayTag.RECEIVE))
    val (label, sign, color) = when (e.kind) {
        LedgerKind.BILL -> Triple(tr("Bill #{no}", "no" to (e.ref ?: "")), "+", Tokens.Ink)
        LedgerKind.OLD -> Triple(tr("Old baaki"), "+", Tokens.OrangeText)
        LedgerKind.ADJ -> Triple(tr("Bill changed #{no}", "no" to (e.ref ?: "")), if (e.amt >= 0) "+" else "−", Tokens.Ink)
        LedgerKind.GOT -> Triple(
            (if (e.method == PayMethod.UPI) tr("Got UPI") else tr("Got cash")) + (e.ref?.let { " · #$it" } ?: ""),
            "−", Tokens.GreenText,
        )
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = fig(14, FontWeight.SemiBold))
            Text(listOf(if (AppDate.isIso(e.date)) AppDate.short(e.date) else e.date, e.time).filter { it.isNotBlank() }.joinToString(" · "), style = fig(12, FontWeight.Medium, Tokens.Muted))
        }
        if (removable) Text(tr("Remove"), style = fig(13, FontWeight.Bold, Tokens.DeleteRed), modifier = Modifier.tap(onClick = onRemove).padding(8.dp))
        Text("$sign ${Money.rupees(e.amt)}", style = fig(15, FontWeight.Bold, color))
    }
}

@Composable
private fun EditCustomerCard(name0: String, phone0: String, address0: String, onCancel: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var phone by remember { mutableStateOf(phone0) }
    var address by remember { mutableStateOf(address0) }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LabeledField(tr("Name"), name, { name = it.take(40) }, capitalization = KeyboardCapitalization.Words)
            LabeledField(tr("Mobile number"), phone, { phone = PhoneInput.normalize(it, phone) }, keyboardType = KeyboardType.Phone, prefix = "+91")
            LabeledField(tr("Address"), address, { address = it.take(200) }, singleLine = false)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton(tr("Cancel"), Modifier.weight(1f), height = 48.dp) { onCancel() }
                PrimaryButton(tr("Save"), Modifier.weight(1f), height = 48.dp, enabled = name.trim().length >= 2 && (phone.isEmpty() || phone.length == 10)) {
                    onSave(name.trim(), phone, address.trim())
                }
            }
        }
    }
}
