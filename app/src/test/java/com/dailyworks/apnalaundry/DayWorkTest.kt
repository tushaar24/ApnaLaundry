package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.SeedData
import com.dailyworks.apnalaundry.domain.DayWork
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.OrderStatus.CANCELLED
import com.dailyworks.apnalaundry.domain.OrderStatus.CREATED
import com.dailyworks.apnalaundry.domain.OrderStatus.DELIVERED
import com.dailyworks.apnalaundry.domain.OrderStatus.READY
import com.dailyworks.apnalaundry.domain.OrderStatus.RECEIVED
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.widget.WidgetDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The day's numbers, for the Orders screen and the home screen widget. */
class DayWorkTest {
    private val today = "2027-01-02"
    private fun order(id: Int, status: OrderStatus, taken: String = today, give: String = "", pickupAt: String = "", giveAt: String = "", express: Boolean = false) = Order(
        id = id, custId = "c$id", pickup = Route.SHOP, delivery = Route.SHOP, pickupDate = taken, pickupTime = pickupAt, deliveryDate = give, deliveryTime = giveAt,
        ddAuto = false, status = status, cancelReason = "", fee = 0, express = express, exAmt = 0, discount = 0, pre = 0, paid = 0, doneAt = "", doneDate = "",
        createdOn = taken, billSent = false, pieces = 0, lines = emptyList(),
    )
    private fun ids(list: List<DayWork.Job>) = list.map { it.order.id }

    @Test fun counts() {
        val orders = listOf(
            order(1, CREATED), order(2, CREATED, taken = "2027-01-01"), order(3, CREATED, taken = "2027-01-03"), // today, left from yesterday, tomorrow
            order(4, RECEIVED, give = today), order(5, READY, taken = "2026-12-30", give = "2027-01-01"), order(6, READY), // due today, late, no date
            order(7, DELIVERED, give = today), order(8, CANCELLED, give = today), order(9, RECEIVED, give = "2027-01-05"),
        )
        assertEquals(2, DayWork.todo(orders, pickup = true, today, today))
        // 4 due, 5 late, 6 without a date; and 1, 2, 3 (not picked up yet, no date to give) as the Deliveries tab has always counted them.
        assertEquals(6, DayWork.todo(orders, pickup = false, today, today))
        assertEquals(1, DayWork.late(orders, today))
        assertEquals(5, DayWork.taken(orders, today)) // 1, 4, 6, 7, 9: never the cancelled one
        // Another day: only that day's own, nothing left from before.
        assertEquals(1, DayWork.todo(orders, pickup = false, "2027-01-05", today))
    }

    @Test fun nextJobsGoByTheClockAndOneLateOneComesFirst() {
        val orders = listOf(
            order(1, READY, give = today, giveAt = "1:00 PM"), order(2, CREATED, pickupAt = "11:00 AM"), order(3, RECEIVED, give = today),
            order(4, READY, taken = "2026-12-20", give = "2026-12-22"), order(5, RECEIVED, taken = "2026-12-20", give = "2026-12-31"), order(6, READY, taken = "2026-12-20", give = "2026-12-30"),
            order(7, READY), order(8, DELIVERED, give = today), order(9, CREATED, taken = "2027-01-04"),
        )
        assertEquals(listOf(6, 2, 1, 3, 4, 5, 7), ids(DayWork.jobs(orders, 20, today)))
        assertEquals(listOf(6, 2, 1), ids(DayWork.jobs(orders, 3, today)))
        assertTrue(DayWork.jobs(orders, 1, today)[0].late)
    }

    /** A big shop that never marks what it gave: today's work is still on top, and every order is there once. */
    @Test fun aBigShop() {
        val old = (1..1000).map { order(it, READY, taken = "2026-11-01", give = "2026-11-%02d".format(1 + it % 28)) }
        val now = (2001..2012).map { order(it, READY, give = today, giveAt = "${1 + it % 11}:00 PM") }
        val jobs = DayWork.jobs(old + now, 5000, today)
        assertEquals(1012, ids(jobs).toSet().size); assertEquals(1012, jobs.size)
        assertEquals(now.map { it.id }.toSet(), ids(jobs).drop(1).take(12).toSet())
        assertEquals(1012, DayWork.todo(old + now, pickup = false, today, today))
        assertEquals(1000, DayWork.late(old + now, today))
    }

    @Test fun whatTheWidgetSays() {
        val state = LaundryState(SeedData.shop, emptyList(), emptyList(), ledger = emptyList(), closedDays = emptySet(), orders = listOf(order(41, READY, give = today, giveAt = "1:00 PM"), order(38, RECEIVED, taken = "2026-12-30", give = "2027-01-01")))
        val day = WidgetDay.of(state, ask = true, today = today, now = "10:24 AM")
        assertEquals(listOf(38 to "Late", 41 to "Ready"), day.jobs.map { it.orderId to it.pill })
        assertEquals("#38 · Yesterday, 1 Jan", day.jobs[0].line); assertEquals("#41 · 1:00 PM", day.jobs[1].line)
        assertEquals(listOf(1, 0, 2, 1), listOf(day.orders, day.pickups, day.give, day.late)); assertFalse(day.allDone)
        assertTrue(WidgetDay.of(state.copy(orders = listOf(order(1, DELIVERED, give = today))), ask = true, today = today, now = "").allDone)
    }
}
