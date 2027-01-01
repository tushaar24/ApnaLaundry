package com.dailyworks.apnalaundry.domain

import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.ui.Selectors
import java.time.LocalDate
import java.time.YearMonth

/**
 * Combined bill: many orders of one customer on one bill, for customers who
 * pay once a month. It is a document, not a charge — the orders were billed
 * one by one already, so sending it never touches the khata.
 * Port of the design's cbOrders / cbRange / cbPick / vCbill
 * (Claude Design canvas "Laundry App — Orders & Billing", boards 3b–3d).
 */
object CombinedBill {

    /** Which orders a chip ticks. [CUSTOM] uses the From / To dates. [label] is shown with tr(). */
    enum class Preset(val label: String) {
        CUSTOM(i18n("Custom dates")),
        D7(i18n("Last 7 days")),
        D30(i18n("Last 30 days")),
        MONTH(i18n("This month")),
        LAST(i18n("Last month")),
    }

    /**
     * The orders that can go on a combined bill: counted (they have lines)
     * and not cancelled, newest pickup first. The pickup date decides the
     * month an order belongs to.
     */
    fun ordersOf(state: LaundryState, custId: String): List<Order> =
        state.orders
            .filter { it.custId == custId && it.status != OrderStatus.CANCELLED && it.lines.isNotEmpty() }
            .sortedWith(compareByDescending<Order> { it.pickupDate }.thenByDescending { it.id })

    /**
     * What is paid of each of the customer's orders (by order id). First what was paid on the order itself:
     * collected once delivered, else the advance so far, never above the total. Then the money that came into
     * the khata without an order pays the oldest orders first. So a bill never asks for more than the customer
     * owes in all, and two bills together neither (1 Jan 2027: two orders of ₹375, ₹250 received in the khata,
     * and the QR asked for ₹375). Port twin: paidByOrder in the backend's laundry-combined-bill.js.
     */
    fun paidByOrder(state: LaundryState, custId: String): Map<Int, Int> {
        val all = ordersOf(state, custId).reversed() // oldest first
        val paid = all.associate { o -> o.id to minOf(LaundryMath.amtOf(o), if (o.status == OrderStatus.DELIVERED) o.paid else o.pre) }.toMutableMap()
        var khata = all.sumOf { LaundryMath.amtOf(it) - paid.getValue(it.id) } - LaundryMath.balance(custId, state.ledger, state.orders)
        for (o in all) {
            if (khata <= 0) break
            val more = minOf(khata, LaundryMath.amtOf(o) - paid.getValue(o.id))
            paid[o.id] = paid.getValue(o.id) + more
            khata -= more
        }
        return paid
    }

    /** Inclusive ISO [from, to] a chip covers, as of [today]. */
    fun range(preset: Preset, today: String, from: String = "", to: String = ""): Pair<String, String> {
        val ym = YearMonth.from(LocalDate.parse(today))
        return when (preset) {
            Preset.MONTH -> ym.atDay(1).toString() to today
            Preset.LAST -> ym.minusMonths(1).let { it.atDay(1).toString() to it.atEndOfMonth().toString() }
            Preset.D7 -> AppDate.add(today, -6) to today
            Preset.D30 -> AppDate.add(today, -29) to today
            Preset.CUSTOM -> from.ifBlank { ym.atDay(1).toString() } to to.ifBlank { today }
        }
    }

    /** The ids of [orders] whose pickup date falls in [range]. */
    fun pick(orders: List<Order>, range: Pair<String, String>): Set<Int> =
        orders.filter { it.pickupDate >= range.first && it.pickupDate <= range.second }.map { it.id }.toSet()

    data class Totals(val total: Int, val paid: Int) {
        val due: Int get() = total - paid
    }

    /** [paid] = [paidByOrder]. */
    fun totals(picked: List<Order>, paid: Map<Int, Int>): Totals =
        Totals(picked.sumOf { LaundryMath.amtOf(it) }, picked.sumOf { paid[it.id] ?: 0 })

    enum class TagKind { PAID, DUE, OPEN }

    /** The small status tag on an order row: Paid (green), ₹200 due (orange), not delivered (blue). */
    data class Tag(val label: String, val kind: TagKind)

    fun tag(o: Order, paid: Int): Tag {
        val amt = LaundryMath.amtOf(o)
        return when {
            o.status != OrderStatus.DELIVERED -> Tag(
                when {
                    paid >= amt -> tr("Paid · not delivered")
                    o.status == OrderStatus.READY -> tr("Ready · not delivered")
                    else -> tr("In progress")
                },
                TagKind.OPEN,
            )
            paid >= amt -> Tag(tr("Paid"), TagKind.PAID)
            else -> Tag(tr("{amount} due", "amount" to Money.rupees(amt - paid)), TagKind.DUE)
        }
    }

    // Shown with tr() (the bill builds inside I18n.english, so it prints English).
    private val MONTHS = listOf(
        i18n("January"), i18n("February"), i18n("March"), i18n("April"), i18n("May"), i18n("June"),
        i18n("July"), i18n("August"), i18n("September"), i18n("October"), i18n("November"), i18n("December"),
    )

    /** "16 Sep" */
    fun dayMonth(iso: String): String = AppDate.plain(iso).substringAfter(", ")

    /** "September 2026" */
    fun monthName(iso: String): String = "${tr(MONTHS[LocalDate.parse(iso).monthValue - 1])} ${iso.take(4)}"

    /** "16 Sep 2026" */
    fun dayMonthYear(iso: String): String = "${dayMonth(iso)} ${iso.take(4)}"

    /** "19 Sep – 25 Sep 2026" (one date: "19 Sep 2026"; across years: "28 Dec 2026 – 3 Jan 2027"). */
    fun span(a: String, b: String): String = when {
        a == b -> dayMonthYear(a)
        a.take(4) != b.take(4) -> "${dayMonthYear(a)} – ${dayMonthYear(b)}"
        else -> "${dayMonth(a)} – ${dayMonth(b)} ${b.take(4)}"
    }

    /**
     * The period printed on the bill: the month for This / Last month, the
     * date range for the other chips, and for hand-picked orders the first
     * to last pickup date of what was ticked.
     */
    fun period(preset: Preset?, picked: List<Order>, today: String, from: String = "", to: String = ""): String {
        if (preset == Preset.MONTH || preset == Preset.LAST) return monthName(range(preset, today).first)
        if (preset != null) return range(preset, today, from, to).let { span(it.first, it.second) }
        if (picked.isEmpty()) return ""
        val dates = picked.map { it.pickupDate }.sorted()
        return span(dates.first(), dates.last())
    }

    /** Combined-bill-Anjali-September-2026.pdf */
    fun fileName(customerName: String, period: String): String {
        val stem = "Combined-bill-${Selectors.firstName(customerName)}-${period.ifBlank { "orders" }}"
        return stem.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-') + ".pdf"
    }

    /** upi://pay link the combined bill's QR encodes — the amount is what is still to pay (short, like a bill's: BillDetails.upiLink). */
    fun upiPayload(upiId: String, shopName: String, amount: Int, period: String): String =
        BillDetails.upiLink(upiId, shopName, amount, "Combined bill $period")

    private fun itemLines(o: Order): List<BillReceipt.Row> = buildList {
        o.lines.forEach { l ->
            val name = when {
                l.kg > 0 -> Selectors.weightLabel(l) + Selectors.clothesList(l).let { if (it.isEmpty()) "" else " ($it)" }
                l.isQuick -> if (l.qty > 0) "${l.itemName} × ${l.qty}" else l.itemName
                else -> "${l.itemName} × ${l.qty}"
            }
            val rate = BillReceipt.rate(l)
            add(BillReceipt.Row(if (rate.isNotEmpty()) "$name · $rate" else name, Money.rupees(l.amt)))
        }
        if (o.express && o.exAmt > 0) add(BillReceipt.Row("Express", "+ ${Money.rupees(o.exAmt)}"))
        if (o.fee > 0) add(BillReceipt.Row("Pickup / delivery", "+ ${Money.rupees(o.fee)}"))
        if (o.discount > 0) add(BillReceipt.Row("Discount", "− ${Money.rupees(o.discount)}", discount = true))
        // GST added on top, in whole rupees like the order's amount (the paise are in [gstRows]).
        val gst = LaundryMath.gstOf(o)
        if (gst.total > gst.base) add(BillReceipt.Row("GST ${Gst.fmtPct(gst.pct)}%", "+ ${Money.rupees(gst.total - gst.base)}"))
    }

    /**
     * The GST of all the orders together, above the total: taxable value, CGST, SGST — for a
     * customer who claims it back. Each order's tax is worked out on its own ([Gst.calc]) and
     * then added up, so the rows make the total to the paisa. Empty when no order has GST.
     * Port twin: gstRows in the backend's laundry-combined-bill.js.
     */
    fun gstRows(picked: List<Order>): List<BillReceipt.Row> {
        val (taxed, plain) = picked.map { LaundryMath.gstOf(it) }.partition { it.on }
        if (taxed.isEmpty()) return emptyList()
        // One rate on every order: it is named, "CGST @9%". Different rates: only the sums.
        val at = taxed.map { it.pct }.distinct().singleOrNull()?.let { " @${Gst.halfRate(it)}%" } ?: ""
        val withoutGst = plain.sumOf { it.total * 100L }
        val roundOff = taxed.sumOf { it.roundOffPaise }
        return buildList {
            add(BillReceipt.Row("Taxable value", Money.paise(taxed.sumOf { it.taxablePaise })))
            add(BillReceipt.Row("CGST$at", "+ ${Money.paise(taxed.sumOf { it.cgstPaise })}"))
            add(BillReceipt.Row("SGST$at", "+ ${Money.paise(taxed.sumOf { it.sgstPaise })}"))
            if (withoutGst > 0) add(BillReceipt.Row("Orders without GST", "+ ${Money.paise(withoutGst)}"))
            if (roundOff != 0L) add(BillReceipt.Row("Round off", (if (roundOff < 0) "− " else "+ ") + Money.paise(roundOff)))
        }
    }

    /**
     * Everything printed on the combined bill, formatted. [picked] may be in
     * any order; the bill lists them oldest pickup first. [showItems] adds
     * each order's lines (Shirt × 2, Express, …) under its row.
     */
    fun receipt(
        state: LaundryState, custId: String, picked: List<Order>, period: String, showItems: Boolean,
        today: String = AppDate.TODAY,
    ): CombinedReceipt {
        val shop = state.shop
        val c = Selectors.customer(state, custId)
        val phone = c.phone.filter { it.isDigit() }.takeLast(10)
        val paid = paidByOrder(state, custId)
        val rows = picked.sortedWith(compareBy<Order> { it.pickupDate }.thenBy { it.id }).map { o ->
            CombinedReceipt.Row(
                title = "${dayMonth(o.pickupDate)} · #${o.no()}",
                sub = "${Selectors.itemsLabel(o)} · ${Selectors.svcLabel(o)}",
                amount = Money.rupees(LaundryMath.amtOf(o)),
                tag = tag(o, paid[o.id] ?: 0),
                lines = if (showItems) itemLines(o) else emptyList(),
            )
        }
        val t = totals(picked, paid)
        val due = maxOf(0, t.due)
        return CombinedReceipt(
            template = BillDetails.templateOrDefault(shop.billTemplate),
            shopName = shop.name,
            shopPhone = BillDetails.fmtBillPhone(shop.billPhone.ifBlank { shop.phone }),
            address = shop.address,
            gstin = if (BillDetails.isGstinValid(shop.gstin)) shop.gstin else "",
            email = if (BillDetails.isEmailValid(shop.email)) shop.email else "",
            logoId = shop.logoId,
            billDate = "Bill date ${dayMonthYear(today)}",
            period = period,
            customerName = c.name,
            customerPhone = if (phone.isNotEmpty()) "+91 ${Selectors.fmtPhone(phone)}" else "",
            customerAddress = BillReceipt.customerAddress(shop, c.address),
            rows = rows,
            orders = picked.size,
            gst = gstRows(picked),
            totalLabel = "Total of ${Selectors.countNoun(picked.size, "order")}",
            total = Money.rupees(t.total),
            paid = if (t.paid > 0) Money.rupees(t.paid) else "",
            due = Money.rupees(due),
            totalAmount = t.total,
            dueAmount = due,
            upi = if (due > 0 && BillDetails.isUpiValid(shop.upiId)) {
                BillReceipt.Upi(shop.upiId, upiPayload(shop.upiId, shop.name, due, period), Money.rupees(due))
            } else null,
            terms = BillDetails.termLines(shop.terms, shop.termsCustom),
        )
    }
}

/**
 * A combined bill ready to draw — the same shop header, UPI QR and terms as
 * a single [BillReceipt], so the bill renderer prints it in the shop's
 * chosen design (Classic / Bold / Receipt).
 */
data class CombinedReceipt(
    val template: String,
    val shopName: String,
    val shopPhone: String,
    val address: String,
    val gstin: String,
    val email: String, // only when valid
    val logoId: String,
    val billDate: String, // "Bill date 25 Sep 2026"
    val period: String, // "September 2026" / "19 Sep – 25 Sep 2026" / ""
    val customerName: String,
    val customerPhone: String,
    val customerAddress: String = "", // only when the shop prints it and the customer has one
    val rows: List<Row>, // oldest pickup first
    val orders: Int,
    val gst: List<BillReceipt.Row>, // taxable value, CGST, SGST, round off (empty = no GST on any order)
    val totalLabel: String, // "Total of 3 orders"
    val total: String,
    val paid: String, // "" when nothing was paid
    val due: String,
    val totalAmount: Int,
    val dueAmount: Int, // 0 = fully paid
    val upi: BillReceipt.Upi?, // only while something is due and the UPI id is valid
    val terms: List<String>,
) {
    val fullyPaid: Boolean get() = dueAmount <= 0

    data class Row(
        val title: String, // "16 Sep · #1012"
        val sub: String, // "10 items · Wash & Iron"
        val amount: String,
        val tag: CombinedBill.Tag,
        val lines: List<BillReceipt.Row>, // only with "Show every item"
    )
}
