package com.dailyworks.apnalaundry.ui.screens.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.data.AuthRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUiState(
    val phone: String = "",
    val otp: String = "",
    val step: Step = Step.PHONE,
    val loading: Boolean = false,
    /** English (texts marked with i18n, or the server's); LoginScreen shows it through tr(). */
    val error: String? = null,
    val done: Boolean = false,
    /** Where the login leads (set with [done]): home, setup, or "Loading your shop…". */
    val outcome: AuthRepository.LoginOutcome? = null,
    val resendInSecs: Int = 0,
    val attemptsRemaining: Int? = null,
    /** The current OTP came from a resend (changes the waiting line's copy). */
    val resent: Boolean = false,
    /** Counts SMS the server sent (kept from Android; iOS has no SMS reader, the keyboard offers the code). */
    val smsSends: Int = 0,
) {
    enum class Step { PHONE, OTP }

    // Real Indian mobiles start 6-9; 10000000xx are the backend's app-review
    // numbers (deterministic OTP, no SMS).
    val phoneValid get() = phone.length == 10 &&
        (phone.first() in '6'..'9' || phone.startsWith("10000000"))
    val otpValid get() = otp.length == 6
}

private val WRONG_OTP = i18n("Wrong OTP. Check your SMS again.")

/**
 * iOS port of the Android AuthViewModel on top of core [AuthRepository]: the backend's own
 * OTP only (no Firebase phone auth, no SMS reading) — the server sends the SMS itself.
 */
class AuthViewModel(private val auth: AuthRepository) : ViewModel() {
    private val _ui = MutableStateFlow(AuthUiState())
    val ui: StateFlow<AuthUiState> = _ui.asStateFlow()

    private var challenge: AuthRepository.Challenge? = null
    private var countdownJob: Job? = null
    private var verifyJob: Job? = null

    fun onPhone(v: String) { _ui.value = _ui.value.copy(phone = v.filter { it.isDigit() }.take(10), error = null) }
    fun onOtp(v: String) { _ui.value = _ui.value.copy(otp = v.filter { it.isDigit() }.take(6), error = null) }

    /** A code filled in from outside (kept for parity with Android's SMS consent): fill in and log in. */
    fun onOtpAutofilled(code: String) {
        if (_ui.value.step != AuthUiState.Step.OTP || _ui.value.loading) return
        onOtp(code)
        verify()
    }

    /**
     * The app keeps one instance (no nav-scoped view models on iOS): a finished login
     * from before a logout starts over on the phone step. Keeps the number typed.
     */
    fun resetIfDone() {
        if (!_ui.value.done) return
        countdownJob?.cancel()
        challenge = null
        _ui.value = AuthUiState(phone = _ui.value.phone)
    }

    fun backToPhone() {
        countdownJob?.cancel()
        challenge = null
        _ui.value = _ui.value.copy(step = AuthUiState.Step.PHONE, otp = "", error = null, resendInSecs = 0, attemptsRemaining = null, resent = false, smsSends = 0)
    }

    /** Sends (or resends) the OTP; the server sends the SMS (none for app-review numbers). */
    fun requestOtp() {
        val s = _ui.value
        if (!s.phoneValid || s.loading || s.resendInSecs > 0) return
        _ui.value = s.copy(loading = true, error = null)
        val review = s.phone.startsWith("10000000")
        Analytics.otpRequested(phoneType = if (review) "review" else "real", isResend = s.step == AuthUiState.Step.OTP)
        viewModelScope.launch {
            auth.requestOtp(s.phone)
                .onSuccess { ch ->
                    challenge = ch
                    Analytics.otpSent(method = if (review) "review" else "sms")
                    _ui.value = _ui.value.copy(
                        loading = false, step = AuthUiState.Step.OTP, otp = "",
                        attemptsRemaining = ch.attemptsRemaining,
                        resent = s.step == AuthUiState.Step.OTP,
                        smsSends = if (review) 0 else _ui.value.smsSends + 1,
                    )
                    startResendCountdown(ch.nextSendAtMs)
                }
                .onFailure {
                    Analytics.otpRequestFailed(it.message ?: "Couldn't send OTP")
                    _ui.value = _ui.value.copy(loading = false, error = it.message)
                }
        }
    }

    fun verify() {
        val s = _ui.value
        val ch = challenge
        if (!s.otpValid || s.loading || verifyJob?.isActive == true) return
        if (ch == null) {
            _ui.value = s.copy(error = i18n("Request a new OTP first"))
            return
        }
        _ui.value = s.copy(loading = true, error = null)
        Analytics.otpSubmitted()
        verifyJob = viewModelScope.launch {
            auth.verifyOtp(ch, s.otp)
                .onSuccess { outcome ->
                    countdownJob?.cancel()
                    _ui.value = _ui.value.copy(loading = false, done = true, outcome = outcome)
                }
                .onFailure { e ->
                    val ae = e as? AuthRepository.AuthException
                    val attempts = ae?.attemptsRemaining
                    Analytics.otpVerificationFailed(e.message ?: "Verification failed", attempts)
                    // A rejected code (still retryable) keeps the digits, shown red,
                    // until edited; anything else (expired, exhausted, offline) shows
                    // the error text.
                    val wrongCode = ae?.wrongCode == true
                    _ui.value = _ui.value.copy(
                        loading = false,
                        error = if (wrongCode) WRONG_OTP else e.message,
                        otp = if (wrongCode) s.otp else "",
                        attemptsRemaining = attempts ?: _ui.value.attemptsRemaining,
                    )
                }
        }
    }

    private fun startResendCountdown(nextSendAtMs: Long) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (true) {
                val left = ((nextSendAtMs - Platform.nowMs()) / 1000L).toInt()
                _ui.value = _ui.value.copy(resendInSecs = maxOf(0, left))
                if (left <= 0) break
                delay(1_000)
            }
        }
    }
}
