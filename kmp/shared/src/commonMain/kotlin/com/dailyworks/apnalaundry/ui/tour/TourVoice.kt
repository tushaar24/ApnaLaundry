package com.dailyworks.apnalaundry.ui.tour

import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.platform.SpeechEngine
import com.dailyworks.apnalaundry.platform.platformSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Reads the guide's cards out loud with the phone's own text-to-speech, in the
 * app's language: English with an Indian English voice when the phone has one
 * (else UK / US); another language with the phone's voice for it (hi-IN, ta-IN…).
 * Sound is on by default; the owner's mute is remembered. No voice on the phone
 * for the language → the guide stays silent (an English voice can't read Hindi,
 * Tamil… script). Port of the Android TourVoice; iOS speaks with AVSpeechSynthesizer
 * ([SpeechEngine]), which needs no start-up, so there is no engine init / preload step.
 *
 * Each card speaks as its [say] owner: a card leaving the screen stops only
 * its own words, so the next card (or a sheet's tip) isn't cut off. A card's
 * words play again [REPEAT_AFTER_MS] after they finish, for as long as it
 * shows (owner, 2026-10-25).
 */
class TourVoice(private val prefs: Prefs, private val engine: SpeechEngine = platformSpeech()) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val muted: StateFlow<Boolean> = prefs.tourMuted.stateIn(scope, SharingStarted.Eagerly, false)

    private var speaking: String? = null // owner of the words being said
    private var lastSaid: Pair<String, String>? = null // owner, words — what a repeat says again
    private var voiceFor: AppLanguage? = null // the app language the voice was picked for
    private var hasVoice = false // the phone has a voice for [voiceFor]
    private var stopJob: Job? = null
    private var repeatJob: Job? = null

    init {
        // Only words that played to the end repeat — words cut off by another card never finish.
        engine.onDone = { id -> scope.launch { if (speaking == id && id !in once) repeatLater(id) } }
    }

    /** Picks the voice ahead of the first words. [forAsk]: for Ask's replies, which the guide's mute doesn't stop. */
    fun warmUp(forAsk: Boolean = false) {
        if (!forAsk && muted.value) return
        pickVoice()
    }

    /** Owners whose words play once, never repeated (Ask's replies). */
    private val once = mutableSetOf<String>()

    /**
     * Ask: reads an answer out loud once, in the app's language — no repeat,
     * and the guide's mute doesn't apply (Ask has its own switch; the caller
     * checks it).
     */
    fun read(text: String, owner: String) {
        once += owner
        speaking = owner
        stopJob?.cancel()
        repeatJob?.cancel()
        scope.launch {
            val words = spoken(text)
            if (words.isBlank() || speaking != owner) return@launch
            lastSaid = owner to words
            speak(words, owner)
        }
    }

    /** Says [text] (replacing anything being said), unless muted. */
    fun say(text: String, owner: String) {
        // Claimed now, so a stop(owner) before the words start still cancels them.
        speaking = owner
        stopJob?.cancel()
        repeatJob?.cancel()
        scope.launch {
            if (prefs.tourMuted.first() || speaking != owner) return@launch
            val words = spoken(text)
            if (words.isBlank()) return@launch
            lastSaid = owner to words
            speak(words, owner)
        }
    }

    /** Speaks in the app's language; silent when the phone has no voice for it. Cuts off any other card's words. */
    private fun speak(words: String, owner: String) {
        if (!pickVoice()) return
        engine.speak(words, owner, SPEECH_RATE)
    }

    /**
     * The voice for the app's language, picked again after the language
     * changes: English → Indian English, else UK / US; another language → the
     * phone's voice for it (Hindi in India…), else none.
     */
    private fun pickVoice(): Boolean {
        val lang = I18n.language
        if (lang == voiceFor) return hasVoice
        voiceFor = lang
        hasVoice = engine.pickVoice(voiceTags(lang))
        return hasVoice
    }

    /**
     * Stops [owner]'s words; another card's words keep going. Not straight away:
     * the next card usually starts talking in the same moment; its words replace
     * these anyway. The stop is only for a card closing with no next one.
     */
    fun stop(owner: String) {
        if (speaking != owner) return
        speaking = null
        repeatJob?.cancel()
        stopJob?.cancel()
        stopJob = scope.launch {
            delay(STOP_GRACE_MS)
            if (speaking == null) engine.stop()
        }
    }

    /** Everything, now (muted, the app went to the background). */
    fun stopAll() {
        stopJob?.cancel()
        repeatJob?.cancel()
        speaking = null
        engine.stop()
    }

    /** [then] runs once the choice is saved — so a [say] in it already sees the sound on. */
    fun setMuted(on: Boolean, then: () -> Unit = {}) {
        if (on) stopAll()
        scope.launch { prefs.setTourMuted(on); then() }
    }

    /** The card's words finished: say them again in a moment, while that card still shows. */
    private fun repeatLater(owner: String) {
        repeatJob?.cancel()
        repeatJob = scope.launch {
            delay(REPEAT_AFTER_MS)
            val (who, words) = lastSaid ?: return@launch
            if (who != owner || speaking != owner || prefs.tourMuted.first()) return@launch
            speak(words, owner)
        }
    }

    companion object {
        /** A little slower than normal talk (Android: setSpeechRate(0.9f)). */
        const val SPEECH_RATE = 0.9f
        /** Pause before a card's words play again. */
        const val REPEAT_AFTER_MS = 5_000L
        const val STOP_GRACE_MS = 300L
        private const val QUOTES = "‘’“”"

        /** The voices to try for [lang], best first (Android: Locale(code, "IN"); English → en-IN, UK, US). */
        fun voiceTags(lang: AppLanguage): List<String> =
            if (lang == AppLanguage.EN) listOf("en-IN", "en-GB", "en-US") else listOf("${lang.code}-IN")

        /** The card's words as speech: no emoji, quotes or middle dots. */
        fun spoken(text: String): String = buildString {
            text.forEach { c ->
                when {
                    c == '·' -> append(',')
                    c in QUOTES -> Unit
                    c.code < 0x2190 -> append(c) // letters, digits, punctuation, ₹ — not ✓ 🎉 (surrogates are above)
                }
            }
        }.trim()
    }
}
