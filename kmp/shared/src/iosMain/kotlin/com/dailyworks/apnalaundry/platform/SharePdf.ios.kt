package com.dailyworks.apnalaundry.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsPDFRenderer
import platform.UIKit.UIGraphicsPDFRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController

/** tmp/bills/<fileName>: one page, the bill picture edge to edge; then the share sheet with the file. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
actual fun sharePdf(png: ByteArray, widthPt: Float, heightPt: Float, fileName: String) {
    if (png.isEmpty()) return
    val data = png.usePinned { NSData.create(bytes = it.addressOf(0), length = png.size.toULong()) }
    val image = UIImage(data = data)
    val dir = NSTemporaryDirectory() + "bills"
    NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
    val url = NSURL.fileURLWithPath("$dir/$fileName")
    val page = CGRectMake(0.0, 0.0, widthPt.toDouble(), heightPt.toDouble())
    val renderer = UIGraphicsPDFRenderer(bounds = page, format = UIGraphicsPDFRendererFormat.defaultFormat())
    val ok = renderer.writePDFToURL(url, withActions = { ctx ->
        ctx?.beginPage()
        image.drawInRect(page)
    }, error = null)
    if (!ok) return
    val top = topController() ?: return
    val sheet = UIActivityViewController(activityItems = listOf(url), applicationActivities = null)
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
