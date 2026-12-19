package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.0.26 (Vishal, 19 Dec 2026): no Collect payment sheet when nothing is due, old baaki and
 * advance start off on a new bill, and an advance entered by mistake can be removed.
 */
class KhataFixesTest {
    private var t = 0L
    private fun entry(
        kind: LedgerKind, amt: Int, tag: PayTag = PayTag.NONE, ref: Int? = null,
        cover: Int = 0, toOld: Int = 0, toAdv: Int = 0,
    ) = LedgerEntry(
        "e${t++}", "c", AppDate.TODAY, "", t, kind, amt,
        if (kind == LedgerKind.GOT) PayMethod.CASH else PayMethod.NONE, tag, cover, toOld, toAdv, ref, "",
    )

    private fun order(id: Int, amt: Int, status: OrderStatus = OrderStatus.READY, pre: Int = 0, paid: Int = 0, khataOnBill: Boolean = true) = Order(
        id = id, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP,
        pickupDate = "2026-12-19", pickupTime = "", deliveryDate = "", deliveryTime = "",
        ddAuto = false, status = status, cancelReason = "", fee = 0, express = false, exAmt = 0, discount = 0,
        pre = pre, paid = paid, doneAt = "", doneDate = "", createdOn = "2026-12-19", billSent = false, pieces = 0,
        lines = listOf(OrderLine("wi", "Wash & Iron", "Shirt", 1, amt, amt, 0.0, amt)),
        khataOnBill = khataOnBill,
    )

    private fun balance(orders: List<Order>, ledger: List<LedgerEntry>) = LaundryMath.balance("c", ledger, orders)

    // ---- 1. Collect payment only when something is due ----

    @Test fun paidInAdvanceNeedsNoPayment() {
        assertFalse(LaundryMath.deliveryNeedsPayment(total = 300, prepaid = 300, oldBalance = 0))
    }

    @Test fun khataAdvanceCoveringTheBillNeedsNoPayment() {
        assertFalse(LaundryMath.deliveryNeedsPayment(total = 300, prepaid = 0, oldBalance = -500))
        assertFalse(LaundryMath.deliveryNeedsPayment(total = 300, prepaid = 100, oldBalance = -200)) // exactly covered
    }

    @Test fun somethingLeftAsksForPayment() {
        assertTrue(LaundryMath.deliveryNeedsPayment(total = 300, prepaid = 0, oldBalance = -200)) // ₹100 left
        assertTrue(LaundryMath.deliveryNeedsPayment(total = 300, prepaid = 300, oldBalance = 50)) // old baaki
        assertTrue(LaundryMath.deliveryNeedsPayment(total = 300, prepaid = 0, oldBalance = 0))
    }

    // ---- 2. New bill: old baaki starts off too ----

    @Test fun newOrderDefaults() {
        assertFalse(BillReceipt.khataOnBillDefault(200))  // old baaki
        assertFalse(BillReceipt.khataOnBillDefault(-500)) // advance
        assertTrue(BillReceipt.khataOnBillDefault(0))     // clear khata: no switch, as before
    }

    @Test fun savedOldBaakiChoiceIsKept() {
        val ledger = listOf(entry(LedgerKind.OLD, 200))
        val st = { o: Order -> LaundryState(
            shop = Shop(name = "Test Laundry", phone = "9876543210", expressPct = 50),
            services = emptyList(), customers = listOf(Customer("c", "Ravi", "9123456780", "", 0, "", 0)),
            orders = listOf(o), ledger = ledger, closedDays = emptySet(),
        ) }
        val on = order(2, 300, OrderStatus.RECEIVED, khataOnBill = true)
        assertEquals(200, BillReceipt.of(st(on), on).khata!!.previous)
        val off = on.copy(khataOnBill = false)
        assertNull(BillReceipt.of(st(off), off).khata)
    }

    // ---- 3. Remove an advance entered by mistake ----

    @Test fun khataPaymentAndOldBaakiStillRemovedWhole() {
        assertEquals(KhataRemoval.Kind.WHOLE, KhataRemoval.plan(entry(LedgerKind.OLD, 200), null)!!.kind)
        assertEquals(KhataRemoval.Kind.WHOLE, KhataRemoval.plan(entry(LedgerKind.GOT, 500, PayTag.RECEIVE), null)!!.kind)
        assertNull(KhataRemoval.plan(entry(LedgerKind.BILL, 300, ref = 2), order(2, 300, OrderStatus.DELIVERED)))
    }

    @Test fun billTypedAgainAtDeliveryRemovesWholeAdvance() {
        // ₹300 order paid in advance; at delivery the owner typed ₹300 again → all of it kept as advance.
        val o = order(2, 300, OrderStatus.DELIVERED, pre = 300, paid = 300)
        val pre = entry(LedgerKind.GOT, 300, PayTag.PRE, ref = 2, cover = 300)
        val bill = entry(LedgerKind.BILL, 300, ref = 2)
        val dup = entry(LedgerKind.GOT, 300, PayTag.DELIVER, ref = 2, toAdv = 300)
        assertEquals(-300, balance(listOf(o), listOf(pre, bill, dup)))
        val plan = KhataRemoval.plan(dup, o)!!
        assertEquals(KhataRemoval.Kind.DELIVERY_ADVANCE, plan.kind)
        assertEquals(300, plan.amount)
        assertNull(KhataRemoval.withoutAdvance(dup)) // nothing left: the row goes
        assertEquals(0, balance(listOf(o), listOf(pre, bill)))
    }

    @Test fun partOfDeliveryPaymentKeptAsAdvanceIsTrimmed() {
        // ₹300 bill, got ₹500 at delivery: ₹300 paid the bill, ₹200 kept as advance.
        val o = order(2, 300, OrderStatus.DELIVERED, paid = 300)
        val bill = entry(LedgerKind.BILL, 300, ref = 2)
        val got = entry(LedgerKind.GOT, 500, PayTag.DELIVER, ref = 2, cover = 300, toAdv = 200)
        val plan = KhataRemoval.plan(got, o)!!
        assertEquals(200, plan.amount)
        val trimmed = KhataRemoval.withoutAdvance(got)!!
        assertEquals(300, trimmed.amt); assertEquals(0, trimmed.toAdv); assertEquals(300, trimmed.cover)
        assertEquals(got.id, trimmed.id)
        assertEquals(0, balance(listOf(o), listOf(bill, trimmed)))
    }

    @Test fun deliveryPaymentWithoutAdvanceIsNotRemovable() {
        val o = order(2, 300, OrderStatus.DELIVERED, paid = 300)
        assertNull(KhataRemoval.plan(entry(LedgerKind.GOT, 300, PayTag.DELIVER, ref = 2, cover = 300), o))
    }

    @Test fun paidInAdvanceOnOpenOrderRemoved() {
        val o = order(2, 300, OrderStatus.READY, pre = 300)
        val pre = entry(LedgerKind.GOT, 300, PayTag.PRE, ref = 2, cover = 300)
        assertEquals(0, balance(listOf(o), listOf(pre)))
        val plan = KhataRemoval.plan(pre, o)!!
        assertEquals(KhataRemoval.Kind.PREPAID, plan.kind)
        val after = KhataRemoval.orderWithoutPrepaid(o, plan.amount)
        assertEquals(0, after.pre)
        assertEquals(300, balance(listOf(after), emptyList())) // owes the bill again
        assertTrue(LaundryMath.deliveryNeedsPayment(300, after.pre, 0)) // and delivery asks for it
    }

    @Test fun paidInAdvanceOnDeliveredOrderRemoved() {
        val o = order(2, 300, OrderStatus.DELIVERED, pre = 300, paid = 300)
        val pre = entry(LedgerKind.GOT, 300, PayTag.PRE, ref = 2, cover = 300)
        val bill = entry(LedgerKind.BILL, 300, ref = 2)
        val after = KhataRemoval.orderWithoutPrepaid(o, KhataRemoval.plan(pre, o)!!.amount)
        assertEquals(0, after.pre); assertEquals(0, after.paid)
        assertEquals(300, balance(listOf(after), listOf(bill)))
    }

    @Test fun paidInAdvanceWithoutItsOrderIsNotRemovable() {
        assertNull(KhataRemoval.plan(entry(LedgerKind.GOT, 300, PayTag.PRE, ref = 9, cover = 300), null))
        assertNotNull(KhataRemoval.plan(entry(LedgerKind.GOT, 300, PayTag.PRE, ref = 2, cover = 300), order(2, 300)))
    }
}
