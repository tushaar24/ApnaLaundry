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

/** Percent-decoding (and `+` → space), the reverse of [urlEncode]. */
fun urlDecode(s: String): String {
    val out = ArrayList<Byte>(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c == '%' && i + 2 < s.length && s.substring(i + 1, i + 3).toIntOrNull(16) != null -> {
                out.add(s.substring(i + 1, i + 3).toInt(16).toByte()); i += 3
            }
            c == '+' -> { out.add(' '.code.toByte()); i++ }
            else -> { out.addAll(c.toString().encodeToByteArray().toList()); i++ }
        }
    }
    return out.toByteArray().decodeToString()
}

/** The value of [key] in a URL's query string (decoded), like Android's Uri.getQueryParameter. */
fun queryParam(url: String, key: String): String? =
    url.substringAfter('?', "").split('&').firstOrNull { it.substringBefore('=') == key }
        ?.substringAfter('=', "")?.let { urlDecode(it) }
