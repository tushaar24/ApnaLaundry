package com.dailyworks.apnalaundry.platform

import java.io.File

/** Desktop (development only): no PDF writer — the page picture lands in a temp file. */
actual fun sharePdf(png: ByteArray, widthPt: Float, heightPt: Float, fileName: String) {
    val file = File(System.getProperty("java.io.tmpdir"), fileName.removeSuffix(".pdf") + ".png")
    file.writeBytes(png)
    println("sharePdf: ${file.absolutePath} (${widthPt}x$heightPt pt)")
}
