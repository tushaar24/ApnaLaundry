package com.dailyworks.apnalaundry.domain

/**
 * Finding a cloth in a long rate list on New order (owners, Vishal's report 14 Dec 2026:
 * "staff scroll the whole dry-cleaning list to find an item"). Port twin: web/src/domain/itemSearch.ts.
 *
 * A query matches an item when every word of the query starts a word of the item's name, or
 * appears in it with spaces and punctuation ignored, case-insensitive: "sar" → "Saree",
 * "silk sar" → "Silk Saree", "tshirt" → "T-Shirt", "coat" → "Coat (long)", "blazer 2" → "2 pc Blazer".
 */
object ItemSearch {
    /** The search box shows once a service lists more clothes than this. */
    const val SHOW_FROM = 8

    // Letters, digits and combining marks (the matras of Hindi / Marathi / Tamil names are marks, not letters).
    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c.category.let {
        it == CharCategory.NON_SPACING_MARK || it == CharCategory.COMBINING_SPACING_MARK || it == CharCategory.ENCLOSING_MARK
    }
    private fun squash(s: String) = s.lowercase().filter(::isWordChar)
    // Split on anything that isn't a word character (no \\p{…} regex: the same on every platform).
    private fun words(s: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (c in s.lowercase()) {
            if (isWordChar(c)) cur.append(c) else if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    fun matches(name: String, query: String): Boolean {
        val q = words(query)
        if (q.isEmpty()) return true
        val w = words(name)
        val flat = squash(name)
        return q.all { part -> w.any { it.startsWith(part) } || flat.contains(part) } || flat.contains(squash(query))
    }

    /** [items] filtered by [query]; ones already on the order ([keep]) always stay listed. */
    fun <T> filter(items: List<T>, query: String, name: (T) -> String, keep: (T) -> Boolean = { false }): List<T> =
        if (query.isBlank()) items else items.filter { keep(it) || matches(name(it), query) }
}
