package com.dailyworks.apnalaundry.platform

/** Desktop (development only): no photo picker. */
actual object LogoPicker {
    actual fun hasCamera(): Boolean = false
    actual suspend fun pick(camera: Boolean): ByteArray? = null
}
