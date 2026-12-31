package com.dailyworks.apnalaundry.core

import kotlin.math.abs
import kotlin.math.roundToLong

/** Indian-grouped rupee formatting: ₹1,25,000. Port of the Android app's core/Money. */
object Money {
    fun grouping(value: Long): String {
        val neg = value < 0
        var s = abs(value).toString()
        if (s.length > 3) {
            val head = s.substring(0, s.length - 3)
            val tail = s.substring(s.length - 3)
            val chunks = head.reversed().chunked(2).map { it.reversed() }.reversed()
            s = chunks.joinToString(",") + "," + tail
        }
        return (if (neg) "-" else "") + s
    }

    /** ₹ with the absolute value, Indian-grouped (callers prepend +/− as needed). */
    fun rupees(value: Int): String = "₹" + grouping(abs(value).toLong())
    fun rupees(value: Long): String = "₹" + grouping(abs(value))
    fun rupees(value: Double): String = "₹" + grouping(abs(value).roundToLong())

    /** ₹ with paise, for GST lines: ₹1,234.56 (absolute value). */
    fun paise(p: Long): String = "₹" + grouping(abs(p) / 100) + "." + (abs(p) % 100).toString().padStart(2, '0')

    /** Compact form for charts: 2.3k, 980. */
    fun short(value: Int): String =
        if (value >= 1000) {
            val tenths = (value / 100.0).roundToLong()
            val t = if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
            "${t}k"
        } else value.toString()
}
