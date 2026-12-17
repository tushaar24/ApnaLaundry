package com.dailyworks.apnalaundry.core

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Desktop (development builds and unit tests only): files under ~/.mylaundry-dev, or MYLAUNDRY_DATA_DIR. */
actual object Platform {
    actual val clientName: String = "desktop"
    actual val appVersion: String = "1"

    actual fun nowMs(): Long = System.currentTimeMillis()

    private val dir: File by lazy {
        File(System.getenv("MYLAUNDRY_DATA_DIR") ?: (System.getProperty("user.home") + "/.mylaundry-dev")).apply { mkdirs() }
    }

    actual fun readFile(name: String): String? = File(dir, name).takeIf { it.exists() }?.readText()

    actual fun writeFile(name: String, text: String) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), File(dir, name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    actual fun deleteFile(name: String) { File(dir, name).delete() }

    actual fun openUrl(url: String): Boolean {
        println("openUrl: $url")
        return runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }.isSuccess
    }

    actual fun shareText(text: String) = println("share:\n$text")

    actual fun newUuid(): String = UUID.randomUUID().toString()
}

actual fun platformHttpClient(config: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(OkHttp, config)
