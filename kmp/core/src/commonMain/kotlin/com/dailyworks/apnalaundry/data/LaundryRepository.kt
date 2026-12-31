package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.SyncClock
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.local.CustomerEntity
import com.dailyworks.apnalaundry.data.local.DayCloseEntity
import com.dailyworks.apnalaundry.data.local.ExpenseEntity
import com.dailyworks.apnalaundry.data.local.LedgerEntity
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.local.OrderEntity
import com.dailyworks.apnalaundry.data.local.ServiceEntity
import com.dailyworks.apnalaundry.data.local.ShopEntity
import com.dailyworks.apnalaundry.data.local.StoreData
import com.dailyworks.apnalaundry.domain.BillDate
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.Customer
import com.dailyworks.apnalaundry.domain.Expense
import com.dailyworks.apnalaundry.domain.Gst
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.LedgerEntry
import com.dailyworks.apnalaundry.domain.LedgerKind
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.PayMethod
import com.dailyworks.apnalaundry.domain.PayTag
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.domain.SeedData
import com.dailyworks.apnalaundry.domain.Service
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.sync.IdPool
import kotlinx.coroutines.flow.StateFlow

/** A command's outcome: the toast, the data before it (for Undo), and a WhatsApp status link. */
data class CmdResult(val toast: String, val undo: StoreData? = null, val wa: String? = null)

/**
 * Every change the screens make to the shop's data (port of the Android app's
 * LaundryRepository, main shop). Each command is one [LocalStore.edit]: it reads the current
 * rows, works out the change with the same rules and money maths (domain/LaundryMath) as the
 * Android app, and writes the changed rows stamped dirty, so the next sync sends them up.
 */
class LaundryRepository private constructor(
    private val active: () -> LocalStore,
    private val activeState: StateFlow<LaundryState>,
    // Multi-shop (data/shops): every shop's store; null = one shop only (tests).
    private val dir: ShopDirectory?,
) {
    constructor(store: LocalStore) : this({ store }, store.state, null)
    constructor(dir: ShopDirectory) : this({ dir.current }, dir.state, dir)

    /** The shop on screen's store. */
    private val store: LocalStore get() = active()

    /** Staff (1.0.20): reserved order / customer numbers in a shop several phones work in. */
    var idPool: IdPool? = null
    private fun reserved(kind: String): Int? = idPool?.take(dir?.activeId?.value ?: MAIN_SHOP, kind)

    val state: StateFlow<LaundryState> get() = activeState

    /** Ledger ts values are minted here; pulled rows may carry higher ones. */
    private var tsCounter = 100_000L

    // ---------------- transaction helper ----------------

    /** The rows of one [LocalStore.edit], changed in place and written back together. */
    private inner class Tx(val before: StoreData) {
        val st: LaundryState = before.toState()
        var shop: ShopEntity? = before.shop
        val services = before.services.toMutableMap()
        val customers = before.customers.toMutableMap()
        val orders = before.orders.toMutableMap()
        val ledger = before.ledger.toMutableMap()
        val dayCloses = before.dayCloses.toMutableMap()
        val expenses = before.expenses.toMutableMap()
        var changed = false

        fun build(): StoreData = if (!changed) before else StoreData(shop, services, customers, orders, ledger, dayCloses, expenses)

        fun order(id: Int): Order = st.orders.first { it.id == id }
        fun customerName(id: String): String = firstName(st.customers.firstOrNull { it.id == id }?.name ?: "—")

        /** Writes an existing order — never over a deleted one (it stays gone everywhere). */
        fun putOrder(o: Order) {
            if (orders[o.id]?.deleted == true) return
            orders[o.id] = o.toEntity(); changed = true
        }

        fun putLedger(e: LedgerEntry) { ledger[e.id] = e.toEntity(); changed = true }
        fun putLedgerRow(e: LedgerEntity) { ledger[e.id] = e; changed = true }
        fun putCustomer(e: CustomerEntity) { customers[e.id] = e; changed = true }
        fun putService(e: ServiceEntity) { services[e.id] = e; changed = true }
        fun putShop(e: ShopEntity) { shop = e; changed = true }
        fun putExpense(e: ExpenseEntity) { expenses[e.id] = e; changed = true }
        fun putDayClose(e: DayCloseEntity) { dayCloses[e.date] = e; changed = true }

        fun mkEntry(
            cust: String, kind: LedgerKind, amt: Int, method: PayMethod = PayMethod.NONE, tag: PayTag = PayTag.NONE,
            cover: Int = 0, toOld: Int = 0, toAdv: Int = 0, ref: Int? = null, note: String = "",
            date: String = AppDate.TODAY, time: String = AppDate.nowText(),
        ): LedgerEntry {
            val maxTs = ledger.values.maxOfOrNull { it.ts } ?: 0L
            tsCounter = maxOf(tsCounter, maxTs) + 1
            val ts = tsCounter
            return LedgerEntry("e$ts", cust, date, time, ts, kind, amt, method, tag, cover, toOld, toAdv, ref, note)
        }

        fun statusWa(o: Order): String? =
            st.customers.firstOrNull { it.id == o.custId }?.let { StatusMessage.link(st.shop.name, it, o) }
    }

    private suspend fun <T> tx(block: Tx.() -> T): T = store.edit { d ->
        val t = Tx(d)
        val r = t.block()
        t.build() to r
    }

    private fun firstName(name: String): String = if (name.startsWith("+")) name else name.substringBefore(" ")
    private fun money(n: Int) = Money.rupees(n)

    // ---------------- lifecycle ----------------

    fun hasShop(): Boolean = store.current.shop != null

    /**
     * First login of a NEW account: shop defaults + the default rate card only. Existing
     * accounts are restored from the server by the first sync instead.
     */
    suspend fun ensureSeeded(shopPhone: String?) = tx {
        if (shop != null) return@tx
        putShop(
            ShopEntity(
                1, SeedData.DEFAULT_SHOP_NAME, shopPhone ?: "", SeedData.shop.expressPct, 1001, 1,
                billPhone = shopPhone ?: "", onboardingStep = "intro",
            )
        )
        SeedData.services.forEach { putService(it.toEntity()) }
    }

    /** Setup (shop name + rates) is behind this account. Same rule as the Android app. */
    fun isOnboarded(): Boolean {
        val d = store.current
        val shop = d.shop ?: return false
        if (shop.onboardingStep.isNotEmpty()) return shop.onboardingStep == "done"
        return !SeedData.isDefaultShopName(shop.name) || d.customers.isNotEmpty() || d.orders.isNotEmpty()
    }

    suspend fun clearAll() = store.clear()

    // ---------------- undo ----------------

    /**
     * Undo: the rows the command changed go back, re-stamped dirty so the rollback syncs;
     * rows it created become tombstones (otherwise the server copy would bring them back).
     * Untouched rows keep their own updatedAt.
     */
    suspend fun restore(s: StoreData) = tx {
        val now = SyncClock.now()
        fun <K, V> rollback(cur: MutableMap<K, V>, snap: Map<K, V>, same: (V, V) -> Boolean, live: (V) -> Boolean, stamp: (V) -> V, kill: (V) -> V) {
            for ((k, v) in cur.toMap()) if (k !in snap && live(v)) { cur[k] = kill(v); changed = true }
            for ((k, v) in snap) { val c = cur[k]; if (c == null || !same(c, v)) { cur[k] = stamp(v); changed = true } }
        }
        rollback(orders, s.orders, { a, b -> a.copy(dirty = false, updatedAt = 0) == b.copy(dirty = false, updatedAt = 0) }, { !it.deleted },
            { it.copy(dirty = true, updatedAt = now) }, { it.copy(deleted = true, dirty = true, updatedAt = now) })
        rollback(ledger, s.ledger, { a, b -> a.copy(dirty = false, updatedAt = 0) == b.copy(dirty = false, updatedAt = 0) }, { !it.deleted },
            { it.copy(dirty = true, updatedAt = now) }, { it.copy(deleted = true, dirty = true, updatedAt = now) })
        rollback(customers, s.customers, { a, b -> a.copy(dirty = false, updatedAt = 0) == b.copy(dirty = false, updatedAt = 0) }, { !it.deleted },
            { it.copy(dirty = true, updatedAt = now) }, { it.copy(deleted = true, dirty = true, updatedAt = now) })
        rollback(services, s.services, { a, b -> a.copy(dirty = false, updatedAt = 0) == b.copy(dirty = false, updatedAt = 0) }, { !it.deleted },
            { it.copy(dirty = true, updatedAt = now) }, { it.copy(deleted = true, dirty = true, updatedAt = now) })
        rollback(expenses, s.expenses, { a, b -> a.copy(dirty = false, updatedAt = 0) == b.copy(dirty = false, updatedAt = 0) }, { !it.deleted },
            { it.copy(dirty = true, updatedAt = now) }, { it.copy(deleted = true, dirty = true, updatedAt = now) })
        val snapShop = s.shop
        if (snapShop != null && snapShop.copy(dirty = false, updatedAt = 0) != shop?.copy(dirty = false, updatedAt = 0)) {
            putShop(snapShop.copy(dirty = true, updatedAt = now))
        }
    }

    // ---------------- order status ----------------

    suspend fun markPickedUp(orderId: Int): CmdResult = tx {
        val o = order(orderId)
        val after = o.copy(status = OrderStatus.RECEIVED)
        putOrder(after)
        CmdResult(tr("Picked up · {name}", "name" to customerName(o.custId)), before, statusWa(after))
    }

    /** Ready: the owner also says when it'll be delivered. */
    suspend fun markReady(orderId: Int, deliveryDate: String): CmdResult = tx {
        val o = order(orderId)
        val ready = o.copy(status = OrderStatus.READY)
        val after = if (deliveryDate.isNotBlank()) ready.copy(deliveryDate = deliveryDate, ddAuto = false) else ready
        putOrder(after)
        CmdResult(tr("Marked ready · {name}", "name" to customerName(o.custId)), before, statusWa(after))
    }

    /** Count clothes on a picked-up order: attach lines and advance to [next] (received or ready). */
    suspend fun saveCount(orderId: Int, next: OrderStatus, lines: List<OrderLine>, deliveryDate: String = ""): CmdResult = tx {
        val o = order(orderId)
        val nm = customerName(o.custId)
        val total = lines.sumOf { it.amt }
        val priced = LaundryMath.withPctExtras(o.copy(lines = lines), st.shop.expressPct)
        var counted = o.copy(status = next, lines = lines, exAmt = priced.exAmt, discount = priced.discount, billSent = false)
        if (next == OrderStatus.READY && deliveryDate.isNotBlank()) counted = counted.copy(deliveryDate = deliveryDate, ddAuto = false)
        putOrder(counted)
        val msg = if (next == OrderStatus.READY) tr("Marked ready · {name} · bill of {amount} made — send it from the order", "name" to nm, "amount" to money(total))
        else tr("Picked up · bill of {amount} made — send it from the order", "amount" to money(total))
        CmdResult(msg, before, statusWa(counted))
    }

    suspend fun deliver(orderId: Int, amountReceived: Int, method: PayMethod): CmdResult =
        deliverSplit(orderId, if (amountReceived > 0) listOf(method to amountReceived) else emptyList())

    /**
     * Delivers with the money received in one or more parts (part cash, part UPI). Each part
     * is its own GOT entry; the allocation (this bill → old baaki → advance) is worked out on
     * the total and filled in part by part. Same as the Android app.
     */
    suspend fun deliverSplit(orderId: Int, payments: List<Pair<PayMethod, Int>>): CmdResult = tx {
        val parts = payments.filter { it.second > 0 }
        val amountReceived = parts.sumOf { it.second }
        val o = order(orderId)
        if (o.status == OrderStatus.DELIVERED) return@tx CmdResult(tr("Order #{no} is already delivered", "no" to o.no()))
        val total = LaundryMath.amtOf(o)
        val oldBal = LaundryMath.balance(o.custId, st.ledger, st.orders, o.id)
        val alloc = LaundryMath.deliverAllocation(total, o.pre, oldBal, amountReceived)
        putLedger(mkEntry(o.custId, LedgerKind.BILL, total, ref = o.id))
        var coverLeft = alloc.cover
        var oldLeft = alloc.toOld
        for ((m, amt) in parts) {
            val cover = minOf(amt, coverLeft); coverLeft -= cover
            val toOld = minOf(amt - cover, oldLeft); oldLeft -= toOld
            putLedger(mkEntry(o.custId, LedgerKind.GOT, amt, m, PayTag.DELIVER, cover = cover, toOld = toOld, toAdv = amt - cover - toOld, ref = o.id))
        }
        val now = AppDate.nowText()
        val delivered = o.copy(
            status = OrderStatus.DELIVERED, cancelReason = "", doneAt = now, doneDate = AppDate.TODAY,
            deliveryDate = AppDate.TODAY, deliveryTime = now, ddAuto = false, paid = alloc.paidToward,
        )
        putOrder(delivered)
        val paidPart = parts.joinToString(" + ") { (m, amt) ->
            if (m == PayMethod.UPI) tr("{amount} UPI", "amount" to money(amt)) else tr("{amount} cash", "amount" to money(amt))
        }
        val balPart = when {
            alloc.newBalance > 0 -> tr("{amount} baaki", "amount" to money(alloc.newBalance))
            alloc.newBalance < 0 -> tr("{amount} advance", "amount" to money(alloc.newBalance))
            else -> tr("all clear")
        }
        val msg = if (parts.isEmpty()) tr("Delivered · {balance}", "balance" to balPart)
        else tr("Delivered · {paid} · {balance}", "paid" to paidPart, "balance" to balPart)
        CmdResult(msg, before, statusWa(delivered))
    }

    /** "Paying now?": everything still due on an open order, paid in advance. */
    suspend fun prepay(orderId: Int, method: PayMethod, from: String? = null): CmdResult = tx {
        val o = order(orderId)
        val due = LaundryMath.amtOf(o) - o.pre
        if (!LaundryMath.isOpen(o) || due <= 0) return@tx CmdResult(tr("Nothing left to collect on order #{no}", "no" to o.no()))
        putLedger(mkEntry(o.custId, LedgerKind.GOT, due, method, PayTag.PRE, cover = due, ref = o.id))
        putOrder(o.copy(pre = o.pre + due))
        CmdResult(
            if (method == PayMethod.UPI) tr("Got {amount} UPI · order fully paid", "amount" to money(due))
            else tr("Got {amount} cash · order fully paid", "amount" to money(due)),
            before,
        )
    }

    suspend fun cancelOrder(orderId: Int, reason: String): CmdResult = tx {
        val o = order(orderId)
        val base = if (o.status == OrderStatus.DELIVERED) reverseDelivery(o) else o
        val after = base.copy(status = OrderStatus.CANCELLED, cancelReason = reason)
        putOrder(after)
        val nm = customerName(o.custId)
        CmdResult(
            if (o.status == OrderStatus.CREATED) tr("Pickup cancelled · {name}", "name" to nm) else tr("Order cancelled · {name}", "name" to nm),
            before, statusWa(after),
        )
    }

    /** Moves an order to any state but delivered (that bills and collects: [deliverSplit]). */
    suspend fun setStatus(orderId: Int, target: OrderStatus): CmdResult = tx {
        val o = order(orderId)
        if (o.status == target) return@tx CmdResult(tr("Order #{no} is already there", "no" to o.no()))
        if (target == OrderStatus.DELIVERED) return@tx CmdResult(tr("Use Mark delivered for order #{no}", "no" to o.no()))
        val unDelivered = o.status == OrderStatus.DELIVERED
        val base = if (unDelivered) reverseDelivery(o) else o
        val after = base.copy(status = target, cancelReason = "")
        putOrder(after)
        val word = statusWord(target)
        val nm = customerName(o.custId)
        val msg = if (unDelivered) tr("Moved to {status} · {name} · bill taken off the khata", "status" to word, "name" to nm)
        else tr("Moved to {status} · {name}", "status" to word, "name" to nm)
        CmdResult(msg, before, statusWa(after))
    }

    /** Un-deliver: BILL / ADJ entries become tombstones; payments stay and count as paid in advance. */
    private fun Tx.reverseDelivery(o: Order): Order {
        val now = SyncClock.now()
        val rows = ledger.values.filter { it.ref == o.id && !it.deleted }
        rows.filter { it.kind == "BILL" || it.kind == "ADJ" }.forEach { putLedgerRow(it.copy(deleted = true, dirty = true, updatedAt = now)) }
        val pre = rows.filter { it.kind == "GOT" }.sumOf { it.cover }
        return o.copy(pre = pre, paid = 0, doneAt = "", doneDate = "")
    }

    /** Deletes an order and every khata entry made for it (tombstones). Undo brings it all back. */
    suspend fun deleteOrder(orderId: Int): CmdResult = tx {
        val o = order(orderId)
        val now = SyncClock.now()
        orders[orderId]?.let { orders[orderId] = it.copy(deleted = true, dirty = true, updatedAt = now); changed = true }
        ledger.values.filter { it.ref == orderId && !it.deleted }.forEach { putLedgerRow(it.copy(deleted = true, dirty = true, updatedAt = now)) }
        val latest = st.orders.filter { it.custId == o.custId && it.id != orderId }.maxByOrNull { it.createdOn }
        customers[o.custId]?.let { c ->
            val (label, rank) = when {
                latest == null -> "—" to 9
                latest.createdOn == AppDate.TODAY -> "Today" to 0
                else -> latest.createdOn to AppDate.daysBetween(latest.createdOn, AppDate.TODAY).coerceIn(1, 8)
            }
            if (c.lastLabel != label || c.agoRank != rank) putCustomer(c.copy(lastLabel = label, agoRank = rank, dirty = true, updatedAt = now))
        }
        CmdResult(tr("Bill #{no} deleted · {name}", "no" to o.no(), "name" to customerName(o.custId)), before)
    }

    /** kind = "pickup" or "drop". */
    suspend fun reschedule(orderId: Int, kind: String, dateIso: String, time24: String, notify: Boolean = false): CmdResult = tx {
        val o = order(orderId)
        val time12 = AppDate.to12h(time24)
        val date = AppDate.short(dateIso)
        val (updated, msg) = if (kind == "pickup") {
            var u = o.copy(pickupDate = dateIso, pickupTime = time12)
            if (o.deliveryDate.isNotBlank() && o.ddAuto) u = u.copy(deliveryDate = AppDate.add(o.deliveryDate, AppDate.daysBetween(o.pickupDate, dateIso)))
            u to if (time12.isNotBlank()) tr("Pickup moved to {date} · {time}", "date" to date, "time" to time12) else tr("Pickup moved to {date}", "date" to date)
        } else {
            o.copy(deliveryDate = dateIso, deliveryTime = time12, ddAuto = false) to
                if (time12.isNotBlank()) tr("Delivery moved to {date} · {time}", "date" to date, "time" to time12) else tr("Delivery moved to {date}", "date" to date)
        }
        putOrder(updated)
        CmdResult(msg, before)
    }

    /** The bill went out on WhatsApp (marks it sent). */
    suspend fun markBillSent(orderId: Int) = tx {
        val o = order(orderId)
        if (!o.billSent) putOrder(o.copy(billSent = true))
    }

    // ---------------- khata ----------------

    suspend fun receivePayment(custId: String, amount: Int, method: PayMethod): CmdResult = tx {
        val oldBal = LaundryMath.balance(custId, st.ledger, st.orders)
        val (toOld, toAdv) = LaundryMath.receiveAllocation(oldBal, amount)
        putLedger(mkEntry(custId, LedgerKind.GOT, amount, method, PayTag.RECEIVE, toOld = toOld, toAdv = toAdv))
        val after = oldBal - amount
        val tail = when {
            after > 0 -> tr("{amount} still baaki", "amount" to money(after))
            after < 0 -> tr("{amount} advance", "amount" to money(after))
            else -> tr("all clear")
        }
        CmdResult(
            if (method == PayMethod.UPI) tr("Got {amount} UPI · {balance}", "amount" to money(amount), "balance" to tail)
            else tr("Got {amount} cash · {balance}", "amount" to money(amount), "balance" to tail),
            before,
        )
    }

    suspend fun addOldBaaki(custId: String, amount: Int): CmdResult = tx {
        putLedger(mkEntry(custId, LedgerKind.OLD, amount))
        CmdResult(tr("Added {amount} old baaki", "amount" to money(amount)), before)
    }

    /** Removes a khata payment or old baaki put in by mistake (entries made by an order go with the order). */
    suspend fun deleteKhataEntry(entryId: String): CmdResult = tx {
        val e = ledger[entryId]?.takeIf { !it.deleted } ?: return@tx CmdResult(tr("Already removed"))
        val removable = e.ref == null && (e.kind == LedgerKind.OLD.name || (e.kind == LedgerKind.GOT.name && e.tag == PayTag.RECEIVE.name))
        if (!removable) return@tx CmdResult(tr("This entry belongs to an order — edit or delete the order instead"))
        putLedgerRow(e.copy(deleted = true, dirty = true, updatedAt = SyncClock.now()))
        CmdResult(tr("Removed {amount} from the khata", "amount" to money(e.amt)), before)
    }

    // ---------------- customers ----------------

    /** New customer (or [editId]'s name / phone / address changed in place). Returns its id. */
    suspend fun saveCustomer(editId: String?, name: String, phone: String, address: String, oldBaaki: Int, fromList: Boolean = false, editFrom: String = "other"): Pair<String, CmdResult?> = tx {
        if (editId != null) {
            val c = st.customers.first { it.id == editId }
            if (c.name != name || c.phone != phone || c.address != address) putCustomer(c.copy(name = name, phone = phone, address = address).toEntity())
            return@tx editId to null
        }
        val s = shop ?: error("No shop")
        var n = reserved("customer")?.takeIf { !customers.containsKey("c$it") } ?: s.nextCust
        while (customers.containsKey("c$n")) n++
        val id = "c$n"
        putCustomer(Customer(id, name, phone, address, 0, "—", 9).toEntity())
        putShop(s.copy(nextCust = maxOf(s.nextCust, n + 1), dirty = true, updatedAt = SyncClock.now()))
        if (oldBaaki > 0) putLedger(mkEntry(id, LedgerKind.OLD, oldBaaki))
        id to CmdResult(
            if (oldBaaki > 0) tr("{name} added with {amount} baaki", "name" to name, "amount" to money(oldBaaki)) else tr("{name} added", "name" to name),
            before,
        )
    }

    // ---------------- rate card / shop ----------------

    suspend fun upsertService(service: Service) = tx { putService(service.toEntity()) }

    suspend fun deleteService(id: String, allowEmpty: Boolean = false): CmdResult = tx {
        val live = services.values.filter { !it.deleted }
        if (live.size <= 1 && !allowEmpty) return@tx CmdResult(tr("Keep at least one service"))
        val sv = live.first { it.id == id }
        putService(sv.copy(deleted = true, dirty = true, updatedAt = SyncClock.now()))
        CmdResult(tr("{service} deleted · old orders keep it", "service" to sv.name), before)
    }

    /** A new service id (unique across devices). */
    fun newServiceId(): String = "s" + Platform.nowMs().toString(36) + (100..999).random().toString(36)

    private suspend fun editShop(change: (ShopEntity) -> ShopEntity?) = tx {
        val s = shop ?: return@tx
        change(s)?.let { putShop(it) }
    }

    suspend fun updateShop(name: String, expressPct: Int) =
        editShop { it.copy(name = name, expressPct = expressPct, dirty = true, updatedAt = SyncClock.now()) }

    /** Saves the shop name and/or bill details (setup, Settings). */
    suspend fun updateShopDetails(name: String? = null, details: BillDetails.Fields? = null) = editShop { e ->
        var n = e.copy(dirty = true, updatedAt = SyncClock.now())
        if (name != null) n = n.copy(name = name)
        if (details != null) n = n.copy(
            billPhone = details.billPhone, address = details.address, gstin = details.gstin, email = details.email,
            upiId = details.upiId, logoId = details.logoId, termsJson = encodeTerms(details.terms),
            termsCustom = details.termsCustom, billTemplate = details.billTemplate, custAddressOnBill = details.custAddressOnBill,
        )
        n
    }

    /** The last-used GST setting (pre-fills the next new order). */
    suspend fun setGstDefaults(on: Boolean, pct: Double, mode: String) = editShop { e ->
        if (e.gstOn == on && e.gstPct == pct && e.gstMode == mode) null
        else e.copy(gstOn = on, gstPct = pct, gstMode = mode, dirty = true, updatedAt = SyncClock.now())
    }

    /** Records setup progress so a killed app (or another device) resumes there. */
    suspend fun setOnboardingStep(step: String) = editShop { e ->
        if (e.onboardingStep == step) null else e.copy(onboardingStep = step, dirty = true, updatedAt = SyncClock.now())
    }

    /** Orders made, deleted ones included (the free-order allowance: deleting never frees a slot). */
    fun freeLimitOrderCount(): Int =
        dir?.let { d -> d.list().filter { it.staff == null }.sumOf { d.db(it.id).current.orders.size } } ?: store.current.orders.size

    // ---------------- expenses ----------------

    suspend fun saveExpense(e: Expense) = tx { putExpense(e.toEntity()) }

    suspend fun deleteExpense(id: String) = tx {
        expenses[id]?.let { putExpense(it.copy(deleted = true, dirty = true, updatedAt = SyncClock.now())) }
    }

    fun newExpenseId(): String = "x" + Platform.nowMs().toString(36) + (1000..9999).random().toString(36)

    // ---------------- new / edit order ----------------

    data class SaveOrderResult(val orderId: Int, val toast: String?, val undo: StoreData?, val edited: Boolean, val goToBill: Boolean = false)

    /**
     * Creates or edits an order — the Android app's saveOrder, field for field: the order
     * number comes from the shop's counter; an edit of a delivered order whose total changed
     * puts the difference on the khata (ADJ).
     */
    suspend fun saveOrder(
        editId: Int?, custId: String, pickup: Route, delivery: Route, pickupDate: String, pickupTime24: String,
        deliveryDate: String, deliveryTime24: String, ddAuto: Boolean, fee: Int, express: Boolean, exAmt: Int,
        discount: Int, lines: List<OrderLine>, quickAmount: Int = 0, quickPieces: Int = 0,
        serialNo: String = "", exPct: Int = 0, discPct: Int = 0,
        gstOn: Boolean = false, gstPct: Double = 0.0, gstMode: String = Gst.EXCL,
        note: String = "", khataOnBill: Boolean? = null,
    ): SaveOrderResult = tx {
        val anyHome = pickup == Route.HOME || delivery == Route.HOME
        val pickupTime = AppDate.to12h(pickupTime24)
        val deliveryTime = AppDate.to12h(deliveryTime24)
        val realFee = if (anyHome) fee else 0
        val realExAmt = if (express) exAmt else 0
        val nm = customerName(custId)
        val allLines = if (editId == null && quickAmount > 0) listOf(quickLine(quickAmount, quickPieces)) + lines else lines

        if (editId != null) {
            val o = order(editId)
            val kept = o.lines.filter { !it.isQuick && st.services.none { s -> s.id == it.serviceId } }.toMutableList()
            if (quickAmount > 0) kept += quickLine(quickAmount, quickPieces)
            val newLines = kept + lines
            var updated = o.copy(
                custId = custId, pickup = pickup, delivery = delivery, pickupDate = pickupDate, pickupTime = pickupTime,
                deliveryDate = deliveryDate, deliveryTime = deliveryTime, ddAuto = ddAuto, fee = realFee, express = express,
                exAmt = realExAmt, discount = discount, lines = newLines, serialNo = serialNo.trim(),
                exPct = if (express) exPct else 0, discPct = discPct,
                gstOn = gstOn && gstPct > 0, gstPct = gstPct, gstMode = gstMode, note = note.trim().take(500),
                billDate = BillDate.forEdit(o.billDate, o.createdOn, o.pickupDate, pickupDate),
                khataOnBill = khataOnBill ?: o.khataOnBill,
            )
            updated = LaundryMath.withPctExtras(updated, st.shop.expressPct)
            if (updated.status == OrderStatus.CREATED && newLines.isNotEmpty() && pickup == Route.SHOP) updated = updated.copy(status = OrderStatus.RECEIVED)
            val beforeAmt = LaundryMath.amtOf(o)
            val afterAmt = LaundryMath.amtOf(updated)
            val diff = afterAmt - beforeAmt
            if (diff != 0) updated = updated.copy(billSent = false)
            putOrder(updated)
            if (o.status == OrderStatus.DELIVERED && diff != 0) putLedger(mkEntry(o.custId, LedgerKind.ADJ, diff, ref = o.id))
            val toast = when {
                diff == 0 -> tr("Order #{no} updated", "no" to updated.no())
                o.status == OrderStatus.DELIVERED -> tr(
                    "Order #{no} updated · new total {amount} · khata {change}",
                    "no" to updated.no(), "amount" to money(afterAmt), "change" to (if (diff > 0) "+" else "−") + money(kotlin.math.abs(diff)),
                )
                else -> tr("Order #{no} updated · new total {amount}", "no" to updated.no(), "amount" to money(afterAmt))
            }
            return@tx SaveOrderResult(o.id, toast, before, edited = true)
        }

        val s = shop ?: error("No shop")
        var id = reserved("order")?.takeIf { !orders.containsKey(it) } ?: s.nextOrder
        while (orders.containsKey(id)) id++
        val status = if (pickup == Route.SHOP) OrderStatus.RECEIVED else OrderStatus.CREATED
        var order = Order(
            id = id, custId = custId, pickup = pickup, delivery = delivery,
            pickupDate = pickupDate, pickupTime = pickupTime, deliveryDate = deliveryDate,
            deliveryTime = deliveryTime, ddAuto = ddAuto, status = status, cancelReason = "",
            fee = realFee, express = express, exAmt = realExAmt, discount = discount,
            pre = 0, paid = 0, doneAt = "", doneDate = "", createdOn = AppDate.TODAY, billSent = false,
            billDate = BillDate.of(pickupDate, AppDate.TODAY), khataOnBill = khataOnBill ?: true,
            pieces = 0, lines = allLines, serialNo = serialNo.trim(), exPct = if (express) exPct else 0, discPct = discPct,
            gstOn = gstOn && gstPct > 0, gstPct = gstPct, gstMode = gstMode, note = note.trim().take(500),
        )
        order = LaundryMath.withPctExtras(order, st.shop.expressPct)
        putOrder(order)
        putShop(s.copy(nextOrder = maxOf(s.nextOrder, id + 1), dirty = true, updatedAt = SyncClock.now()))
        customers[custId]?.let { putCustomer(it.copy(lastLabel = "Today", agoRank = 0, dirty = true, updatedAt = SyncClock.now())) }
        val toast = if (allLines.isEmpty()) {
            if (pickup == Route.HOME) {
                if (order.pickupTime.isNotBlank()) tr("Pickup scheduled for {name} · {time}", "name" to nm, "time" to order.pickupTime)
                else tr("Pickup scheduled for {name}", "name" to nm)
            } else tr("Order #{no} saved for {name} · add clothes when ready", "no" to order.no(), "name" to nm)
        } else tr("Order #{no} saved · {amount}", "no" to order.no(), "amount" to money(LaundryMath.amtOf(order)))
        SaveOrderResult(id, toast, before, edited = false)
    }

    private fun quickLine(amount: Int, pieces: Int) = OrderLine(
        serviceId = "quick", serviceName = "Not itemised", itemName = "Clothes (not itemised)",
        qty = pieces, price = 0, base = 0, kg = 0.0, amt = amount, isQuick = true,
    )

    companion object {
        fun statusWord(s: OrderStatus): String = when (s) {
            OrderStatus.CREATED -> tr("To pick up"); OrderStatus.RECEIVED -> tr("Received")
            OrderStatus.READY -> tr("Ready"); OrderStatus.DELIVERED -> tr("Delivered"); OrderStatus.CANCELLED -> tr("Cancelled")
        }
    }

    // ---------------- ported for the Android screens ----------------

    /** Marks the bill sent (the screen then opens WhatsApp). */
    suspend fun sendBill(orderId: Int, mode: String = "image", contacts: String? = null): CmdResult = tx {
        val o = order(orderId)
        putOrder(o.copy(billSent = true))
        CmdResult(tr("Opening WhatsApp · bill #{no} to {name}", "no" to o.no(), "name" to customerName(o.custId)))
    }

    /** Part of the bill paid before delivery; anything above what's due goes to the khata. */
    suspend fun prepayPart(orderId: Int, amount: Int, method: PayMethod): CmdResult = tx {
        val o = order(orderId)
        val due = LaundryMath.amtOf(o) - o.pre
        if (!LaundryMath.isOpen(o) || amount <= 0) return@tx CmdResult(tr("Nothing to record on order #{no}", "no" to o.no()))
        val onOrder = minOf(amount, maxOf(0, due))
        val extra = amount - onOrder
        if (onOrder > 0) {
            putLedger(mkEntry(o.custId, LedgerKind.GOT, onOrder, method, PayTag.PRE, cover = onOrder, ref = o.id))
            putOrder(o.copy(pre = o.pre + onOrder))
        }
        if (extra > 0) {
            val oldBal = LaundryMath.balance(o.custId, st.ledger, st.orders, o.id)
            val (toOld, toAdv) = LaundryMath.receiveAllocation(oldBal, extra)
            putLedger(mkEntry(o.custId, LedgerKind.GOT, extra, method, PayTag.RECEIVE, toOld = toOld, toAdv = toAdv))
        }
        val left = due - onOrder
        val got = if (method == PayMethod.UPI) tr("Got {amount} UPI", "amount" to money(amount)) else tr("Got {amount} cash", "amount" to money(amount))
        val onOrderPart = if (left > 0) tr("order #{no} {amount} still due", "no" to o.no(), "amount" to money(left))
        else tr("order #{no} fully paid", "no" to o.no())
        CmdResult("$got · $onOrderPart" + (if (extra > 0) " · " + tr("{amount} to khata", "amount" to money(extra)) else ""), before)
    }

    /** Cash + UPI paid before delivery; anything above what's due goes to the khata. */
    suspend fun prepaySplit(orderId: Int, parts: List<Pair<PayMethod, Int>>, from: String? = null): CmdResult = tx {
        val o = order(orderId)
        val ps = parts.filter { it.second > 0 }
        val amount = ps.sumOf { it.second }
        if (!LaundryMath.isOpen(o) || amount <= 0) return@tx CmdResult(tr("Nothing to record on order #{no}", "no" to o.no()))
        val due = LaundryMath.amtOf(o) - o.pre
        var dueLeft = maxOf(0, due)
        var onOrder = 0
        val entries = mutableListOf<LedgerEntry>()
        val extras = mutableListOf<Pair<PayMethod, Int>>()
        for ((m, amt) in ps) {
            val put = minOf(amt, dueLeft); dueLeft -= put; onOrder += put
            if (put > 0) entries += mkEntry(o.custId, LedgerKind.GOT, put, m, PayTag.PRE, cover = put, ref = o.id)
            if (amt > put) extras += m to (amt - put)
        }
        val extra = extras.sumOf { it.second }
        if (extra > 0) {
            val oldBal = LaundryMath.balance(o.custId, st.ledger, st.orders, o.id)
            var oldLeft = LaundryMath.receiveAllocation(oldBal, extra).first
            for ((m, amt) in extras) {
                val toOld = minOf(amt, oldLeft); oldLeft -= toOld
                entries += mkEntry(o.custId, LedgerKind.GOT, amt, m, PayTag.RECEIVE, toOld = toOld, toAdv = amt - toOld)
            }
        }
        entries.forEach { putLedger(it) }
        if (onOrder > 0) putOrder(o.copy(pre = o.pre + onOrder))
        val left = due - onOrder
        val onOrderPart = if (left > 0) tr("order #{no} {amount} still due", "no" to o.no(), "amount" to money(left))
        else tr("order #{no} fully paid", "no" to o.no())
        CmdResult(
            tr("Got {amount} (cash + UPI)", "amount" to money(amount)) + " · " + onOrderPart +
                (if (extra > 0) " · " + tr("{amount} to khata", "amount" to money(extra)) else ""),
            before,
        )
    }

    /** Moves every expense of category [from] to [to]; returns how many moved. */
    suspend fun moveExpenseCategory(from: String, to: String): Int = tx {
        val rows = expenses.values.filter { !it.deleted && it.category.equals(from, ignoreCase = true) && it.category != to }
        val now = SyncClock.now()
        rows.forEach { putExpense(it.copy(category = to, dirty = true, updatedAt = now)) }
        rows.size
    }

    /** Drops the sample rate card when the owner never changed it (services-from-scratch). */
    suspend fun removeSampleServices() = tx {
        val current = services.values.filter { !it.deleted }.map { it.toDomain() }
        if (!SeedData.ratesUnchanged(current)) return@tx
        val sampleIds = SeedData.services.map { it.id }.toSet()
        val now = SyncClock.now()
        services.values.filter { it.id in sampleIds && !it.deleted }.forEach { putService(it.copy(deleted = true, dirty = true, updatedAt = now)) }
    }

    fun refreshTsCounter() = Unit
    fun onboardingStep(): String = store.current.shop?.onboardingStep ?: ""
    fun liveOrderCount(): Int = state.value.orders.size

    // ---------------- multi-shop (data/shops) ----------------

    private fun storeOf(shopId: String): LocalStore = dir?.db(shopId) ?: store

    /** Any shop's data, read once. */
    fun stateOnce(shopId: String): LaundryState = storeOf(shopId).current.toState()

    /** A shop's number on its bills — its own, else the login number ("" before the shop exists here). */
    fun billPhoneOf(shopId: String): String = storeOf(shopId).current.shop?.let { it.billPhone.ifBlank { it.phone } }.orEmpty()

    fun hasOrders(): Boolean = store.current.orders.values.any { !it.deleted }
    fun currentShopName(): String? = store.current.shop?.name

    /**
     * A new shop starts from the shop on screen: its services and bill details (not its address,
     * counters from the start, its own [billPhone] if given), set up already. Android's seedShop.
     */
    suspend fun seedShop(shopId: String, name: String, billPhone: String? = null) {
        val from = store.current
        val now = SyncClock.now()
        val base = from.shop ?: ShopEntity(1, name, "", SeedData.shop.expressPct, 1001, 1)
        val shopRow = base.copy(
            name = name, address = "", nextOrder = 1001, nextCust = 1,
            billPhone = billPhone ?: base.billPhone,
            onboardingStep = "done", updatedAt = now, dirty = true,
        )
        val services = from.services.values.filter { !it.deleted }.associate { it.id to it.copy(updatedAt = now, dirty = true) }
        storeOf(shopId).update { d -> d.copy(shop = shopRow, services = d.services + services) }
    }
}
typealias Snapshot = com.dailyworks.apnalaundry.data.local.StoreData
