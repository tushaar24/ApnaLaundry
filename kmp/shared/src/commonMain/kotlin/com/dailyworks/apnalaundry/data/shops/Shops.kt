package com.dailyworks.apnalaundry.data.shops

/** iOS port: one shop per phone (no added shops, no staff shops yet). */
data class ShopRef(val id: String, val name: String = "", val staff: Nothing? = null)

sealed interface StaffEvent {
    data class Removed(val shopName: String) : StaffEvent
    data class Added(val ref: ShopRef) : StaffEvent
}
