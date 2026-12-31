package com.dailyworks.apnalaundry.data.remote

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.Prefs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Hands out a valid access token, refreshing (single-flight, mutex-guarded) when the stored
 * one is within 30s of expiry. Refresh tokens are single-use on the server, so the rotated
 * pair is saved before this returns. Null = no usable token: offline with an expired token
 * (sync retries later) or a dead session (401 on refresh: credentials wiped, logged out).
 * Port of the Android app's TokenManager.
 */
class TokenManager(private val prefs: Prefs, private val api: AuthApi) {
    private val mutex = Mutex()

    suspend fun validAccessToken(): String? = mutex.withLock {
        val access = prefs.current.accessToken ?: return null
        if (Platform.nowMs() < prefs.current.accessExpiresAt - 30_000) return access
        refreshLocked()
    }

    /** After a request still got a 401 with a fresh-looking token. */
    suspend fun forceRefresh(): String? = mutex.withLock { refreshLocked() }

    private suspend fun refreshLocked(): String? {
        val refresh = prefs.current.refreshToken ?: return null
        val reply = runCatching { api.refresh(refresh) }.getOrNull() ?: return null // offline
        if (reply.status == 401) {
            prefs.clearCredentials()
            prefs.edit { it.copy(loggedIn = false) }
            return null
        }
        val body = reply.body
        if (body?.success != true || body.accessToken == null || body.refreshToken == null) return null
        prefs.setAccessPair(body.accessToken, parseIsoMs(body.accessExpiresAt), body.refreshToken)
        return body.accessToken
    }
}
