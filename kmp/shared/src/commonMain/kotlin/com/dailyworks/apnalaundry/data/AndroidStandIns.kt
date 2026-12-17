package com.dailyworks.apnalaundry.data

import androidx.compose.ui.graphics.ImageBitmap

/**
 * iOS port: the shop logo store. Logos aren't on iOS yet (no upload, no download), so the
 * bill shows the shop's name instead — same API as Android's LogoStore.
 */
class LogoStore {
    fun cached(logoId: String): ImageBitmap? = null
    suspend fun load(logoId: String): ImageBitmap? = null
    suspend fun upload(uri: Any): String = error("Logo upload isn't on iPhone yet")
}
