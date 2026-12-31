package com.dailyworks.apnalaundry.ui.screens.assistant

/**
 * A short voice note for the assistant: AAC in .m4a, 16 kHz mono, 32 kbps — small
 * (~4 KB a second) and what Sarvam's speech-to-text takes as is (the Android app records
 * exactly this with MediaRecorder; iOS with AVAudioRecorder). One at a time.
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect class VoiceRecorder() {
    /** The microphone may be used (iOS: record permission granted). */
    fun hasPermission(): Boolean

    /** Asks for the microphone (the system prompt the first time); [onResult] on the main thread. */
    fun requestPermission(onResult: (Boolean) -> Unit)

    /** False when the mic can't start (busy, no permission). */
    fun start(): Boolean

    /** Stops and returns the note, or null when it was too short to hold any words. */
    fun stop(): ByteArray?

    fun cancel()
}
