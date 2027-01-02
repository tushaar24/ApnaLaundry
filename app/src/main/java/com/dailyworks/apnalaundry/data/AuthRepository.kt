package com.dailyworks.apnalaundry.data

import android.app.Activity
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.analytics.CrashReporting
import com.dailyworks.apnalaundry.analytics.MetaEvents
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.CredentialsResponse
import com.dailyworks.apnalaundry.data.remote.FirebasePhoneAuth
import com.dailyworks.apnalaundry.data.remote.OtpChallengeResponse
import com.dailyworks.apnalaundry.data.remote.parseIsoMs
import com.dailyworks.apnalaundry.data.sync.SyncManager
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * OTP login — for real numbers the server picks Firebase phone auth or an SMS
 * it sends itself (MSG91), the backend's challenge flow for that SMS and for
 * app-review numbers — plus the login/logout data lifecycle:
 *  - verify success -> store credentials -> initial sync. If the server
 *    already holds this account's shop, setup is skipped (pull restored
 *    everything); otherwise defaults are seeded and the setup flow runs.
 *  - logout refuses to discard unsynced work: it pushes first and fails
 *    (keeping the session) if that isn't possible.
 */
class AuthRepository(
    private val api: AuthApi,
    private val firebase: FirebasePhoneAuth,
    private val prefs: Prefs,
    private val syncManager: SyncManager,
    private val repo: LaundryRepository,
    private val shops: com.dailyworks.apnalaundry.data.shops.ShopDirectory,
    private val shopsRepo: com.dailyworks.apnalaundry.data.shops.ShopsRepository,
    private val experiments: com.dailyworks.apnalaundry.data.experiments.ExperimentsRepository,
    private val devices: com.dailyworks.apnalaundry.data.leads.DeviceRegistrar,
    private val leads: com.dailyworks.apnalaundry.data.leads.LeadsRepository,
    private val askChat: com.dailyworks.apnalaundry.data.assistant.AskChat,
    private val askFiles: com.dailyworks.apnalaundry.data.assistant.AskFiles,
) {
    /** In-flight OTP; held by the ViewModel between the two steps. */
    sealed interface Challenge {
        val phone: String
        val nextSendAtMs: Long

        /** The backend's challenge: an SMS it sent ([sms]), or an app-review number's
         *  (10000000xx) deterministic OTP, no SMS. */
        data class Backend(
            val id: String,
            val token: String,
            override val phone: String,
            override val nextSendAtMs: Long,
            val attemptsRemaining: Int,
            val sms: Boolean = false,
        ) : Challenge

        /** Every real number: Firebase sent the SMS. */
        data class Firebase(
            val verificationId: String,
            val resendToken: PhoneAuthProvider.ForceResendingToken?,
            override val phone: String,
            override val nextSendAtMs: Long,
        ) : Challenge
    }

    /** [message] is English (marked with i18n — analytics logs it); LoginScreen shows it through tr(). */
    class AuthException(
        message: String,
        val attemptsRemaining: Int? = null,
        /** The code was wrong but the same OTP can be retried. */
        val wrongCode: Boolean = false,
    ) : Exception(message)

    /**
     * Sends (or resends, passing the [previous] challenge) the OTP. Real numbers
     * ask the server first (LAUNDRY_OTP_APP_METHOD): it either sends the SMS
     * itself, or says Firebase — also the answer when it can't be reached or its
     * SMS is down, so login keeps working as before. With Firebase, it may read
     * the SMS itself, before or after the code-sent step: that credential goes to
     * [onAutoVerified], to log in via [verifyCredential].
     */
    suspend fun requestOtp(
        activity: Activity,
        phone: String,
        previous: Challenge?,
        onAutoVerified: (PhoneAuthCredential) -> Unit,
    ): Result<Challenge> = runCatching {
        if (isReviewNumber(phone)) return@runCatching requestBackendOtp(phone)
        // Our server couldn't be reached (a network that can't get to it, no signal): say so. Firebase
        // can't help then — its sending is off since 3 Nov, and its login needs our server too (9 Nov:
        // Laundry Express staff saw "Couldn't send OTP" on a network that couldn't reach us).
        val body = runCatching { api.requestOtp(phone, firebaseOk = true) }.getOrElse { throw AuthException(OFFLINE) }.body
        when {
            body?.success == true && body.challengeId != null && body.challengeToken != null ->
                backendChallenge(phone, body, sms = true)
            // The server's own limits (cooldown, daily cap) stand.
            body?.code != null && body.code != OTP_UNAVAILABLE ->
                throw AuthException(body.message ?: i18n("Couldn't send OTP — try again"))
            else -> requestFirebaseOtp(activity, phone, (previous as? Challenge.Firebase)?.resendToken, onAutoVerified)
        }
    }

    private suspend fun requestBackendOtp(phone: String): Challenge {
        val reply = runCatching { api.requestOtp(phone) }.getOrElse { throw AuthException(OFFLINE) }
        val body = reply.body
        if (body?.success != true || body.challengeId == null || body.challengeToken == null) {
            throw AuthException(body?.message ?: i18n("Couldn't send OTP — try again"))
        }
        return backendChallenge(phone, body, sms = false)
    }

    private fun backendChallenge(phone: String, body: OtpChallengeResponse, sms: Boolean) = Challenge.Backend(
        id = body.challengeId!!,
        token = body.challengeToken!!,
        phone = phone,
        nextSendAtMs = parseIsoMs(body.nextSendAt),
        attemptsRemaining = body.attemptsRemaining ?: 5,
        sms = sms,
    )

    private suspend fun requestFirebaseOtp(
        activity: Activity,
        phone: String,
        resendToken: PhoneAuthProvider.ForceResendingToken?,
        onAutoVerified: (PhoneAuthCredential) -> Unit,
    ): Challenge = suspendCancellableCoroutine { cont ->
        fun challenge(id: String, token: PhoneAuthProvider.ForceResendingToken?) = Challenge.Firebase(
            verificationId = id,
            resendToken = token,
            phone = phone,
            nextSendAtMs = System.currentTimeMillis() + RESEND_COOLDOWN_MS,
        )
        firebase.send(activity, phone, resendToken) { event ->
            when (event) {
                is FirebasePhoneAuth.Event.CodeSent ->
                    if (cont.isActive) cont.resume(challenge(event.verificationId, event.resendToken))
                is FirebasePhoneAuth.Event.AutoVerified -> {
                    // Instant verification can skip CodeSent entirely.
                    if (cont.isActive) cont.resume(challenge("", resendToken))
                    onAutoVerified(event.credential)
                }
                is FirebasePhoneAuth.Event.Failed ->
                    if (cont.isActive) cont.resumeWithException(sendError(event.error))
            }
        }
    }

    suspend fun verifyOtp(challenge: Challenge, otp: String): Result<Unit> = when (challenge) {
        is Challenge.Backend -> runCatching {
            val reply = runCatching { api.verifyOtp(challenge.id, challenge.token, otp, prefs.deviceId()) }
                .getOrElse { throw AuthException(OFFLINE) }
            val body = reply.body
            if (body?.success != true) {
                val attempts = body?.attemptsRemaining
                throw AuthException(
                    body?.message ?: i18n("Verification failed — try again"),
                    attemptsRemaining = attempts,
                    wrongCode = attempts != null && attempts > 0,
                )
            }
            finishLogin(body)
        }
        is Challenge.Firebase ->
            if (challenge.verificationId.isEmpty()) Result.failure(AuthException(i18n("Request a new OTP first")))
            else verifyCredential(firebase.credential(challenge.verificationId, otp))
    }

    /** Logs in with a Firebase credential (typed code or auto-read SMS). */
    suspend fun verifyCredential(credential: PhoneAuthCredential): Result<Unit> = runCatching {
        val idToken = try {
            firebase.idToken(credential)
        } catch (e: FirebaseException) {
            throw verifyError(e)
        }
        val reply = runCatching { api.firebaseLogin(idToken, prefs.deviceId()) }
            .getOrElse { throw AuthException(OFFLINE) }
        val body = reply.body
        if (body?.success != true) throw AuthException(body?.message ?: i18n("Verification failed — try again"))
        finishLogin(body)
    }

    private fun sendError(e: FirebaseException) = AuthException(
        when (e) {
            is FirebaseNetworkException -> OFFLINE
            is FirebaseTooManyRequestsException -> i18n("Too many OTP requests — try again later")
            is FirebaseAuthInvalidCredentialsException -> i18n("Enter a valid 10-digit mobile number")
            else -> i18n("Couldn't send OTP — try again")
        },
    )

    private fun verifyError(e: FirebaseException) = when {
        e is FirebaseNetworkException -> AuthException(OFFLINE)
        e is FirebaseTooManyRequestsException -> AuthException(i18n("Too many attempts — try again later"))
        e is FirebaseAuthInvalidCredentialsException && e.errorCode == "ERROR_SESSION_EXPIRED" ->
            AuthException(i18n("OTP expired — request a new one"))
        e is FirebaseAuthInvalidCredentialsException -> AuthException(i18n("Wrong OTP"), wrongCode = true)
        else -> AuthException(i18n("Verification failed — try again"))
    }

    /** Server credentials in hand: store them, then the initial sync / seed. */
    private suspend fun finishLogin(body: CredentialsResponse) {
        if (body.user == null && body.contexts.isNotEmpty()) return finishStaffLogin(body)
        val user = body.user ?: throw AuthException(i18n("Verification failed — try again"))

        // Local data left over from a DIFFERENT account (e.g. a dead session
        // followed by logging in with another number) must never be pushed
        // into this one.
        val prevPhone = prefs.userPhone.first()
        // Staff (1.0.20): this phone held only someone else's shop (a staff login) — its data isn't
        // this account's either, even with the same number (staff who were removed, then log in).
        val wasStaffOnly = shops.list().firstOrNull()?.staff != null
        // Only this same number's expired session keeps what's on the phone (unsent work goes up
        // next). After a logout (no number saved) it starts clean too: leftovers of the last login —
        // rows, or a sync position — made a pull skip this shop, and the sample shop then went up
        // over the real one (9 Nov 2026).
        if (prevPhone != user.phone || wasStaffOnly) {
            syncManager.exclusive {
                shops.forgetExtraShops() // back on the main shop, extra shops' data gone
                repo.clearAll(); askChat.clear(); askFiles.clear()
                prefs.resetSyncState() // checkpoints, sync v2 positions, number blocks: the old account's
                prefs.setSetupDone(false)
            }
        }

        prefs.setCredentials(
            access = body.accessToken ?: throw AuthException(i18n("Verification failed — try again")),
            accessExpiresAt = parseIsoMs(body.accessExpiresAt),
            refresh = body.refreshToken ?: throw AuthException(i18n("Verification failed — try again")),
            userId = user.id,
            phone = user.phone,
        )
        // CleverTap: this account from here on — before loggedIn flips, which starts
        // the billing check, the experiments fetch and the paywall-test gate, so
        // their events and profile properties (Paywall_Variant, Guide_Variant)
        // never land on the profile of whoever was logged in on this phone before.
        // Again below, with the shop name.
        Analytics.identify(user.id, user.phone, null)

        // A brand-new account may be in the hard-paywall test: PaywallGate waits
        // for the first billing check before showing setup (set before loggedIn flips).
        if (body.isNewUser) prefs.setPaywallCheckPending(true)
        // Its A/B groups too (services setup decides what setup step 2 is), before the
        // first setup screen draws. Bounded: offline, setup goes on with the defaults.
        if (body.isNewUser) runCatching { kotlinx.coroutines.withTimeout(5_000) { experiments.refresh() } }
        // Staff shops this number also works at — saved before loggedIn flips, so the app-start
        // refresh doesn't announce them as new ("added you as staff") at every login.
        if (body.contexts.isNotEmpty()) shopsRepo.applyStaff(body.contexts, announce = false)
        prefs.setLoggedIn(true)

        // Initial sync: pull this account's data if it exists. Failures are
        // non-fatal — the app works offline and syncs later. A just-created
        // account has nothing to pull, so it skips straight to seeding. The
        // shop list comes first, so a new phone pulls every shop.
        var downloaded = true
        if (!body.isNewUser) {
            shopsRepo.refresh()
            downloaded = syncManager.syncNow() is SyncManager.Result.Success
        }
        val existingAccount = repo.hasShop()
        // An existing number whose shop didn't come down (no internet, a timeout): never the sample
        // shop — pushed, it would replace the real one. Home waits on "Loading your shop…" until
        // [finishShopDownload] has it.
        val waitForShop = !existingAccount && !body.isNewUser && !downloaded
        if (!existingAccount && !waitForShop) {
            repo.ensureSeeded(shopPhone = user.phone)
            // Just pulled (or nothing to pull) — only the seed needs to go up.
            syncManager.pushNow()
        }
        // An existing shop isn't proof of setup (the seed went up at first
        // login): an account that never onboarded still gets name -> rate list
        // after paying.
        val onboarded = waitForShop || repo.isOnboarded()
        prefs.setShopDownloadPending(waitForShop)
        prefs.setSetupDone(onboarded)

        // Identify the owner so every event attributes to this shop, then the
        // funnel event. is_new_user / needs_setup = this account had no shop yet.
        Analytics.identify(user.id, user.phone, repo.currentShopName())
        CrashReporting.setUser(user.id)
        Analytics.loggedIn(isNewUser = !existingAccount && !waitForShop, needsSetup = !onboarded)
        MetaEvents.identify(user.id, user.phone)
        MetaEvents.loginSuccess(isNewUser = !existingAccount && !waitForShop)

        // Staff (1.0.20): this number also works in other shops as staff.
        if (body.contexts.isNotEmpty()) {
            Analytics.staffLoggedIn(body.contexts.size, hasOwnShop = true)
            // Their own shop has no orders (installed earlier, never used): open the staff shop.
            if (!waitForShop && !repo.hasOrders()) {
                shops.switchTo(com.dailyworks.apnalaundry.data.shops.staffShopId(body.contexts.first().staffId))
                prefs.setSetupDone(true)
                prefs.setStaffWelcomePending(true)
                Analytics.staffShopOpened("login")
            }
            syncManager.syncNow()
        }
    }

    /**
     * Staff (1.0.20, docs/specs/staff.md): a number that is only someone's staff. No account and
     * no setup — the main slot is their (first) staff shop, its staff token this phone's login,
     * and the app opens straight on the owner's shop. No sign-up events (not a new owner).
     */
    private suspend fun finishStaffLogin(body: CredentialsResponse) {
        val phone = body.phone ?: throw AuthException(i18n("Verification failed — try again"))
        val prevPhone = prefs.userPhone.first()
        if (prevPhone != null && prevPhone != phone) {
            shops.forgetExtraShops()
            repo.clearAll(); askChat.clear(); askFiles.clear()
            prefs.resetSyncState()
            prefs.setSetupDone(false)
        }
        // Back on this phone: keep the shop the main database already holds first; another shop
        // there would mix two shops' data, so it's cleared.
        val held = shops.ref(MAIN_SHOP)?.staff?.staffId
        val contexts = body.contexts.filter { !it.token.isNullOrBlank() }.sortedByDescending { it.staffId == held }
        val first = contexts.firstOrNull() ?: throw AuthException(i18n("Verification failed — try again"))
        if (held != first.staffId) {
            shops.forgetExtraShops()
            repo.clearAll(); askChat.clear(); askFiles.clear()
            prefs.resetSyncState() // the main database now holds another shop: start its sync afresh
        }
        prefs.setCredentials(
            access = first.token!!, accessExpiresAt = parseIsoMs("2099-12-31T00:00:00.000Z"),
            refresh = first.token, userId = "staff-$phone", phone = phone,
        )
        shopsRepo.applyStaff(contexts, announce = false, asMain = true)
        prefs.setSetupDone(true)
        prefs.setStaffWelcomePending(true)
        // CleverTap: the person's own profile (not the owner's); every event says role = staff.
        Analytics.identify("staff-$phone", phone, first.name.ifBlank { null })
        Analytics.setStaffMode(first.staffId, first.shopName)
        CrashReporting.setUser("staff-$phone")
        prefs.setLoggedIn(true)
        syncManager.syncNow()
        Analytics.staffLoggedIn(contexts.size, hasOwnShop = false)
        Analytics.staffShopOpened("login")
    }

    private companion object {
        val OFFLINE = i18n("No internet — check your connection and try again")
        const val RESEND_COOLDOWN_MS = 30_000L
        /** The server couldn't send its SMS: fall back to Firebase. */
        const val OTP_UNAVAILABLE = "OTP_UNAVAILABLE"

        // 10000000xx: the backend's app-review numbers (not real Indian mobiles).
        fun isReviewNumber(phone: String) = phone.startsWith("10000000")
    }

    /**
     * The shop of an existing number didn't come down at login ([finishLogin]): try again. Once the
     * server has answered: its shop — or, if it really has none, a new shop's setup (the sample shop
     * now). True when done; [Prefs.setupDone] then says where to go.
     */
    suspend fun finishShopDownload(): Boolean {
        if (!prefs.shopDownloadPending.first()) return true
        if (!repo.hasShop()) {
            val r = syncManager.syncNow()
            if (r !is SyncManager.Result.Success && !repo.hasShop()) return false
            if (!repo.hasShop()) {
                repo.ensureSeeded(shopPhone = prefs.userPhone.first())
                syncManager.pushNow()
            }
        }
        prefs.setSetupDone(repo.isOnboarded())
        prefs.setShopDownloadPending(false)
        val id = prefs.userId.first(); val phone = prefs.userPhone.first()
        if (id != null && phone != null) Analytics.identify(id, phone, repo.currentShopName())
        return true
    }

    /**
     * Staff (1.0.20): the login ended on a phone that was only someone's staff (the owner removed
     * it, or deleted the shop) — that shop's data leaves the phone at once, whatever call noticed.
     */
    suspend fun dropStaffShopIfLoggedOut() {
        if (prefs.loggedIn.first()) return
        val main = shops.list().firstOrNull() ?: return
        if (main.staff == null) return
        syncManager.exclusive {
            shops.forgetExtraShops()
            repo.clearAll(); askChat.clear(); askFiles.clear()
            prefs.resetSyncState()
            prefs.setSetupDone(false)
        }
    }

    /**
     * Push-then-logout. Fails (session kept) if unsynced work can't be pushed
     * for a transient reason — but a dead session can never sync again, so it
     * doesn't block logout.
     */
    suspend fun logout(): Result<Unit> = runCatching {
        if (syncManager.hasPendingChanges(skipLocked = true)) {
            val r = syncManager.syncNow()
            val authDead = (r as? SyncManager.Result.Error)?.authDead == true
            if (!authDead && syncManager.hasPendingChanges(skipLocked = true)) {
                // Shown as is by the logout message (AppNavGraph; not logged): translated here.
                throw AuthException(tr("Couldn't sync your latest changes — check internet and try again"))
            }
        }
        prefs.accessToken.first()?.let { token ->
            runCatching { api.logout(token) } // best-effort server-side revoke
        }
        // Get customers (1.0.22): this phone stops getting the account's lead pushes; its leads go.
        runCatching { devices.forget() }
        leads.clear()
        askChat.clear(); askFiles.clear()
        Analytics.loggedOut()
        CrashReporting.setUser(null)
        MetaEvents.clearIdentity()
        // With no sync running: a pull in flight would write this account's rows and positions back.
        syncManager.exclusive {
            shops.forgetExtraShops() // before the prefs reset: it needs the shop list
            prefs.logoutAndReset()
            repo.clearAll()
        }
    }
}
