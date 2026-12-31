package com.dailyworks.apnalaundry.platform

/**
 * The system share sheet with a PNG picture and its message (Android: ACTION_SEND
 * image/png with EXTRA_TEXT). iOS: UIActivityViewController; desktop: writes the
 * picture to a temp file (development only).
 */
expect fun shareImage(png: ByteArray, text: String)
