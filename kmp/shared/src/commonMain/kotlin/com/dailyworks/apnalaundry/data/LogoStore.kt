package com.dailyworks.apnalaundry.data

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.sync.ShopMediaApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import kotlin.io.encoding.Base64

/**
 * Shop logos printed on bills (port of the Android app's data/LogoStore.kt). A picked photo
 * is already resized (≤512px longest side, flattened on white, JPEG) by the picker
 * ([com.dailyworks.apnalaundry.platform.LogoPicker]) before upload, so a 12-megapixel camera
 * shot never reaches the bill renderer or the server. Logos are immutable per id, so they're
 * cached in memory and on disk once fetched (as base64 text files: the app's file store is text).
 */
class LogoStore(private val api: ShopMediaApi) {
    private val mem = HashMap<String, ImageBitmap>()
    private val loading = Mutex()

    /** Already-loaded logo, for synchronous bill drawing. */
    fun cached(logoId: String): ImageBitmap? = if (logoId.isEmpty()) null else mem[logoId]

    /** Loads (disk, then network) and caches the logo; null if it can't be had. */
    suspend fun load(logoId: String): ImageBitmap? = withContext(Dispatchers.Default) {
        if (logoId.isEmpty()) return@withContext null
        loading.withLock {
            mem[logoId]?.let { return@withLock it }
            val file = fileName(logoId)
            val saved = Platform.readFile(file)?.let { runCatching { Base64.decode(it) }.getOrNull() }
            val bytes = saved ?: runCatching { api.fetchLogo(logoId) }.getOrNull()?.also { Platform.writeFile(file, Base64.encode(it)) }
            bytes?.let(::decode)?.also { mem[logoId] = it }
        }
    }

    /** Uploads a picked logo (JPEG, already resized); returns the new logo id (already cached). */
    suspend fun upload(jpeg: ByteArray): String = withContext(Dispatchers.Default) {
        val bmp = decode(jpeg) ?: throw IllegalArgumentException("That file isn't a picture we can read")
        val id = api.uploadLogo(Base64.encode(jpeg))
        Platform.writeFile(fileName(id), Base64.encode(jpeg))
        loading.withLock { mem[id] = bmp }
        id
    }

    private fun fileName(logoId: String) = "logo-${logoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}.b64"

    private fun decode(bytes: ByteArray): ImageBitmap? =
        runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
}
