package com.dailyworks.apnalaundry.domain

/**
 * "Home pickup" on the Orders screen (1.0.33): every order whose clothes we collect, or collected, from
 * the customer's home. All dates and every status but cancelled — a ready or delivered order has left the
 * Pickups tab, but was still picked up from home. Newest pickup first.
 */
object HomePickups {
    fun of(orders: List<Order>): List<Order> = orders
        .filter { it.pickup == Route.HOME && it.status != OrderStatus.CANCELLED }
        .sortedWith(compareByDescending<Order> { it.pickupDate }.thenByDescending { it.id })

    /** The same list cut into months ("2026-12" → its orders), newest month first. */
    fun byMonth(orders: List<Order>): Map<String, List<Order>> = of(orders).groupBy { it.pickupDate.take(7) }
}
