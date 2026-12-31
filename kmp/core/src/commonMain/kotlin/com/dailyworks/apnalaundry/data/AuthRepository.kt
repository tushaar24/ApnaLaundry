package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.CredentialsResponse
import com.dailyworks.apnalaundry.data.remote.parseIsoMs
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.shops.ShopsRepository
import com.dailyworks.apnalaundry.data.shops.staffShopId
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
    private val shops: ShopDirectory,
    private val shopsRepo: ShopsRepository,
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
        if (body.user == null && body.contexts.isNotEmpty()) return finishStaffLogin(body)
        val user = body.user ?: throw AuthException(i18n("Verification failed — try again"))
        // Data left from a DIFFERENT account must never be pushed into this one. Staff (1.0.20): nor
        // a phone that held only someone else's shop (a staff login), even with the same number.
        val wasStaffOnly = shops.list().firstOrNull()?.staff != null
        if (prefs.current.userPhone != user.phone || wasStaffOnly) {
            sync.exclusive {
                shops.forgetExtraShops() // back on the main shop, extra shops' data gone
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
        // Staff shops this number also works at — saved before the first sync, so the app-start
        // refresh doesn't announce them as new ("added you as staff") at every login.
        if (body.contexts.isNotEmpty()) shopsRepo.applyStaff(body.contexts, announce = false)
        prefs.edit { it.copy(loggedIn = true) }

        // First sync: this account's shops, if it has any (the shop list first, so a new phone
        // pulls every shop). Not fatal offline (the app syncs later).
        var downloaded = true
        if (!body.isNewUser) {
            shopsRepo.refresh()
            downloaded = sync.syncNow() is SyncManager.Result.Success
        }
        val existing = repo.hasShop()
        // An existing number whose shop didn't come down: never the sample shop (pushed, it would
        // replace the real one) — wait for the shop instead.
        if (!existing && !body.isNewUser && !downloaded) return LoginOutcome.WAIT_FOR_SHOP
        if (!existing) {
            repo.ensureSeeded(user.phone)
            sync.pushNow()
        }
        var onboarded = repo.isOnboarded()
        prefs.edit { it.copy(setupDone = onboarded) }
        // Staff (1.0.20): this number also works in other shops as staff.
        if (body.contexts.isNotEmpty()) {
            Analytics.staffLoggedIn(body.contexts.size, hasOwnShop = true)
            // Their own shop has no orders (installed earlier, never used): open the staff shop.
            if (!repo.hasOrders()) {
                body.contexts.firstOrNull { !it.token.isNullOrBlank() }?.let { shops.switchTo(staffShopId(it.staffId)) }
                onboarded = true
                prefs.edit { it.copy(setupDone = true, staffWelcomePending = true) }
                Analytics.staffShopOpened("login")
            }
            sync.syncNow()
        }
        return if (onboarded) LoginOutcome.HOME else LoginOutcome.SETUP
    }

    /**
     * Staff (1.0.20, docs/specs/staff.md): a number that is only someone's staff. No account and
     * no setup — the main slot is their (first) staff shop, its staff token this phone's login,
     * and the app opens straight on the owner's shop.
     */
    private suspend fun finishStaffLogin(body: CredentialsResponse): LoginOutcome {
        val phone = body.phone ?: throw AuthException(i18n("Verification failed — try again"))
        val prevPhone = prefs.current.userPhone
        if (prevPhone != null && prevPhone != phone) {
            sync.exclusive {
                shops.forgetExtraShops()
                repo.clearAll()
                prefs.resetSyncState()
                prefs.edit { it.copy(setupDone = false) }
            }
        }
        // Back on this phone: keep the shop the main store already holds first; another shop
        // there would mix two shops' data, so it's cleared.
        val held = shops.ref(MAIN_SHOP)?.staff?.staffId
        val contexts = body.contexts.filter { !it.token.isNullOrBlank() }.sortedByDescending { it.staffId == held }
        val first = contexts.firstOrNull() ?: throw AuthException(i18n("Verification failed — try again"))
        if (held != first.staffId) {
            sync.exclusive {
                shops.forgetExtraShops()
                repo.clearAll()
                prefs.resetSyncState() // the main store now holds another shop: start its sync afresh
            }
        }
        prefs.setCredentials(
            access = first.token!!, accessExpiresAt = parseIsoMs("2099-12-31T00:00:00.000Z"),
            refresh = first.token, userId = "staff-$phone", phone = phone,
        )
        shopsRepo.applyStaff(contexts, announce = false, asMain = true)
        prefs.edit { it.copy(setupDone = true, staffWelcomePending = true) }
        Analytics.setStaffMode(first.staffId, first.shopName)
        prefs.edit { it.copy(loggedIn = true) }
        sync.syncNow()
        Analytics.staffLoggedIn(contexts.size, hasOwnShop = false)
        Analytics.staffShopOpened("login")
        return LoginOutcome.HOME
    }

    /**
     * Staff (1.0.20): the login ended on a phone that was only someone's staff (the owner removed
     * it, or deleted the shop) — that shop's data leaves the phone at once, whatever call noticed.
     */
    suspend fun dropStaffShopIfLoggedOut() {
        if (prefs.current.loggedIn) return
        val main = shops.list().firstOrNull() ?: return
        if (main.staff == null) return
        sync.exclusive {
            shops.forgetExtraShops()
            repo.clearAll()
            prefs.resetSyncState()
            prefs.edit { it.copy(setupDone = false) }
        }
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
        if (sync.hasPendingChanges(skipLocked = true)) {
            val r = sync.syncNow()
            val authDead = (r as? SyncManager.Result.Error)?.authDead == true
            if (!authDead && sync.hasPendingChanges(skipLocked = true)) {
                throw AuthException(tr("Couldn't sync your latest changes — check internet and try again"))
            }
        }
        prefs.current.accessToken?.let { token -> runCatching { api.logout(token) } }
        sync.exclusive {
            shops.forgetExtraShops() // before the prefs reset: it needs the shop list
            prefs.logoutAndReset()
            repo.clearAll()
        }
    }

    companion object {
        val OFFLINE = i18n("No internet — check your connection and try again")
    }
}
