package com.dailyworks.apnalaundry.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.setActive
import platform.Foundation.NSData
import platform.Foundation.create
import platform.darwin.NSObject

/**
 * Sound plays like Android's media stream: also with the ring / silent switch on silent
 * (category playback), mixed with other apps' audio rather than stopping it.
 */
@OptIn(ExperimentalForeignApi::class)
private val audioSession: Unit by lazy {
    val s = AVAudioSession.sharedInstance()
    s.setCategory(AVAudioSessionCategoryPlayback, withOptions = AVAudioSessionCategoryOptionMixWithOthers, error = null)
    s.setActive(true, error = null)
    Unit
}

actual fun platformSpeech(): SpeechEngine = IosSpeech()

/** AVSpeechSynthesizer with the voice for the app's language. */
private class IosSpeech : SpeechEngine {
    private val synth = AVSpeechSynthesizer()
    private var voice: AVSpeechSynthesisVoice? = null
    private var current: Pair<AVSpeechUtterance, String>? = null
    override var onDone: ((String) -> Unit)? = null

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
            val (u, id) = current ?: return
            if (u === didFinishSpeechUtterance) { current = null; onDone?.invoke(id) }
        }
    }

    init { synth.delegate = delegate }

    override fun pickVoice(languageTags: List<String>): Boolean {
        voice = languageTags.firstNotNullOfOrNull { AVSpeechSynthesisVoice.voiceWithLanguage(it) }
        return voice != null
    }

    override fun speak(words: String, id: String, rate: Float) {
        val v = voice ?: return
        audioSession
        // QUEUE_FLUSH: whatever was being said stops (its didFinish doesn't fire: didCancel does).
        current = null
        if (synth.isSpeaking()) synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        val u = AVSpeechUtterance(string = words)
        u.voice = v
        u.rate = AVSpeechUtteranceDefaultSpeechRate * rate
        current = u to id
        synth.speakUtterance(u)
    }

    override fun stop() {
        current = null
        synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
    }
}

/** AVAudioPlayer per sound, loaded from the bytes of a compose resource. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
actual object SoundPlayer {
    private val players = HashMap<String, AVAudioPlayer>()

    actual fun preload(key: String, bytes: ByteArray) {
        if (key in players || bytes.isEmpty()) return
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        val p = AVAudioPlayer(data = data, error = null)
        p.prepareToPlay()
        players[key] = p
    }

    actual fun play(key: String) {
        val p = players[key] ?: return
        audioSession
        p.currentTime = 0.0
        p.play()
    }

    actual fun isLoaded(key: String): Boolean = key in players
}
