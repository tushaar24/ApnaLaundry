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
    // ---- multi-shop + staff (data/shops, data/sync/IdPool) ----
    /** The shop list (JSON of List<ShopRef>, see ShopDirectory); null = just the main shop. */
    val shops: String? = null,
    /** The shop on screen. */
    val activeShop: String = MAIN_SHOP,
    /** Each extra shop's sync positions (the main shop keeps syncCheckpoint / syncSeq / fullPullDone). */
    val shopSync: Map<String, ShopSyncPos> = emptyMap(),
    /** Staff: reserved number blocks, "<shop>|<kind>" -> [next, end]. */
    val idBlocks: Map<String, List<Int>> = emptyMap(),
    /** Staff: the owner's shops that have staff (they number from reserved blocks then). */
    val shopsWithStaff: Set<String> = emptySet(),
    /** Staff: the server's experiments.staff — Settings shows Staff instead of "Coming later". */
    val staffEnabled: Boolean = false,
    /** Staff: show the once-only "Welcome — you're staff at …" card on Home. */
    val staffWelcomePending: Boolean = false,
    // ---- A/B groups from GET /experiments, the demo video, the guide's mute, the bill Contacts ask (Android Prefs) ----
    val guideVariant: String? = null,
    val customerFlow: String? = null,
    val servicesSetup: String? = null,
    val billContactsAsk: String? = null,
    /** Contacts were asked at a bill send on this phone (never asked there again; Android "bill_share"/contacts_asked). */
    val billContactsAsked: Boolean = false,
    val demoVideoUrl: String? = null,
    val tourMuted: Boolean = false,
    // ---- Get customers (leads): the server's experiments.leads (Settings entry, Home card) ----
    val leadsEnabled: Boolean = false,
    // ---- the assistant ("Ask") ----
    /** On for this shop, as the server last said (GET /assistant/config); unset = off. */
    val assistantOn: Boolean = false,
    /** Read Ask's answers aloud (kept on logout, like Android). */
    val assistantSpeak: Boolean = true,
)

/** One extra shop's sync positions (multi-shop). */
@Serializable
data class ShopSyncPos(val checkpoint: Long = 0, val seq: Long = 0, val fullPullDone: Boolean = false)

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
    // A/B groups (ExperimentsRepository), the demo video (AppConfigRepository), the guide's mute (TourVoice).
    val guideVariant: Flow<String?> get() = field { it.guideVariant }
    val customerFlow: Flow<String?> get() = field { it.customerFlow }
    val servicesSetup: Flow<String?> get() = field { it.servicesSetup }
    val billContactsAsk: Flow<String?> get() = field { it.billContactsAsk }
    val demoVideoUrl: Flow<String?> get() = field { it.demoVideoUrl }
    val tourMuted: Flow<Boolean> get() = field { it.tourMuted }
    suspend fun setGuideVariant(v: String) = edit { it.copy(guideVariant = v) }
    suspend fun setCustomerFlow(v: String?) = edit { it.copy(customerFlow = v) }
    suspend fun setServicesSetup(v: String?) = edit { it.copy(servicesSetup = v) }
    suspend fun setBillContactsAsk(v: String?) = edit { it.copy(billContactsAsk = v) }
    fun setBillContactsAsked() = edit { it.copy(billContactsAsked = true) }
    suspend fun setDemoVideoUrl(v: String) = edit { it.copy(demoVideoUrl = v) }
    suspend fun setTourMuted(v: Boolean) = edit { it.copy(tourMuted = v) }
    // Android experiments / features that iOS doesn't run: fixed answers.
    val staffEnabled: Flow<Boolean> get() = field { it.staffEnabled }
    val leadsEnabled: Flow<Boolean> get() = field { it.leadsEnabled }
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
    suspend fun setLeadsEnabled(v: Boolean) = edit { it.copy(leadsEnabled = v) }

    fun deviceId(): String = current.deviceId ?: Platform.newUuid().also { id -> edit { it.copy(deviceId = id) } }

    fun setCredentials(access: String, accessExpiresAt: Long, refresh: String, userId: String, phone: String) = edit {
        it.copy(accessToken = access, accessExpiresAt = accessExpiresAt, refreshToken = refresh, userId = userId, userPhone = phone)
    }

    fun setAccessPair(access: String, accessExpiresAt: Long, refresh: String) = edit {
        it.copy(accessToken = access, accessExpiresAt = accessExpiresAt, refreshToken = refresh)
    }

    fun clearCredentials() = edit { it.copy(accessToken = null, accessExpiresAt = 0, refreshToken = null) }

    fun resetSyncState() = edit {
        it.copy(syncCheckpoint = 0, syncSeq = 0, fullPullDone = false, shopSync = emptyMap(), idBlocks = emptyMap(), shopsWithStaff = emptySet())
    }

    // ---- multi-shop + staff (the Android app's per-shop Prefs keys) ----
    val shopsJson: Flow<String?> get() = field { it.shops }
    val activeShop: Flow<String> get() = field { it.activeShop }
    val staffWelcomePending: Flow<Boolean> get() = field { it.staffWelcomePending }
    fun setShops(json: String) = edit { it.copy(shops = json) }
    fun setActiveShop(id: String) = edit { it.copy(activeShop = id) }
    fun setStaffEnabled(v: Boolean) = edit { it.copy(staffEnabled = v) }
    fun setStaffWelcomePending(v: Boolean) = edit { it.copy(staffWelcomePending = v) }

    /** [shop]'s sync positions (the main shop's are the original fields). */
    fun syncPos(shop: String): ShopSyncPos = current.let {
        if (shop == MAIN_SHOP) ShopSyncPos(it.syncCheckpoint, it.syncSeq, it.fullPullDone) else it.shopSync[shop] ?: ShopSyncPos()
    }

    fun setSyncPos(shop: String, pos: ShopSyncPos) = edit {
        if (shop == MAIN_SHOP) it.copy(syncCheckpoint = pos.checkpoint, syncSeq = pos.seq, fullPullDone = pos.fullPullDone)
        else it.copy(shopSync = it.shopSync + (shop to pos))
    }

    fun idBlock(shop: String, kind: String): Pair<Int, Int>? =
        current.idBlocks["$shop|$kind"]?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    fun setIdBlock(shop: String, kind: String, next: Int, end: Int) = edit { it.copy(idBlocks = it.idBlocks + ("$shop|$kind" to listOf(next, end))) }
    fun shopHasStaff(shop: String): Boolean = shop in current.shopsWithStaff
    fun setShopHasStaff(shop: String, v: Boolean) = edit { it.copy(shopsWithStaff = if (v) it.shopsWithStaff + shop else it.shopsWithStaff - shop) }

    /** One shop leaves this phone (deleted, or a removed staff shop): everything saved for it goes. */
    fun clearShopState(shop: String) = edit {
        it.copy(
            shopSync = it.shopSync - shop,
            idBlocks = it.idBlocks.filterKeys { k -> !k.startsWith("$shop|") },
            shopsWithStaff = it.shopsWithStaff - shop,
        )
    }

    /** Logout: everything but this phone's own settings (language, device id). */
    fun logoutAndReset() = edit {
        PrefsData(
            language = it.language, deviceId = it.deviceId,
            // Kept, as on Android: this phone's switches, not the account's.
            billContactsAsk = it.billContactsAsk, billContactsAsked = it.billContactsAsked, demoVideoUrl = it.demoVideoUrl, tourMuted = it.tourMuted,
            assistantSpeak = it.assistantSpeak,
        )
    }

    private fun load(): PrefsData {
        val name = fileName ?: return PrefsData()
        val text = Platform.readFile(name) ?: return PrefsData()
        return runCatching { json.decodeFromString(PrefsData.serializer(), text) }.getOrDefault(PrefsData())
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
