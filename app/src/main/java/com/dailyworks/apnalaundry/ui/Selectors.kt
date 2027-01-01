package com.dailyworks.apnalaundry.ui

import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.sync.BillStart
import com.dailyworks.apnalaundry.domain.Customer
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderLine

/** Small derived-data helpers shared by screens (ported from the prototype). */
object Selectors {
    private val unknownCustomer = Customer("", "—", "0000000000", "", 0, "", 9)

    fun customer(state: LaundryState, id: String): Customer =
        state.customers.firstOrNull { it.id == id } ?: unknownCustomer

    fun order(state: LaundryState, id: Int): Order? = state.orders.firstOrNull { it.id == id }

    fun balance(state: LaundryState, custId: String, exceptOrder: Int? = null): Int =
        LaundryMath.balance(custId, state.ledger, state.orders, exceptOrder)

    fun firstName(name: String): String =
        if (name.startsWith("+")) name else name.substringBefore(" ")

    fun fmtPhone(d: String): String = when {
        d.startsWith("******") -> "•••••• " + d.takeLast(4) // hidden from staff (1.0.20)
        d.length == 10 -> d.substring(0, 5) + " " + d.substring(5)
        else -> d
    }

    fun initials(name: String): String =
        name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

    /** "3 items", "2 kg", "3 items + 2 kg", "Not itemised". */
    fun itemsLabel(o: Order): String {
        if (o.lines.isEmpty()) return if (o.pieces > 0) tr("{n} pieces", "n" to o.pieces) else ""
        if (o.lines.all { it.isQuick && it.qty == 0 }) return tr("Not itemised")
        var pieces = 0; var kg = 0.0; var kgClothes = 0 // optional count of clothes in the by-weight bags
        o.lines.forEach { if (it.kg > 0) { kg += it.kg; kgClothes += it.qty } else pieces += it.qty }
        val parts = mutableListOf<String>()
        if (pieces > 0) parts += if (pieces == 1) tr("{n} item", "n" to pieces) else tr("{n} items", "n" to pieces)
        if (kg > 0) parts += if (kgClothes > 0) tr("{kg} kg ({n} clothes)", "kg" to trimKg(kg), "n" to kgClothes) else tr("{kg} kg", "kg" to trimKg(kg))
        return parts.joinToString(" + ")
    }

    fun svcLabel(o: Order): String =
        o.lines.map { it.serviceName }.distinct().joinToString(" + ")

    /** "Wash & Fold · 4 kg" or, with the clothes counted, "Wash & Fold · 4 kg · 12 clothes". */
    fun weightLabel(l: OrderLine): String =
        l.serviceName + " · " + tr("{kg} kg", "kg" to trimKg(l.kg)) +
            if (l.qty > 0) " · " + (if (l.qty == 1) tr("{n} cloth", "n" to l.qty) else tr("{n} clothes", "n" to l.qty)) else ""

    /** "Shirt × 3", or just "Clothes (not itemised)" when a bill with only an amount has no count. */
    fun pieceLabel(l: OrderLine): String = if (l.isQuick && l.qty == 0) l.itemName else "${l.itemName} × ${l.qty}"

    /** A by-weight bag's clothes list: "Shirt × 3 · Pant × 2"; "" when not listed. */
    fun clothesList(l: OrderLine): String =
        l.clothes.filter { it.qty > 0 }.joinToString(" · ") { "${it.name} × ${it.qty}" }

    /**
     * The serial a new order starts with: the highest number (its serial, else
     * its id) among the latest day's orders + 1, keeping any prefix and
     * zero-padding ("A-102" → "A-103", "0099" → "0100"). The first order — or
     * numbers with no digits to bump — starts at the order number it will get.
     *
     * Not "the highest order number's serial": since 1.0.20 a shop with staff
     * numbers its orders from each phone's own block, so order numbers aren't
     * in the order orders were made (10 Nov: FAB DRYCLEAN — a staff order 1340
     * with serial 14297, then the owner's 1308, 1309, 1310 all got 14298).
     * The latest day keeps a shop that starts its serials again (each day /
     * month) on the new run. [letters] = the phones' own series for when they have
     * no internet ("B" = "B-101"): the shop's series never goes on from those, and a
     * day with nothing to go on from is passed over. Port twins: web Sel.nextSerial,
     * the backend's laundry-order-numbers.js, which gives the number where several
     * phones take orders (data/sync/BillNumbers).
     *
     * [start] = the number the owner began a series with ([startsSeries]): on that day the
     * old series' numbers are often higher (28 Dec 2026: "LE2-001" and then 1430), so that
     * day goes on from it, unless its order was deleted.
     */
    fun nextSerial(state: LaundryState, letters: List<String> = emptyList(), start: BillStart? = null): String {
        val all = counted(state, letters)
        val best = all.maxWithOrNull(compareBy({ it.day }, { it.n }))
        val s = start?.let { countedOf(it.serialNo, it.createdOn, letters) }
        if (s != null && (best == null || best.day <= s.day)) {
            val used = all.filter { it.prefix == s.prefix && it.day >= s.day }.map { it.n }.toSet()
            var n = s.n + ONE
            if (s.n in used || n in used) {
                while (n in used) n += ONE
                return s.write(n)
            }
        }
        return best?.let { it.write(it.n + ONE) } ?: state.shop.nextOrder.toString()
    }

    /**
     * Whether [typed] begins a series: not the number that came next anyway ([expected]), and not an old
     * paper bill written in later, whose next number is in use. Port twin: `starts` in the backend.
     */
    fun startsSeries(typed: String, state: LaundryState, expected: String, today: String, letters: List<String> = emptyList()): Boolean {
        val s = countedOf(typed, today, letters) ?: return false
        if (typed == expected) return false
        val day = dayOf(today)
        return counted(state, letters).none { it.prefix == s.prefix && it.n == s.n + ONE && kotlin.math.abs(dayOf(it.day) - day) <= 60 }
    }

    private val COUNTED = Regex("^(.*?)(\\d+)$")
    private val ONE = java.math.BigInteger.ONE
    private class Counted(val day: String, val prefix: String, val digits: String, val n: java.math.BigInteger) {
        fun write(next: java.math.BigInteger) = (prefix + next.toString().padStart(digits.length, '0')).take(12)
    }
    private fun countedOf(no: String, day: String, letters: List<String>): Counted? =
        COUNTED.find(no)?.destructured?.let { (prefix, digits) -> Counted(day, prefix, digits, digits.toBigInteger()) }
            ?.takeIf { c -> letters.none { "$it-" == c.prefix } }
    private fun counted(state: LaundryState, letters: List<String>) = state.orders.mapNotNull { countedOf(it.no(), it.createdOn, letters) }
    private fun dayOf(iso: String): Long = runCatching { java.time.LocalDate.parse(iso).toEpochDay() }.getOrDefault(0L)

    /** The last number of the phone's own series [letter] ("B-104" → 104); 100 before the first. */
    fun lastOwn(state: LaundryState, letter: String): Int =
        state.orders.mapNotNull { o -> o.no().takeIf { it.startsWith("$letter-") }?.drop(letter.length + 1)?.toIntOrNull() }.maxOrNull()?.coerceAtLeast(100) ?: 100

    /**
     * Another order that already has bill number [serial], or null; the newest one when there are
     * several. [exceptId] = the order being edited. An order without a serial shows its id.
     */
    fun orderWithSerial(state: LaundryState, serial: String, exceptId: Int? = null): Order? {
        val no = serial.trim()
        if (no.isEmpty()) return null
        return state.orders.filter { it.id != exceptId && it.no() == no }.maxWithOrNull(compareBy({ it.createdOn }, { it.id }))
    }

    /**
     * "1 order" / "3 orders" — counted label with the right plural, in the
     * app's language. Each noun callers pass has its own pair of texts (a
     * translation can't just add an "s"); an unknown noun stays English.
     */
    fun countNoun(n: Int, noun: String): String = when (noun) {
        "order" -> if (n == 1) tr("{n} order", "n" to n) else tr("{n} orders", "n" to n)
        "customer" -> if (n == 1) tr("{n} customer", "n" to n) else tr("{n} customers", "n" to n)
        "item" -> if (n == 1) tr("{n} item", "n" to n) else tr("{n} items", "n" to n)
        "bill" -> if (n == 1) tr("{n} bill", "n" to n) else tr("{n} bills", "n" to n)
        else -> "$n $noun${if (n == 1) "" else "s"}"
    }

    /** "4", "4.5", "7.3" — sums of kg are doubles (3.1 + 4.2 = 7.300000000000001), so round to 2 places. */
    fun trimKg(kg: Double): String =
        java.math.BigDecimal.valueOf(kg).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** Orders for a customer that are not yet in khata (in progress). */
    fun orderCount(state: LaundryState, c: Customer): Int =
        c.pastOrders + state.orders.count { it.custId == c.id && it.status != com.dailyworks.apnalaundry.domain.OrderStatus.CANCELLED }
}
