package com.dailyworks.apnalaundry.platform

import java.io.File

/** Desktop (development only): no share sheet — the picture lands in a temp file. */
actual fun shareImage(png: ByteArray, text: String) {
    val file = File.createTempFile("bill-", ".png")
    file.writeBytes(png)
    println("shareImage: ${file.absolutePath}${if (text.isNotEmpty()) "\n$text" else ""}")
}
