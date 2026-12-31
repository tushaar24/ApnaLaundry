package com.dailyworks.apnalaundry.platform

/**
 * Picks a shop logo — from the photo library or a new camera shot (Android: PickVisualMedia /
 * TakePicture) — and returns it ready to upload: turned upright, at most [LOGO_MAX_SIDE] px on its
 * longest side, flattened on white (transparent PNG logos print on white), JPEG. null = the
 * owner closed the picker. Throws [IllegalArgumentException] for a picture that can't be read.
 * iOS: PHPickerViewController (no permission needed) / UIImagePickerController (camera,
 * Info.plist NSCameraUsageDescription). Desktop: none.
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect object LogoPicker {
    /** Whether "Take photo" can work on this device (the iOS simulator has no camera). */
    fun hasCamera(): Boolean

    suspend fun pick(camera: Boolean): ByteArray?
}

/** Longest side of an uploaded logo, in pixels (Android LogoStore.MAX_SIDE). */
const val LOGO_MAX_SIDE = 512
