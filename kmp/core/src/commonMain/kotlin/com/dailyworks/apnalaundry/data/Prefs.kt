package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.core.Platform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The shop from before multi-shop — its id in the app and over the API. */
const val MAIN_SHOP = "main"

/**
 * Small app-level flags + login credentials + sync position, kept out of the shop data
 * (the Android app's DataStore Prefs, as one JSON file). The access / refresh tokens live in
 * the app's private Application Support folder, like the Android app keeps them in its
 * private DataStore.
 */
@Serializable
data class PrefsData(
    val loggedIn: Boolean = false,
    val setupDone: Boolean = false,
    val accessToken: String? = null,
    val accessExpiresAt: Long = 0,
    val refreshToken: String? = null,
    val userId: String? = null,
    val userPhone: String? = null,
    val deviceId: String? = null,
    val syncCheckpoint: Long = 0,
    val syncSeq: Long = 0,
    /** The first full pull is done (expenses included) — later pulls go by the checkpoint / seq. */
    val fullPullDone: Boolean = false,
    /** The app's language code (picked on this phone, kept on logout). */
    val language: String? = null,
    /** Billing, as last read from the server (no network needed to decide the order limit). */
    val subscriptionActive: Boolean = false,
    val freeOrders: Int = DEFAULT_FREE_ORDERS,
    val hideAmounts: Boolean = false,
    val tourStage: String? = null,
    val tourOrder: Int? = null,
    val guideNewShop: Boolean = false,
    val firstOrderPaywallShown: Boolean = false,
    // ---- the assistant ("Ask") ----
    /** On for this shop, as the server last said (GET /assistant/config); unset = off. */
    val assistantOn: Boolean = false,
    /** Read Ask's answers aloud (kept on logout, like Android). */
    val assistantSpeak: Boolean = true,
)

/** Orders a shop can have without a plan, unless the server says more (same as Android). */
const val DEFAULT_FREE_ORDERS = 5

class Prefs(private val fileName: String? = "prefs.json") {
    private val _data = MutableStateFlow(load())
    val data: StateFlow<PrefsData> = _data
    val current: PrefsData get() = _data.value

    fun edit(change: (PrefsData) -> PrefsData) {
        _data.update(change)
        fileName?.let { Platform.writeFile(it, json.encodeToString(PrefsData.serializer(), _data.value)) }
    }

    /** This install's id for device sessions (made once, kept on logout). */
    // ---- the Android app's Prefs API (flows + suspend setters), so its screens port unchanged ----
    private fun <T> field(get: (PrefsData) -> T): Flow<T> = data.map(get).distinctUntilChanged()
    val loggedIn: Flow<Boolean> get() = field { it.loggedIn }
    val setupDone: Flow<Boolean> get() = field { it.setupDone }
    val hideAmounts: Flow<Boolean> get() = field { it.hideAmounts }
    val userId: Flow<String?> get() = field { it.userId }
    val userPhone: Flow<String?> get() = field { it.userPhone }
    val language: Flow<String?> get() = field { it.language }
    val tourStage: Flow<String?> get() = field { it.tourStage }
    val tourOrder: Flow<Int?> get() = field { it.tourOrder }
    val guideNewShop: Flow<Boolean> get() = field { it.guideNewShop }
    val firstOrderPaywallShown: Flow<Boolean> get() = field { it.firstOrderPaywallShown }
    // Android experiments / features that iOS doesn't run: fixed answers.
    val guideVariant: Flow<String?> = flowOf(null)          // no guide on iOS
    val customerFlow: Flow<String?> = flowOf(null)          // legacy flow
    val servicesSetup: Flow<String?> = flowOf(null)         // sample services
    val billContactsAsk: Flow<String?> = flowOf(null)
    val staffEnabled: Flow<Boolean> = flowOf(false)
    val leadsEnabled: Flow<Boolean> = flowOf(false)
    val assistantOn: Flow<Boolean> get() = field { it.assistantOn }
    val assistantSpeak: Flow<Boolean> get() = field { it.assistantSpeak }
    suspend fun setAssistantOn(v: Boolean) = edit { it.copy(assistantOn = v) }
    suspend fun setAssistantSpeak(v: Boolean) = edit { it.copy(assistantSpeak = v) }
    val shopDownloadPending: Flow<Boolean> = flowOf(false)
    val paywallGroup: Flow<String?> = flowOf(null)
    val paywallCheckPending: Flow<Boolean> = flowOf(false)
    suspend fun setSetupDone(v: Boolean) = edit { it.copy(setupDone = v) }
    suspend fun setHideAmounts(v: Boolean) = edit { it.copy(hideAmounts = v) }
    suspend fun setTourStage(v: String) = edit { it.copy(tourStage = v) }
    suspend fun setTourOrder(id: Int) = edit { it.copy(tourOrder = id) }
    suspend fun setGuideNewShop(v: Boolean) = edit { it.copy(guideNewShop = v) }
    suspend fun setFirstOrderPaywallShown() = edit { it.copy(firstOrderPaywallShown = true) }

    fun deviceId(): String = current.deviceId ?: Platform.newUuid().also { id -> edit { it.copy(deviceId = id) } }

    fun setCredentials(access: String, accessExpiresAt: Long, refresh: String, userId: String, phone: String) = edit {
        it.copy(accessToken = access, accessExpiresAt = accessExpiresAt, refreshToken = refresh, userId = userId, userPhone = phone)
    }

    fun setAccessPair(access: String, accessExpiresAt: Long, refresh: String) = edit {
        it.copy(accessToken = access, accessExpiresAt = accessExpiresAt, refreshToken = refresh)
    }

    fun clearCredentials() = edit { it.copy(accessToken = null, accessExpiresAt = 0, refreshToken = null) }

    fun resetSyncState() = edit { it.copy(syncCheckpoint = 0, syncSeq = 0, fullPullDone = false) }

    /** Logout: everything but this phone's own settings (language, device id). */
    fun logoutAndReset() = edit { PrefsData(language = it.language, deviceId = it.deviceId, assistantSpeak = it.assistantSpeak) }

    private fun load(): PrefsData {
        val name = fileName ?: return PrefsData()
        val text = Platform.readFile(name) ?: return PrefsData()
        return runCatching { json.decodeFromString(PrefsData.serializer(), text) }.getOrDefault(PrefsData())
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
