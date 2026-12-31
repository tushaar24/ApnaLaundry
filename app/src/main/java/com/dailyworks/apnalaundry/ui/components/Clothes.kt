package com.dailyworks.apnalaundry.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.ClothCount
import com.dailyworks.apnalaundry.domain.ItemSearch
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.domain.Service
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlin.math.max
import kotlin.math.roundToInt

/** Mutable holder for the clothes being counted / added on an order. */
class ClothesState(services: List<Service>) {
    // svcId -> (itemName -> qty)
    val qty = mutableStateMapOf<String, MutableMap<String, Int>>()
    // svcId -> weight text
    val weight = mutableStateMapOf<String, String>()
    // svcId -> optional count of clothes in a by-weight bag (stored as the line's qty)
    val pcs = mutableStateMapOf<String, String>()
    // svcId -> (itemName -> price override text)
    val price = mutableStateMapOf<String, MutableMap<String, String>>()
    // svcId -> (cloth name -> count) in a by-weight bag: what's in it, no price (optional)
    val bag = mutableStateMapOf<String, Map<String, Int>>()
    var selected by mutableStateOf(
        (services.firstOrNull { it.mode == PricingMode.PIECE } ?: services.firstOrNull())?.id ?: "",
    )

    fun qtyOf(svc: String, item: String): Int = qty[svc]?.get(item) ?: 0
    fun bump(svc: String, item: String, d: Int) {
        val m = qty.getOrPut(svc) { mutableMapOf() }.toMutableMap()
        m[item] = max(0, (m[item] ?: 0) + d)
        qty[svc] = m
    }

    /** The count typed in the box between − and + (tapping + 300 times is no way to bill a hotel). */
    fun setQty(svc: String, item: String, n: Int) = bump(svc, item, n - qtyOf(svc, item))

    fun bagCount(svc: String): Int = bag[svc]?.values?.sum() ?: 0
    fun bumpBag(svc: String, cloth: String, d: Int) {
        val m = (bag[svc] ?: emptyMap()).toMutableMap() // keeps the order clothes were added
        m[cloth] = max(0, (m[cloth] ?: 0) + d)
        bag[svc] = m
    }
    fun setBag(svc: String, cloth: String, n: Int) = bumpBag(svc, cloth, n - (bag[svc]?.get(cloth) ?: 0))

    fun setWeight(svc: String, v: String) { weight[svc] = v }
    fun setPcs(svc: String, v: String) { pcs[svc] = v }
    fun priceText(svc: String, item: String): String? = price[svc]?.get(item)
    fun setPrice(svc: String, item: String, v: String) {
        val m = price.getOrPut(svc) { mutableMapOf() }.toMutableMap(); m[item] = v; price[svc] = m
    }

    fun priceFor(svc: Service, item: String, base: Int): Int {
        val ov = price[svc.id]?.get(item)
        return if (!ov.isNullOrBlank()) ov.toIntOrNull() ?: 0 else base
    }

    fun lines(services: List<Service>): List<OrderLine> {
        val out = mutableListOf<OrderLine>()
        for (s in services) {
            if (s.mode == PricingMode.WEIGHT) {
                val kg = weight[s.id]?.toDoubleOrNull() ?: 0.0
                if (kg > 0) {
                    val rate = s.ratePerKg ?: 0
                    val min = s.minKg ?: 0.0
                    // qty on a weight line = clothes in the bag (0 = not counted): the
                    // listed clothes' total, else the number typed in
                    val list = bag[s.id].orEmpty().filter { it.value > 0 }.map { ClothCount(it.key, it.value) }
                    val clothes = if (list.isNotEmpty()) list.sumOf { it.qty } else pcs[s.id]?.toIntOrNull() ?: 0
                    out += OrderLine(s.id, s.name, "By weight", clothes, rate, rate, kg, (max(kg, min) * rate).roundToInt(), clothes = list)
                }
            } else {
                val q = qty[s.id] ?: emptyMap()
                for (it in s.items) {
                    val base = it.price ?: 0
                    val p = priceFor(s, it.name, base)
                    val c = q[it.name] ?: 0
                    if (c > 0 && p > 0) out += OrderLine(s.id, s.name, it.name, c, p, base, 0.0, c * p)
                }
            }
        }
        return out
    }

    fun total(services: List<Service>): Int = lines(services).sumOf { it.amt }
}

/**
 * One state for the screen's life: adding / removing a service (e.g. from the
 * rate list opened over New order) must not wipe the clothes already counted.
 * Only the selected tile moves on if its service is gone (or wasn't loaded yet).
 */
@Composable
fun rememberClothesState(services: List<Service>): ClothesState {
    val state = remember { ClothesState(services) }
    LaunchedEffect(services.map { it.id }) {
        if (services.none { it.id == state.selected }) {
            state.selected = (services.firstOrNull { it.mode == PricingMode.PIECE } ?: services.firstOrNull())?.id ?: ""
        }
    }
    return state
}

private fun serviceStat(state: ClothesState, s: Service): Triple<Int, Double, Int> {
    return if (s.mode == PricingMode.WEIGHT) {
        val kg = state.weight[s.id]?.toDoubleOrNull() ?: 0.0
        val amt = if (kg > 0) (max(kg, s.minKg ?: 0.0) * (s.ratePerKg ?: 0)).roundToInt() else 0
        Triple(0, kg, amt)
    } else {
        val q = state.qty[s.id] ?: emptyMap()
        var n = 0; var a = 0
        for (it in s.items) {
            val base = it.price ?: 0
            val p = state.priceFor(s, it.name, base)
            val c = q[it.name] ?: 0
            if (p > 0) { n += c; a += c * p }
        }
        Triple(n, 0.0, a)
    }
}

@Composable
fun ClothesEditor(
    services: List<Service>,
    state: ClothesState,
    editablePrice: Boolean,
    modifier: Modifier = Modifier,
    /** Per-piece services: add a cloth + price right here (saved to the rate list). */
    onAddItem: ((Service, String, Int) -> Unit)? = null,
    /** Services-from-scratch variant: a "+ Add service" tile after the services. */
    onAddService: (() -> Unit)? = null,
    /** Services-from-scratch variant: the add-cloth row starts folded as "+ Add cloth", with less text. */
    simpleAdd: Boolean = false,
) {
    // Staff (1.0.20) without "Change rates": no new services or clothes on the rate list.
    val rates = com.dailyworks.apnalaundry.ui.screens.staff.LocalStaffAccess.current.can(com.dailyworks.apnalaundry.domain.StaffPermission.EDIT_RATES)
    val addService = onAddService?.takeIf { rates }
    val addItem = onAddItem?.takeIf { rates }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // tiles (2 columns); null = the "+ Add service" tile
        val slots: List<Service?> = if (addService != null) services + null else services
        val rows = slots.chunked(2)
        rows.forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { s ->
                    if (s == null) {
                        AddServiceTile(Modifier.weight(1f).fillMaxHeight(), onClick = addService!!)
                        return@forEach
                    }
                    val (n, kg, amt) = serviceStat(state, s)
                    val has = amt > 0
                    val sel = state.selected == s.id
                    val sub = when {
                        has && s.mode == PricingMode.WEIGHT -> tr("{kg} kg", "kg" to trimK(kg))
                        has -> if (n == 1) tr("{n} item", "n" to n) else tr("{n} items", "n" to n)
                        s.mode == PricingMode.WEIGHT -> tr("By weight")
                        else -> tr("Tap to add")
                    }
                    ServiceTile(
                        name = s.name, sub = sub, selected = sel, hasAmount = has,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        amount = if (has) Money.rupees(amt) else null,
                    ) { state.selected = s.id }
                }
                if (pair.size == 1) Box(Modifier.weight(1f)) {}
            }
        }

        val cur = services.firstOrNull { it.id == state.selected } ?: return@Column
        if (cur.mode == PricingMode.PIECE) {
            val priced = cur.items.filter { (it.price ?: 0) > 0 }
            // A long list (dry cleaning: 40+ clothes) gets a search box (Vishal's report, 14 Dec 2026).
            // Clothes already on this order stay listed while searching, so a count is never hidden.
            var itemQuery by rememberSaveable(cur.id) { mutableStateOf("") }
            // The cloth whose count is being typed stays too: its box is empty for a moment (0) while it is rewritten.
            var typing by remember(cur.id) { mutableStateOf<String?>(null) }
            val shown = ItemSearch.filter(priced, itemQuery, { it.name }) { state.qtyOf(cur.id, it.name) > 0 || it.name == typing }
            Column {
                if (priced.size > ItemSearch.SHOW_FROM) {
                    FieldBox(
                        value = itemQuery, onValueChange = { itemQuery = it.take(40) },
                        placeholder = tr("Search clothes in {service}", "service" to cur.name),
                        height = 48.dp, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        leading = { Icon(Icons.Filled.Search, null, tint = Tokens.Muted, modifier = Modifier.size(20.dp)) },
                        trailing = if (itemQuery.isNotEmpty()) ({
                            Icon(
                                Icons.Filled.Close, tr("Clear search"), tint = Tokens.Muted,
                                modifier = Modifier.size(20.dp).tap { itemQuery = "" },
                            )
                        }) else null,
                    )
                    if (shown.isEmpty()) {
                        Text(
                            tr("No cloth named “{q}” in {service}", "q" to itemQuery.trim(), "service" to cur.name),
                            style = fig(14, color = Tokens.Muted), modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
                shown.forEach { item ->
                    // Keyed, so a count being typed stays with its cloth when the list gets shorter or longer.
                    key(cur.id, item.name) {
                        ItemRow(
                            name = item.name, base = item.price ?: 0, qty = state.qtyOf(cur.id, item.name),
                            editablePrice = editablePrice,
                            priceText = state.priceText(cur.id, item.name) ?: (item.price ?: 0).toString(),
                            onPrice = { state.setPrice(cur.id, item.name, it.filter { ch -> ch.isDigit() }.take(5)) },
                            onDec = { state.bump(cur.id, item.name, -1) },
                            onInc = { state.bump(cur.id, item.name, 1) },
                            onQty = { state.setQty(cur.id, item.name, it) },
                            onQtyFocus = { on -> if (on) typing = item.name else if (typing == item.name) typing = null },
                        )
                    }
                }
                if (addItem != null) AddItemRow(cur, simple = simpleAdd) { name, price -> addItem(cur, name, price) }
            }
        } else {
            val rate = cur.ratePerKg ?: 0
            val min = cur.minKg ?: 0.0
            val w = state.weight[cur.id] ?: ""
            val kg = w.toDoubleOrNull() ?: 0.0
            val amt = if (kg > 0) (max(kg, min) * rate).roundToInt() else 0
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FieldBox(
                        value = w, onValueChange = { state.setWeight(cur.id, it.filter { ch -> ch.isDigit() || ch == '.' }) },
                        modifier = Modifier.weight(1f), placeholder = "0", suffix = tr("kg"), height = 56.dp,
                        keyboardType = KeyboardType.Decimal, prefix = null,
                    )
                    Spacer8()
                    Text(Money.rupees(amt), style = bric(22, FontWeight.Bold), maxLines = 1, softWrap = false)
                }
                val listed = state.bagCount(cur.id)
                if (listed > 0) {
                    // Counted from the list below.
                    Text(if (listed == 1) tr("{n} cloth in this bag", "n" to listed) else tr("{n} clothes in this bag", "n" to listed), style = fig(15, FontWeight.SemiBold, Tokens.InkSecondary))
                } else {
                    val pc = state.pcs[cur.id] ?: ""
                    FieldBox(
                        value = pc, onValueChange = { state.setPcs(cur.id, it.filter { ch -> ch.isDigit() }.take(4)) },
                        placeholder = tr("Number of clothes (optional)"), suffix = if (pc.isNotEmpty()) tr("clothes") else null,
                        height = 48.dp, keyboardType = KeyboardType.Number,
                    )
                }
                Text(
                    if (min > 0) tr("{rate} per kg. Bags under {min} kg are charged for {min} kg.", "rate" to "₹$rate", "min" to trimK(min))
                    else tr("{rate} per kg.", "rate" to "₹$rate"),
                    style = fig(13, color = Tokens.Muted),
                )
                BagClothes(cur, state, clothNames(services))
            }
        }
    }
}

@Composable
private fun Spacer8() = Box(Modifier.width(12.dp))

/** Offered for a bag's list when the shop has no per-piece clothes of its own. */
private val DEFAULT_CLOTHS = listOf("Shirt", "T-shirt", "Pant", "Jeans", "Saree", "Kurta", "Bedsheet", "Towel")

/** Cloth names for a bag's list: the shop's own per-piece clothes (first 12), else common ones. */
private fun clothNames(services: List<Service>): List<String> =
    services.filter { it.mode == PricingMode.PIECE }.flatMap { s -> s.items.map { it.name } }
        .distinctBy { it.lowercase() }.take(12).ifEmpty { DEFAULT_CLOTHS }

/**
 * A by-weight bag's clothes, optional: tap a cloth to put 1 in, +/− to change,
 * or type another. Counts only — the bag is priced by kg — and the list prints
 * on the bill under the kg line. Closed until opened (or already used).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BagClothes(svc: Service, state: ClothesState, names: List<String>) {
    val inBag = state.bag[svc.id].orEmpty()
    var open by remember(svc.id) { mutableStateOf(inBag.isNotEmpty()) }
    if (!open) {
        Text(
            tr("+ Add list of clothes (optional)"), style = fig(15, FontWeight.Bold, Tokens.Blue),
            modifier = Modifier.tap { open = true }.padding(vertical = 12.dp),
        )
        return
    }
    var other by remember(svc.id) { mutableStateOf("") }
    val clean = other.trim().replace(Regex("\\s+"), " ")
    fun addOther() {
        if (clean.isEmpty()) return
        state.bumpBag(svc.id, inBag.keys.firstOrNull { it.equals(clean, ignoreCase = true) } ?: clean, 1)
        other = ""
    }
    Column(
        Modifier.fillMaxWidth().rounded(14.dp).background(Tokens.Card)
            .border(1.dp, Tokens.CardBorder, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Clothes in this bag"), style = fig(15, FontWeight.Bold), modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(tr("Count only, no price"), style = fig(12, color = Tokens.Muted), textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 120.dp))
        }
        inBag.forEach { (name, n) ->
            key(name) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = fig(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    Stepper(
                        qty = n, label = name,
                        onDec = { state.bumpBag(svc.id, name, -1) }, onInc = { state.bumpBag(svc.id, name, 1) },
                        onType = { state.setBag(svc.id, name, it) },
                    )
                }
            }
        }
        val left = names.filter { n -> inBag.keys.none { it.equals(n, ignoreCase = true) } }
        if (left.isNotEmpty()) {
            Text(if (inBag.isEmpty()) tr("Tap a cloth to add it") else tr("Add more"), style = fig(12, FontWeight.Bold, Tokens.Muted))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                left.forEach { n -> PillChip("+ $n", false) { state.bumpBag(svc.id, n, 1) } }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldBox(
                other, { other = it.take(30) }, Modifier.weight(1f), placeholder = tr("Other cloth, e.g. Curtain"), height = 48.dp,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done, onImeAction = { addOther() },
            )
            Box(
                Modifier.height(48.dp).rounded(10.dp).background(if (clean.isNotEmpty()) Tokens.Blue else Tokens.NeutralFill)
                    .tap(enabled = clean.isNotEmpty()) { addOther() }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(tr("Add"), style = fig(14, FontWeight.Bold, if (clean.isNotEmpty()) Tokens.OnDark else Tokens.Muted)) }
        }
    }
}

@Composable
fun ServiceTile(
    name: String, sub: String, selected: Boolean, hasAmount: Boolean, modifier: Modifier = Modifier,
    /** "₹1,234" — shown whole after [sub]; the count is what gets "…" when it's tight. */
    amount: String? = null,
    onClick: () -> Unit,
) {
    val bd = if (selected) Tokens.Ink else if (hasAmount) Tokens.Blue else Tokens.CardBorder
    val bg = if (selected) Tokens.Ink else if (hasAmount) Tokens.BlueLight else Tokens.Card
    val fg = if (selected) Tokens.OnDark else Tokens.Ink
    val subFg = if (selected) Tokens.OnDarkMuted else if (hasAmount) Tokens.BlueText else Tokens.Muted
    Column(
        modifier
            .heightIn(min = 64.dp)
            .rounded(14.dp)
            .background(bg)
            .border(2.dp, bd, RoundedCornerShape(14.dp))
            .tap(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(name, style = fig(15, FontWeight.Bold, fg), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row {
            Text(sub, style = fig(12, FontWeight.SemiBold, subFg), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (amount != null) Text(" · $amount", style = fig(12, FontWeight.SemiBold, subFg), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun ItemRow(
    name: String, base: Int, qty: Int, editablePrice: Boolean, priceText: String,
    onPrice: (String) -> Unit, onDec: () -> Unit, onInc: () -> Unit,
    onQty: (Int) -> Unit, onQtyFocus: (Boolean) -> Unit,
) {
    val changed = editablePrice && priceText.toIntOrNull() != base && priceText.isNotBlank()
    val line = Tokens.Divider
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = fig(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (editablePrice) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldBox(
                        value = priceText, onValueChange = onPrice, prefix = "₹", height = 40.dp,
                        modifier = Modifier.width(104.dp), keyboardType = KeyboardType.Number,
                        textStyle = fig(16, FontWeight.Bold), contentPadding = 10.dp,
                    )
                    if (changed) Text(tr("rate {amount}", "amount" to "₹$base"), style = fig(12, FontWeight.SemiBold, Tokens.OrangeText), maxLines = 1, softWrap = false)
                }
            } else {
                Text("₹$base", style = fig(14, FontWeight.SemiBold, Tokens.Muted))
            }
        }
        Stepper(qty = qty, label = name, onDec = onDec, onInc = onInc, onType = onQty, onTyping = onQtyFocus)
    }
}

private fun trimK(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

/** "Add a cloth" under a per-piece service: name + price, saved to the rate list. */
@Composable
private fun AddItemRow(svc: Service, simple: Boolean = false, onAdd: (String, Int) -> Unit) {
    var name by remember(svc.id) { mutableStateOf("") }
    var price by remember(svc.id) { mutableStateOf("") }
    // Simple mode: folded to one "+ Add cloth" line until tapped.
    var open by remember(svc.id) { mutableStateOf(!simple) }
    if (simple && !open) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp).rounded(12.dp).background(Tokens.BlueLight)
                .dashedBorder(Tokens.Blue, 1.5.dp, 12.dp).tap { open = true },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Add, null, tint = Tokens.Blue, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(tr("Add cloth"), style = fig(15, FontWeight.Bold, Tokens.Blue))
        }
        return
    }
    val clean = name.trim().replace(Regex("\\s+"), " ")
    val existing = svc.items.firstOrNull { it.name.equals(clean, ignoreCase = true) }
    val priced = existing != null && (existing.price ?: 0) > 0
    val p = price.toIntOrNull() ?: 0
    val ok = clean.isNotEmpty() && (priced || p > 0)
    fun add() {
        if (!ok) return
        onAdd(existing?.name ?: clean, if (priced) existing!!.price ?: 0 else p)
        name = ""; price = ""
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).rounded(14.dp).background(Tokens.BlueLight)
            .border(1.5.dp, Tokens.BlueBorder, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (simple) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("New cloth in {service}", "service" to svc.name), style = fig(13, FontWeight.Bold, Tokens.BlueText), modifier = Modifier.weight(1f))
                Text(tr("Cancel"), style = fig(13, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap { open = false; name = ""; price = "" })
            }
        } else Text(tr("Add a cloth to {service}", "service" to svc.name), style = fig(13, FontWeight.Bold, Tokens.BlueText))
        FieldBox(name, { name = it.take(30) }, Modifier.fillMaxWidth(), placeholder = if (simple) tr("Cloth name") else tr("Cloth name, e.g. Blazer"), height = 48.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldBox(
                if (priced) (existing!!.price ?: 0).toString() else price,
                { if (!priced) price = it.filter { c -> c.isDigit() }.take(5) },
                Modifier.weight(1f), prefix = "₹", placeholder = tr("Price"), height = 48.dp, keyboardType = KeyboardType.Number,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done, onImeAction = { add() },
            )
            Box(
                Modifier.height(48.dp).widthIn(min = 88.dp).rounded(10.dp).background(if (ok) Tokens.Blue else Tokens.NeutralFill).tap(enabled = ok) { add() }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(tr("Add"), style = fig(14, FontWeight.Bold, if (ok) Tokens.OnDark else Tokens.Muted)) }
        }
        if (!simple || priced) Text(
            if (priced) tr("Already in your services list — Add puts 1 in this order.") else tr("Saved to your services list and added to this order."),
            style = fig(12, color = Tokens.BlueText),
        )
    }
}

/** The last tile in the grid (services-from-scratch variant): another kind of work. */
@Composable
private fun AddServiceTile(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 64.dp).rounded(14.dp).background(Tokens.BlueLight)
            .dashedBorder(Tokens.Blue, 1.5.dp, 14.dp).tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Add, null, tint = Tokens.Blue, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr("Add service"), style = fig(15, FontWeight.Bold, Tokens.Blue), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(tr("Dry clean, press…"), style = fig(12, FontWeight.SemiBold, Tokens.BlueText), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
