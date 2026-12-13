package com.dailyworks.apnalaundry.core

/** What the owner types (or pastes) into a customer's 10-digit mobile field. Pure, unit-tested. */
object PhoneInput {
    /**
     * Digits only. While there are more than 10 digits, a leading "91" (country code) or "0"
     * (trunk prefix) is dropped — up to three times, so "+91 …", "0…", "091…" and "0091…" all
     * end up as the 10-digit number. Then the first 10 digits are kept.
     * Example: "+91 98765 43210" → "9876543210" (not "9198765432").
     */
    fun normalize(raw: String): String {
        var d = raw.filter { it in '0'..'9' }
        repeat(3) {
            if (d.length > 10) {
                d = when {
                    d.startsWith("91") -> d.substring(2)
                    d.startsWith("0") -> d.substring(1)
                    else -> d
                }
            }
        }
        return d.take(10)
    }
}
