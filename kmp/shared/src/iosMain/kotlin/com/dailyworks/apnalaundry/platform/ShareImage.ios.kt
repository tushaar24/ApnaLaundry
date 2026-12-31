package com.dailyworks.apnalaundry.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController

/** The share sheet with the bill picture + message (WhatsApp is one of its targets). */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
actual fun shareImage(png: ByteArray, text: String) {
    if (png.isEmpty()) return
    val data = png.usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = png.size.toULong()) }
    val image = UIImage(data = data)
    val top = topController() ?: return
    val items: List<Any> = if (text.isNotEmpty()) listOf(image, text) else listOf(image)
    val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
    // iPad: the sheet is a popover and needs an anchor.
    sheet.popoverPresentationController?.sourceView = top.view
    top.presentViewController(sheet, animated = true, completion = null)
}

private fun topController(): UIViewController? {
    val window = UIApplication.sharedApplication.connectedScenes
        .filterIsInstance<UIWindowScene>()
        .flatMap { it.windows.filterIsInstance<UIWindow>() }
        .firstOrNull { it.isKeyWindow() }
    var top = window?.rootViewController
    while (top?.presentedViewController != null) top = top.presentedViewController
    return top
}
