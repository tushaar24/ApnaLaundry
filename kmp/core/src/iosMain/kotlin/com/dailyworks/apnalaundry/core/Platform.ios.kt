package com.dailyworks.apnalaundry.core

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.UIViewController

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
actual object Platform {
    actual val clientName: String = "ios"

    actual val appVersion: String
        get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String) ?: "1"

    actual fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    /** The app's Application Support folder (backed up, not shown in Files). */
    private val dir: String by lazy {
        val fm = NSFileManager.defaultManager
        val url = fm.URLsForDirectory(platform.Foundation.NSApplicationSupportDirectory, NSUserDomainMask).first() as NSURL
        val path = url.path!! + "/MyLaundry"
        fm.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        path
    }

    actual fun readFile(name: String): String? =
        NSString.create(contentsOfFile = "$dir/$name", encoding = NSUTF8StringEncoding, error = null)?.toString()

    actual fun writeFile(name: String, text: String) {
        @Suppress("CAST_NEVER_SUCCEEDS")
        (text as NSString).writeToFile("$dir/$name", atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }

    actual fun deleteFile(name: String) {
        NSFileManager.defaultManager.removeItemAtPath("$dir/$name", error = null)
    }

    actual fun openUrl(url: String): Boolean {
        val u = NSURL.URLWithString(url) ?: return false
        UIApplication.sharedApplication.openURL(u, options = emptyMap<Any?, Any>(), completionHandler = null)
        return true
    }

    actual fun shareText(text: String) {
        val top = topController() ?: return
        val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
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

    actual fun newUuid(): String = NSUUID().UUIDString()
}

actual fun platformHttpClient(config: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(Darwin, config)
