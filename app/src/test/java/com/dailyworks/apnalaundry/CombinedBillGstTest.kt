package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** GST on the combined bill (1.0.29): it was in the amounts, but no line showed it. */
class CombinedBillGstTest {
    private fun order(id: Int, amt: Int, on: Boolean = true, pct: Double = 18.0, mode: String = Gst.EXCL) = Order(
        id = id, custId = "c", pickup = Route.SHOP, delivery = Route.SHOP, pickupDate = AppDate.TODAY, pickupTime = "",
        deliveryDate = "", deliveryTime = "", ddAuto = false, status = OrderStatus.RECEIVED, cancelReason = "", fee = 0,
        express = false, exAmt = 0, discount = 0, pre = 0, paid = 0, doneAt = "", doneDate = "", createdOn = AppDate.TODAY,
        billSent = false, pieces = 0, lines = listOf(OrderLine("wi", "Wash & Iron", "Napkin", 1, amt, amt, 0.0, amt)),
        gstOn = on, gstPct = pct, gstMode = mode,
    )
    private fun rows(vararg o: Order) = CombinedBill.gstRows(o.toList()).map { it.label to it.value }

    @Test fun noGstNoRows() = assertEquals(emptyList<Pair<String, String>>(), rows(order(1, 100, on = false)))

    @Test fun taxIsAddedUpOrderByOrder() = assertEquals(
        // 204 + 36.72 = 241 (+0.28), 101 + 18.18 = 119 (−0.18): 360 in all
        listOf("Taxable value" to "₹305.00", "CGST @9%" to "+ ₹27.45", "SGST @9%" to "+ ₹27.45", "Round off" to "+ ₹0.10"),
        rows(order(1, 204), order(2, 101)),
    )

    @Test fun gstAlreadyInThePrice() = assertEquals(
        listOf("Taxable value" to "₹100.00", "CGST @9%" to "+ ₹9.00", "SGST @9%" to "+ ₹9.00"),
        rows(order(1, 118, mode = Gst.INCL)),
    )

    @Test fun someOrdersWithoutGstAndTwoRates() = assertEquals(
        listOf("Taxable value" to "₹200.00", "CGST" to "+ ₹11.50", "SGST" to "+ ₹11.50", "Orders without GST" to "+ ₹50.00"),
        rows(order(1, 100), order(2, 100, pct = 5.0), order(3, 50, on = false)),
    )

    @Test fun theBillShowsItWithAndWithoutItems() {
        val o = order(1, 204)
        val state = SeedData.state().copy(orders = listOf(o), customers = listOf(Customer("c", "Bloom", "9876543210", "", 0, "", 0)))
        val plain = CombinedBill.receipt(state, "c", listOf(o), "", showItems = false)
        val items = CombinedBill.receipt(state, "c", listOf(o), "", showItems = true)
        assertEquals("₹241", plain.total)
        assertEquals(CombinedBill.gstRows(listOf(o)), plain.gst)
        assertEquals(listOf("₹204", "+ ₹37"), items.rows.single().lines.map { it.value })
        assertEquals("GST 18%", items.rows.single().lines.last().label)
    }
}
