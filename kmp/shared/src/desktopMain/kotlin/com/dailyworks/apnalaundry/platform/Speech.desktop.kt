package com.dailyworks.apnalaundry.platform

/** Desktop (development only): no voices — the guide stays silent, as on a phone without one. */
actual fun platformSpeech(): SpeechEngine = object : SpeechEngine {
    override fun pickVoice(languageTags: List<String>): Boolean = false
    override fun speak(words: String, id: String, rate: Float) = Unit
    override fun stop() = Unit
    override var onDone: ((String) -> Unit)? = null
}

/** Desktop (development only): no sound. */
actual object SoundPlayer {
    private val loaded = mutableSetOf<String>()
    actual fun preload(key: String, bytes: ByteArray) { loaded += key }
    actual fun play(key: String) = Unit
    actual fun isLoaded(key: String): Boolean = key in loaded
}
