package com.dailyworks.apnalaundry.core

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

/**
 * The few things the shared code needs from the phone. iOS: Foundation / UIKit
 * (iosMain); desktop: java.io / java.awt (desktopMain, for development only).
 */
expect object Platform {
    /** "ios" or "desktop": sent as x-laundry-client. */
    val clientName: String

    /** The app's version code (CFBundleVersion on iOS), sent as x-laundry-app-version. */
    val appVersion: String

    /** Epoch ms on the device clock. */
    fun nowMs(): Long

    /** A text file in the app's private storage, or null when there is none. */
    fun readFile(name: String): String?

    /** Writes [text] atomically (a crash mid-write never leaves half a file). */
    fun writeFile(name: String, text: String)

    fun deleteFile(name: String)

    /** Opens a URL in the system (WhatsApp wa.me links, tel:, the browser). */
    fun openUrl(url: String): Boolean

    /** The system share sheet with [text]. */
    fun shareText(text: String)

    /** A random id that stays for this install (device sessions on the server). */
    fun newUuid(): String
}

/** The HTTP engine of the platform (Darwin on iOS, OkHttp on desktop). */
expect fun platformHttpClient(config: HttpClientConfig<*>.() -> Unit): HttpClient
