package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "Home pickup" filter on the Orders screen (1.0.34). */
class HomePickupsTest {
    private fun order(id: Int, date: String, pickup: Route = Route.HOME, status: OrderStatus = OrderStatus.RECEIVED) = Order(
        id = id, custId = "c", pickup = pickup, delivery = Route.SHOP, pickupDate = date, pickupTime = "",
        deliveryDate = "", deliveryTime = "", ddAuto = false, status = status, cancelReason = "", fee = 0,
        express = false, exAmt = 0, discount = 0, pre = 0, paid = 0, doneAt = "", doneDate = "", createdOn = date,
        billSent = false, pieces = 0, lines = emptyList(),
    )
    private fun ids(vararg o: Order) = HomePickups.of(o.toList()).map { it.id }

    @Test fun shopOrdersAreLeftOut() = assertEquals(listOf(1), ids(order(1, "2026-12-20"), order(2, "2026-12-20", Route.SHOP)))
    @Test fun everyStatusButCancelled() = assertEquals(
        listOf(4, 3, 2, 1),
        ids(
            order(1, "2026-12-20", status = OrderStatus.CREATED), order(2, "2026-12-20"),
            order(3, "2026-12-20", status = OrderStatus.READY), order(4, "2026-12-20", status = OrderStatus.DELIVERED),
            order(5, "2026-12-20", status = OrderStatus.CANCELLED),
        ),
    )
    @Test fun newestPickupFirst() = assertEquals(listOf(1, 3, 2), ids(order(1, "2027-01-01"), order(2, "2026-12-01"), order(3, "2026-12-31")))
    @Test fun cutIntoMonths() = assertEquals(
        listOf("2027-01" to listOf(1), "2026-12" to listOf(3, 2)),
        HomePickups.byMonth(listOf(order(1, "2027-01-01"), order(2, "2026-12-01"), order(3, "2026-12-31"))).map { (m, o) -> m to o.map { it.id } },
    )
}
