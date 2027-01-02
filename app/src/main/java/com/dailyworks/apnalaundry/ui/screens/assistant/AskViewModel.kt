package com.dailyworks.apnalaundry.ui.screens.assistant

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.assistant.AskCard
import com.dailyworks.apnalaundry.data.assistant.AskChat
import com.dailyworks.apnalaundry.data.assistant.AskFiles
import com.dailyworks.apnalaundry.data.assistant.AskMessage
import com.dailyworks.apnalaundry.data.assistant.AskPicked
import com.dailyworks.apnalaundry.data.assistant.AssistantException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Ask on the WhatsApp assistant's engine (1.0.38, prefs.askServer): the chat itself is [AskChat], shared by the whole
 * app; this holds what belongs to the screen: the microphone and the file about to be sent.
 */
class AskViewModel(private val chat: AskChat, val files: AskFiles, private val recorder: VoiceRecorder) : ViewModel() {
    val state: StateFlow<AskChat.State> = chat.state

    /** Time the recording began ([SystemClock.elapsedRealtime]); null = the mic is off. */
    private val _recording = MutableStateFlow<Long?>(null)
    val recording: StateFlow<Long?> = _recording

    private val _attached = MutableStateFlow<AskPicked?>(null)
    val attached: StateFlow<AskPicked?> = _attached

    private var voiceJob: Job? = null

    suspend fun listen() = chat.listen()
    fun older() = chat.older()
    fun again(clientId: String) = chat.again(clientId)
    fun drop(clientId: String) = chat.drop(clientId)

    /** The typed words, as the caption when a file waits to go. */
    fun send(text: String, via: String) {
        val f = _attached.value
        if (f != null) {
            _attached.value = null
            val id = chat.file(f.bytes, f.mime, f.name, text.trim())
            if (f.mime.startsWith("image/")) files.keep(id, f.bytes)
            Analytics.assistantAsked(if (f.mime.startsWith("image/")) "photo" else "file", text.length)
        } else if (text.isNotBlank()) {
            chat.say(text)
            Analytics.assistantAsked(via, text.length)
        }
    }

    fun tap(m: AskMessage, id: String, title: String) {
        chat.tap(m.id, id, title)
        if (m.state == "open") Analytics.assistantCardUsed("server_" + id.substringBefore(':') + "_" + id.substringAfter(':').takeWhile { it.isLetter() })
    }

    fun edit(card: String, what: String, done: (Boolean) -> Unit = {}, change: (AskCard) -> JsonObject?) {
        Analytics.assistantCardEdited(what)
        chat.edit(card, done, change)
    }

    fun contacts(people: List<Pair<String, String>>) {
        if (people.isEmpty()) return
        chat.contacts(people)
        Analytics.assistantAsked("contacts", people.size)
    }

    fun attach(uri: Uri, say: (String) -> Unit) {
        viewModelScope.launch {
            try {
                _attached.value = files.picked(uri) ?: return@launch say(tr("This file can't be read. Please choose another one."))
            } catch (e: AssistantException) {
                say(tr("This file is too big. The limit is 5 MB."))
            }
        }
    }
    fun detach() { _attached.value = null }

    // ---------------- voice ----------------

    /** Starts a voice note (mic permission already granted). False = the mic can't start. */
    fun startVoice(): Boolean {
        if (_recording.value != null) return true
        if (!recorder.start()) { Analytics.assistantVoice(0, false, "mic"); return false }
        _recording.value = SystemClock.elapsedRealtime()
        // The speech-to-text takes 30 seconds: what is said until then goes.
        voiceJob = viewModelScope.launch { delay(MAX_VOICE_MS); stopVoice() }
        return true
    }

    /** Stops the note and sends it. False = nothing was said. */
    fun stopVoice(): Boolean {
        val began = _recording.value ?: return true
        voiceJob?.cancel()
        _recording.value = null
        val secs = ((SystemClock.elapsedRealtime() - began) / 1000).toInt()
        val audio = recorder.stop()
        Analytics.assistantVoice(secs, audio != null, if (audio == null) "short" else "")
        if (audio == null) return false
        chat.voice(audio)
        Analytics.assistantAsked("voice", secs)
        return true
    }

    fun cancelVoice() {
        voiceJob?.cancel()
        recorder.cancel()
        _recording.value = null
    }

    override fun onCleared() = recorder.cancel()

    private companion object { const val MAX_VOICE_MS = 28_000L }
}
