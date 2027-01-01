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

    /** Given with ₹300, taken back, given again with nothing: the ₹300 is in order.paid and counts once. */
    @Test fun aDeliveryTakenBackCountsItsPaymentOnce() {
        val led = listOf(got(300, "2026-12-15", PayTag.DELIVER, 1).copy(cover = 300), bill(1, 600, "2026-12-16"))
        val o = order(1, 600, pre = 300, paid = 300)
        assertEquals(300, LaundryMath.paidShown(o, led, listOf(o)))
        assertEquals(300, LaundryMath.paidNow(o, led, listOf(o)))
        // Nor does it pay another order while the first one is back in the shop.
        val led2 = listOf(led[0], bill(2, 300, "2026-12-16"))
        val two = listOf(order(1, 600, OrderStatus.READY, pre = 300), order(2, 300))
        assertEquals(0, LaundryMath.paidNow(two[1], led2, two))
    }

    // ---- paidByOrder / paidNow: what bills, the order screens and Ask say (1 Jan 2027) ----

    @Test fun superStarBothOrdersArePaidNow() {
        val led = listOf(bill(1007, 1370, "2026-11-21"), got(1970, "2026-12-10"), bill(1024, 600, "2026-12-15"))
        val orders = listOf(order(1007, 1370), order(1024, 600))
        assertEquals(mapOf(1007 to 1370, 1024 to 600), LaundryMath.paidByOrder("c", led, orders))
    }

    @Test fun moneyAfterDeliveryPaysTheOldestFirst() {
        val led = listOf(bill(1, 300, "2026-12-07"), bill(2, 300, "2026-12-08"), got(400, "2026-12-20"))
        val orders = listOf(order(2, 300), order(1, 300))
        assertEquals(mapOf(1 to 300, 2 to 100), LaundryMath.paidByOrder("c", led, orders))
        assertEquals(100, LaundryMath.paidNow(orders[0], led, orders))
    }

    /** Given clothes are paid before the ones still in the shop, also when those were taken earlier. */
    @Test fun aDeliveredOrderComesBeforeAnOpenOne() {
        val led = listOf(bill(5, 300, "2026-12-15"), got(300, "2026-12-20"))
        val orders = listOf(order(3, 300, OrderStatus.READY), order(5, 300))
        assertEquals(mapOf(3 to 0, 5 to 300), LaundryMath.paidByOrder("c", led, orders))
    }

    /** What is unpaid on the orders is never more than the customer owes; old baaki is paid first. */
    @Test fun oldBaakiIsPaidFirst() {
        val led = listOf(entry(LedgerKind.OLD, 200, "2026-12-01"), bill(1, 300, "2026-12-07"), got(250, "2026-12-20"))
        assertEquals(mapOf(1 to 50), LaundryMath.paidByOrder("c", led, listOf(order(1, 300))))
    }

    /** An open order: khata money stays the customer's advance, only its own advance counts. */
    @Test fun openOrderSaysOnlyItsOwnAdvance() {
        val led = listOf(got(500, "2026-12-10"))
        val o = order(1, 300, OrderStatus.READY)
        assertEquals(0, LaundryMath.paidNow(o, led, listOf(o)))
    }

    /** The bill PDF and its QR: Super Star's #022 is paid, and so is an order paid in the khata later. */
    @Test fun theBillSaysPaid() {
        fun receipt(led: List<LedgerEntry>, o: Order) = BillReceipt.of(
            SeedData.state().copy(orders = listOf(o), ledger = led, customers = listOf(Customer("c", "Asha", "9876543210", "", 0, "", 0))), o)
        val before = receipt(listOf(got(600, "2026-12-10"), bill(1, 600, "2026-12-15")), order(1, 600))
        assertEquals("Paid in full", before.payStatus); assertEquals(null, before.khata)
        val after = receipt(listOf(bill(1, 600, "2026-12-15"), got(600, "2026-12-20")), order(1, 600))
        assertEquals("Paid in full", after.payStatus); assertEquals(null, after.khata)
        val part = receipt(listOf(bill(1, 600, "2026-12-15"), got(200, "2026-12-20")), order(1, 600))
        assertEquals("Paid ₹200 · to pay ₹400", part.payStatus)
        val none = receipt(listOf(bill(1, 600, "2026-12-15")), order(1, 600))
        assertEquals("To pay ₹600", none.payStatus)
    }
}
