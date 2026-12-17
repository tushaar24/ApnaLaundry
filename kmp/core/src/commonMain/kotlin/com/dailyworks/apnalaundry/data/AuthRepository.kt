package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.CredentialsResponse
import com.dailyworks.apnalaundry.data.remote.parseIsoMs
import com.dailyworks.apnalaundry.data.sync.SyncManager

/**
 * OTP login and the login / logout data lifecycle (port of the Android app's AuthRepository,
 * owner accounts, the backend's own OTP):
 *  - request-otp → the server sends the SMS (or, for an app-review number 10000000xx,
 *    expects 10000 + its last digit) and returns a challenge.
 *  - verify-otp → credentials → the first sync. A shop already on the server comes down
 *    whole and setup is skipped; a new account gets the default rate card and the setup.
 *  - logout refuses to throw away unsent work: it pushes first and fails (keeping the
 *    session) if that isn't possible.
 */
class AuthRepository(
    private val api: AuthApi,
    private val prefs: Prefs,
    private val sync: SyncManager,
    private val repo: LaundryRepository,
) {
    /** The OTP sent, held by the login screen between the two steps. */
    data class Challenge(
        val id: String,
        val token: String,
        val phone: String,
        val nextSendAtMs: Long,
        val attemptsRemaining: Int,
    )

    /** [message] is English; the login screen shows it through tr(). */
    class AuthException(message: String, val attemptsRemaining: Int? = null, val wrongCode: Boolean = false) : Exception(message)

    /** What the app shows after a login. */
    enum class LoginOutcome { HOME, SETUP, WAIT_FOR_SHOP }

    suspend fun requestOtp(phone: String): Result<Challenge> = runCatching {
        if (!PhoneInput.isValid(phone)) throw AuthException(i18n("Enter a valid 10-digit mobile number"))
        val reply = runCatching { api.requestOtp(phone) }.getOrElse { throw AuthException(OFFLINE) }
        val body = reply.body
        if (body?.success != true || body.challengeId == null || body.challengeToken == null) {
            throw AuthException(body?.message ?: i18n("Couldn't send OTP — try again"))
        }
        Challenge(
            id = body.challengeId,
            token = body.challengeToken,
            phone = phone,
            nextSendAtMs = parseIsoMs(body.nextSendAt).takeIf { it > 0 } ?: (Platform.nowMs() + 30_000),
            attemptsRemaining = body.attemptsRemaining ?: 5,
        )
    }

    suspend fun verifyOtp(challenge: Challenge, otp: String): Result<LoginOutcome> = runCatching {
        val reply = runCatching { api.verifyOtp(challenge.id, challenge.token, otp, prefs.deviceId()) }
            .getOrElse { throw AuthException(OFFLINE) }
        val body = reply.body
        if (body?.success != true) {
            val wrong = body?.code == "OTP_INVALID"
            throw AuthException(
                body?.message ?: i18n("Verification failed — try again"),
                attemptsRemaining = body?.attemptsRemaining,
                wrongCode = wrong,
            )
        }
        finishLogin(body)
    }

    /** Server credentials in hand: store them, then the first sync / seed. */
    private suspend fun finishLogin(body: CredentialsResponse): LoginOutcome {
        val user = body.user
        if (user == null) {
            // A number that only works in other shops as staff: not on iPhone yet.
            if (body.contexts.isNotEmpty()) throw AuthException(i18n("Staff login isn't available on iPhone yet — use the Android app"))
            throw AuthException(i18n("Verification failed — try again"))
        }
        // Data left from a DIFFERENT account must never be pushed into this one.
        if (prefs.current.userPhone != user.phone) {
            sync.exclusive {
                repo.clearAll()
                prefs.resetSyncState()
                prefs.edit { it.copy(setupDone = false) }
            }
        }
        prefs.setCredentials(
            access = body.accessToken ?: throw AuthException(i18n("Verification failed — try again")),
            accessExpiresAt = parseIsoMs(body.accessExpiresAt),
            refresh = body.refreshToken ?: throw AuthException(i18n("Verification failed — try again")),
            userId = user.id,
            phone = user.phone,
        )
        prefs.edit { it.copy(loggedIn = true) }

        // First sync: this account's shop, if it has one. Not fatal offline (the app syncs later).
        var downloaded = true
        if (!body.isNewUser) downloaded = sync.syncNow() is SyncManager.Result.Success
        val existing = repo.hasShop()
        // An existing number whose shop didn't come down: never the sample shop (pushed, it would
        // replace the real one) — wait for the shop instead.
        if (!existing && !body.isNewUser && !downloaded) return LoginOutcome.WAIT_FOR_SHOP
        if (!existing) {
            repo.ensureSeeded(user.phone)
            sync.pushNow()
        }
        val onboarded = repo.isOnboarded()
        prefs.edit { it.copy(setupDone = onboarded) }
        return if (onboarded) LoginOutcome.HOME else LoginOutcome.SETUP
    }

    /** "Loading your shop…" after a login whose first sync failed: try again. */
    suspend fun finishShopDownload(): LoginOutcome? {
        val r = sync.syncNow()
        if (r !is SyncManager.Result.Success) return null
        if (!repo.hasShop()) { repo.ensureSeeded(prefs.current.userPhone); sync.pushNow() }
        val onboarded = repo.isOnboarded()
        prefs.edit { it.copy(setupDone = onboarded) }
        return if (onboarded) LoginOutcome.HOME else LoginOutcome.SETUP
    }

    /** Push-then-logout (a dead session can't sync again, so it doesn't block). */
    suspend fun logout(): Result<Unit> = runCatching {
        if (sync.hasPendingChanges()) {
            val r = sync.syncNow()
            val authDead = (r as? SyncManager.Result.Error)?.authDead == true
            if (!authDead && sync.hasPendingChanges()) {
                throw AuthException(tr("Couldn't sync your latest changes — check internet and try again"))
            }
        }
        prefs.current.accessToken?.let { token -> runCatching { api.logout(token) } }
        sync.exclusive {
            prefs.logoutAndReset()
            repo.clearAll()
        }
    }

    companion object {
        val OFFLINE = i18n("No internet — check your connection and try again")
    }
}
