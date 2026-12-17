package com.dailyworks.apnalaundry.ui.tour

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** iOS port: the guide isn't on iOS yet, so its voice is silent (same API as Android). */
class TourVoice {
    private val _muted = MutableStateFlow(true)
    val muted: StateFlow<Boolean> = _muted
    fun warmUp(forAsk: Boolean = false) = Unit
    fun read(text: String, owner: String) = Unit
    fun say(text: String, owner: String) = Unit
    fun stop(owner: String) = Unit
    fun stopAll() = Unit
    fun setMuted(on: Boolean, then: () -> Unit = {}) { _muted.value = on; then() }
}
