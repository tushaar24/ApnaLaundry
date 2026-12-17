package com.dailyworks.apnalaundry.ui.screens.assistant

/** Desktop (development window): no microphone — the owner types instead. */
actual class VoiceRecorder actual constructor() {
    actual fun hasPermission(): Boolean = false
    actual fun requestPermission(onResult: (Boolean) -> Unit) = onResult(false)
    actual fun start(): Boolean = false
    actual fun stop(): ByteArray? = null
    actual fun cancel() = Unit
}
