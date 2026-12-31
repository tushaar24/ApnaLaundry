package com.dailyworks.apnalaundry.platform

/**
 * The phone's text-to-speech, for the guide's voice (Android: TextToSpeech). iOS:
 * AVSpeechSynthesizer; desktop: silent (no voices).
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
interface SpeechEngine {
    /** Picks the first of [languageTags] (BCP-47, e.g. "hi-IN") the phone has a voice for; false = none. */
    fun pickVoice(languageTags: List<String>): Boolean

    /** Says [words] with the picked voice at [rate] × normal speed, cutting off anything being said. */
    fun speak(words: String, id: String, rate: Float)

    fun stop()

    /** Called (main thread) when the words with this id played to the end — not when cut off. */
    var onDone: ((String) -> Unit)?
}

/** This platform's speech engine. */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect fun platformSpeech(): SpeechEngine

/** Plays a short sound from the app's resources (bytes of an mp3), e.g. the order chime. */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect object SoundPlayer {
    /** Loads [bytes] under [key] ahead of the first [play]. */
    fun preload(key: String, bytes: ByteArray)

    /** Plays [key] if it's loaded; nothing otherwise. */
    fun play(key: String)

    fun isLoaded(key: String): Boolean
}
