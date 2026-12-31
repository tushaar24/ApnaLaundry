package com.dailyworks.apnalaundry.core

/** What the owner types (or pastes) into a 10-digit mobile field. Port of the Android app's core/PhoneInput. */
object PhoneInput {
    /**
     * Digits only. A prefix is dropped only when what's left is exactly 10 digits — "+91 …",
     * "0…", "091…", "0091…". Anything else keeps its first 10 digits; an 11th digit typed into
     * a full number is ignored. Example: "+91 98765 43210" → "9876543210".
     */
    fun normalize(raw: String, previous: String = ""): String {
        val d = raw.filter { it in '0'..'9' }
        val prefix = PREFIXES.firstOrNull { d.length == it.length + 10 && d.startsWith(it) }
        if (prefix != null) return d.substring(prefix.length)
        if (d.length > 10 && previous.length == 10) return previous
        return d.take(10)
    }

    private val PREFIXES = listOf("0091", "091", "91", "0")

    /** A real Indian mobile (6–9 first) or an app-review number (10000000xx). */
    fun isValid(phone: String): Boolean =
        phone.length == 10 && (phone.first() in '6'..'9' || isReviewNumber(phone))

    /** App-review numbers: the backend's own deterministic OTP, no SMS. */
    fun isReviewNumber(phone: String): Boolean = phone.startsWith("10000000")
}
