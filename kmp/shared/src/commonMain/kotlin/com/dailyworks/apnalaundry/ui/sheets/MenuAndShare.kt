package com.dailyworks.apnalaundry.ui.sheets

import com.dailyworks.apnalaundry.core.urlEncode
import com.dailyworks.apnalaundry.ui.screens.bill.PRINTING_SUPPORTED
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.dailyworks.apnalaundry.platform.LocalContext
import com.dailyworks.apnalaundry.ui.screens.bill.openWhatsApp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.theme.Tokens

@Composable
private fun MenuRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).tap(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = if (danger) Tokens.OrangeText else Tokens.InkSecondary, modifier = Modifier.size(22.dp))
        Text(label, style = fig(16, FontWeight.SemiBold, if (danger) Tokens.OrangeText else Tokens.Ink))
    }
}

@Composable
fun OrderMenuSheet(
    state: LaundryState, orderId: Int, navigator: AppNavigator,
    onOpen: (ActiveSheet) -> Unit, onDismiss: () -> Unit,
) {
    val o = Selectors.order(state, orderId) ?: return onDismiss()
    val c = Selectors.customer(state, o.custId)
    val context = LocalContext.current
    // Staff (1.0.20): only what this staff member may do.
    val acc = com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current
    val phones = acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.SEE_PHONES)

    AppBottomSheet(title = c.name, subtitle = if (phones) "#${o.no()} · +91 ${Selectors.fmtPhone(c.phone)}" else "#${o.no()}", onDismiss = onDismiss) {
        Column {
            MenuRow(Icons.Outlined.Visibility, tr("View order details")) { onDismiss(); navigator.openOrder(o.id) }
            if (o.lines.isNotEmpty()) MenuRow(Icons.AutoMirrored.Outlined.ReceiptLong, tr("View / send bill")) { onDismiss(); navigator.openBill(o.id) }
            // Tags once the clothes are counted (a cancelled order has nothing to tag).
            // Printing is Android only: hidden on iOS.
            if (PRINTING_SUPPORTED && o.lines.isNotEmpty() && o.status != OrderStatus.CANCELLED)
                MenuRow(Icons.Outlined.Print, tr("Print tags")) { onOpen(ActiveSheet.PrintTags(o.id, "menu")) }
            if (PRINTING_SUPPORTED && o.lines.isNotEmpty())
                MenuRow(Icons.Outlined.Print, tr("Print bill")) { onOpen(ActiveSheet.PrintBill(o.id, "menu")) }
            if (acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS)) MenuRow(Icons.Outlined.Edit, tr("Edit order / bill")) { onDismiss(); navigator.openNewOrder(editId = o.id, from = "home") }
            // Any state to any state — forward, backward, delivered included.
            MenuRow(Icons.Outlined.SwapVert, tr("Change status")) { onOpen(ActiveSheet.ChangeStatus(o.id)) }
            if (o.status == OrderStatus.CREATED)
                MenuRow(Icons.Outlined.CalendarMonth, tr("Reschedule pickup")) { onOpen(ActiveSheet.Reschedule(o.id, "pickup")) }
            if (o.status == OrderStatus.CREATED || o.status == OrderStatus.RECEIVED || o.status == OrderStatus.READY)
                MenuRow(Icons.Outlined.LocalShipping, if (o.deliveryDate.isNotBlank()) tr("Reschedule delivery") else tr("Set delivery date")) { onOpen(ActiveSheet.Reschedule(o.id, "drop")) }
            MenuRow(Icons.Outlined.Person, tr("Open customer khata")) { onDismiss(); navigator.openCustomer(o.custId, "home") }
            // A wrong name or number typed by mistake: fix it from the order too (the customer keeps every order).
            if (acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.TAKE_ORDERS))
                MenuRow(Icons.Outlined.ManageAccounts, if (phones) tr("Edit customer name / number") else tr("Edit customer name")) {
                    onOpen(ActiveSheet.CustomerForm(editId = o.custId, ctx = "list", trigger = "order_menu"))
                }
            if (phones) MenuRow(Icons.Filled.Call, tr("Call {name}", "name" to Selectors.firstName(c.name))) {
                onDismiss()
                context.dial("+91${c.phone}")
            }
            if (acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.DISCOUNTS_CANCEL) && (o.status == OrderStatus.CREATED || o.status == OrderStatus.RECEIVED || o.status == OrderStatus.READY))
                MenuRow(Icons.Outlined.Cancel, if (o.status == OrderStatus.CREATED) tr("Cancel this pickup") else tr("Cancel order"), danger = true) { onOpen(ActiveSheet.Cancel(o.id)) }
            if (acc.can(com.dailyworks.apnalaundry.domain.StaffPermission.DELETE_ORDERS)) MenuRow(Icons.Outlined.DeleteOutline, if (o.lines.isNotEmpty()) tr("Delete bill") else tr("Delete order"), danger = true) {
                onOpen(ActiveSheet.DeleteOrder(o.id))
            }
        }
    }
}

@Composable
fun ShareSummarySheet(text: String, vm: ShopViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AppBottomSheet(title = tr("Share summary"), onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.fillMaxWidth().rounded(14.dp).background(Tokens.Card).padding(14.dp)) {
                Text(text, style = fig(14, FontWeight.SemiBold, Tokens.InkSecondary))
            }
            PrimaryButton(tr("Send on WhatsApp"), height = 56.dp) {
                vm.showInfo(tr("Opening WhatsApp with this message…"))
                // No number: WhatsApp asks which chat to send the summary to.
                openWhatsApp(context, "https://wa.me/?text=${urlEncode(text)}")
                onDismiss()
            }
        }
    }
}
