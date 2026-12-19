package com.dailyworks.apnalaundry.platform

/** Desktop (development only): no phone book. */
actual object PhoneBook {
    actual fun granted(): Boolean = false
    actual suspend fun requestAccess(): Boolean = false
    actual suspend fun entries(): List<Pair<String, String>> = emptyList()
    actual suspend fun pickOne(): Pair<String, List<String>>? = null
}
