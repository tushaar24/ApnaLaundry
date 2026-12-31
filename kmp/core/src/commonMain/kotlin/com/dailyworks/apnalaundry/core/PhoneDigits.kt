package com.dailyworks.apnalaundry.core

/** The phone-book rules of "Choose from contacts" (Android data/PhoneContacts.kt), platform-free. */
object PhoneDigits {
    /** The 10-digit Indian mobile number in [raw] (+91 / 0 / spaces / dashes stripped), or null. */
    fun tenDigits(raw: String): String? {
        val d = raw.filter { it.isDigit() }
        val ten = when {
            d.length == 10 -> d
            d.length == 11 && d.startsWith("0") -> d.drop(1)
            d.length == 12 && d.startsWith("91") -> d.drop(2)
            else -> return null
        }
        return ten.takeIf { it.first() in '6'..'9' }
    }

    /**
     * (name, raw number) rows of the phone book → (name, 10 digits) per mobile number:
     * sorted by name ignoring case, numbers that aren't a 10-digit mobile skipped, each number
     * once (its first name wins), a blank name shown as the number.
     */
    fun contacts(rows: List<Pair<String, String>>): List<Pair<String, String>> {
        val out = LinkedHashMap<String, Pair<String, String>>()
        rows.sortedBy { it.first.lowercase() }.forEach { (rawName, rawPhone) ->
            val phone = tenDigits(rawPhone) ?: return@forEach
            if (phone !in out) out[phone] = rawName.trim().ifEmpty { phone } to phone
        }
        return out.values.toList()
    }
}
