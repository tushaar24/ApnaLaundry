package com.dailyworks.apnalaundry.core

/** What the owner types (or pastes) into a customer's 10-digit mobile field. Pure, unit-tested. */
object PhoneInput {
    /**
     * Digits only. A prefix is dropped only when what's left is exactly 10 digits — "+91 …" (12
     * digits), "0…" (11), "091…" (13), "0091…" (14) — so a pasted number keeps the right digits.
     * Anything else keeps its first 10 digits: a real number that starts with 91 (9123…) with one
     * extra digit typed into it is not cut to 9 digits.
     * Example: "+91 98765 43210" → "9876543210" (not "9198765432").
     */
    fun normalize(raw: String, previous: String = ""): String {
        val d = raw.filter { it in '0'..'9' }
        val prefix = PREFIXES.firstOrNull { d.length == it.length + 10 && d.startsWith(it) }
        if (prefix != null) return d.substring(prefix.length)
        // An 11th digit typed into a full number (anywhere in it) is ignored, like a max length:
        // "9123456780" + a "5" typed in the middle stays "9123456780", not "9123455678".
        if (d.length > 10 && previous.length == 10) return previous
        return d.take(10)
    }

    private val PREFIXES = listOf("0091", "091", "91", "0")
}
