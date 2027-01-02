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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.PhoneContacts
import com.dailyworks.apnalaundry.data.assistant.AskCard
import com.dailyworks.apnalaundry.data.assistant.AskLine
import com.dailyworks.apnalaundry.data.assistant.AskMessage
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.SectionLabel
import com.dailyworks.apnalaundry.ui.components.Segmented
import com.dailyworks.apnalaundry.ui.components.Stepper
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.showDatePicker
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One change of the order on this card; it is worked out from the card as it is when its turn comes. */
private typealias Change = (what: String, done: (Boolean) -> Unit, change: (AskCard) -> JsonObject?) -> Unit

private fun one(build: JsonObjectBuilder.() -> Unit): (AskCard) -> JsonObject? = { buildJsonObject(build) }

/** The same row after other changes: a change gives every row a new key. */
private fun AskCard.row(l: AskLine): AskLine? = lines.firstOrNull { it.key == l.key && it.item == l.item && it.serviceId == l.serviceId }
    ?: lines.firstOrNull { it.item == l.item && it.serviceId == l.serviceId && it.weight == l.weight }

/**
 * A new order as a card that can be changed by tapping on it: the count of each cloth, its price or service, the
 * customer, the date, express, discount… On WhatsApp each of these is one more message.
 */
@Composable
internal fun AskOrderCard(m: AskMessage, card: AskCard, shop: LaundryState, working: String?, refused: String?, vm: AskViewModel, actions: @Composable () -> Unit, say: (String) -> Unit) {
    val open = m.state == "open"
    val change: Change = { what, done, c -> vm.edit(m.id, what, done, c) }
    var sheet by rememberSaveable { mutableStateOf("") } // customer | add | more | line:<key>
    // Saved or cancelled: only who and how much, opened with a tap.
    var whole by rememberSaveable { mutableStateOf(false) }

    Row(Modifier.then(if (open) Modifier else Modifier.tap { whole = !whole }), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("New order"), style = bric(18, FontWeight.Bold), modifier = Modifier.weight(1f))
        val no = m.orderNo.ifEmpty { card.billNo }
        if (no.isNotEmpty()) Tag("#$no")
        if (card.express > 0) Tag(tr("Express"))
    }
    if (!open && !whole) {
        AmountRow(card.customer?.name.orEmpty(), Money.rupees(card.total), bold = true)
        return
    }
    Who(card, open) { sheet = "customer" }
    Line1()
    if (card.lines.isEmpty()) Text(tr("Pickup — count the clothes when you get them"), style = fig(14, color = Tokens.Muted))
    var service = ""
    card.lines.forEach { l ->
        if (l.service != service && !l.weight) { service = l.service; Text(l.service, style = fig(13, FontWeight.Bold, Tokens.InkSecondary)) }
        if (l.weight) WeightRow(l, open) { sheet = "line:${l.key}" } else PieceRow(l, open, change) { sheet = "line:${l.key}" }
    }
    if (open) Text("+ " + tr("Add clothes"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.heightIn(min = 44.dp).tap { sheet = "add" }.padding(vertical = 10.dp))

    val home = card.pickup == "HOME" || card.delivery == "HOME"
    if (card.express > 0) AmountRow(tr("Express"), Money.rupees(card.express))
    if (card.fee > 0) AmountRow(tr("Pickup / delivery charge"), Money.rupees(card.fee))
    if (card.discount > 0) AmountRow(if (card.discountPct > 0) tr("Discount {pct}%", "pct" to card.discountPct) else tr("Discount"), "−" + Money.rupees(card.discount))
    Line1()
    Box(Modifier.alpha(if (working == null) 1f else 0.45f)) { AmountRow(if (card.gst) tr("Total (with GST)") else tr("Total"), Money.rupees(card.total) + if (card.missing == "price" || card.missing == "kilos") " + ?" else "", bold = true) }

    if (home) Text(
        listOfNotNull(if (card.pickup == "HOME") tr("Home pickup") else null, if (card.delivery == "HOME") tr("Home delivery") else null).joinToString(" · ") + if (card.address.isNotBlank()) " — ${card.address}" else "",
        style = fig(13, color = Tokens.InkSecondary), maxLines = 3, overflow = TextOverflow.Ellipsis,
    )
    if (card.pickupDate.isNotBlank()) Text(tr("Pickup {date}", "date" to dated(card.pickupDate, card.pickupTime)), style = fig(13, color = Tokens.InkSecondary))
    if (card.note.isNotBlank()) Text(tr("Note: {note}", "note" to card.note), style = fig(13, color = Tokens.InkSecondary))
    card.also.forEach { Text(it, style = fig(13, color = Tokens.InkSecondary)) }

    if (!open) {
        if (card.deliveryDate.isNotBlank()) Text(dated(card.deliveryDate, card.deliveryTime), style = fig(14, FontWeight.SemiBold, Tokens.InkSecondary))
        return
    }
    val context = LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallPick(if (card.deliveryDate.isNotBlank()) dated(card.deliveryDate, card.deliveryTime) else tr("No delivery date"), Icons.Outlined.CalendarMonth) {
            showDatePicker(context, card.deliveryDate.ifBlank { AppDate.add(AppDate.TODAY, 1) }, null) { d -> change("date", {}, one { put("deliveryDate", d) }) }
        }
        SmallPick(tr("More options"), Icons.Outlined.Tune) { sheet = "more" }
    }
    if (card.says.isNotEmpty() || card.missing != null) Question(m, card, vm, change, say)
    if (refused != null) Text(refusal(refused), style = fig(14, FontWeight.SemiBold, Tokens.OrangeText))
    actions()

    when {
        sheet == "customer" -> CustomerSheet(card, shop, change) { sheet = "" }
        sheet == "add" -> AddSheet(card, shop, working != null, change) { sheet = "" }
        sheet == "more" -> MoreSheet(card, change) { sheet = "" }
        sheet.startsWith("line:") -> card.lines.firstOrNull { it.key == sheet.removePrefix("line:") }?.let { LineSheet(it, card, change) { sheet = "" } }
    }
}

private fun dated(date: String, time: String) = AppDate.short(date) + if (time.isNotBlank()) ", $time" else ""

/** What the server says when a change on the card can't be made (services/laundry-app-cards.js there): in the catalogue, for [refusal]. */
@Suppress("unused")
private val SERVER_SAYS = listOf(
    i18n("An order needs at least one cloth. To drop it, tap Cancel"), i18n("An order holds at most 60 kinds of clothes here"), i18n("The mobile number must have 10 digits"),
    i18n("The weight must be more than 0"), i18n("That customer is not in the books any more"), i18n("That service is not on the rate card any more"), i18n("This was changed. Look at the card again"),
)

/** In the owner's language where the app has the words. */
internal fun refusal(why: String): String = when (why) {
    "network" -> tr("No internet? Check it and try again.")
    "login" -> tr("Please log in again.")
    "server", "off" -> tr("The assistant didn't answer. Please try again.")
    "too_big" -> tr("This file is too big. The limit is 5 MB.")
    else -> tr(why)
}

@Composable
private fun Line1() = Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.Divider))

/**
 * The question of the card, or what was noticed about the order, right above its buttons and with the field for the
 * answer: one thing at a time, and never further up than the screen reaches.
 */
@Composable
private fun Question(m: AskMessage, card: AskCard, vm: AskViewModel, change: Change, say: (String) -> Unit) = Column(
    Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.OrangeLight).border(1.dp, Tokens.OrangeBorder, RoundedCornerShape(12.dp)).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    card.says.forEach { Text(AskWords.plain(it), style = fig(14, FontWeight.SemiBold, Tokens.OrangeText)) }
    val c = card.customer
    fun person(name: String, phone: String) = change("customer", {}, one { putJsonObject("customer") { put("name", name); put("phone", phone) } })
    when (card.missing) {
        "customer" -> {
            c?.from?.forEach { p -> AskOption(p.name, Selectors.fmtPhone(p.phone), false) { change("customer", {}, one { put("custId", p.id) }) } }
            AskOption("+ " + tr("New customer"), c?.name.orEmpty(), false) { person(c?.name.orEmpty(), "") }
        }
        "service" -> ServicePicks(m, card, vm, change)
        "name" -> AnswerField(tr("Customer's name"), "", words = true) { v -> person(v, c?.phone.orEmpty()) }
        "phone" -> PhoneAnswer(c?.phone.orEmpty(), say) { name, phone -> person(c?.name.orEmpty().ifBlank { name }, phone) }
        "kilos" -> card.lines.firstOrNull { it.asksKilos }?.let { l -> NumberAnswer(l.service, null, "kg", decimal = true) { v -> change("kilos", {}) { now -> now.row(l)?.let { r -> buildJsonObject { put("line", r.key); put("kilos", v) } } } } }
        "price" -> card.lines.firstOrNull { it.asksPrice }?.let { l ->
            NumberAnswer(if (l.weight) tr("{name}: price of 1 kg", "name" to l.service) else tr("{name}: price of 1 piece", "name" to l.item), "₹", null) { v -> change("price", {}) { now -> now.row(l)?.let { r -> buildJsonObject { put("line", r.key); put("price", v.toInt()) } } } }
        }
        "address" -> AnswerField(tr("Customer's address"), card.address, words = true) { v -> change("address", {}, one { put("address", v) }) }
    }
}

// ---------------- the customer ----------------

@Composable
private fun Who(card: AskCard, open: Boolean, onChange: () -> Unit) {
    val c = card.customer ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(c.name.ifBlank { "?" }, style = fig(16, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (c.phone.isNotBlank()) Text(Selectors.fmtPhone(c.phone), style = fig(14, color = Tokens.InkSecondary))
        }
        if (c.kind == "new") Tag(tr("New customer"))
        if (open) Text(tr("Change"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.heightIn(min = 44.dp).tap(onClick = onChange).padding(vertical = 11.dp, horizontal = 4.dp))
    }
}

/** A mobile number: goes by itself at the tenth digit. */
@Composable
private fun PhoneAnswer(start: String, say: (String) -> Unit, onPhone: (name: String, phone: String) -> Unit) {
    var phone by rememberSaveable(start) { mutableStateOf(start) }
    FieldBox(
        phone, { v -> phone = PhoneInput.normalize(v, phone); if (phone.length == 10) onPhone("", phone) }, Modifier.fillMaxWidth(),
        placeholder = tr("10-digit mobile number"), prefix = "+91", keyboardType = KeyboardType.Phone, borderColor = Tokens.OrangeBorder,
    )
    FindInContacts(say) { name, p -> phone = p; onPhone(name, p) }
}

/** Android's own contact picker: needs no permission. */
@Composable
private fun FindInContacts(say: (String) -> Unit, onPick: (name: String, phone: String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) scope.launch {
            val c = PhoneContacts.fromPickerUri(context, uri)
            if (c == null) say(tr("That contact has no 10-digit mobile number")) else onPick(c.name, c.phone)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { picker.launch(null) }
    OutlineButton(tr("Find in contacts"), Modifier.fillMaxWidth(), height = 48.dp) {
        // Reading the picked contact's number needs the permission on some phones.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) picker.launch(null)
        else ask.launch(Manifest.permission.READ_CONTACTS)
    }
}

@Composable
private fun CustomerSheet(card: AskCard, shop: LaundryState, change: Change, onDone: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    val digits = q.filter { it.isDigit() }
    val found = remember(q, shop.customers) {
        shop.customers.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) || (digits.length >= 3 && it.phone.contains(digits)) }.sortedBy { it.agoRank }.take(200)
    }
    AppBottomSheet(if (adding) tr("New customer") else tr("Whose order is it?"), onDismiss = onDone) {
        if (adding) {
            var name by rememberSaveable { mutableStateOf(q.takeIf { digits.isEmpty() } ?: card.customer?.name.orEmpty()) }
            var phone by rememberSaveable { mutableStateOf(digits.takeIf { it.length == 10 } ?: "") }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FieldBox(name, { name = it.take(60) }, Modifier.fillMaxWidth(), placeholder = tr("Customer's name"), capitalization = KeyboardCapitalization.Words)
                FieldBox(phone, { v -> phone = PhoneInput.normalize(v, phone) }, Modifier.fillMaxWidth(), placeholder = tr("10-digit mobile number"), prefix = "+91", keyboardType = KeyboardType.Phone)
                FindInContacts({}) { n, p -> phone = p; if (name.isBlank()) name = n }
                PrimaryButton(tr("Done"), enabled = name.isNotBlank() && phone.length == 10) {
                    change("customer", {}, one { putJsonObject("customer") { put("name", name.trim()); put("phone", phone) } }); onDone()
                }
            }
            return@AppBottomSheet
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FieldBox(q, { q = it }, Modifier.fillMaxWidth(), placeholder = tr("Search name or number"), height = 48.dp)
            Text("+ " + tr("New customer"), style = fig(16, FontWeight.Bold, Tokens.Blue), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tap { adding = true }.padding(vertical = 12.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(found, key = { it.id }) { c ->
                    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).tap { change("customer", {}, one { put("custId", c.id) }); onDone() }.padding(vertical = 8.dp)) {
                        Text(c.name, style = fig(16, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (c.phone.isNotBlank()) Text(Selectors.fmtPhone(c.phone), style = fig(14, color = Tokens.Muted))
                    }
                }
            }
        }
    }
}

// ---------------- the clothes ----------------

@Composable
private fun PieceRow(l: AskLine, open: Boolean, change: Change, onOpen: () -> Unit) {
    if (!open) { AmountRow("${l.item} × ${l.qty}", Money.rupees(l.amount)); return }
    // Tapped several times in a row: one change, when the finger rests.
    var typed by remember(l.item, l.serviceId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(typed) {
        val n = typed ?: return@LaunchedEffect
        delay(600)
        change(if (n == 0) "remove" else "count", { if (typed == n) typed = null }) { c -> c.row(l)?.let { r -> buildJsonObject { put("line", r.key); put("qty", n) } } }
    }
    val qty = typed ?: l.qty
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).tap(onClick = onOpen)) {
            Text(l.item, style = fig(15, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (l.asksPrice) "₹ ?" else "${Money.rupees(l.price)} × $qty = ${Money.rupees(l.price * qty)}", style = fig(13, if (l.asksPrice) FontWeight.Bold else FontWeight.Normal, if (l.asksPrice) Tokens.OrangeText else Tokens.InkSecondary))
        }
        Stepper(qty, l.item, onDec = { typed = (qty - 1).coerceAtLeast(0) }, onInc = { typed = qty + 1 }, onType = { typed = it })
    }
}

@Composable
private fun WeightRow(l: AskLine, open: Boolean, onOpen: () -> Unit) {
    val label = if (l.kg > 0) tr("{service} · {kg} kg", "service" to l.service, "kg" to Selectors.trimKg(l.kg)) else l.service
    Column(Modifier.fillMaxWidth().then(if (open) Modifier.tap(onClick = onOpen) else Modifier), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AmountRow(label, if (l.asksKilos || l.asksPrice) "₹ ?" else Money.rupees(l.amount))
        if (l.clothes.isNotEmpty()) Text(l.clothes.joinToString(", ") { "${it.name} × ${it.qty}" }, style = fig(13, color = Tokens.InkSecondary))
    }
}

/** A tap on a cloth: its service, its price, or off the order. */
@Composable
private fun LineSheet(l: AskLine, card: AskCard, change: Change, onDone: () -> Unit) {
    AppBottomSheet(if (l.weight) l.service else l.item, subtitle = if (l.weight) null else l.service, onDismiss = onDone) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            var price by rememberSaveable { mutableStateOf(l.price.takeIf { it > 0 }?.toString().orEmpty()) }
            var kilos by rememberSaveable { mutableStateOf(if (l.kg > 0) Selectors.trimKg(l.kg) else "") }
            var serviceId by rememberSaveable { mutableStateOf(l.serviceId) }
            if (!l.weight && card.services.size > 1) {
                SectionLabel(tr("Service"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    card.services.forEach { s -> AskPick(s.name, s.id == serviceId) { serviceId = s.id } }
                }
            }
            if (l.weight) { SectionLabel(tr("Weight")); FieldBox(kilos, { v -> kilos = decimal(v) }, Modifier.fillMaxWidth(), suffix = "kg", keyboardType = KeyboardType.Decimal) }
            // Another service has its own price on the rate card.
            if (serviceId == l.serviceId) {
                SectionLabel(if (l.weight) tr("Price of 1 kg") else tr("Price of 1 piece"))
                FieldBox(price, { v -> price = v.filter { it in '0'..'9' }.take(6) }, Modifier.fillMaxWidth(), prefix = "₹", keyboardType = KeyboardType.Number)
            }
            PrimaryButton(tr("Done")) {
                val kg = kilos.toDoubleOrNull() ?: 0.0
                fun on(r: AskLine, build: JsonObjectBuilder.() -> Unit) = buildJsonObject { put("line", r.key); build() }
                if (serviceId != l.serviceId) change("service", {}) { c -> c.row(l)?.let { r -> on(r) { put("serviceId", serviceId) } } }
                else {
                    if (l.weight && kg > 0 && kg != l.kg) change("kilos", {}) { c -> c.row(l)?.let { r -> on(r) { put("kilos", kg) } } }
                    price.toIntOrNull()?.takeIf { it > 0 && it != l.price }?.let { p -> change("price", {}) { c -> c.row(l)?.let { r -> on(r) { put("price", p) } } } }
                }
                onDone()
            }
            OutlineButton(tr("Remove from the order"), Modifier.fillMaxWidth(), border = Tokens.CardBorder, fg = Tokens.DeleteRed) {
                change("remove", {}) { c -> c.row(l)?.let { r -> buildJsonObject { put("line", r.key); put("qty", 0) } } }; onDone()
            }
        }
    }
}

/** The rate card to add from: a tap adds one, and − + from there on. */
@Composable
private fun AddSheet(card: AskCard, shop: LaundryState, working: Boolean, change: Change, onDone: () -> Unit) {
    val services = shop.services.filter { it.mode == PricingMode.PIECE }
    var serviceId by rememberSaveable { mutableStateOf(card.lines.firstOrNull { l -> services.any { it.id == l.serviceId } }?.serviceId ?: services.firstOrNull()?.id.orEmpty()) }
    var q by rememberSaveable { mutableStateOf("") }
    val service = services.firstOrNull { it.id == serviceId }
    // No price = not offered in this service: typing its name asks for one.
    val offered = service?.items.orEmpty().filter { it.price != null }
    val rows = offered.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }
    fun add(item: String, price: Int?) = change("add", {}, one { putJsonObject("add") { put("item", item); put("qty", 1); put("serviceId", serviceId); if (price != null) put("price", price) } })
    AppBottomSheet(tr("Add clothes"), onDismiss = onDone) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (services.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                services.forEach { s -> AskPick(s.name, s.id == serviceId) { serviceId = s.id } }
            }
            FieldBox(q, { q = it.take(40) }, Modifier.fillMaxWidth(), placeholder = tr("Search or type a new one"), height = 48.dp, capitalization = KeyboardCapitalization.Words)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                items(rows, key = { it.name }) { i ->
                    val on = card.lines.firstOrNull { !it.weight && it.serviceId == serviceId && it.item.equals(i.name, ignoreCase = true) }
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (on != null) Box(Modifier.weight(1f)) { PieceRow(on, true, change) {} }
                        else {
                            Column(Modifier.weight(1f)) {
                                Text(i.name, style = fig(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(Money.rupees(i.price ?: 0), style = fig(14, color = Tokens.Muted))
                            }
                            OutlineButton(tr("Add"), Modifier.width(92.dp), height = 44.dp) { if (!working) add(i.name, null) }
                        }
                    }
                }
            }
            val typed = q.trim()
            if (typed.length >= 2 && service != null && offered.none { it.name.equals(typed, ignoreCase = true) } && card.lines.none { it.serviceId == serviceId && it.item.equals(typed, ignoreCase = true) }) {
                NumberAnswer(tr("“{name}” is not on your rate card. Its price?", "name" to typed), "₹", null) { v -> add(typed, v.toInt()); q = "" }
            }
            PrimaryButton(tr("Done"), onClick = onDone)
        }
    }
}

/** Nobody knows which service: the owner picks one, or adds what was said to the rate card. */
@Composable
private fun ServicePicks(m: AskMessage, card: AskCard, vm: AskViewModel, change: Change) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        m.buttons.firstOrNull { it.id == "vo:add" }?.let { b -> AskPick("+ " + b.title, true) { vm.tap(m, b.id, b.title) } }
        card.services.forEach { s -> AskPick(s.name, false) { change("service", {}, one { put("serviceId", s.id) }) } }
    }
}

// ---------------- more options ----------------

@Composable
private fun MoreSheet(card: AskCard, change: Change, onDone: () -> Unit) {
    var pickup by rememberSaveable { mutableStateOf(card.pickup) }
    var delivery by rememberSaveable { mutableStateOf(card.delivery) }
    var address by rememberSaveable { mutableStateOf(card.address) }
    var express by rememberSaveable { mutableStateOf(card.express > 0) }
    var byPct by rememberSaveable { mutableStateOf(card.discountPct > 0) }
    var off by rememberSaveable { mutableStateOf((if (card.discountPct > 0) card.discountPct else card.discount).takeIf { it > 0 }?.toString().orEmpty()) }
    var note by rememberSaveable { mutableStateOf(card.note) }
    var noDate by rememberSaveable { mutableStateOf(card.deliveryDate.isBlank()) }
    AppBottomSheet(tr("More options"), onDismiss = onDone) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel(tr("Pickup"))
            Segmented(listOf(tr("At the shop") to (pickup != "HOME"), tr("Home pickup") to (pickup == "HOME"))) { pickup = if (it == 1) "HOME" else "SHOP" }
            SectionLabel(tr("Delivery"))
            Segmented(listOf(tr("From the shop") to (delivery != "HOME"), tr("Home delivery") to (delivery == "HOME"))) { delivery = if (it == 1) "HOME" else "SHOP" }
            if (pickup == "HOME" || delivery == "HOME") FieldBox(address, { address = it.take(300) }, Modifier.fillMaxWidth(), placeholder = tr("Customer's address"), capitalization = KeyboardCapitalization.Words)
            SectionLabel(tr("Express"))
            Segmented(listOf(tr("No") to !express, tr("Express") to express)) { express = it == 1 }
            SectionLabel(tr("Discount"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FieldBox(off, { v -> off = v.filter { it in '0'..'9' }.take(if (byPct) 2 else 6) }, Modifier.weight(1f), placeholder = "0", prefix = if (byPct) null else "₹", suffix = if (byPct) "%" else null, keyboardType = KeyboardType.Number)
                Segmented(listOf("₹" to !byPct, "%" to byPct), Modifier.width(128.dp)) { byPct = it == 1; if (byPct) off = off.take(2) }
            }
            if (card.deliveryDate.isNotBlank()) {
                SectionLabel(tr("Delivery date"))
                Segmented(listOf(AppDate.short(card.deliveryDate) to !noDate, tr("No date") to noDate)) { noDate = it == 1 }
            }
            SectionLabel(tr("Note"))
            FieldBox(note, { note = it.take(300) }, Modifier.fillMaxWidth(), placeholder = tr("Note on this order"), capitalization = KeyboardCapitalization.Sentences)
            PrimaryButton(tr("Done")) {
                if (pickup != card.pickup || delivery != card.delivery) change("home", {}, one { put("pickup", pickup); put("delivery", delivery) })
                if (address.trim() != card.address && address.isNotBlank()) change("address", {}, one { put("address", address.trim()) })
                if (express != (card.express > 0)) change("express", {}, one { put("express", express) })
                val n = off.toIntOrNull() ?: 0
                if (n != (if (card.discountPct > 0) card.discountPct else card.discount) || (n > 0 && byPct != (card.discountPct > 0))) {
                    change("discount", {}, one { if (n == 0) put("discount", JsonNull) else putJsonObject("discount") { put(if (byPct) "pct" else "amount", n) } })
                }
                if (noDate && card.deliveryDate.isNotBlank()) change("date", {}, one { put("deliveryDate", "") })
                if (note.trim() != card.note) change("note", {}, one { put("note", note.trim()) })
                onDone()
            }
        }
    }
}

// ---------------- fields ----------------

private fun decimal(v: String): String = v.replace(',', '.').filter { it in '0'..'9' || it == '.' }.let { s -> if (s.count { it == '.' } > 1) s.dropLast(1) else s }.take(6)

/** One number the card asks for, with its own "OK": the number pad has no Done on many phones. */
@Composable
internal fun NumberAnswer(question: String, prefix: String?, suffix: String?, decimal: Boolean = false, onAnswer: (Double) -> Unit) {
    var v by rememberSaveable(question) { mutableStateOf("") }
    val n = v.toDoubleOrNull()?.takeIf { it > 0 }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(question, style = fig(14, FontWeight.SemiBold, Tokens.OrangeText), modifier = Modifier.weight(1f))
        FieldBox(
            v, { s -> v = if (decimal) decimal(s) else s.filter { it in '0'..'9' }.take(6) }, Modifier.width(104.dp), prefix = prefix, suffix = suffix, placeholder = "0", height = 48.dp,
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, borderColor = Tokens.OrangeBorder, imeAction = ImeAction.Done, onImeAction = { n?.let(onAnswer) },
        )
        Ok(n != null) { n?.let(onAnswer) }
    }
}

@Composable
private fun AnswerField(placeholder: String, start: String, words: Boolean, onAnswer: (String) -> Unit) {
    var v by rememberSaveable(placeholder) { mutableStateOf(start) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldBox(
            v, { v = it.take(300) }, Modifier.weight(1f), placeholder = placeholder, capitalization = if (words) KeyboardCapitalization.Words else KeyboardCapitalization.Sentences,
            borderColor = Tokens.OrangeBorder, imeAction = ImeAction.Done, onImeAction = { if (v.isNotBlank()) onAnswer(v.trim()) },
        )
        Ok(v.isNotBlank()) { onAnswer(v.trim()) }
    }
}

@Composable
private fun Ok(on: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).width(56.dp).rounded(12.dp).background(if (on) Tokens.Blue else Tokens.BlueDisabled).tap(enabled = on, onClick = onClick), contentAlignment = Alignment.Center,
) { Text(tr("OK"), style = fig(15, FontWeight.Bold, Tokens.OnDark)) }

@Composable
internal fun AskPick(label: String, selected: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 44.dp).rounded(999.dp).background(if (selected) Tokens.BlueLight else Tokens.Card)
        .border(1.5.dp, if (selected) Tokens.Blue else Tokens.CardBorder, RoundedCornerShape(999.dp)).tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    contentAlignment = Alignment.Center,
) { Text(label, style = fig(14, FontWeight.Bold, if (selected) Tokens.BlueText else Tokens.Ink)) }

@Composable
private fun SmallPick(label: String, icon: ImageVector, onClick: () -> Unit) = Row(
    Modifier.heightIn(min = 44.dp).rounded(12.dp).background(Tokens.NeutralFill).tap(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) { Icon(icon, null, tint = Tokens.InkSecondary, modifier = Modifier.size(18.dp)); Text(label, style = fig(14, FontWeight.Bold)) }

@Composable
internal fun AskOption(title: String, detail: String, selected: Boolean, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).rounded(12.dp).background(if (selected) Tokens.BlueLight else Tokens.Card)
        .border(1.5.dp, if (selected) Tokens.Blue else Tokens.CardBorder, RoundedCornerShape(12.dp)).tap(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.Center,
) {
    Text(title, style = fig(15, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (detail.isNotBlank()) Text(detail, style = fig(13, color = Tokens.InkSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
}
