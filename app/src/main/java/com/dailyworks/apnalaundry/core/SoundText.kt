package com.dailyworks.apnalaundry.core

import java.text.Normalizer

/**
 * Words compared by how they sound, whatever letters they are written in: a name saved as "Rakesh"
 * is found when the voice note came back as "राकेश" or "ராகேஷ", and "Rakish" is close to it.
 * Pure, unit-tested.
 */
object SoundText {
    // The Indian scripts' Unicode blocks (Devanagari … Malayalam) share one layout, 0x80 apart:
    // the same place in each block is the same sound, so one table reads all nine.
    private const val FIRST = 0x0900
    private const val LAST = 0x0D7F

    private val VOWELS = mapOf(
        0x05 to "a", 0x06 to "aa", 0x07 to "i", 0x08 to "ii", 0x09 to "u", 0x0A to "uu", 0x0B to "ri",
        0x0E to "e", 0x0F to "e", 0x10 to "ai", 0x11 to "o", 0x12 to "o", 0x13 to "o", 0x14 to "au",
    )
    private val CONSONANTS = mapOf(
        0x15 to "k", 0x16 to "kh", 0x17 to "g", 0x18 to "gh", 0x19 to "n", 0x1A to "ch", 0x1B to "chh", 0x1C to "j", 0x1D to "jh", 0x1E to "n",
        0x1F to "t", 0x20 to "th", 0x21 to "d", 0x22 to "dh", 0x23 to "n", 0x24 to "t", 0x25 to "th", 0x26 to "d", 0x27 to "dh", 0x28 to "n", 0x29 to "n",
        0x2A to "p", 0x2B to "ph", 0x2C to "b", 0x2D to "bh", 0x2E to "m", 0x2F to "y", 0x30 to "r", 0x31 to "r", 0x32 to "l", 0x33 to "l", 0x34 to "l",
        0x35 to "v", 0x36 to "sh", 0x37 to "sh", 0x38 to "s", 0x39 to "h",
        0x58 to "k", 0x59 to "kh", 0x5A to "g", 0x5B to "j", 0x5C to "r", 0x5D to "r", 0x5E to "ph", 0x5F to "y",
    )
    private val SIGNS = mapOf(
        0x3E to "aa", 0x3F to "i", 0x40 to "ii", 0x41 to "u", 0x42 to "uu", 0x43 to "ri", 0x45 to "e", 0x46 to "e", 0x47 to "e", 0x48 to "ai",
        0x49 to "o", 0x4A to "o", 0x4B to "o", 0x4C to "au",
    )
    private const val VIRAMA = 0x4D
    private const val NUKTA = 0x3C

    private fun place(c: Char?): Int = if (c != null && c.code in FIRST..LAST) (c.code - FIRST) % 0x80 else -1

    fun isIndian(c: Char): Boolean = c.code in FIRST..LAST

    /** In small English letters: "राकेश" → "raakesh". Digits of any script become 0-9. */
    fun latin(text: String): String {
        val s = Normalizer.normalize(text, Normalizer.Form.NFC)
        val out = StringBuilder()
        for (i in s.indices) {
            val c = s[i]
            val p = place(c)
            if (p < 0) { out.append(if (c.isDigit()) Character.digit(c, 10).toString() else c.lowercase()); continue }
            var next = place(s.getOrNull(i + 1))
            when {
                p in CONSONANTS -> {
                    var sound = CONSONANTS.getValue(p)
                    if (next == NUKTA) {
                        if (p == 0x21 || p == 0x22) sound = "r" // ड़ ढ़
                        next = place(s.getOrNull(i + 2))
                    }
                    out.append(sound)
                    // A consonant carries an "a" unless a vowel sign or a joiner follows, or the word ends.
                    if (next >= 0 && next !in SIGNS && next != VIRAMA) out.append('a')
                }
                p in VOWELS -> out.append(VOWELS.getValue(p))
                p in SIGNS -> out.append(SIGNS.getValue(p))
                p == 0x01 || p == 0x02 || p == 0x70 -> out.append('n') // nasal dots, Gurmukhi tippi
                p in 0x66..0x6F -> out.append(p - 0x66)
                c.code in 0x0D7A..0x0D7F -> out.append("nnrllk"[c.code - 0x0D7A]) // Malayalam chillu letters
                p == 0x4E -> out.append('t') // Bengali khanda ta
            }
        }
        return out.toString()
    }

    /** The sound of a word (or words, joined): long / short vowels, sh / s, w / v, doubled and breathy letters fall together. */
    fun key(text: String): String {
        var s = latin(text).filter { it in 'a'..'z' || it in '0'..'9' }
        for ((a, b) in FOLDS) s = s.replace(a, b)
        // The breath after a consonant goes ("Bharat"); an h of its own stays ("Rahul", "सहा").
        s = s.filterIndexed { i, c -> c != 'h' || i == 0 || s[i - 1] in "aeiou" }
        s = s.replace(DOUBLED, "$1")
        return s.replace('C', 'c').replace('y', 'i')
    }

    // Order matters: "chh" before "ch" before the lone "c" of English spellings ("coat").
    private val FOLDS = listOf(
        "chh" to "C", "ch" to "C", "sh" to "s", "ph" to "f", "kh" to "k", "gh" to "g", "jh" to "j", "th" to "t", "dh" to "d", "bh" to "b",
        "w" to "v", "z" to "j", "q" to "k", "x" to "ks", "c" to "k",
        "nb" to "mb", "np" to "mp",
        "ee" to "i", "ii" to "i", "oo" to "u", "uu" to "u", "aa" to "a", "ai" to "e", "ay" to "e", "ei" to "e", "au" to "o", "ou" to "o",
    )
    private val DOUBLED = Regex("(.)\\1+")

    private fun bones(key: String, tamil: Boolean): String {
        val b = key.take(1) + key.drop(1).filterNot { it in "aeiou" }
        // Tamil writes k/g, t/d, p/b and s/ch/j with one letter each.
        return if (!tamil) b else b.map { when (it) { 'g' -> 'k'; 'd' -> 't'; 'b' -> 'p'; 'c', 'j' -> 's'; else -> it } }.joinToString("")
    }

    private fun isTamil(s: String) = s.any { it.code in 0x0B80..0x0BFF }

    /** Do two words sound the same? The consonants must agree, and the vowels nearly. */
    fun same(a: String, b: String): Boolean {
        val x = key(a); val y = key(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (minOf(x.length, y.length) < 3) return false
        val tamil = isTamil(a) || isTamil(b)
        return bones(x, tamil) == bones(y, tamil) && distance(x, y) <= (if (minOf(x.length, y.length) < 5) 1 else if (tamil) 3 else 2)
    }

    fun distance(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val t = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = t
            }
        }
        return d[b.length]
    }
}
