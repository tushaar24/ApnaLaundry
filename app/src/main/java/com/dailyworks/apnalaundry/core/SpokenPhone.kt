package com.dailyworks.apnalaundry.core

import java.text.Normalizer

/**
 * Finds the mobile number in what an owner typed or said, in any of the app's languages:
 * "98765 43210", "+91…", "९८७६५४३२१०", "nine eight double seven…", "athhattar double zero ekasath…",
 * "त्र्याण्णव एकोणसाठ एकतीस पन्नास एकोणतीस". The digits are counted here, not by the AI model — it
 * miscounts and turned correct numbers away. Pure, unit-tested.
 */
object SpokenPhone {
    /**
     * [number]: a full 10-digit mobile (the last one said, "no, it's 98…"; [all] = every one). Else
     * [partial]: 7-9 digits that were heard, to complete by hand ("" = none). [rest]: the other words.
     */
    data class Heard(val number: String?, val partial: String, val all: List<String> = listOfNotNull(number), val rest: List<String> = emptyList())

    /** [language] = the app's language code: its number words are tried first. */
    fun find(text: String, language: String = "en"): Heard {
        val tokens = TOKEN.findAll(text).map { it.value }.toList()
        val runs = runs(tokens, language)
        val full = runs.mapNotNull { r -> full(r)?.let { it to r } }
        fun without(r: List<Part>) = tokens.filterIndexed { i, _ -> r.none { i in it.at } }
        full.lastOrNull()?.let { (n, r) -> return Heard(n, "", full.map { it.first }.distinct(), without(r)) }
        val part = runs.lastOrNull { r -> r.digits().let { it.length in 7..9 && it[0] in '6'..'9' } }
        return if (part != null) Heard(null, part.digits(), rest = without(part)) else Heard(null, "", rest = tokens)
    }

    /** Digits an app field or the model gave: "+91 98765 43210" → "9876543210"; null when it isn't a mobile number. */
    fun tenDigits(raw: String): String? {
        val d = raw.mapNotNull { if (it.isDigit()) Character.digit(it, 10) else null }.joinToString("")
        return d.length.let { if (it >= 10) PhoneInput.normalize(d) else "" }.takeIf { isMobile(it) && (d.length == 10 || d.endsWith(it)) }
    }

    private fun isMobile(s: String) = s.length == 10 && s[0] in '6'..'9'

    /** One spoken or written piece of a number: its [digits], the words it came from, and whether it was a clear one. */
    private class Part(val digits: String, val at: IntRange, val sure: Boolean, val written: Boolean = false)

    private fun List<Part>.digits() = joinToString("") { it.digits }

    /** The number in one unbroken run of number words / digits. */
    private fun full(run: List<Part>): String? {
        run.firstNotNullOfOrNull { tenDigits(it.digits) }?.let { return it } // written as one number
        tenDigits(run.digits())?.let { return it }
        // Something said right before or after it ("… 98 76 54 32 10, 3 shirt"): the stretch that is exactly 10
        // digits — not starting on a word that only resembles a number (a name), if there's a choice.
        val stretches = run.indices.mapNotNull { from ->
            var s = ""
            for (i in from until run.size) {
                s += run[i].digits
                if (s.length >= 10) break
            }
            if (isMobile(s)) run[from].sure to s else null
        }
        return (stretches.firstOrNull { it.first } ?: stretches.firstOrNull())?.second
    }

    // \p{Nd}, not \d: digits of every script (९८७…) on every Java.
    private val TOKEN = Regex("\\p{Nd}+|[\\p{L}\\p{M}\\u200c\\u200d]+")

    private fun runs(tokens: List<String>, language: String): List<List<Part>> {
        val out = mutableListOf<List<Part>>()
        var run = mutableListOf<Part>()
        var times = 1
        var timesAt = -1
        fun end() { if (run.isNotEmpty()) out += run; run = mutableListOf(); times = 1 }
        fun add(d: String, at: IntRange, sure: Boolean, written: Boolean) {
            run += Part(if (times > 1 && d.length == 1) d.repeat(times) else d, if (times > 1) timesAt..at.last else at, sure, written)
            times = 1
        }
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t[0].isDigit()) {
                val d = t.map { Character.digit(it, 10) }.joinToString("")
                // A nearly whole number, then "4 shirt": the 4 is a count, not its last digit.
                if (d.length == 1 && run.lastOrNull()?.let { it.written && it.digits.length >= 7 } == true) end()
                add(d, i..i, sure = true, written = true)
                i++; continue
            }
            val repeat = REPEAT[SoundText.key(t)]
            if (repeat != null) { times = repeat; timesAt = i; i++; continue }
            // "sixty nine", "தொண்ணூற்று எட்டு": two words for one number before one word.
            val two = tokens.getOrNull(i + 1)?.takeIf { !it[0].isDigit() }?.let { value(listOf(t, it), language) }
            val n = two ?: value(listOf(t), language)
            if (n == null) { end(); i++; continue }
            val last = if (two != null) i + 1 else i
            add(n.first.toString(), i..last, n.second, written = false)
            i = last + 1
        }
        end()
        return out
    }

    private val REPEAT = listOf("double" to 2, "dabal" to 2, "dubal" to 2, "dabbal" to 2, "triple" to 3, "tripal" to 3, "tribal" to 3)
        .associate { SoundText.key(it.first) to it.second }

    // Little words that only sound like a number ("phone no 98…").
    private val NOT_NUMBERS = setOf("no", "at", "to", "for", "so", "be", "car", "chat", "sat", "she", "sir")
    // "Rameshbhai" said apart: भाई, ભાઈ sound like બે (2).
    private val BHAI = setOf("bhai", "bhaai", "bhaaii", "ben")

    /** [spelled]: as written (সাত 7 and ষাট 60 sound alike here); [exact]: by sound. */
    private class Words(val spelled: Map<String, Int>, val exact: Map<String, Int>, val phrases: Set<String>)

    private fun table(words: List<Pair<String, Int>>): Words {
        val m = LinkedHashMap<String, Int>()
        val clash = mutableSetOf<String>()
        for ((w, n) in words) {
            val k = strict(w)
            if (m.getOrPut(k) { n } != n) clash += k
        }
        clash.forEach { m.remove(it) }
        return Words(words.associate { written(it.first) to it.second }, m, words.filter { ' ' in it.first }.map { strict(it.first) }.toSet())
    }

    private fun written(w: String) = Normalizer.normalize(w.lowercase(), Normalizer.Form.NFC)

    /** The sound, but keeping th apart from t: साठ (60) isn't सात (7). */
    private fun strict(w: String): String = SoundText.latin(w).let { l -> SoundText.key(l) + if (l.trim().endsWith("th")) "h" else "" }

    /** Without any h but a last one: "athhattar", "athahattar" and "अठहत्तर" differ in where they put it. */
    private fun bare(k: String) = k.take(1) + k.drop(1).dropLast(1).replace("h", "").replace(Regex("(.)\\1+"), "$1") + k.drop(1).takeLast(1)

    private val english: Words by lazy {
        val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
            "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
        val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        val written = ones.mapIndexed { n, w -> w to n } +
            tens.flatMapIndexed { t, w -> listOf(w to (t + 2) * 10) + (1..9).map { u -> "$w ${ones[u]}" to (t + 2) * 10 + u } }
        // The same words in an Indian script: नाइन, सेवन, ज़ीरो.
        val heard = listOf("jiro" to 0, "van" to 1, "tu" to 2, "thri" to 3, "phor" to 4, "faiv" to 5, "siks" to 6, "sevan" to 7, "et" to 8, "nain" to 9, "naain" to 9)
        table(written + heard)
    }
    private val indian: Map<String, Words> by lazy {
        NumberWords.BY_LANGUAGE.mapValues { (_, all) -> table(all.split(";").flatMapIndexed { n, ways -> ways.split("|").map { it to n } }) }
    }

    private fun languagesOf(word: String, language: String): List<String> {
        val c = word.firstOrNull { SoundText.isIndian(it) }?.code ?: return (listOf(language) + listOf("hi", "mr", "gu")).filter { it in NumberWords.BY_LANGUAGE }.distinct()
        return when ((c - 0x0900) / 0x80) {
            0 -> if (language == "mr") listOf("mr", "hi") else listOf("hi", "mr")
            1 -> listOf("bn"); 2 -> listOf("pa"); 3 -> listOf("gu"); 4 -> listOf("or"); 5 -> listOf("ta"); 6 -> listOf("te"); 7 -> listOf("kn"); else -> listOf("ml")
        }
    }

    /** The number a word (or two) says, and whether it was spelled as we know it (else: the closest one). */
    private fun value(words: List<String>, language: String): Pair<Int, Boolean>? {
        val w = words.joinToString(" ")
        if (words.size == 1 && (w.lowercase() in NOT_NUMBERS || SoundText.latin(w) in BHAI)) return null
        val k = strict(w)
        val tables = listOf(english) + languagesOf(w, language).map { indian.getValue(it) }
        tables.firstNotNullOfOrNull { it.spelled[written(w)] }?.let { return it to true }
        if (words.size > 1) return tables.firstNotNullOfOrNull { t -> t.exact[k]?.takeIf { k in t.phrases } }?.let { it to true }
        tables.firstNotNullOfOrNull { it.exact[k] }?.let { return it to true }
        // A rough spelling ("athhattar", "unansath"): the one closest number word, never a guess between two.
        val b = bare(k)
        if (b.length < 5) return null
        val far = if (b.length >= 7) 2 else 1
        for (t in tables) {
            val near = t.exact.entries.filter { it.key !in t.phrases }.map { it.value to SoundText.distance(bare(it.key), b) }.filter { it.second <= far }
            val best = near.minOfOrNull { it.second } ?: continue
            near.filter { it.second == best }.map { it.first }.distinct().singleOrNull()?.let { return it to false }
        }
        return null
    }
}
