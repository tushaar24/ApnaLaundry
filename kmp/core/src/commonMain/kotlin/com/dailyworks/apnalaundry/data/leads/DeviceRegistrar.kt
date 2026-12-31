package com.dailyworks.apnalaundry.data.leads

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Port of the Android app's data/leads/DeviceRegistrar.kt: tells the server this phone's push
 * token (POST /api/laundry/devices), so a new lead can be pushed to the owner the moment the team
 * sends it. Sent after login and again when it changes, re-sent at most once a day per account,
 * removed at logout. Never for a staff-only phone.
 *
 * iOS: TODO(APNs) — nothing hands this a token yet. iOS push needs (1) the Push Notifications
 * capability + an APNs key on Apple's side, (2) the token from
 * `application(_:didRegisterForRemoteNotificationsWithDeviceToken:)` (or Firebase Messaging's FCM
 * token for the APNs token) passed to `PushEntryKt.onPushToken(token:)`, and (3) the backend's
 * routes/laundry-devices.js storing `platform: 'ios'` (it records every token as 'android' and
 * sends through FCM today). Until then [sync] returns at once (no token) and nothing is registered.
 * Kept in its own file (push.json) like Android keeps it in its own "push" SharedPreferences.
 */
class DeviceRegistrar(private val api: LeadsApi, private val prefs: Prefs, private val fileName: String? = "push.json") {
    @Serializable
    internal data class Saved(val token: String? = null, val registeredFor: String? = null, val registeredAt: Long = 0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var saved: Saved = load()

    /** The platform handed us a push token (app start / refresh). */
    fun onToken(token: String) {
        val had = saved.token
        saved = saved.copy(token = token).let { if (had != token) it.copy(registeredFor = null) else it }
        save()
        scope.launch { runCatching { sync() } }
    }

    /** Register if logged in and not registered for this account + token in the last day. */
    suspend fun sync() {
        if (!prefs.loggedIn.first()) return
        val token = saved.token ?: return
        val user = prefs.userId.first() ?: return
        val key = "$user:${token.hashCode()}"
        val fresh = saved.registeredFor == key && Platform.nowMs() - saved.registeredAt < DAY_MS
        if (fresh) return
        if (api.registerDevice(token, Platform.appVersion.toIntOrNull() ?: 0)) {
            saved = saved.copy(registeredFor = key, registeredAt = Platform.nowMs())
            save()
        }
    }

    /** Logout: the server stops pushing this owner's leads to this phone. Best effort. */
    suspend fun forget() {
        val token = saved.token
        saved = saved.copy(registeredFor = null, registeredAt = 0)
        save()
        if (token != null) runCatching { api.unregisterDevice(token) }
    }

    private fun load(): Saved {
        val name = fileName ?: return Saved()
        val text = Platform.readFile(name) ?: return Saved()
        return runCatching { json.decodeFromString(Saved.serializer(), text) }.getOrDefault(Saved())
    }

    private fun save() {
        fileName?.let { Platform.writeFile(it, json.encodeToString(Saved.serializer(), saved)) }
    }

    private companion object {
        const val DAY_MS = 24 * 3600 * 1000L
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
