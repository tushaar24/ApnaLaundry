package com.dailyworks.apnalaundry.domain

import com.dailyworks.apnalaundry.core.AppDate

/**
 * What a day's work is, for the Orders screen and the home screen widget alike: both count with these rules,
 * so the widget never says another number than the tabs. Pure; "today" is passed in.
 */
object DayWork {
    private val OPEN = listOf(OrderStatus.CREATED, OrderStatus.RECEIVED, OrderStatus.READY)

    /** On that day's list. Ready and delivered orders are past pickup: they live under Deliveries only. */
    fun onDate(o: Order, iso: String, pickup: Boolean): Boolean =
        if (pickup) o.pickupDate == iso && o.status != OrderStatus.READY && o.status != OrderStatus.DELIVERED
        else o.deliveryDate == iso && o.status != OrderStatus.CANCELLED

    fun isTodo(o: Order, pickup: Boolean): Boolean = if (pickup) o.status == OrderStatus.CREATED else o.status in OPEN

    /** Left from earlier: not picked up on its day, not given on its day, or to give with no date. */
    fun pending(orders: List<Order>, pickup: Boolean, today: String = AppDate.TODAY): List<Order> = orders.filter { o ->
        if (pickup) o.status == OrderStatus.CREATED && o.pickupDate < today
        else o.status in OPEN && (o.deliveryDate.isBlank() || o.deliveryDate < today)
    }

    /** The number on the Pickups / Deliveries tab: that day's, and on today also what is left from earlier. */
    fun todo(orders: List<Order>, pickup: Boolean, iso: String, today: String = AppDate.TODAY): Int =
        orders.count { onDate(it, iso, pickup) && isTodo(it, pickup) } + if (iso == today) pending(orders, pickup, today).size else 0

    /** Orders of the day: by the order's own date (pickup / drop-off), never a cancelled one. */
    fun taken(orders: List<Order>, iso: String): Int = orders.count { it.pickupDate == iso && it.status != OrderStatus.CANCELLED }

    /** Given late: past its date and still here. An order without a date is not late. */
    fun late(orders: List<Order>, today: String = AppDate.TODAY): Int = pending(orders, pickup = false, today).count { it.deliveryDate.isNotBlank() }

    /** One thing to do next. */
    data class Job(val order: Order, val pickup: Boolean, val late: Boolean)

    /**
     * What to do next, each order once: one that is late (ready ones first, then the latest date), today's by the
     * clock, then the other late ones, then ready ones nobody gave a date. A shop that never marks what it gave has
     * hundreds of "late" orders: today's work must not end up below them.
     */
    fun jobs(orders: List<Order>, limit: Int, today: String = AppDate.TODAY): List<Job> {
        val pickups = orders.filter { it.status == OrderStatus.CREATED }
        val give = orders.filter { it.status == OrderStatus.RECEIVED || it.status == OrderStatus.READY }
        val late = (pickups.filter { it.pickupDate < today }.map { Job(it, pickup = true, late = true) } +
            give.filter { it.deliveryDate.isNotBlank() && it.deliveryDate < today }.map { Job(it, pickup = false, late = true) })
            .sortedWith(compareByDescending<Job> { it.order.status == OrderStatus.READY }.thenByDescending { if (it.pickup) it.order.pickupDate else it.order.deliveryDate }.thenByDescending { it.order.id })
        val now = (pickups.filter { it.pickupDate == today }.map { Job(it, pickup = true, late = false) } +
            give.filter { it.deliveryDate == today }.map { Job(it, pickup = false, late = false) })
            .sortedWith(compareBy<Job> { clock(it) }.thenByDescending { it.order.express }.thenBy { it.order.id })
        val waiting = give.filter { it.status == OrderStatus.READY && it.deliveryDate.isBlank() }.sortedByDescending { it.id }.map { Job(it, pickup = false, late = false) }
        return (late.take(1) + now + late.drop(1) + waiting).take(limit)
    }

    /** "13:00" to sort by; no time = after those with one. */
    private fun clock(j: Job): String = (if (j.pickup) j.order.pickupTime else j.order.deliveryTime).trim().let { AppDate.to24h(it).ifEmpty { "99" } }
}
