package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The owner's per-bill choice for old baaki / advance (Order.khataOnBill, 1.0.24), the khata
 * New order shows (BillReceipt.previousKhata) and the bill date of an order entered after the fact.
 */
class KhataOnBillTest {
    private var t = 0L
    private fun entry(kind: LedgerKind, amt: Int, tag: PayTag = PayTag.NONE, ref: Int? = null) =
        LedgerEntry("e${t++}", "c", AppDate.TODAY, "", t, kind, amt, if (kind == LedgerKind.GOT) PayMethod.CASH else PayMethod.NONE, tag, 0, 0, 0, ref, "")

    private fun order(id: Int, amt: Int, status: OrderStatus = OrderStatus.RECEIVED, pre: Int = 0, paid: Int = 0, khataOnBill: Boolean = true, billDate: String = "", createdOn: String = "2026-12-16") = Order(
        id = id, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP,
        pickupDate = createdOn, pickupTime = "", deliveryDate = "", deliveryTime = "",
        ddAuto = false, status = status, cancelReason = "", fee = 0, express = false, exAmt = 0, discount = 0,
        pre = pre, paid = paid, doneAt = "", doneDate = "", createdOn = createdOn, billSent = false, pieces = 0,
        lines = listOf(OrderLine("wi", "Wash & Iron", "Shirt", 1, amt, amt, 0.0, amt)),
        khataOnBill = khataOnBill, billDate = billDate,
    )

    private fun state(orders: List<Order>, ledger: List<LedgerEntry>) = LaundryState(
        shop = Shop(name = "Test Laundry", phone = "9876543210", expressPct = 50, upiId = "testlaundry@okaxis"),
        services = emptyList(),
        customers = listOf(Customer("c", "Ravi", "9123456780", "", 0, "", 0)),
        orders = orders, ledger = ledger, closedDays = emptySet(),
    )

    @Test fun oldBaakiOnTheBillByDefault() {
        val o = order(2, 300)
        val st = state(listOf(o), listOf(entry(LedgerKind.OLD, 200)))
        val r = BillReceipt.of(st, o)
        assertNotNull(r.khata)
        assertEquals(200, r.khata!!.previous)
        assertEquals(500, r.khata!!.toPayAmount)
        assertEquals("₹500", r.upi!!.amount)
        assertEquals(200, BillReceipt.previousKhata(st, "c", o))
    }

    @Test fun oldBaakiLeftOffTheBill() {
        val o = order(2, 300, khataOnBill = false)
        val st = state(listOf(o), listOf(entry(LedgerKind.OLD, 200)))
        val r = BillReceipt.of(st, o)
        assertNull(r.khata)
        assertEquals("To pay ₹300", r.payStatus)
        // the QR asks for this bill only
        assertEquals("₹300", r.upi!!.amount)
    }

    @Test fun advanceOnTheBillAndLeftOff() {
        val ledger = listOf(entry(LedgerKind.GOT, 500, PayTag.RECEIVE))
        val on = order(2, 300)
        val rOn = BillReceipt.of(state(listOf(on), ledger), on)
        assertEquals(-500, rOn.khata!!.previous)
        assertEquals(0, rOn.khata!!.toPayAmount)
        assertEquals("Advance left ₹200", rOn.khata!!.advanceLeft)
        val off = on.copy(khataOnBill = false)
        assertNull(BillReceipt.of(state(listOf(off), ledger), off).khata)
    }

    @Test fun newOrderSeesTheWholeKhata() {
        // an open order of ₹100 + old baaki ₹50 − advance payment ₹20
        val other = order(1, 100)
        val st = state(listOf(other), listOf(entry(LedgerKind.OLD, 50), entry(LedgerKind.GOT, 20, PayTag.RECEIVE)))
        assertEquals(130, BillReceipt.previousKhata(st, "c", null))
    }

    @Test fun editShowsTheSameFigureAsTheBill() {
        // a prepaid open order and a delivered one: New order's figure = the bill's "previous"
        val prepaid = order(2, 300, pre = 100)
        val delivered = order(3, 400, status = OrderStatus.DELIVERED, paid = 150)
        val ledger = listOf(
            entry(LedgerKind.OLD, 200),
            entry(LedgerKind.GOT, 100, PayTag.PRE, ref = 2),
            entry(LedgerKind.BILL, 400, ref = 3),
            entry(LedgerKind.GOT, 150, PayTag.DELIVER, ref = 3),
        )
        val st = state(listOf(prepaid, delivered), ledger)
        for (o in listOf(prepaid, delivered)) {
            assertEquals(BillReceipt.of(st, o).khata?.previous ?: 0, BillReceipt.previousKhata(st, "c", o))
        }
    }

    @Test fun billCarriesTheBillDate() {
        val o = order(2, 300, billDate = "2026-12-12", createdOn = "2026-12-16")
        val r = BillReceipt.of(state(listOf(o), emptyList()), o)
        assertEquals(AppDate.plain("2026-12-12"), r.date)
        assertEquals(AppDate.dmy("2026-12-12"), r.createdAt)
        val plain = o.copy(billDate = "")
        assertEquals(AppDate.plain("2026-12-16"), BillReceipt.of(state(listOf(plain), emptyList()), plain).date)
    }
}
