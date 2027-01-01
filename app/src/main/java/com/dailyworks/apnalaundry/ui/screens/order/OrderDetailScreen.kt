package com.dailyworks.apnalaundry.ui.screens.order

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.platform.LocalContext
import com.dailyworks.apnalaundry.ui.screens.bill.rememberContactsCheck
import com.dailyworks.apnalaundry.ui.screens.bill.sendBillOnWhatsApp
import com.dailyworks.apnalaundry.ui.screens.bill.shareBillPdf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.Gst
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.sheets.ActiveSheet
import com.dailyworks.apnalaundry.ui.sheets.PayingNowCard
import com.dailyworks.apnalaundry.ui.sheets.SheetHost
import com.dailyworks.apnalaundry.ui.theme.Tokens
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
fun OrderDetailScreen(shopVm: ShopViewModel, navigator: AppNavigator, orderId: Int, from: String) {
    val state by shopVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The bill page link for the WhatsApp message — fetched ahead, so Send is instant.
    LaunchedEffect(orderId) { shopVm.billUrl(orderId) }
    val contactsCheck = rememberContactsCheck("order_detail")
    val sendOnWhatsApp: (com.dailyworks.apnalaundry.domain.Order) -> Unit = { ord ->
        scope.launch {
            val contacts = contactsCheck()
            val mode = sendBillOnWhatsApp(context, state, ord, shopVm.billUrl(ord.id), contacts.allowed)
            shopVm.sendBill(ord.id, mode.key, contacts.key)
        }
    }
    val o = Selectors.order(state, orderId) ?: return
    val c = Selectors.customer(state, o.custId)
    val gst = LaundryMath.gstOf(o)
    val amt = gst.total
    val clothes = BillReceipt.piecesOf(o) // the same count as "Total pieces" on the customer's bill (Suresh, S N Laundry, 26 Dec)
    var active by remember { mutableStateOf<ActiveSheet?>(null) }

    LaunchedEffect(Unit) { Analytics.screen("order_detail") }

    val cancelled = o.status == OrderStatus.CANCELLED
    val labels = if (o.pickup == Route.HOME) listOf(tr("To pick up"), tr("Received"), tr("Ready"), tr("Delivered")) else listOf(tr("Received"), tr("Ready"), tr("Delivered"))
    val keys = if (o.pickup == Route.HOME) listOf(OrderStatus.CREATED, OrderStatus.RECEIVED, OrderStatus.READY, OrderStatus.DELIVERED) else listOf(OrderStatus.RECEIVED, OrderStatus.READY, OrderStatus.DELIVERED)
    val idx = if (cancelled) -1 else keys.indexOf(o.status)

    val actLabel = when (o.status) {
        OrderStatus.CREATED -> tr("Mark picked up"); OrderStatus.RECEIVED -> tr("Mark ready"); OrderStatus.READY -> tr("Mark delivered"); else -> ""
    }

    fun onAct() {
        when (o.status) {
            OrderStatus.CREATED -> if (o.lines.isEmpty()) active = ActiveSheet.Count(o.id, OrderStatus.RECEIVED) else shopVm.markPickedUp(o.id)
            OrderStatus.RECEIVED -> if (o.lines.isEmpty()) active = ActiveSheet.Count(o.id, OrderStatus.READY) else active = ActiveSheet.Ready(o.id) // asks the delivery date
            OrderStatus.READY -> active = ActiveSheet.Pay(o.id)
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize().background(Tokens.Bg)) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).verticalScroll(rememberScrollState()),
        ) {
            TopBar(title = "#${o.no()}", onBack = { navigator.back() }, trailing = {
                Box(Modifier.size(44.dp).tap { active = ActiveSheet.Menu(o.id) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, tr("More"), tint = Tokens.Ink, modifier = Modifier.size(22.dp))
                }
            })

            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // customer header
                Row(Modifier.fillMaxWidth().tap { navigator.openCustomer(o.custId, "order") }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(44.dp).rounded(999.dp).background(Tokens.BlueLight), contentAlignment = Alignment.Center) {
                        Text(Selectors.initials(c.name), style = fig(15, FontWeight.Bold, Tokens.BlueText))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = fig(18, FontWeight.Bold))
                        if (com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.SEE_PHONES)) Text("+91 ${Selectors.fmtPhone(c.phone)}", style = fig(13, color = Tokens.Muted))
                    }
                }

                // note
                if (o.note.isNotBlank()) {
                    Column(
                        Modifier.fillMaxWidth().rounded(12.dp).background(androidx.compose.ui.graphics.Color(0xFFFFF8DC))
                            .border(1.dp, androidx.compose.ui.graphics.Color(0xFFF0D98A), RoundedCornerShape(12.dp)).padding(14.dp),
                    ) {
                        Text(tr("Note"), style = fig(12, FontWeight.Bold, androidx.compose.ui.graphics.Color(0xFF8A6D00)))
                        Text(o.note, style = fig(15, FontWeight.SemiBold))
                    }
                }

                // stepper
                if (!cancelled) {
                    AppCard {
                        Row(Modifier.fillMaxWidth().tap { active = ActiveSheet.ChangeStatus(o.id) }.padding(16.dp), verticalAlignment = Alignment.Top) {
                            labels.forEachIndexed { i, label ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.size(18.dp).rounded(999.dp)
                                            .background(if (i <= idx) Tokens.Blue else Tokens.Card)
                                            .then(if (i > idx) Modifier.borderRing() else Modifier),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(label, style = fig(11, FontWeight.SemiBold, if (i <= idx) Tokens.Ink else Tokens.MutedDot))
                                }
                            }
                        }
                    }
                } else {
                    Box(Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.NeutralFill).tap { active = ActiveSheet.ChangeStatus(o.id) }.padding(14.dp)) {
                        Text(if (o.cancelReason.isNotBlank()) tr("Cancelled · {reason} · tap to change", "reason" to o.cancelReason) else tr("Cancelled · tap to change"), style = fig(15, FontWeight.SemiBold, Tokens.InkSecondary))
                    }
                }

                // action
                // Staff (1.0.20): delivering needs "Mark delivered", counting clothes "Take orders".
                val acc = com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current
                val mayAct = when { o.status == OrderStatus.READY -> acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.DELIVER); o.lines.isEmpty() -> acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS); else -> true }
                if (actLabel.isNotEmpty() && mayAct) {
                    PrimaryButton(actLabel, height = 56.dp) { onAct() }
                } else if (o.status == OrderStatus.DELIVERED) {
                    Box(Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.BlueLight).tap { active = ActiveSheet.ChangeStatus(o.id) }.padding(14.dp)) {
                        Text(if (o.doneAt.isNotBlank()) tr("Delivered · {date} · tap to change", "date" to listOf(if (o.doneDate.isNotBlank()) AppDate.plain(o.doneDate) else "", o.doneAt).filter { it.isNotBlank() }.joinToString(" · ")) else tr("Delivered · tap to change"), style = fig(14, FontWeight.SemiBold, Tokens.BlueText))
                    }
                }

                // items
                if (o.lines.isNotEmpty()) {
                    AppCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            o.lines.forEach { l ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(if (l.kg > 0) Selectors.weightLabel(l) else Selectors.pieceLabel(l), style = fig(15, FontWeight.SemiBold))
                                        if (!l.isQuick) Text(
                                            if (l.kg > 0) Selectors.clothesList(l).ifEmpty { l.serviceName } else tr("{service} · {price} each", "service" to l.serviceName, "price" to "₹${l.price}"),
                                            style = fig(12, color = Tokens.Muted),
                                        )
                                    }
                                    Text(Money.rupees(l.amt), style = fig(15, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                                }
                            }
                            if (o.express && o.exAmt > 0) DetailRow(tr("Express"), "+ ${Money.rupees(o.exAmt)}")
                            if (o.fee > 0) DetailRow(tr("Pickup / delivery"), "+ ${Money.rupees(o.fee)}")
                            if (o.discount > 0) DetailRow(tr("Discount"), "− ${Money.rupees(o.discount)}", Tokens.OrangeText)
                            if (gst.on && gst.mode == Gst.EXCL) DetailRow(Gst.rowLabel(gst, markRounded = true), Gst.rowValue(gst))
                            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Tokens.Divider))
                            if (clothes.isNotEmpty()) DetailRow(tr("Total clothes"), clothes)
                            DetailRow(tr("Total"), Money.rupees(amt), bold = true)
                            if (gst.on && gst.mode == Gst.INCL) Text(Gst.inclusiveLine(gst), style = fig(12, color = Tokens.Muted))
                            val paid = LaundryMath.paidNow(o, state.ledger, state.orders)
                            Text(paymentText(o, amt, paid), style = fig(13, FontWeight.SemiBold, if (o.status == OrderStatus.DELIVERED && paid < amt) Tokens.OrangeText else Tokens.BlueText))
                        }
                    }
                    // Paying now — the same card as on the bill right after a new order (owner, 9 Nov).
                    val due = amt - o.pre
                    if (LaundryMath.isOpen(o) && due > 0) {
                        PayingNowCard(o.id, due, "order_detail", shopVm) { active = ActiveSheet.PaySplit(o.id, "order_detail") }
                    }
                    // bill actions
                    if (!acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.SEE_PHONES)) Unit // no customer numbers on this phone (staff)
                    else if (o.billSent) OutlineButton(tr("Bill sent ✓ · Send again"), Modifier.fillMaxWidth(), height = 48.dp, border = Tokens.BlueBorder, fg = Tokens.BlueText) { sendOnWhatsApp(o) }
                    else PrimaryButton(tr("Send bill on WhatsApp"), height = 48.dp) { sendOnWhatsApp(o) }
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineButton(tr("View bill"), Modifier.weight(1f).fillMaxHeight(), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) { active = ActiveSheet.BillView(o.id) }
                        OutlineButton(tr("Download"), Modifier.weight(1f).fillMaxHeight(), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) { Analytics.billDownloaded(o.id, "order_detail"); scope.launch { shareBillPdf(context, state, o) } }
                    }
                    // The bill and the clothes' tags, on the Bluetooth printer.
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineButton(tr("Print bill"), Modifier.weight(1f).fillMaxHeight(), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) {
                            active = ActiveSheet.PrintBill(o.id, "order_detail")
                        }
                        if (!cancelled) OutlineButton(tr("Print tags"), Modifier.weight(1f).fillMaxHeight(), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) {
                            active = ActiveSheet.PrintTags(o.id, "order_detail")
                        }
                    }
                } else {
                    Box(Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.Card).padding(14.dp)) {
                        Text(tr("Bill after clothes are counted"), style = fig(14, FontWeight.SemiBold, Tokens.Muted))
                    }
                }

                // pickup / delivery info
                AppCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val pickupWhen = AppDate.short(o.pickupDate) + (if (o.pickupTime.isNotBlank()) " · ${o.pickupTime}" else "")
                        InfoRow(tr("Pickup"), if (o.pickup == Route.HOME) tr("From home · {date}", "date" to pickupWhen) else tr("At shop · {date}", "date" to pickupWhen))
                        val deliveryWhen = if (o.deliveryDate.isNotBlank()) AppDate.short(o.deliveryDate) + (if (o.deliveryTime.isNotBlank()) " · ${o.deliveryTime}" else "") else null
                        InfoRow(
                            tr("Delivery"),
                            when {
                                o.delivery == Route.HOME && deliveryWhen != null -> tr("To home · {date}", "date" to deliveryWhen)
                                o.delivery == Route.HOME -> tr("To home · date not set")
                                deliveryWhen != null -> tr("At shop · {date}", "date" to deliveryWhen)
                                else -> tr("At shop · date not set")
                            },
                        )
                        if (o.pickup == Route.HOME || o.delivery == Route.HOME) InfoRow(tr("Address"), c.address.ifBlank { tr("No address saved") })
                    }
                }

                // manage
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS)) OutlineButton(tr("Edit"), Modifier.weight(1f), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) { navigator.openNewOrder(editId = o.id, from = "order") }
                    OutlineButton(tr("More"), Modifier.weight(1f), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) { active = ActiveSheet.Menu(o.id) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        SheetHost(active, state, shopVm, navigator, onOpen = { active = it }, onDismiss = { active = null })
    }
}

private fun paymentText(o: com.dailyworks.apnalaundry.domain.Order, amt: Int, paid: Int): String = when {
    o.status == OrderStatus.DELIVERED -> {
        val k = amt - paid
        when {
            k <= 0 -> tr("Paid {amount}", "amount" to Money.rupees(amt))
            paid > 0 -> tr("Paid {paid} · {due} went to khata", "paid" to Money.rupees(paid), "due" to Money.rupees(k))
            else -> tr("{amount} went to khata", "amount" to Money.rupees(amt))
        }
    }
    o.lines.isEmpty() -> tr("Bill after clothes are counted")
    o.pre >= amt -> tr("Paid in advance")
    o.pre > 0 -> tr("Paid {amount}", "amount" to Money.rupees(o.pre)) + " · " + tr("{amount} more to collect", "amount" to Money.rupees(amt - o.pre))
    else -> tr("To be paid at delivery")
}

@Composable
private fun DetailRow(label: String, value: String, valueColor: Color = Tokens.Ink, bold: Boolean = false) {
    // The label takes the room left ("GST 18% (CGST + SGST) · rounded" wraps); the amount stays whole.
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = fig(if (bold) 16 else 14, if (bold) FontWeight.Bold else FontWeight.Normal, if (bold) Tokens.Ink else Tokens.InkSecondary))
        Text(value, style = fig(if (bold) 18 else 14, FontWeight.Bold, valueColor), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = fig(13, FontWeight.SemiBold, Tokens.Muted), modifier = Modifier.width(72.dp))
        Text(value, style = fig(14, FontWeight.SemiBold), modifier = Modifier.weight(1f))
    }
}

private fun Modifier.borderRing(): Modifier = border(1.5.dp, Tokens.DashBorder, CircleShape)
