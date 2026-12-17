package com.dailyworks.apnalaundry.ui.screens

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.CenterNote
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.BILL_PAGE_URL
import com.dailyworks.apnalaundry.data.BillMessage
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.PayMethod
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.Divider
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.KeyValueRow
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.SectionLabel
import com.dailyworks.apnalaundry.ui.components.Segmented
import com.dailyworks.apnalaundry.ui.components.Tag
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import com.dailyworks.apnalaundry.data.sync.SyncManager

/** One order: its bill, where it stands, the next step, payment, WhatsApp, edit / cancel / delete. */
@Composable
fun OrderDetailScreen(app: AppState, id: Int) {
    val state by app.graph.store.state.collectAsStateCompat()
    val o = state.orders.firstOrNull { it.id == id }
    if (o == null) {
        Column(Modifier.fillMaxSize()) { TopBar(tr("Order"), onBack = { app.back() }); CenterNote(tr("This order was deleted")) }
        return
    }
    val c = Selectors.customer(state, o.custId)
    val r = remember(o, state.ledger) { BillReceipt.of(state, o) }
    val total = LaundryMath.amtOf(o)
    val due = (total - o.pre).coerceAtLeast(0)
    var paying by remember { mutableStateOf(false) }
    var prepaying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) } // "cancel" | "delete"
    var sending by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Order #{no}", "no" to o.no()), onBack = { app.back() }) {
            if (o.status != OrderStatus.CANCELLED) {
                Text(tr("Edit"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { app.open(Screen.NewOrder(editId = o.id)) }.padding(10.dp))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // ---- customer + status ----
            AppCard(Modifier.fillMaxWidth().tap { app.open(Screen.CustomerDetail(c.id)) }) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, style = fig(17, FontWeight.Bold), modifier = Modifier.weight(1f))
                        StatusTag(o.status)
                    }
                    if (c.phone.isNotBlank()) Text("+91 " + Selectors.fmtPhone(c.phone), style = fig(14, FontWeight.Medium, Tokens.Muted))
                    Text(
                        listOf(
                            if (o.pickup == Route.HOME) tr("Pickup from home") else tr("At shop"),
                            if (o.delivery == Route.HOME) tr("Home delivery") else tr("Customer collects"),
                        ).joinToString(" → "),
                        style = fig(13, FontWeight.SemiBold, Tokens.InkSecondary),
                    )
                    if (o.deliveryDate.isNotBlank() && o.status != OrderStatus.DELIVERED) {
                        Text(tr("Ready by") + " " + AppDate.long(o.deliveryDate) + (if (o.deliveryTime.isNotBlank()) " · ${o.deliveryTime}" else ""), style = fig(13, FontWeight.SemiBold, Tokens.Muted))
                    }
                    if (o.status == OrderStatus.DELIVERED && o.doneDate.isNotBlank()) {
                        Text(tr("Delivered") + " " + AppDate.short(o.doneDate) + " · " + o.doneAt, style = fig(13, FontWeight.SemiBold, Tokens.GreenText))
                    }
                    if (o.status == OrderStatus.CANCELLED && o.cancelReason.isNotBlank()) Text(o.cancelReason, style = fig(13, FontWeight.SemiBold, Tokens.Muted))
                }
            }

            // ---- the bill ----
            SectionLabel(tr("Bill"))
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    if (r.lines.isEmpty()) Text(tr("No clothes yet — tap Edit to add them"), style = fig(14, FontWeight.Medium, Tokens.Muted))
                    r.lines.forEach { l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(l.item, style = fig(15, FontWeight.SemiBold))
                                val sub = listOf(l.sub, l.rate).filter { it.isNotBlank() }.joinToString(" · ")
                                if (sub.isNotBlank()) Text(sub, style = fig(12, FontWeight.Medium, Tokens.Muted))
                            }
                            Text(l.amount, style = fig(15, FontWeight.Bold))
                        }
                    }
                    if (r.lines.isNotEmpty()) {
                        Divider(Modifier.padding(vertical = 6.dp))
                        r.extras.forEach { KeyValueRow(it.label, it.value) }
                        KeyValueRow(tr("Total"), r.total, bold = true)
                        if (r.gstNote.isNotBlank()) Text(r.gstNote, style = fig(12, FontWeight.Medium, Tokens.Muted))
                        if (o.pre > 0 && o.status != OrderStatus.DELIVERED) KeyValueRow(tr("Paid in advance"), "− " + Money.rupees(o.pre), valueColor = Tokens.GreenText)
                        if (o.status == OrderStatus.DELIVERED) KeyValueRow(tr("Paid"), Money.rupees(o.paid), valueColor = Tokens.GreenText)
                        r.khata?.let { k ->
                            Divider(Modifier.padding(vertical = 6.dp))
                            k.rows.forEach { KeyValueRow(it.label, it.value) }
                            KeyValueRow(k.toPay.label, k.toPay.value, bold = true, valueColor = Tokens.OrangeText)
                        }
                    }
                    if (o.note.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text("“${o.note}”", style = fig(14, FontWeight.Medium, Tokens.InkSecondary)) }
                }
            }

            // ---- next step ----
            when (o.status) {
                OrderStatus.CREATED -> PrimaryButton(tr("Picked up")) { app.run { app.graph.repo.markPickedUp(o.id) } }
                OrderStatus.RECEIVED -> PrimaryButton(tr("Mark ready")) { app.run { app.graph.repo.markReady(o.id, o.deliveryDate) } }
                OrderStatus.READY -> PrimaryButton(tr("Mark delivered")) { paying = true }
                OrderStatus.DELIVERED -> OutlineButton(tr("Move back to Ready"), Modifier.fillMaxWidth()) { app.run { app.graph.repo.setStatus(o.id, OrderStatus.READY) } }
                OrderStatus.CANCELLED -> OutlineButton(tr("Restore order"), Modifier.fillMaxWidth()) { app.run { app.graph.repo.setStatus(o.id, OrderStatus.RECEIVED) } }
            }
            if (paying) PaymentPanel(tr("Payment at delivery"), due + maxOf(0, r.khata?.previous ?: 0), due, onCancel = { paying = false }) { cash, upi ->
                paying = false
                app.run { app.graph.repo.deliverSplit(o.id, listOf(PayMethod.CASH to cash, PayMethod.UPI to upi)) }
            }
            if (LaundryMath.isOpen(o) && due > 0 && o.lines.isNotEmpty() && !paying) {
                if (prepaying) {
                    Text(tr("Paying now? {amount}", "amount" to Money.rupees(due)), style = fig(15, FontWeight.Bold))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlineButton(tr("Cash"), Modifier.weight(1f), height = 48.dp) { prepaying = false; app.run { app.graph.repo.prepay(o.id, PayMethod.CASH) } }
                        OutlineButton(tr("UPI"), Modifier.weight(1f), height = 48.dp) { prepaying = false; app.run { app.graph.repo.prepay(o.id, PayMethod.UPI) } }
                    }
                } else OutlineButton(tr("Paying now?"), Modifier.fillMaxWidth(), height = 48.dp) { prepaying = true }
            }

            // ---- WhatsApp / call ----
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton(if (sending) tr("Opening…") else tr("Send bill on WhatsApp"), Modifier.weight(1f), height = 48.dp, border = Tokens.Green, fg = Tokens.GreenText) {
                    if (sending) return@OutlineButton
                    sending = true
                    app.launch {
                        // The bill page needs the order on the server: sync first, then ask for its link.
                        val synced = app.graph.syncOnce() is SyncManager.Result.Success
                        val link = if (synced) runCatching { BILL_PAGE_URL + app.graph.syncApi.billLink(o.id) }.getOrNull() else null
                        val text = BillMessage.text(app.graph.store.state.value, o, link)
                        Platform.openUrl(BillMessage.waLink(c.phone, text))
                        app.graph.repo.markBillSent(o.id)
                        app.graph.requestSync()
                        sending = false
                    }
                }
                if (c.phone.length == 10) OutlineButton(tr("Call"), Modifier.weight(0.5f), height = 48.dp) { Platform.openUrl("tel:${c.phone}") }
            }
            if (o.billSent) Text(tr("Bill sent"), style = fig(13, FontWeight.SemiBold, Tokens.GreenText))

            Spacer(Modifier.height(8.dp))
            if (o.status != OrderStatus.CANCELLED && o.status != OrderStatus.DELIVERED) {
                Text(tr("Cancel order"), style = fig(15, FontWeight.Bold, Tokens.DeleteRed), modifier = Modifier.tap { confirm = "cancel" }.padding(vertical = 6.dp))
            }
            Text(tr("Delete order"), style = fig(15, FontWeight.Bold, Tokens.DeleteRed), modifier = Modifier.tap { confirm = "delete" }.padding(vertical = 6.dp))
            Spacer(Modifier.height(24.dp))
        }
    }

    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "delete") tr("Delete order #{no}?", "no" to o.no()) else tr("Cancel order #{no}?", "no" to o.no()), style = bric(20)) },
            text = { Text(if (what == "delete") tr("The order and its bill leave the khata. You can undo right after.") else tr("The customer's khata won't count it."), style = fig(15)) },
            confirmButton = {
                TextButton({
                    confirm = null
                    if (what == "delete") { app.back(); app.run { app.graph.repo.deleteOrder(o.id) } }
                    else app.run { app.graph.repo.cancelOrder(o.id, tr("Cancelled by shop")) }
                }) { Text(if (what == "delete") tr("Delete") else tr("Cancel order"), style = fig(15, FontWeight.Bold, Tokens.DeleteRed)) }
            },
            dismissButton = { TextButton({ confirm = null }) { Text(tr("Keep"), style = fig(15, FontWeight.Bold)) } },
        )
    }
}

@Composable
fun StatusTag(s: OrderStatus) {
    val (bg, fg) = when (s) {
        OrderStatus.CREATED -> Tokens.OrangeLight to Tokens.OrangeText
        OrderStatus.RECEIVED -> Tokens.BlueLight to Tokens.BlueText
        OrderStatus.READY -> Tokens.GreenLight to Tokens.GreenText
        OrderStatus.DELIVERED -> Tokens.NeutralFill to Tokens.InkSecondary
        OrderStatus.CANCELLED -> Tokens.NeutralFill to Tokens.Muted
    }
    Tag(LaundryRepository.statusWord(s), bg, fg)
}

/**
 * Money received now, split cash / UPI (each part is its own khata entry, as on Android).
 * [suggested] fills the first box; [billDue] is what this bill still needs.
 */
@Composable
fun PaymentPanel(title: String, suggested: Int, billDue: Int, onCancel: () -> Unit, onConfirm: (cash: Int, upi: Int) -> Unit) {
    var method by remember { mutableStateOf(0) } // 0 cash, 1 UPI, 2 both
    var amount by remember { mutableStateOf(if (suggested > 0) suggested.toString() else "") }
    var upi by remember { mutableStateOf("") }
    AppCard(Modifier.fillMaxWidth(), bg = Tokens.BlueLight, borderColor = Tokens.BlueBorder) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = fig(16, FontWeight.Bold))
            if (billDue > 0) Text(tr("Bill due {amount}", "amount" to Money.rupees(billDue)), style = fig(13, FontWeight.SemiBold, Tokens.BlueText))
            Segmented(listOf(tr("Cash") to (method == 0), tr("UPI") to (method == 1), tr("Both") to (method == 2))) { method = it }
            FieldBox(amount, { v -> amount = v.filter { it.isDigit() }.take(7) }, Modifier.fillMaxWidth(), prefix = if (method == 2) tr("Cash") + " ₹" else "₹", keyboardType = KeyboardType.Number, placeholder = "0")
            if (method == 2) FieldBox(upi, { v -> upi = v.filter { it.isDigit() }.take(7) }, Modifier.fillMaxWidth(), prefix = tr("UPI") + " ₹", keyboardType = KeyboardType.Number, placeholder = "0")
            Text(tr("Leave it 0 if nothing was paid — it goes in the khata."), style = fig(12, FontWeight.Medium, Tokens.Muted))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton(tr("Back"), Modifier.weight(1f), height = 48.dp) { onCancel() }
                PrimaryButton(tr("Confirm"), Modifier.weight(1f), height = 48.dp) {
                    val a = amount.toIntOrNull() ?: 0
                    when (method) {
                        0 -> onConfirm(a, 0)
                        1 -> onConfirm(0, a)
                        else -> onConfirm(a, upi.toIntOrNull() ?: 0)
                    }
                }
            }
        }
    }
}
