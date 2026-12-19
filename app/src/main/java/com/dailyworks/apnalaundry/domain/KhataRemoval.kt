package com.dailyworks.apnalaundry.domain

/**
 * What the owner may take out of a customer's khata when it was put in by mistake (owner, Dec 2026:
 * "some amount added in customer khata by mistake, how to remove?"; Vishal, 19 Dec: an advance typed
 * at delivery could not be removed).
 *
 * - [Kind.WHOLE]: a khata payment (Receive payment) or an old baaki: the row goes (1.0.24).
 * - [Kind.DELIVERY_ADVANCE]: money got at delivery that was more than the bill and old baaki, so the
 *   rest was "kept as advance" (often the bill typed again for an order already paid in advance).
 *   Only that advance part goes; what paid the bill / old baaki stays. 1.0.26.
 * - [Kind.PREPAID]: "Paid for order #n": money paid on an order before delivery. The row goes and the
 *   order's paid-in-advance (and, once delivered, its paid) drops by it, so the bill is owed again. 1.0.26.
 *
 * Bills, bill changes and the parts of a delivery payment that paid a bill go with their order.
 */
object KhataRemoval {
    enum class Kind { WHOLE, DELIVERY_ADVANCE, PREPAID }

    /** [amount]: what comes off the khata (the customer then owes that much more / has that much less advance). */
    data class Plan(val kind: Kind, val amount: Int)

    fun plan(e: LedgerEntry, order: Order?): Plan? = when {
        e.ref == null && (e.kind == LedgerKind.OLD || (e.kind == LedgerKind.GOT && e.tag == PayTag.RECEIVE)) ->
            Plan(Kind.WHOLE, e.amt)
        e.kind == LedgerKind.GOT && e.tag == PayTag.DELIVER && e.toAdv > 0 ->
            Plan(Kind.DELIVERY_ADVANCE, minOf(e.toAdv, e.amt))
        e.kind == LedgerKind.GOT && e.tag == PayTag.PRE && order != null && e.amt > 0 ->
            Plan(Kind.PREPAID, e.amt)
        else -> null
    }

    /** A delivery payment with its advance part taken out; null = nothing left, remove the row. */
    fun withoutAdvance(e: LedgerEntry): LedgerEntry? {
        val left = e.amt - minOf(e.toAdv, e.amt)
        return if (left <= 0) null else e.copy(amt = left, toAdv = 0)
    }

    /** [o] after a paid-in-advance payment of [amount] on it is removed. */
    fun orderWithoutPrepaid(o: Order, amount: Int): Order {
        val pre = maxOf(0, o.pre - amount)
        val paid = if (o.status == OrderStatus.DELIVERED) maxOf(0, o.paid - amount) else o.paid
        return o.copy(pre = pre, paid = paid)
    }
}
