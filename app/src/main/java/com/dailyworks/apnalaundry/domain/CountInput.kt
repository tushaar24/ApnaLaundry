package com.dailyworks.apnalaundry.domain

/** Rules for typing a count of clothes in the box between − and +. */
object CountInput {
    const val MAX_DIGITS = 4

    /** What the box shows: 0 is an empty box (with a grey 0), so the first digit typed is the number. */
    fun show(qty: Int): String = if (qty > 0) qty.toString() else ""

    /** Digits only, no leading zeros; null = too long, keep what was there. */
    fun clean(typed: String): String? =
        typed.filter { it in '0'..'9' }.trimStart('0').takeIf { it.length <= MAX_DIGITS }

    fun count(text: String): Int = text.toIntOrNull() ?: 0
}
