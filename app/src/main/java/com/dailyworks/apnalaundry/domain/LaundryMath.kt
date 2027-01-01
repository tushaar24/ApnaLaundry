package com.dailyworks.apnalaundry.domain

import com.dailyworks.apnalaundry.core.tr
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure money maths. Direct port of PRODUCT_SPEC.md §4, §8 and the prototype's
 * bill / khata / allocation functions. No Android or storage dependencies, so
 * every acceptance scenario in §14 can be tested here.
 */
object LaundryMath {

    fun clothesOf(o: Order): Int = o.lines.sumOf { it.amt }

    /** The amount GST applies to: clothes + express + fee − discount. */
    fun baseOf(o: Order): Int = max(0, clothesOf(o) + (if (o.express) o.exAmt else 0) + o.fee - o.discount)

    /** The order's GST breakdown (none for orders from before GST, or with GST off). */
    fun gstOf(o: Order): Gst.Breakdown = Gst.calc(baseOf(o), o.gstOn, o.gstPct, o.gstMode)

    /**
     * Order total = what the customer pays: clothes + express + fee − discount,
     * plus exclusive GST rounded to the rupee (inclusive GST is already inside).
     * Never stored separately — bills, khata, payments and earnings all call this.
     */
    fun amtOf(o: Order): Int = gstOf(o).total

    /** Express amount = round(clothes × pct / 100). */
    fun expressAuto(clothesTotal: Int, pct: Int): Int =
        (clothesTotal * pct / 100.0).roundToInt()

    /**
     * Re-derives a %-based express / discount from the clothes (a fixed ₹
     * amount stays as is). Called whenever an order's clothes change — on a
     * pickup order the % is set before the clothes are counted.
     * [legacyExpressPct] covers older express orders that never stored a %
     * and have no amount yet. Port twin: web withPctExtras.
     */
    fun withPctExtras(o: Order, legacyExpressPct: Int): Order {
        val clothes = clothesOf(o)
        val exAmt = when {
            !o.express -> 0
            o.exPct > 0 -> expressAuto(clothes, o.exPct)
            o.exAmt == 0 -> expressAuto(clothes, legacyExpressPct)
            else -> o.exAmt
        }
        val discount = if (o.discPct > 0) (clothes * o.discPct / 100.0).roundToInt() else o.discount
        return o.copy(exAmt = exAmt, discount = discount)
    }

    fun serviceName(id: String, services: List<Service>, snapshot: String? = null): String {
        services.firstOrNull { it.id == id }?.let { return it.name }
        if (!snapshot.isNullOrBlank()) return snapshot
        return when (id) {
            "wf" -> "Wash & Fold"; "wi" -> "Wash & Iron"; "io" -> "Iron Only"
            "dc" -> "Dry Cleaning"; "quick" -> "Not itemised"; else -> "Other service"
        }
    }

    /** Not yet delivered or cancelled — its total is in the baaki but has no `BILL` entry yet. */
    fun isOpen(o: Order): Boolean = o.status != OrderStatus.DELIVERED && o.status != OrderStatus.CANCELLED

    /**
     * The part of a payment that paid its own order: all of a payment before delivery, and what a
     * payment at delivery put on the bill. The second counts as paid in advance once the order is moved
     * back from Delivered (`order.pre`), so it must not be taken for khata money as well.
     */
    fun paidOnOrder(e: LedgerEntry): Int = when {
        e.kind != LedgerKind.GOT || e.ref == null -> 0
        e.tag == PayTag.PRE -> e.amt
        e.tag == PayTag.DELIVER -> min(e.cover, e.amt)
        else -> 0
    }

    /**
     * Khata balance for a customer.
     * balance = Σ bills + Σ old baaki + Σ bill changes + Σ open orders − Σ payments.
     * An open order counts at its current total from the moment it is created; on
     * delivery it is replaced by its `BILL` entry. `exceptOrder` leaves one open
     * order and what was paid on it ([paidOnOrder]) out (the "old" side of a delivery).
     */
    fun balance(custId: String, ledger: List<LedgerEntry>, orders: List<Order>, exceptOrder: Int? = null): Int {
        var b = 0
        for (e in ledger) {
            if (e.custId != custId) continue
            when (e.kind) {
                LedgerKind.BILL, LedgerKind.OLD, LedgerKind.ADJ -> b += e.amt
                LedgerKind.GOT -> {
                    b -= e.amt - (if (exceptOrder != null && e.ref == exceptOrder) paidOnOrder(e) else 0)
                }
            }
        }
        for (o in orders) {
            if (o.custId == custId && o.id != exceptOrder && isOpen(o)) b += amtOf(o)
        }
        return b
    }

    /**
     * Money the customer had already given when [bill] (a `BILL` entry) was written: khata payments
     * and advances, less the bills before it. What was paid in advance on another order that wasn't
     * delivered yet belongs to that order and doesn't count. [ownPrepaid] = false leaves out what
     * was paid in advance on this very order (that is already in `order.paid`).
     */
    private fun creditBefore(bill: LedgerEntry, ledger: List<LedgerEntry>, orders: List<Order>, ownPrepaid: Boolean): Int {
        val mine = ledger.filter { it.custId == bill.custId }
        fun before(e: LedgerEntry) = e.date < bill.date || (e.date == bill.date && e.ts < bill.ts)
        val later = mine.filter { it.kind == LedgerKind.BILL && it.id != bill.id && !before(it) }.mapNotNull { it.ref }.toSet()
        val open = orders.filter { isOpen(it) }.map { it.id }.toSet()
        var run = 0
        for (e in mine) {
            if (!before(e)) continue
            if (e.kind != LedgerKind.GOT) { run += e.amt; continue }
            val elsewhere = if (e.ref == bill.ref) !ownPrepaid else e.ref in later || e.ref in open
            run -= e.amt - (if (elsewhere) paidOnOrder(e) else 0)
        }
        return max(0, -run)
    }

    /** How much of [bill] was paid before the order was delivered, for its khata row. Port twin: web paidBeforeBill. */
    fun paidBeforeBill(bill: LedgerEntry, ledger: List<LedgerEntry>, orders: List<Order>): Int {
        // A payment at delivery counts only when it is older than the bill: the order was delivered before and moved back.
        val onOrder = ledger.filter {
            it.custId == bill.custId && it.ref != null && it.ref == bill.ref &&
                (it.tag == PayTag.PRE || it.date < bill.date || (it.date == bill.date && it.ts < bill.ts))
        }.sumOf(::paidOnOrder)
        return min(bill.amt, max(onOrder, creditBefore(bill, ledger, orders, ownPrepaid = true)))
    }

    /**
     * Paid toward a delivered order, as shown to the owner: `order.paid` plus khata money that was
     * already there when it was delivered (Super Star, Dec 2026: ₹600 received in the khata before
     * delivery, yet the order said "went to khata"). Only for showing: `order.paid` stays what was
     * collected on the order, because Earnings counts with it. Port twin: web paidShown.
     */
    fun paidShown(o: Order, ledger: List<LedgerEntry>, orders: List<Order>): Int {
        val amt = amtOf(o)
        if (o.status != OrderStatus.DELIVERED || o.paid >= amt) return o.paid
        val bill = ledger.filter { it.kind == LedgerKind.BILL && it.ref == o.id && it.custId == o.custId }
            .maxWithOrNull(compareBy({ it.date }, { it.ts })) ?: return o.paid
        return min(amt, o.paid + creditBefore(bill, ledger, orders, ownPrepaid = false))
    }

    /**
     * What is paid of each of the customer's orders, by order id, as shown to the owner and the customer.
     * First the money of the order itself: [paidShown] once delivered, else the advance so far. Then what
     * else came into the khata without an order pays the oldest delivered orders first, and after them the
     * open ones. So no order is unpaid once the customer owes nothing, and all bills together never ask for
     * more than the customer owes (two orders of ₹375, ₹250 received in the khata, and the QR asked for
     * ₹375; 1 Jan 2027). Only for showing: saving and Earnings use `order.paid` / `order.pre`.
     * Port twins: web paidByOrder, and the backend's in laundry-shop-book.js.
     */
    fun paidByOrder(custId: String, ledger: List<LedgerEntry>, orders: List<Order>): Map<Int, Int> {
        val led = ledger.filter { it.custId == custId }
        val mine = orders.filter { it.custId == custId && it.status != OrderStatus.CANCELLED }
            .sortedWith(compareBy<Order> { isOpen(it) }.thenBy { it.pickupDate }.thenBy { it.id })
        val paid = mine.associate { o ->
            o.id to (if (isOpen(o)) o.pre else paidShown(o, led, mine)).coerceIn(0, max(0, amtOf(o)))
        }.toMutableMap()
        var khata = mine.sumOf { amtOf(it) - paid.getValue(it.id) } - balance(custId, led, mine)
        for (o in mine) {
            if (khata <= 0) break
            val more = min(khata, amtOf(o) - paid.getValue(o.id))
            if (more <= 0) continue
            paid[o.id] = paid.getValue(o.id) + more
            khata -= more
        }
        return paid
    }

    /**
     * Paid toward [o], as its bill, its screen and Ask say it: [paidByOrder] once delivered. Before that only
     * what was paid in advance on it: other money in the khata stays "Advance with shop" (1.0.25).
     */
    fun paidNow(o: Order, ledger: List<LedgerEntry>, orders: List<Order>): Int = when {
        o.status != OrderStatus.DELIVERED -> o.pre
        o.paid >= amtOf(o) -> o.paid
        else -> paidByOrder(o.custId, ledger, orders)[o.id] ?: o.paid
    }

    data class Allocation(
        val cover: Int,      // paid this bill
        val toOld: Int,      // cleared old baaki
        val toAdv: Int,      // kept as advance
        val newBalance: Int, // customer khata after this
        val billDue: Int,    // bill remaining before this payment
        val paidToward: Int, // order.paid after this
    )

    /**
     * Allocation of `amountReceived` at delivery (PRODUCT_SPEC.md §8).
     *   billDue = total − prepaid
     *   cover   = min(received, billDue)
     *   rest    = received − cover
     *   toOld   = min(rest, oldBaaki if positive)
     *   toAdv   = rest − toOld
     */
    fun deliverAllocation(total: Int, prepaid: Int, oldBalance: Int, amountReceived: Int): Allocation {
        val billDue = max(0, total - prepaid)
        val cover = min(amountReceived, billDue)
        val rest = amountReceived - cover
        val toOld = min(rest, max(0, oldBalance))
        val toAdv = rest - toOld
        val newBalance = oldBalance + total - prepaid - amountReceived
        return Allocation(cover, toOld, toAdv, newBalance, billDue, prepaid + cover)
    }

    /**
     * Whether delivering asks for money: what's left on this bill (total − paid in advance) plus
     * the customer's khata without it (+ old baaki / − advance) is above ₹0. When it isn't, the
     * order is delivered without the Collect payment sheet (1.0.26).
     */
    fun deliveryNeedsPayment(total: Int, prepaid: Int, oldBalance: Int): Boolean = total - prepaid + oldBalance > 0

    /** Allocation when receiving a standalone khata payment (not tied to a delivery). */
    fun receiveAllocation(oldBalance: Int, amountReceived: Int): Pair<Int, Int> {
        val toOld = min(amountReceived, max(0, oldBalance))
        return toOld to (amountReceived - toOld) // toOld, toAdv
    }

    /** Weight line amount = round(max(kg, minKg) × ratePerKg). */
    fun weightAmount(kg: Double, ratePerKg: Int, minKg: Double): Int =
        (max(kg, minKg) * ratePerKg).roundToInt()

    fun paymentLabel(paid: Int, total: Int): String = when {
        paid >= total && total > 0 -> tr("Paid")
        paid > 0 -> tr("Part paid")
        else -> tr("In khata")
    }
}
