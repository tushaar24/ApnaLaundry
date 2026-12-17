package com.dailyworks.apnalaundry.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIRectFill
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

/** iOS: PHPickerViewController (library) / UIImagePickerController (camera), resized with UIKit. */
@OptIn(ExperimentalForeignApi::class, kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
actual object LogoPicker {
    /** The picker holds its delegate weakly: kept here while it shows. */
    private val live = mutableListOf<NSObject>()

    /** UTTypeImage. */
    private const val IMAGE_TYPE = "public.image"

    actual fun hasCamera(): Boolean =
        UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)

    actual suspend fun pick(camera: Boolean): ByteArray? {
        val image = withContext(Dispatchers.Main) { if (camera) shoot() else fromLibrary() } ?: return null
        val jpeg = withContext(Dispatchers.Main) { resizedJpeg(image) }
        return jpeg ?: throw IllegalArgumentException("That file isn't a picture we can read")
    }

    /** null = closed; a failed load = [UNREADABLE] (an empty UIImage), which [resizedJpeg] rejects. */
    private suspend fun fromLibrary(): UIImage? {
        val top = topController() ?: return null
        return suspendCancellableCoroutine { cont ->
            val config = PHPickerConfiguration().apply {
                filter = PHPickerFilter.imagesFilter
                selectionLimit = 1
            }
            val picker = PHPickerViewController(configuration = config)
            val delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol {
                override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                    picker.dismissViewControllerAnimated(true, completion = null)
                    live.remove(this)
                    val provider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider
                    if (provider == null) { if (cont.isActive) cont.resume(null); return }
                    if (!provider.hasItemConformingToTypeIdentifier(IMAGE_TYPE)) { if (cont.isActive) cont.resume(UIImage()); return }
                    // UIImage(data:) decodes JPEG / PNG / HEIC and keeps the EXIF orientation.
                    provider.loadDataRepresentationForTypeIdentifier(IMAGE_TYPE) { data, _ ->
                        val image = data?.let { UIImage(data = it) } ?: UIImage()
                        if (cont.isActive) cont.resume(image)
                    }
                }
            }
            live += delegate
            picker.delegate = delegate
            top.presentViewController(picker, animated = true, completion = null)
            cont.invokeOnCancellation { live.remove(delegate) }
        }
    }

    private suspend fun shoot(): UIImage? {
        if (!hasCamera()) return null
        val top = topController() ?: return null
        return suspendCancellableCoroutine { cont ->
            val picker = UIImagePickerController()
            picker.sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
            val delegate = object : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
                override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
                    picker.dismissViewControllerAnimated(true, completion = null)
                    live.remove(this)
                    if (cont.isActive) cont.resume(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage ?: UIImage())
                }

                override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
                    picker.dismissViewControllerAnimated(true, completion = null)
                    live.remove(this)
                    if (cont.isActive) cont.resume(null)
                }
            }
            live += delegate
            picker.delegate = delegate
            top.presentViewController(picker, animated = true, completion = null)
            cont.invokeOnCancellation { live.remove(delegate) }
        }
    }

    /** Upright (UIKit draws by imageOrientation), ≤ LOGO_MAX_SIDE px, on white, JPEG 85 %; null if empty. */
    private fun resizedJpeg(image: UIImage): ByteArray? {
        val (w, h) = image.size.useContents { width to height }
        if (w <= 0.0 || h <= 0.0) return null
        val k = min(1.0, LOGO_MAX_SIDE / max(w, h))
        val tw = kotlin.math.floor(w * k).coerceAtLeast(1.0)
        val th = kotlin.math.floor(h * k).coerceAtLeast(1.0)
        val format = UIGraphicsImageRendererFormat.defaultFormat().apply {
            scale = 1.0
            opaque = true
        }
        val renderer = UIGraphicsImageRenderer(size = CGSizeMake(tw, th), format = format)
        val flat = renderer.imageWithActions { _ ->
            UIColor.whiteColor.setFill()
            UIRectFill(CGRectMake(0.0, 0.0, tw, th))
            image.drawInRect(CGRectMake(0.0, 0.0, tw, th))
        }
        return UIImageJPEGRepresentation(flat, 0.85)?.toByteArray()
    }

    private fun NSData.toByteArray(): ByteArray {
        val n = length.toInt()
        if (n == 0) return ByteArray(0)
        val out = ByteArray(n)
        out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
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
}
