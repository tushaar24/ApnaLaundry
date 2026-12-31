package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.*
import com.dailyworks.apnalaundry.ui.Selectors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Bill numbers: the next one, and whether one is taken (Tumble Dry, 28 Dec 2026: #2841 twice). */
class BillNumberTest {
    private fun order(id: Int, serial: String, day: String = "2026-12-28") = Order(
        id = id, custId = "c$id", pickup = Route.SHOP, delivery = Route.SHOP,
        pickupDate = day, pickupTime = "", deliveryDate = "", deliveryTime = "",
        ddAuto = false, status = OrderStatus.RECEIVED, cancelReason = "", fee = 0, express = false, exAmt = 0, discount = 0,
        pre = 0, paid = 0, doneAt = "", doneDate = "", createdOn = day, billSent = false, pieces = 0,
        lines = emptyList(), serialNo = serial,
    )

    private fun state(vararg orders: Order) = LaundryState(
        shop = Shop(name = "Test", phone = "9876543210", expressPct = 50), services = emptyList(),
        customers = emptyList(), orders = orders.toList(), ledger = emptyList(), closedDays = emptySet(),
    )

    @Test fun theOtherPhonesOrderMovesTheNumberOn() {
        val mine = order(1345, "2840")
        assertEquals("2841", Selectors.nextSerial(state(mine)))
        assertEquals("2842", Selectors.nextSerial(state(mine, order(1296, "2841"))))
    }

    @Test fun aLetterFromTheServerDoesNotStopTheCount() =
        assertEquals("2842", Selectors.nextSerial(state(order(1296, "2841"), order(1346, "2841A"))))

    @Test fun takenByAnotherOrder() {
        val st = state(order(1, "16", "2026-12-04"), order(2, "16"), order(3, ""))
        assertEquals(2, Selectors.orderWithSerial(st, " 16 ")!!.id)
        assertEquals(1, Selectors.orderWithSerial(st, "16", exceptId = 2)!!.id)
        assertEquals(3, Selectors.orderWithSerial(st, "3")!!.id)
        assertNull(Selectors.orderWithSerial(st, "3", exceptId = 3))
        assertNull(Selectors.orderWithSerial(st, "17"))
        assertNull(Selectors.orderWithSerial(st, ""))
    }
}
