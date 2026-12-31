package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.data.sync.BillStart
import com.dailyworks.apnalaundry.domain.*
import com.dailyworks.apnalaundry.ui.Selectors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** The backend's rule for the same shop (laundry-order-numbers.test.js, "next"): keep the two the same. */
    @Test fun aPhonesOwnSeriesIsNotGoneOnFrom() {
        assertEquals("2842", Selectors.nextSerial(state(order(1, "2841"), order(2, "B-9101")), listOf("B")))
        assertEquals("2842", Selectors.nextSerial(state(order(1, "2841", "2026-12-27"), order(2, "B-101")), listOf("B")))
        assertEquals("B-103", Selectors.nextSerial(state(order(1, "B-102"))))
        assertEquals("KC12682", Selectors.nextSerial(state(order(1, "KC12681"))))
        assertEquals("0100", Selectors.nextSerial(state(order(1, "0099"))))
        assertEquals("2", Selectors.nextSerial(state(order(1, "900", "2026-12-27"), order(2, "1"))))
    }

    /** The backend's "a series the owner begins" and "starts": the same cases. */
    @Test fun aSeriesTheOwnerBeginsGoesOn() {
        val old = arrayOf(order(1, "1429"), order(2, "1428"))
        val day = "2026-12-28"
        val le = BillStart("LE2-001", day, 1)
        assertTrue(Selectors.startsSeries("LE2-001", state(*old), "1430", day))
        assertEquals("LE2-002", Selectors.nextSerial(state(*old, order(3, "LE2-001")), start = le))
        assertEquals("LE2-003", Selectors.nextSerial(state(*old, order(3, "LE2-001"), order(4, "LE2-002"), order(5, "1430")), start = le))
        assertEquals("003", Selectors.nextSerial(state(*old, order(3, "002")), start = BillStart("002", day, 1)))
        assertEquals("1430", Selectors.nextSerial(state(*old), start = le))
        assertEquals("LE2-008", Selectors.nextSerial(state(*old, order(3, "LE2-001"), order(4, "LE2-007", "2026-12-29")), start = le))
        assertFalse(Selectors.startsSeries("1430", state(*old), "1430", day))
        assertFalse(Selectors.startsSeries("1205", state(*old, order(3, "1206", "2026-12-20")), "1430", day))
        assertTrue(Selectors.startsSeries("1", state(*old, order(3, "2", "2026-01-01")), "1430", day))
        assertFalse(Selectors.startsSeries("B-500", state(*old), "1430", day, listOf("B")))
        assertFalse(Selectors.startsSeries("Ravi", state(*old), "1430", day))
    }

    @Test fun ownSeriesStartsAt101AndCountsOn() {
        assertEquals(100, Selectors.lastOwn(state(order(1, "2841")), "B"))
        assertEquals(104, Selectors.lastOwn(state(order(1, "B-104"), order(2, "B-103"), order(3, "C-200")), "B"))
    }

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
