package com.dailyworks.apnalaundry.ui.screens.assistant

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.PhoneContacts
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A new order as the owner said it, with its gaps to fill right here: which
 * customer, a new customer's number, the service, a new item's price. Saving
 * adds the customer and the new items' prices too.
 */
@Composable
internal fun VoiceOrderCard(
    card: AssistantCard.VoiceOrder, state: LaundryState, vm: AssistantViewModel, shopVm: ShopViewModel,
    scope: CoroutineScope, orderSaved: @Composable (Int) -> Unit, plans: @Composable (retry: () -> Unit) -> Unit,
) {
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val fixes by vm.fixes.collectAsStateWithLifecycle()
    val ask = card.ask
    val fix = fixes[card.key] ?: OrderFix()
    val status = drafts[card.key]
    if (status == AssistantViewModel.Draft.Replaced) {
        CardBox { Text(tr("This order was changed. See the new one below."), style = fig(14, color = Tokens.Muted)) }
        return
    }
    if (status is AssistantViewModel.Draft.Saved) { // the plan below would now match what was just saved
        CardBox {
            Text(tr("New order"), style = bric(18, FontWeight.Bold))
            Selectors.order(state, status.orderId)?.let { o ->
                AmountRow(Selectors.customer(state, o.custId).name, Money.rupees(com.dailyworks.apnalaundry.domain.LaundryMath.amtOf(o)), bold = true)
                Text(Selectors.itemsLabel(o) + " · " + Selectors.svcLabel(o), style = fig(13, color = Tokens.Muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            orderSaved(status.orderId)
        }
        return
    }
    val plan = remember(ask, fix, state) { VoiceOrders(state).plan(ask, fix) }
    val open = status == null

    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("New order"), style = bric(18, FontWeight.Bold), modifier = Modifier.weight(1f))
            if (plan.whose is Whose.New) Tag(tr("New customer"))
            if (ask.express) Tag(tr("Express"))
        }
        Customer(card, plan, fix, state, vm, shopVm, scope, open)
        HomeVisit(card.key, ask, plan, fix, vm, open)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.Divider))
        if (plan.services.isNotEmpty() && open) {
            Text(tr("Service — tap to change"), style = fig(13, color = Tokens.Muted))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                plan.services.forEach { s -> Pick(s.name, s.id == plan.serviceId) { vm.fix(card.key) { it.copy(serviceId = s.id) } } }
            }
        }
        if (plan.lines.isEmpty()) Text(tr("Pickup — count the clothes when you get them"), style = fig(14, color = Tokens.Muted))
        plan.lines.forEach { Line(card.key, it, fix, vm, open) }
        if (ask.express && plan.exAmt > 0) AmountRow(tr("Express"), Money.rupees(plan.exAmt))
        if (plan.lines.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.Divider))
            AmountRow(if (state.shop.gstOn && state.shop.gstPct > 0) tr("Total (with GST)") else tr("Total"), Money.rupees(plan.total), bold = true)
        }
        if (plan.deliveryDate.isNotBlank()) Text(tr("Ready by {date}", "date" to AppDate.short(plan.deliveryDate)), style = fig(14, FontWeight.SemiBold, Tokens.InkSecondary))
        if (ask.note.isNotBlank()) Text(tr("Note: {note}", "note" to ask.note), style = fig(13, color = Tokens.Muted))

        when (status) {
            null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton(tr("Cancel"), Modifier.weight(1f), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.InkSecondary) {
                    vm.draft(card.key, AssistantViewModel.Draft.Cancelled)
                }
                PrimaryButton(
                    tr("Save order"), Modifier.weight(1.6f), enabled = plan.ready, height = 48.dp,
                    onDisabledClick = { shopVm.showInfo(missing(plan)) },
                ) { scope.launch { saveVoiceOrder(card, vm, shopVm) } }
            }
            AssistantViewModel.Draft.Saving -> Text(tr("Saving…"), style = fig(14, FontWeight.SemiBold, Tokens.Muted))
            AssistantViewModel.Draft.Cancelled -> Text(tr("Not saved"), style = fig(14, FontWeight.SemiBold, Tokens.Muted))
            AssistantViewModel.Draft.NeedsPlan -> plans { scope.launch { saveVoiceOrder(card, vm, shopVm) } }
            else -> Unit
        }
    }
}

/** What Save is waiting for. */
private fun missing(p: OrderPlan): String = when {
    p.whose is Whose.Choose -> tr("Tap the right customer first")
    p.whose is Whose.New && p.whose.name.isBlank() -> tr("Write the customer's name first")
    p.whose is Whose.New && p.whose.phone.length != 10 -> tr("Enter the 10-digit mobile number first")
    p.needsAddress -> tr("Write the address first")
    else -> tr("Write the price first")
}

@Composable
private fun Customer(
    card: AssistantCard.VoiceOrder, plan: OrderPlan, fix: OrderFix, state: LaundryState,
    vm: AssistantViewModel, shopVm: ShopViewModel, scope: CoroutineScope, open: Boolean,
) {
    val ask = card.ask
    val w = plan.whose
    val choices = ask.choices.mapNotNull { id -> state.customers.firstOrNull { it.id == id } }
    // A choice stays on the card after the tap, so a wrong tap is put right with another.
    if (open && (choices.size > 1 || w is Whose.Choose)) {
        choices.forEach { c ->
            val sel = (w as? Whose.Saved)?.c?.id == c.id
            Option(c.name, Selectors.fmtPhone(c.phone) + if (c.lastLabel.isNotBlank() && c.lastLabel != "—") " · ${c.lastLabel}" else "", sel) {
                vm.fix(card.key) { it.copy(custId = c.id, isNew = false, phone = null) }
            }
        }
        Option(tr("New customer"), ask.name, w is Whose.New) { vm.fix(card.key) { it.copy(custId = null, isNew = true) } }
    } else if (w is Whose.Saved) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(w.c.name + if (w.c.phone.isNotBlank()) " · ${Selectors.fmtPhone(w.c.phone)}" else "", style = fig(15, FontWeight.SemiBold), modifier = Modifier.weight(1f))
            if (open && ask.name.isNotBlank() && ask.phone != w.c.phone && fix.phone == null) {
                Text(tr("Someone else?"), style = fig(14, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { vm.fix(card.key) { it.copy(custId = null, isNew = true) } }.padding(vertical = 8.dp))
            }
        }
    }
    if (w is Whose.New) NewCustomer(card, w, fix, vm, shopVm, scope, open)
    // The number typed is someone's already: said, and still there to correct.
    else if (w is Whose.Saved && fix.phone != null && w.byNumber) {
        Text(tr("This number is already saved for {name}, so the order is for them.", "name" to w.c.name), style = fig(13, FontWeight.SemiBold, Tokens.OrangeText))
        if (open) PhoneField(card.key, fix.phone, vm)
    }
}

@Composable
private fun PhoneField(key: String, phone: String, vm: AssistantViewModel) = FieldBox(
    phone, { v -> vm.fix(key) { it.copy(phone = PhoneInput.normalize(v, phone)) } }, Modifier.fillMaxWidth(),
    placeholder = tr("10-digit mobile number"), prefix = "+91", keyboardType = KeyboardType.Phone,
    borderColor = if (phone.length == 10) Tokens.FieldBorder else Tokens.OrangeBorder,
)

@Composable
private fun NewCustomer(
    card: AssistantCard.VoiceOrder, w: Whose.New, fix: OrderFix, vm: AssistantViewModel, shopVm: ShopViewModel,
    scope: CoroutineScope, open: Boolean,
) {
    val context = LocalContext.current
    if (!open) { Text(w.name + if (w.phone.isNotBlank()) " · ${Selectors.fmtPhone(w.phone)}" else "", style = fig(15, FontWeight.SemiBold)); return }
    val contacts = fix.contacts ?: card.ask.contacts
    if (card.ask.name.isBlank()) {
        FieldBox(fix.name.orEmpty(), { v -> vm.fix(card.key) { it.copy(name = v.take(60)) } }, Modifier.fillMaxWidth(), placeholder = tr("Customer's name"), capitalization = KeyboardCapitalization.Words)
    } else {
        Text(w.name, style = fig(15, FontWeight.SemiBold))
        Text(
            when {
                w.phone.length == 10 && contacts.any { it.phone == w.phone } -> tr("New customer. I found this number in your phone contacts.")
                w.phone.length == 10 -> tr("New customer. Check the number.")
                else -> tr("There is no customer with this name. Give the mobile number to add them.")
            },
            style = fig(13, FontWeight.SemiBold, if (w.phone.length == 10) Tokens.InkSecondary else Tokens.OrangeText),
        )
    }
    // Several people of this name in the contacts: tap one.
    if (contacts.size > 1) contacts.forEach { c ->
        Option(c.name, Selectors.fmtPhone(c.phone), c.phone == w.phone) { vm.fix(card.key) { it.copy(phone = c.phone) } }
    }
    PhoneField(card.key, w.phone, vm)

    // Permission refused, or nobody of that name: Android's own contact picker needs none.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) scope.launch {
            val c = PhoneContacts.fromPickerUri(context, uri)
            if (c == null) shopVm.showInfo(tr("That contact has no 10-digit mobile number"))
            else vm.fix(card.key) { it.copy(phone = c.phone, name = it.name ?: c.name.takeIf { card.ask.name.isBlank() }) }
        }
    }
    fun find() = scope.launch { if (card.ask.name.isBlank() || !vm.findInContacts(card.key, card.ask.name)) picker.launch(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) find() else picker.launch(null)
    }
    if (w.phone.length < 10) OutlineButton(tr("Find in contacts"), Modifier.fillMaxWidth(), height = 48.dp) {
        // Allowed already: this name was looked up when the card was made, so straight to the picker.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) picker.launch(null)
        else {
            Analytics.contactsPermissionAsked("ask_order", "assistant")
            permission.launch(Manifest.permission.READ_CONTACTS)
        }
    }
}

@Composable
private fun HomeVisit(key: String, ask: OrderAsk, plan: OrderPlan, fix: OrderFix, vm: AssistantViewModel, open: Boolean) {
    if (ask.pickup != Route.HOME && ask.delivery != Route.HOME) return
    val how = listOfNotNull(if (ask.pickup == Route.HOME) tr("Home pickup") else null, if (ask.delivery == Route.HOME) tr("Home delivery") else null).joinToString(" · ")
    val address = plan.address.ifBlank { (plan.whose as? Whose.Saved)?.c?.address.orEmpty() }
    val typing = open && (plan.needsAddress || fix.address != null)
    Text(how + if (address.isNotBlank() && !typing) " — $address" else "", style = fig(13, color = Tokens.Muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (typing) FieldBox(
        fix.address.orEmpty(), { v -> vm.fix(key) { it.copy(address = v.take(300)) } }, Modifier.fillMaxWidth(), placeholder = tr("Customer's address"),
        capitalization = KeyboardCapitalization.Words, borderColor = if (plan.needsAddress) Tokens.OrangeBorder else Tokens.FieldBorder,
    )
}

@Composable
private fun Line(key: String, p: PlanLine, fix: OrderFix, vm: AssistantViewModel, open: Boolean) {
    val l = p.line
    val label = if (l.kg > 0) tr("{service} · {kg} kg", "service" to l.serviceName, "kg" to Selectors.trimKg(l.kg)) else "${l.itemName} × ${l.qty} · ${l.serviceName}"
    if (!p.asksPrice || !open) { AmountRow(label, Money.rupees(l.amt)); return }
    val typed = fix.prices[p.priceKey] ?: l.price.takeIf { it > 0 }?.toString().orEmpty()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = fig(14))
            Text(
                if (l.price > 0) tr("New on your rate card") else if (l.kg > 0) tr("Price of 1 kg?") else tr("Price of 1 piece?"),
                style = fig(13, FontWeight.SemiBold, if (l.price > 0) Tokens.Muted else Tokens.OrangeText),
            )
        }
        FieldBox(
            typed, { v -> vm.fix(key) { it.copy(prices = it.prices + (p.priceKey to v.filter { c -> c in '0'..'9' }.take(6))) } }, Modifier.width(112.dp),
            prefix = "₹", placeholder = "0", keyboardType = KeyboardType.Number, height = 48.dp,
            borderColor = if (l.price > 0) Tokens.FieldBorder else Tokens.OrangeBorder,
        )
        if (l.price > 0) Text(Money.rupees(l.amt), style = fig(14, FontWeight.SemiBold))
    }
}

@Composable
private fun Pick(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).rounded(999.dp).background(if (selected) Tokens.BlueLight else Tokens.Card)
            .border(1.5.dp, if (selected) Tokens.Blue else Tokens.CardBorder, RoundedCornerShape(999.dp)).tap(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = fig(14, FontWeight.Bold, if (selected) Tokens.BlueText else Tokens.Ink)) }
}

@Composable
private fun Option(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).rounded(12.dp).background(if (selected) Tokens.BlueLight else Tokens.Card)
            .border(1.5.dp, if (selected) Tokens.Blue else Tokens.CardBorder, RoundedCornerShape(12.dp)).tap(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = fig(15, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = fig(13, color = Tokens.InkSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Text("✓", style = fig(16, FontWeight.Bold, Tokens.Blue))
    }
}

/** New prices onto the rate card, the new customer, then the order — worked out again from the shop as it is now. */
private suspend fun saveVoiceOrder(card: AssistantCard.VoiceOrder, vm: AssistantViewModel, shopVm: ShopViewModel) {
    if (!vm.orderAllowed()) { vm.draft(card.key, AssistantViewModel.Draft.NeedsPlan); return }
    // The look above takes a moment: a second tap in it must not make the order twice.
    when (vm.drafts.value[card.key]) { AssistantViewModel.Draft.Saving, is AssistantViewModel.Draft.Saved -> return; else -> Unit }
    val st = shopVm.state.value
    val ask = card.ask
    val plan = VoiceOrders(st).plan(ask, vm.fixes.value[card.key] ?: OrderFix())
    if (!plan.ready) { vm.dropDraft(card.key); return } // the shop changed on another phone: fill it in again
    vm.draft(card.key, AssistantViewModel.Draft.Saving)
    plan.rateCard.filter { s -> st.services.firstOrNull { it.id == s.id } != s }.forEach { shopVm.upsertService(it).join() }
    fun saveOrder(custId: String, name: String) {
        shopVm.saveOrder(
            editId = null, custId = custId, pickup = ask.pickup, delivery = ask.delivery,
            pickupDate = AppDate.TODAY, pickupTime24 = "", deliveryDate = plan.deliveryDate, deliveryTime24 = "",
            ddAuto = plan.ddAuto, fee = 0, express = ask.express, exAmt = plan.exAmt, discount = 0,
            lines = plan.lines.map { it.line }, quickAmount = 0, quickPieces = 0, serialAuto = true,
            exPct = plan.exPct, discPct = 0,
            gstOn = st.shop.gstOn, gstPct = st.shop.gstPct, gstMode = st.shop.gstMode,
            note = ask.note, onFailed = { vm.dropDraft(card.key) },
        ) { res -> vm.orderSaved(card.key, res.orderId, name, plan.total) }
    }
    when (val w = plan.whose) {
        is Whose.New -> shopVm.saveCustomer(null, w.name, w.phone, plan.address, 0, fromList = false) { id -> saveOrder(id, w.name) }
        is Whose.Saved ->
            if (plan.address.isNotBlank() && w.c.address.isBlank()) shopVm.saveCustomer(w.c.id, w.c.name, w.c.phone, plan.address, 0, fromList = false) { id -> saveOrder(id, w.c.name) }
            else saveOrder(w.c.id, w.c.name)
        is Whose.Choose -> Unit // not ready: never here
    }
}
