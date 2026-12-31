package com.dailyworks.apnalaundry.ui.screens.assistant

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.SoundText
import com.dailyworks.apnalaundry.core.SpokenPhone
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.PhoneContact
import com.dailyworks.apnalaundry.domain.Customer
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.domain.Service
import com.dailyworks.apnalaundry.domain.ServiceItem
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.HONORIFICS
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.bool
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.date
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.dbl
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.int
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.lev
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.norm
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.singular
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools.Companion.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

/** One thing the owner said is in the order. [serviceId] "" = they didn't say the service: the app picks one. */
data class AskLine(
    val item: String,
    val qty: Int,
    val kg: Double = 0.0,
    val serviceId: String = "",
    /** The price they said, for one piece (or one kg). */
    val price: Int? = null,
)

/**
 * A new order as the owner said it, gaps and all. Nothing here is refused: what
 * is missing is worked out ([VoiceOrders.plan]) or filled in on the card.
 */
data class OrderAsk(
    /** The name as said ("" when only a number was). */
    val name: String,
    /** The saved customer it is for, when that's clear. */
    val custId: String?,
    /** Saved customers it may be: the owner taps one. */
    val choices: List<String>,
    /** The number heard: 10 digits, or fewer to complete. */
    val phone: String,
    val address: String,
    val pickup: Route,
    val delivery: Route,
    val lines: List<AskLine>,
    val deliveryDate: String?,
    val express: Boolean,
    val note: String,
    /** People of this name in the phone's contacts (a new customer without a number). */
    val contacts: List<PhoneContact> = emptyList(),
)

/** What the owner changed on the card. */
data class OrderFix(
    val custId: String? = null,
    /** "New customer" was tapped: not one of the saved ones. */
    val isNew: Boolean = false,
    val name: String? = null,
    val phone: String? = null,
    /** Found in the phone's contacts after the owner allowed them. */
    val contacts: List<PhoneContact>? = null,
    val address: String? = null,
    /** The service tapped on the card. */
    val serviceId: String? = null,
    /** Prices typed for new items, by [PlanLine.priceKey]. */
    val prices: Map<String, String> = emptyMap(),
)

/** Whose order it is. */
sealed interface Whose {
    /** [byNumber]: found by the number given for a new customer. */
    data class Saved(val c: Customer, val byNumber: Boolean = false) : Whose
    data class New(val name: String, val phone: String) : Whose
    data class Choose(val name: String, val from: List<Customer>) : Whose
}

/** A line of the order, priced. [asksPrice]: not on the rate card — it joins the card at the price given here. */
data class PlanLine(val line: OrderLine, val asksPrice: Boolean, val priceKey: String, val guessed: Boolean)

/** The order as it would save now. */
data class OrderPlan(
    val whose: Whose,
    val lines: List<PlanLine>,
    /** The services the order can be moved to with a tap (none = nothing to choose), and the one it is on (null = they differ). */
    val services: List<Service>,
    val serviceId: String?,
    val address: String,
    val needsAddress: Boolean,
    val deliveryDate: String,
    val ddAuto: Boolean,
    val exPct: Int,
    val exAmt: Int,
    val total: Int,
    /** The rate card's services with this order's new items on them. */
    val rateCard: List<Service>,
) {
    val needsPrice: Boolean get() = lines.any { it.line.price <= 0 }
    val ready: Boolean get() = !needsPrice && !needsAddress && when (whose) {
        is Whose.Saved -> true
        is Whose.New -> whose.name.isNotBlank() && whose.phone.length == 10
        is Whose.Choose -> false
    }
}

/**
 * "Make an order for Rakesh, 3 shirts" → an order card, always. The model only
 * picks out the words; everything the shop hasn't set up is settled here: the
 * service (the customer's usual, else the shop's), an item that isn't on the
 * rate card, a name that is new or that several customers have. On for the
 * owners the server lists (Prefs.voiceOrders). Pure, unit-tested.
 */
class VoiceOrders(private val st: LaundryState, private val today: String = AppDate.TODAY) {

    sealed interface Read {
        data class Card(val ask: OrderAsk) : Read
        /** Not an order yet; [say] asks for what's missing, in the app's language. */
        data class Question(val say: String) : Read
    }

    /**
     * create_order's arguments, read. [heard] = the numbers in the owner's own
     * message, which win over the model's (it drops and changes digits);
     * [taken] = the ones another order of the same message already has.
     */
    fun read(a: JsonObject, heard: SpokenPhone.Heard, taken: MutableSet<String> = mutableSetOf()): Read {
        val name = a.str("customer_name").ifBlank { a.str("new_customer_name") }.trim().take(60)
        val given = a.str("customer_phone").ifBlank { a.str("new_customer_phone") }
        val phone = phoneOf(given, heard, taken)
        if (phone.length == 10) taken += phone
        val byId = a.str("customer_id").takeIf { it.isNotBlank() }?.let { id -> st.customers.firstOrNull { it.id == id } }

        var custId: String? = null
        var choices = emptyList<Customer>()
        val byPhone = if (phone.length == 10) st.customers.firstOrNull { it.phone == phone } else null
        val last4 = given.filter { it.isDigit() }.takeIf { it.length in 4..6 }
        when {
            byPhone != null -> custId = byPhone.id
            phone.length == 10 -> Unit // a number nobody has: a new customer, even if the name is known
            byId != null -> custId = byId.id
            else -> {
                val m = people(name)
                val byLast4 = last4?.let { d -> m.all.ifEmpty { st.customers }.filter { it.phone.endsWith(d) }.singleOrNull() }
                custId = byLast4?.id ?: m.sure?.id
                if (byLast4 == null) choices = m.all
            }
        }
        if (custId == null && choices.isEmpty() && name.isBlank() && phone.isBlank()) {
            return Read.Question(tr("Whose order is it? Tell me the customer's name and mobile number."))
        }

        val lines = mutableListOf<AskLine>()
        for (el in (a["items"] as? JsonArray).orEmpty()) {
            val o = el as? JsonObject ?: continue
            val qty = (o.int("qty") ?: 1).takeIf { it in 1..9999 } ?: continue
            val item = o.str("item").trim().take(40)
            if (item.isBlank()) continue
            lines += AskLine(item, qty, serviceId = service(o.str("service_id"), PricingMode.PIECE)?.id.orEmpty(), price = priceIn(o))
        }
        for (el in (a["weights"] as? JsonArray).orEmpty()) {
            val o = el as? JsonObject ?: continue
            val kg = o.dbl("kg")?.takeIf { it > 0 && it <= 9999 } ?: continue
            lines += AskLine("", 0, kg, service(o.str("service_id"), PricingMode.WEIGHT)?.id.orEmpty(), priceIn(o))
        }
        // "4 shirt 60 total iron" sometimes comes as two rows, one with the price and one with the service: one row.
        for (l in lines.toList()) {
            if (l.kg > 0 || l.serviceId.isNotBlank() || l.price == null) continue
            val i = lines.indexOfFirst { it.serviceId.isNotBlank() && it.price == null && it.qty == l.qty && norm(it.item) == norm(l.item) }
            if (i >= 0) { lines[i] = lines[i].copy(price = l.price); lines.removeAt(lines.indexOf(l)) }
        }
        // "10 kilo dhulai" also comes as one piece called Wash & Fold: a service is not a garment.
        val real = lines.filter { l -> l.kg > 0 || st.services.none { norm(it.name) == norm(l.item) } }
        if (real.isNotEmpty()) { lines.clear(); lines += real }
        val tidy = tidy(a.str("note").trim().take(500))
        if (tidy.service != null && lines.filter { it.kg <= 0 }.map { it.serviceId }.distinct().size == 1) {
            lines.replaceAll { if (it.kg > 0) it else it.copy(serviceId = tidy.service.id) }
        }
        val pickup = if (a.str("pickup") == "home") Route.HOME else Route.SHOP
        if (lines.isEmpty() && pickup != Route.HOME) {
            val who = st.customers.firstOrNull { it.id == custId }?.name ?: name
            return Read.Question(
                if (who.isBlank()) tr("Which clothes, and how many? For example: 3 shirts, 2 pants.")
                else tr("Which clothes did {name} give, and how many? For example: 3 shirts, 2 pants.", "name" to who),
            )
        }
        return Read.Card(
            OrderAsk(
                name = name, custId = custId, choices = choices.map { it.id }, phone = phone,
                address = a.str("address").trim().take(300), pickup = pickup,
                delivery = if (a.str("delivery") == "home") Route.HOME else Route.SHOP,
                lines = lines, deliveryDate = (a.date("delivery_date") ?: tidy.day)?.takeIf { it >= today },
                express = a.bool("express") == true, note = tidy.note,
            ),
        )
    }

    /** For one piece / kg; "4 shirt 60 total" comes as total_price. */
    private fun priceIn(o: JsonObject): Int? {
        val one = o.int("price") ?: o.int("total_price")?.let { t -> (t / (o.int("qty")?.takeIf { it > 0 }?.toDouble() ?: o.dbl("kg") ?: 1.0)).roundToInt() }
        return one?.takeIf { it in 1..999_999 }
    }

    private fun phoneOf(given: String, heard: SpokenPhone.Heard, taken: Set<String>): String {
        val model = SpokenPhone.tenDigits(given)
        if (model != null && (heard.all.isEmpty() || model in heard.all)) return model
        val free = heard.all.filter { it !in taken }
        // One number in the message: that's it, whatever the model made of it. (It gave another
        // whole number: from earlier in the chat, unless it's this one with digits mixed up.)
        val only = free.singleOrNull()
        if (only != null && (model == null || lev(model, only) <= 3)) return only
        if (model != null) return model
        val digits = given.filter { it.isDigit() }
        return heard.partial.ifBlank { digits.takeIf { it.length in 7..9 }.orEmpty() }
    }

    // ---------------- who ----------------

    /** [sure] = the one it is; [all] = everyone it may be (sure one included), most recent first. */
    data class People(val sure: Customer?, val all: List<Customer>)

    private fun words(name: String): List<String> = name.trim().split(Regex("[\\s.]+"))
        .filter { it.isNotBlank() && it.lowercase() !in HONORIFICS }
        .map { w -> listOf("bhai", "ben", "ji").firstOrNull { w.length >= it.length + 3 && w.lowercase().endsWith(it) }?.let { w.dropLast(it.length) } ?: w }

    fun people(name: String): People {
        val q = words(name)
        if (q.isEmpty()) return People(null, emptyList())
        val qKeys = q.map { SoundText.key(it) }
        // 3 = the same full name, 2 = the first name (and more), 1 = only the surname, or only sounds close.
        fun score(c: Customer): Int {
            val n = words(c.name).ifEmpty { return 0 }
            val nKeys = n.map { SoundText.key(it) }
            return when {
                nKeys.joinToString("") == qKeys.joinToString("") -> 3
                nKeys.containsAll(qKeys) -> if (nKeys[0] in qKeys) 2 else 1
                q.all { a -> n.any { b -> SoundText.same(a, b) || (a.length >= 3 && b.startsWith(a, ignoreCase = true)) } } -> 1
                n.size < q.size && n.all { b -> q.any { a -> SoundText.same(a, b) } } -> 1
                else -> 0
            }
        }
        val hits = st.customers.map { it to score(it) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Customer, Int>> { it.second }.thenBy { it.first.agoRank })
        val exact = hits.filter { it.second == 3 }
        return when {
            exact.size == 1 -> People(exact[0].first, listOf(exact[0].first))
            exact.isNotEmpty() -> People(null, exact.map { it.first }.take(MAX_CHOICES))
            else -> People(hits.singleOrNull()?.takeIf { it.second == 2 }?.first, hits.map { it.first }.take(MAX_CHOICES))
        }
    }

    private fun whose(ask: OrderAsk, fix: OrderFix): Whose {
        fun saved(id: String?) = id?.let { i -> st.customers.firstOrNull { it.id == i } }
        saved(fix.custId)?.let { return Whose.Saved(it) }
        val phone = fix.phone ?: ask.phone
        if (!fix.isNew) {
            saved(ask.custId)?.let { return Whose.Saved(it, byNumber = it.phone == ask.phone && ask.name.isNotBlank() && people(ask.name).all.none { p -> p.id == it.id }) }
            val from = ask.choices.mapNotNull { saved(it) }
            if (from.isNotEmpty()) return Whose.Choose(ask.name, from)
        }
        if (phone.length == 10) st.customers.firstOrNull { it.phone == phone }?.let { return Whose.Saved(it, byNumber = true) }
        return Whose.New((fix.name ?: ask.name).trim(), phone)
    }

    // ---------------- what ----------------

    /** A service by id, name or how its name sounds; null = not said, or not one of the shop's. */
    private fun service(said: String, mode: PricingMode): Service? {
        if (said.isBlank()) return null
        val all = st.services.filter { it.mode == mode }
        // "iron" / "press" alone is not Wash & Iron.
        if (IRON.matches(said.trim())) return all.firstOrNull { it.id == said }
            ?: all.filter { IRONS.containsMatchIn(it.name) && !WASHES.containsMatchIn(it.name) }.singleOrNull()
        return all.firstOrNull { it.id == said } ?: all.firstOrNull { norm(it.name) == norm(said) }
            ?: all.filter { norm(said).length >= 3 && norm(it.name).contains(norm(said)) }.singleOrNull()
            ?: all.filter { SoundText.same(it.name, said) }.singleOrNull()
    }

    private class Tidy(val note: String, val service: Service?, val day: String?)

    /** The model often writes the service or the day in the note. */
    private fun tidy(note: String): Tidy {
        var day: String? = null
        var n = note
        while (true) {
            val m = WHEN.find(n) ?: break
            val w = m.groupValues[1].lowercase()
            day = day ?: DAYS[w]?.let { AppDate.add(today, it) } ?: w.takeIf { runCatching { AppDate.parse(it) }.isSuccess }
            n = n.removeRange(m.range)
        }
        n = n.trimStart(' ', ',', ';', '.').trimEnd(' ', ',', ';')
        val service = service(n, PricingMode.PIECE)
        return Tidy(if (service != null) "" else n, service, day)
    }

    fun item(s: Service, said: String): ServiceItem? {
        val items = s.items.filter { (it.price ?: 0) > 0 }
        val names = listOf(said) + ALIASES.firstOrNull { g -> g.any { plain(it) == plain(said) || SoundText.key(it) == SoundText.key(said) } }.orEmpty()
        for (n in names) items.firstOrNull { plain(it.name) == plain(n) }?.let { return it }
        for (n in names) items.filter { SoundText.same(singular(it.name.lowercase()), singular(n.lowercase())) }.singleOrNull()?.let { return it }
        // "Saree" → "Saree (cotton)": the first such one; the card shows its name and price.
        for (n in names) if (plain(n).length >= 3) items.firstOrNull { plain(it.name).startsWith(plain(n)) }?.let { return it }
        return items.filter { plain(said).length >= 5 && lev(plain(it.name), plain(said)) <= 1 }.singleOrNull()
    }

    private fun plain(s: String) = singular(norm(s))

    /**
     * The service of a line when the owner didn't say it: of those that have the
     * item, the customer's last one, else the one most of the shop's orders use.
     * Right in about 4 of 5 orders; the card lets the owner change it with a tap.
     */
    private fun guess(l: AskLine, cust: Customer?): Service? {
        val mode = if (l.kg > 0) PricingMode.WEIGHT else PricingMode.PIECE
        val all = st.services.filter { it.mode == mode }
        val from = (if (l.kg > 0) all else all.filter { item(it, l.item) != null }).ifEmpty { all }
        if (from.size <= 1) return from.firstOrNull()
        val ids = from.map { it.id }.toSet()
        fun used(o: Order) = o.lines.firstOrNull { it.serviceId in ids }?.serviceId
        val orders = st.orders.filter { it.status != OrderStatus.CANCELLED }
        val his = cust?.let { c -> orders.filter { it.custId == c.id }.sortedByDescending { it.id }.firstNotNullOfOrNull { used(it) } }
        val shops = orders.mapNotNull { used(it) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return from.firstOrNull { it.id == his } ?: from.firstOrNull { it.id == shops } ?: from.firstOrNull { it.id == "wi" } ?: from.first()
    }

    fun plan(ask: OrderAsk, fix: OrderFix = OrderFix()): OrderPlan {
        val whose = whose(ask, fix)
        val cust = (whose as? Whose.Saved)?.c
        val pieceServices = st.services.filter { it.mode == PricingMode.PIECE }
        val rateCard = st.services.associateBy { it.id }.toMutableMap()
        val lines = mutableListOf<PlanLine>()
        val used = mutableListOf<Service>()
        val first = ask.lines.map { l -> st.services.firstOrNull { it.id == l.serviceId } ?: guess(l, cust) ?: newService(l) }
        // The service can be changed on the card: of the lines it wasn't said for, or — the model may have
        // misheard it — of the whole order when it's all in one.
        val oneService = ask.lines.indices.filter { ask.lines[it].kg <= 0 }.map { first[it].id }.distinct().size == 1
        fun open(i: Int) = ask.lines[i].kg <= 0 && (oneService || ask.lines[i].serviceId.isBlank())
        ask.lines.forEachIndexed { i, l ->
            val piece = l.kg <= 0
            val svc = pieceServices.firstOrNull { open(i) && it.id == fix.serviceId } ?: first[i]
            val guessed = l.serviceId.isBlank()
            val key = "$i:${svc.id}"
            val typed = fix.prices[key]?.toIntOrNull()?.takeIf { it > 0 }
            used += svc
            if (piece) {
                val on = item(svc, l.item)
                // A price said for one service is not the price of another they tapped instead.
                val said = l.price.takeIf { l.serviceId.isBlank() || svc.id == first[i].id }
                val price = typed ?: said ?: on?.price ?: 0
                val itemName = on?.name ?: nice(l.item)
                if (on == null && price > 0) rateCard[svc.id] = withItem(rateCard[svc.id] ?: svc, ServiceItem(itemName, price))
                val same = lines.indexOfFirst { p -> p.line.kg == 0.0 && p.line.serviceId == svc.id && p.line.itemName == itemName && p.line.price == price && price > 0 }
                if (same >= 0) {
                    val q = lines[same].line.qty + l.qty
                    lines[same] = lines[same].copy(line = lines[same].line.copy(qty = q, amt = q * price))
                } else lines += PlanLine(OrderLine(svc.id, svc.name, itemName, l.qty, price, on?.price ?: price, 0.0, l.qty * price), on == null, key, guessed)
            } else {
                val rate = typed ?: l.price ?: svc.ratePerKg ?: 0
                val asks = (svc.ratePerKg ?: 0) <= 0
                if (asks && rate > 0) rateCard[svc.id] = (rateCard[svc.id] ?: svc).copy(ratePerKg = rate)
                lines += PlanLine(
                    OrderLine(svc.id, svc.name, "By weight", 0, rate, svc.ratePerKg?.takeIf { it > 0 } ?: rate, l.kg, LaundryMath.weightAmount(l.kg, rate, svc.minKg ?: 0.0)),
                    asks, key, guessed,
                )
            }
        }
        val address = (fix.address ?: ask.address).trim()
        val home = ask.pickup == Route.HOME || ask.delivery == Route.HOME
        // Ready by: the owner's date, else the longest ready time of the services used (as New order does).
        val auto = used.mapNotNull { it.readyInDays }.maxOrNull()?.let { AppDate.add(today, it) }.orEmpty()
        val exPct = if (ask.express) st.shop.expressPct else 0
        val priced = AssistantTools(st, today).priced(lines.map { it.line }, ask.express, exPct)
        val open = ask.lines.indices.filter { open(it) }.map { pieceServices.firstOrNull { s -> s.id == fix.serviceId } ?: first[it] }
        return OrderPlan(
            whose = whose, lines = lines,
            services = if (open.isNotEmpty() && pieceServices.size > 1) pieceServices else emptyList(),
            serviceId = open.map { it.id }.distinct().singleOrNull(),
            address = address, needsAddress = home && address.isBlank() && cust?.address.isNullOrBlank(),
            deliveryDate = ask.deliveryDate ?: auto, ddAuto = ask.deliveryDate == null && auto.isNotBlank(),
            exPct = exPct, exAmt = priced.exAmt, total = LaundryMath.amtOf(priced), rateCard = rateCard.values.toList(),
        )
    }

    /** The shop has no service of this kind (all by weight, or all per piece): one is made with the order. */
    private fun newService(l: AskLine) = Service(
        id = if (l.kg > 0) NEW_WEIGHT else NEW_PIECE, name = if (l.kg > 0) "Wash & Fold" else "Wash & Iron",
        mode = if (l.kg > 0) PricingMode.WEIGHT else PricingMode.PIECE, ratePerKg = null, minKg = null,
        readyInDays = null, lockedToPiece = false, items = emptyList(), sortOrder = st.services.size,
    )

    /** The item at its price: a "not offered" one of that name gets the price, else it's added. */
    private fun withItem(s: Service, it: ServiceItem): Service {
        val i = s.items.indexOfFirst { x -> plain(x.name) == plain(it.name) }
        return s.copy(items = if (i < 0) s.items + it else s.items.toMutableList().also { l -> l[i] = l[i].copy(price = it.price) })
    }

    private fun nice(s: String) = s.trim().split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    // ---------------- what to say ----------------

    /** What goes with the card, in the app's language: whose order, what to fill in, the button. */
    fun say(ask: OrderAsk, fix: OrderFix = OrderFix()): String {
        val p = plan(ask, fix)
        val out = mutableListOf<String>()
        val found = fix.contacts ?: ask.contacts
        when (val w = p.whose) {
            is Whose.Choose -> out += if (w.from.size == 1) tr("Is this order for {name}? Tap the name, or tap “{button}”.", "name" to w.from[0].name, "button" to tr("New customer"))
            else tr("You have more than one customer like {name}. Tap the right one.", "name" to w.name)
            is Whose.Saved -> if (w.byNumber) out += tr("This number is already saved for {name}, so the order is for them.", "name" to w.c.name)
            is Whose.New -> when {
                w.name.isBlank() -> out += tr("This number is new. Write the customer's name.")
                w.phone.length == 10 && found.singleOrNull()?.phone == w.phone ->
                    out += tr("{name} is not in your customers yet. I found this number in your phone contacts.", "name" to w.name)
                w.phone.length == 10 -> out += tr("{name} is not in your customers yet. They will be added with this number.", "name" to w.name)
                w.phone.isNotBlank() -> out += tr("There is no customer named {name}. I heard only {n} digits of the mobile number. Please complete it.", "name" to w.name, "n" to w.phone.length)
                found.size > 1 -> out += tr("There is no customer named {name}. I found this name in your phone contacts. Tap the right number.", "name" to w.name)
                else -> out += tr("There is no customer named {name}. Give their 10-digit mobile number to add them.", "name" to w.name)
            }
        }
        val blank = p.lines.filter { it.line.price <= 0 }
        if (blank.isNotEmpty()) out += tr("Write the price of {items}. It will be added to your rate card.", "items" to blank.joinToString(", ") { if (it.line.kg > 0) it.line.serviceName else it.line.itemName })
        if (p.needsAddress) out += tr("Write the customer's address.")
        out += tr("Check the order, then tap “{button}”.", "button" to tr("Save order"))
        return out.joinToString(" ")
    }

    companion object {
        private val IRON = Regex("(only |steam )?(iron|ironing|press|istri|istiri|istry|प्रेस|इस्त्री)( only| karna| karo)?[.!]?", RegexOption.IGNORE_CASE)
        private val IRONS = Regex("iron|press|istri", RegexOption.IGNORE_CASE)
        private val WASHES = Regex("wash|clean", RegexOption.IGNORE_CASE)
        private val WHEN = Regex(
            "(?:^|[\\s,;]+)(?:(?:delivery\\s+)?by\\s+)?(today|aaj|आज|tomorrow|kal|कल|parson|parso|परसों|\\d{4}-\\d{2}-\\d{2})" +
                "(?=$|[\\s,.;])(?:\\s+(?:tak|तक|ko|को|chahiye|चाहिए|delivery))*", RegexOption.IGNORE_CASE,
        )
        private val DAYS = mapOf("today" to 0, "aaj" to 0, "आज" to 0, "tomorrow" to 1, "kal" to 1, "कल" to 1, "parson" to 2, "parso" to 2, "परसों" to 2)
        private const val MAX_CHOICES = 6
        const val NEW_PIECE = "new_piece"
        const val NEW_WEIGHT = "new_weight"

        /** The same garment under the names owners use; the first is the usual one on rate cards. */
        private val ALIASES: List<List<String>> = listOf(
            "Pant|Pants|Trouser|Trousers|Paint|Patloon", "Shirt|Kameez|Kamij", "T-shirt|Tshirt|Tee shirt|Tisat", "Saree|Sari|Sadi|Saadi|Shari",
            "Curtain|Curtains|Parda|Parde|Pardah", "Dupatta|Chunni|Chunari|Odhani|Odhni", "Blanket|Kambal", "Bedsheet|Bed sheet|Chadar|Chaddar|Chadhar",
            "Pillow cover|Takiya cover", "Towel|Toliya|Tauliya", "Pyjama|Pajama|Payjama|Paijama", "Blouse|Choli",
            "Quilt|Razai|Rajai", "Lehenga|Lehnga|Ghagra", "Salwar suit|Salwar kameez|Ladies suit", "Jeans|Jean|Jins", "Jacket|Jaket", "Sweater|Swetar",
        ).map { it.split("|") }

        /** The phone's contacts that go by this name (all the words said are in the contact's name). */
        fun contactsNamed(name: String, all: List<PhoneContact>): List<PhoneContact> {
            val q = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in HONORIFICS }.map { SoundText.key(it) }.filter { it.length >= 2 }
            if (q.isEmpty()) return emptyList()
            val hits = all.map { c -> c to c.name.split(Regex("[\\s.]+")).map { SoundText.key(it) } }.filter { it.second.containsAll(q) }
            val exact = hits.filter { it.second.size == q.size }
            return exact.ifEmpty { hits }.map { it.first }.take(5)
        }

        /** Is the message only a number for the card waiting for one ("number 98765 43210 hai")? */
        fun onlyNumber(heard: SpokenPhone.Heard, name: String): Boolean {
            if (heard.number == null) return false
            val own = name.split(Regex("\\s+")).map { SoundText.key(it) }
            return heard.rest.all { w -> SoundText.key(w).let { it in FILLERS || it in own } }
        }

        private val FILLERS = listOf(
            "number", "nambar", "numbar", "no", "mobile", "mobail", "phone", "fon", "contact", "is", "its", "the", "his", "her", "my", "hai", "he", "ka", "ki", "ke", "iska", "uska", "unka",
            "aahe", "ahe", "tyacha", "cha", "chhe", "che", "no", "nu", "s", "it", "sir", "bhai", "yes", "haan", "ok", "customer",
        ).map { SoundText.key(it) }.toSet()
    }
}
