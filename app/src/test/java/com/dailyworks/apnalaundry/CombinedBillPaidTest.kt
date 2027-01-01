package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** Money received in the khata, on no order, counts on the combined bill (1 Jan 2027). Same cases as the backend's laundry-combined-bill.test.js. */
class CombinedBillPaidTest {
    private fun order(id: Int, amt: Int, day: String, status: OrderStatus) = Order(
        id = id, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP, pickupDate = day, pickupTime = "",
        deliveryDate = "", deliveryTime = "", ddAuto = false, status = status, cancelReason = "", fee = 0,
        express = false, exAmt = 0, discount = 0, pre = 0, paid = 0, doneAt = "", doneDate = "", createdOn = day,
        billSent = false, pieces = 0, lines = listOf(OrderLine("wi", "Wash & Iron", "Shirt", 1, amt, amt, 0.0, amt)),
    )
    private val given = order(3, 300, "2026-11-02", OrderStatus.DELIVERED)
    private val open = order(4, 75, "2026-11-03", OrderStatus.RECEIVED)

    /** [got] = what came into the khata, [old] = old baaki in it. */
    private fun money(got: Int, old: Int = 0, vararg picked: Order = arrayOf(given, open)): Triple<String, String, String> {
        fun entry(id: String, kind: LedgerKind, amt: Int, ref: Int? = null) =
            LedgerEntry(id, "c", "2026-11-04", "", 1L, kind, amt, PayMethod.NONE, PayTag.NONE, 0, 0, 0, ref, "")
        val state = SeedData.state().copy(
            orders = listOf(given, open), customers = listOf(Customer("c", "Vijay", "9876543210", "", 0, "", 0)),
            ledger = listOf(entry("b", LedgerKind.BILL, 300, 3), entry("o", LedgerKind.OLD, old), entry("g", LedgerKind.GOT, got)),
        )
        return CombinedBill.receipt(state, "c", picked.toList(), "", showItems = false).let { r -> Triple(r.paid, r.due, r.rows.joinToString { it.tag.label }) }
    }

    @Test fun nothingReceived() = assertEquals(Triple("", "₹375", "₹300 due, In progress"), money(0))
    @Test fun theOldestOrderIsPaidFirst() = assertEquals(Triple("₹250", "₹125", "₹50 due, In progress"), money(250))
    @Test fun anOlderOrderThatIsNotOnTheBill() = assertEquals(Triple("", "₹75", "In progress"), money(250, 0, open))
    @Test fun moreThanAllOrders() = assertEquals(Triple("₹375", "₹0", "Paid, Paid · not delivered"), money(500))
    @Test fun oldBaakiIsPaidFirst() = assertEquals(Triple("₹150", "₹225", "₹150 due, In progress"), money(250, 100))
}
