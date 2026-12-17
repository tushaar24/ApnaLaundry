package com.dailyworks.apnalaundry.core

/** Percent-encodes [s] as UTF-8 for a URL query value (spaces → %20), like Uri.encode on Android. */
fun urlEncode(s: String): String {
    val out = StringBuilder()
    for (b in s.encodeToByteArray()) {
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-_.~!*'()") out.append(ch)
        else out.append('%').append(HEX[c shr 4]).append(HEX[c and 0xF])
    }
    return out.toString()
}

private const val HEX = "0123456789ABCDEF"
