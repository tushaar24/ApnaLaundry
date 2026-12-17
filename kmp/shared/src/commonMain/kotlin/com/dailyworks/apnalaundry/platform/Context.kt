package com.dailyworks.apnalaundry.platform

import androidx.compose.runtime.staticCompositionLocalOf
import com.dailyworks.apnalaundry.core.Platform

/**
 * iOS port of the bits of Android's `Context` the screens use (open a link, dial, share, toast).
 * Screens keep `val context = LocalContext.current` and pass it on, as on Android; the calls
 * go to [Platform]. Import `com.dailyworks.apnalaundry.platform.Context` / `LocalContext`.
 */
// Not exported to Swift: its name would hide SwiftUI's `Context` in iosApp.
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
object Context {
    fun openUrl(url: String): Boolean = Platform.openUrl(url)
    fun dial(phone: String) { Platform.openUrl("tel:$phone") }
    fun shareText(text: String) = Platform.shareText(text)
    /** Android's short Toast: shown in the app's own toast bar. */
    fun toast(text: String) { ToastBus.show(text) }
}

val LocalContext = staticCompositionLocalOf { Context }

/** Messages for the app's toast bar from code that has no ShopViewModel at hand. */
object ToastBus {
    var sink: ((String) -> Unit)? = null
    fun show(text: String) { sink?.invoke(text) }
}
