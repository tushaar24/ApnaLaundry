package com.dailyworks.apnalaundry.ui.screens.assistant

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFAudio.setActive
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

/**
 * iPhone: AVAudioRecorder writing MPEG-4 AAC (.m4a), 16 kHz mono, 32 kbps — byte-for-byte the
 * same kind of file the Android app sends (MediaRecorder MPEG_4 + AAC), uploaded as audio/mp4.
 * Needs NSMicrophoneUsageDescription in Info.plist.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
actual class VoiceRecorder actual constructor() {
    private var rec: AVAudioRecorder? = null
    private var url: NSURL? = null

    actual fun hasPermission(): Boolean =
        AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted

    actual fun requestPermission(onResult: (Boolean) -> Unit) {
        AVAudioSession.sharedInstance().requestRecordPermission { granted ->
            dispatch_async(dispatch_get_main_queue()) { onResult(granted) }
        }
    }

    actual fun start(): Boolean {
        cancel()
        val session = AVAudioSession.sharedInstance()
        // Play-and-record (answers are read aloud on the same screen), loud speaker, not the earpiece.
        if (!session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionModeDefault, AVAudioSessionCategoryOptionDefaultToSpeaker, null)) return false
        if (!session.setActive(true, null)) return false
        val u = NSURL.fileURLWithPath(NSTemporaryDirectory() + "assistant-voice.m4a")
        NSFileManager.defaultManager.removeItemAtURL(u, null)
        val settings = mapOf<Any?, Any?>(
            AVFormatIDKey to NSNumber(unsignedInt = kAudioFormatMPEG4AAC),
            AVSampleRateKey to NSNumber(double = 16_000.0),
            AVNumberOfChannelsKey to NSNumber(int = 1),
            AVEncoderBitRateKey to NSNumber(int = 32_000),
        )
        val r = AVAudioRecorder(u, settings, null)
        if (!r.prepareToRecord() || !r.record()) {
            r.stop()
            NSFileManager.defaultManager.removeItemAtURL(u, null)
            return false
        }
        rec = r; url = u
        return true
    }

    actual fun stop(): ByteArray? {
        val r = rec ?: return null
        rec = null
        // Tapped right after start: nothing (or only the file header) was written.
        val secs = r.currentTime
        r.stop()
        deactivate()
        val u = url ?: return null
        url = null
        val data = NSData.dataWithContentsOfURL(u)
        NSFileManager.defaultManager.removeItemAtURL(u, null)
        if (data == null || secs <= 0.0 || data.length.toLong() <= 1_500) return null
        return data.toByteArray()
    }

    actual fun cancel() {
        rec?.let { r -> r.stop(); r.deleteRecording() }
        if (rec != null) deactivate()
        rec = null
        url?.let { NSFileManager.defaultManager.removeItemAtURL(it, null) }
        url = null
    }

    private fun deactivate() {
        AVAudioSession.sharedInstance().setActive(false, null)
    }

    private fun NSData.toByteArray(): ByteArray {
        val n = length.toInt()
        val out = ByteArray(n)
        if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
    }
}
