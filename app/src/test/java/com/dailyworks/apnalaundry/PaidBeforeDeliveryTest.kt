package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** Money that came before delivery: the order and its khata row say it is paid (Super Star, 18 Dec 2026). */
class PaidBeforeDeliveryTest {
    private var t = 0L
    private fun entry(kind: LedgerKind, amt: Int, date: String, tag: PayTag = PayTag.NONE, ref: Int? = null) = LedgerEntry(
        "e${t++}", "c", date, "", t, kind, amt,
        if (kind == LedgerKind.GOT) PayMethod.UPI else PayMethod.NONE, tag, 0, 0, 0, ref, "",
    )
    private fun bill(id: Int, amt: Int, date: String) = entry(LedgerKind.BILL, amt, date, ref = id)
    private fun got(amt: Int, date: String, tag: PayTag = PayTag.RECEIVE, ref: Int? = null) = entry(LedgerKind.GOT, amt, date, tag, ref)

    private fun order(id: Int, amt: Int, status: OrderStatus = OrderStatus.DELIVERED, pre: Int = 0, paid: Int = 0) = Order(
        id = id, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP,
        pickupDate = "2026-12-06", pickupTime = "", deliveryDate = "", deliveryTime = "",
        ddAuto = false, status = status, cancelReason = "", fee = 0, express = false, exAmt = 0, discount = 0,
        pre = pre, paid = paid, doneAt = "", doneDate = "", createdOn = "2026-12-06", billSent = false, pieces = 0,
        lines = listOf(OrderLine("dc", "Dry Cleaning", "Shirt", 1, amt, amt, 0.0, amt)),
    )

    @Test fun superStarOrder022IsPaid() {
        val first = bill(1007, 1370, "2026-11-21")
        val last: LedgerEntry
        val led = listOf(first, got(1970, "2026-12-10"), bill(1024, 600, "2026-12-15").also { last = it })
        val orders = listOf(order(1007, 1370), order(1024, 600))
        assertEquals(600, LaundryMath.paidShown(orders[1], led, orders))
        assertEquals(600, LaundryMath.paidBeforeBill(last, led, orders))
        // The first order did go to the khata: paid only after it was delivered.
        assertEquals(0, LaundryMath.paidShown(orders[0], led, orders))
        assertEquals(0, LaundryMath.paidBeforeBill(first, led, orders))
    }

    @Test fun partOfTheBillWasThere() {
        val b: LedgerEntry
        val led = listOf(got(200, "2026-12-10"), bill(1, 600, "2026-12-15").also { b = it })
        val o = order(1, 600)
        assertEquals(200, LaundryMath.paidShown(o, led, listOf(o)))
        assertEquals(200, LaundryMath.paidBeforeBill(b, led, listOf(o)))
    }

    @Test fun khataMoneyPlusMoneyAtDelivery() {
        val led = listOf(got(300, "2026-12-10"), bill(1, 600, "2026-12-15"), got(200, "2026-12-15", PayTag.DELIVER, 1))
        val o = order(1, 600, paid = 200)
        assertEquals(500, LaundryMath.paidShown(o, led, listOf(o)))
    }

    @Test fun advanceOnAnotherOpenOrderIsNotThisOrders() {
        val b: LedgerEntry
        val led = listOf(got(500, "2026-12-10", PayTag.PRE, 2), bill(1, 300, "2026-12-15").also { b = it })
        val open = listOf(order(1, 300), order(2, 500, OrderStatus.READY, pre = 500))
        assertEquals(0, LaundryMath.paidShown(open[0], led, open))
        assertEquals(0, LaundryMath.paidBeforeBill(b, led, open))
        // Still so once the other one is delivered too.
        val led2 = led + bill(2, 500, "2026-12-16")
        val done = listOf(order(1, 300), order(2, 500, pre = 500, paid = 500))
        assertEquals(0, LaundryMath.paidShown(done[0], led2, done))
        assertEquals(500, LaundryMath.paidBeforeBill(led2.last(), led2, done))
    }

    @Test fun moneyOfACancelledOrderIsAdvance() {
        val led = listOf(got(500, "2026-12-10", PayTag.PRE, 2), bill(1, 300, "2026-12-15"))
        val orders = listOf(order(1, 300), order(2, 500, OrderStatus.CANCELLED))
        assertEquals(300, LaundryMath.paidShown(orders[0], led, orders))
    }

    @Test fun paidInAdvanceOnTheOrderItselfIsCountedOnce() {
        val b: LedgerEntry
        val led = listOf(
            entry(LedgerKind.OLD, 300, "2026-12-01"), got(400, "2026-12-10", PayTag.PRE, 1), bill(1, 600, "2026-12-15").also { b = it },
        )
        val o = order(1, 600, pre = 400, paid = 400)
        assertEquals(400, LaundryMath.paidShown(o, led, listOf(o)))
        assertEquals(400, LaundryMath.paidBeforeBill(b, led, listOf(o)))
    }
}
