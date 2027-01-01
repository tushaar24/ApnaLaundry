package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** An order moved back from Delivered: money taken at the first delivery counts once (app test suite, 1 Jan 2027). */
class MovedBackOrderTest {
    private var t = 0L
    private fun entry(kind: LedgerKind, amt: Int, tag: PayTag = PayTag.NONE, ref: Int? = null, cover: Int = 0, toOld: Int = 0, toAdv: Int = 0) =
        LedgerEntry("e${t++}", "c", "2027-01-01", "", t, kind, amt, if (kind == LedgerKind.GOT) PayMethod.CASH else PayMethod.NONE, tag, cover, toOld, toAdv, ref, "")

    private fun order(id: Int, amt: Int, status: OrderStatus, pre: Int = 0, paid: Int = 0, discount: Int = 0) = Order(
        id = id, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP,
        pickupDate = "2027-01-01", pickupTime = "", deliveryDate = "", deliveryTime = "",
        ddAuto = false, status = status, cancelReason = "", fee = 0, express = false, exAmt = 0, discount = discount,
        pre = pre, paid = paid, doneAt = "", doneDate = "", createdOn = "2027-01-01", billSent = false, pieces = 0,
        lines = if (amt > 0) listOf(OrderLine("wi", "Wash & Iron", "Shirt", 1, amt, amt, 0.0, amt)) else emptyList(),
    )

    @Test fun partPaidThenMovedBackAsksForTheRest() {
        // ₹500, ₹200 taken at delivery, moved back to Ready: pre = 200, the bill entry is gone.
        val o = order(1, 500, OrderStatus.READY, pre = 200)
        val led = listOf(entry(LedgerKind.GOT, 200, PayTag.DELIVER, 1, cover = 200))
        assertEquals(300, LaundryMath.balance("c", led, listOf(o)))
        val old = LaundryMath.balance("c", led, listOf(o), exceptOrder = 1)
        assertEquals(0, old)
        assertEquals(300, LaundryMath.deliverAllocation(500, 200, old, 300).cover)
        assertEquals(0, LaundryMath.deliverAllocation(500, 200, old, 300).newBalance)
    }

    @Test fun fullyPaidThenMovedBackIsAllClear() {
        val o = order(1, 500, OrderStatus.READY, pre = 500)
        val led = listOf(entry(LedgerKind.GOT, 500, PayTag.DELIVER, 1, cover = 500))
        val old = LaundryMath.balance("c", led, listOf(o), exceptOrder = 1)
        assertFalse(LaundryMath.deliveryNeedsPayment(500, 500, old))
        assertEquals(0, LaundryMath.deliverAllocation(500, 500, old, 0).newBalance)
    }

    @Test fun whatWentToOldBaakiAndAdvanceStaysInTheKhata() {
        // Old baaki ₹100, a ₹500 bill, ₹700 taken: 500 bill, 100 old baaki, 100 advance. Then moved back.
        val o = order(1, 500, OrderStatus.READY, pre = 500)
        val led = listOf(entry(LedgerKind.OLD, 100), entry(LedgerKind.GOT, 700, PayTag.DELIVER, 1, cover = 500, toOld = 100, toAdv = 100))
        assertEquals(-100, LaundryMath.balance("c", led, listOf(o), exceptOrder = 1))
        assertEquals(-100, LaundryMath.balance("c", led, listOf(o)))
    }

    @Test fun deliveredAgainShowsWhatWasReallyPaid() {
        // First delivery took ₹200; delivered again into the khata: ₹200 paid of ₹500, not ₹400.
        val first = entry(LedgerKind.GOT, 200, PayTag.DELIVER, 1, cover = 200)
        val bill = entry(LedgerKind.BILL, 500, ref = 1)
        val o = order(1, 500, OrderStatus.DELIVERED, pre = 200, paid = 200)
        val led = listOf(first, bill)
        assertEquals(200, LaundryMath.paidShown(o, led, listOf(o)))
        assertEquals(200, LaundryMath.paidBeforeBill(bill, led, listOf(o)))
    }

    @Test fun anotherOrdersMoneyIsNotThisOnes() {
        // Order 2 was paid and moved back; order 1 goes to the khata: it isn't paid by order 2's money.
        val two = entry(LedgerKind.GOT, 300, PayTag.DELIVER, 2, cover = 300)
        val bill = entry(LedgerKind.BILL, 300, ref = 1)
        val orders = listOf(order(1, 300, OrderStatus.DELIVERED), order(2, 300, OrderStatus.READY, pre = 300))
        assertEquals(0, LaundryMath.paidShown(orders[0], listOf(two, bill), orders))
    }

    @Test fun moneyTakenAtTheDeliveryItselfIsNotPaidBefore() {
        val bill = entry(LedgerKind.BILL, 500, ref = 1)
        val got = entry(LedgerKind.GOT, 500, PayTag.DELIVER, 1, cover = 500)
        val o = order(1, 500, OrderStatus.DELIVERED, paid = 500)
        assertEquals(0, LaundryMath.paidBeforeBill(bill, listOf(bill, got), listOf(o)))
    }

    @Test fun aDiscountNeverMakesABillNegative() {
        // A pickup with ₹50 off and no clothes counted yet, and ₹150 off clothes of ₹100.
        val pickup = order(1, 0, OrderStatus.CREATED, discount = 50)
        assertEquals(0, LaundryMath.amtOf(pickup))
        assertEquals(0, LaundryMath.balance("c", emptyList(), listOf(pickup)))
        assertEquals(0, LaundryMath.amtOf(order(2, 100, OrderStatus.READY, discount = 150)))
        assertEquals(50, LaundryMath.amtOf(order(3, 100, OrderStatus.READY, discount = 50)))
    }
}
