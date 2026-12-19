package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.data.AppConfigRepository
import com.dailyworks.apnalaundry.data.AuthRepository
import com.dailyworks.apnalaundry.data.experiments.ExperimentsRepository
import com.dailyworks.apnalaundry.data.sync.ShopMediaApi
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.shops.ShopsRepository
import com.dailyworks.apnalaundry.data.staff.StaffRepository
import com.dailyworks.apnalaundry.data.sync.IdPool
import com.dailyworks.apnalaundry.data.sync.SyncApi
import com.dailyworks.apnalaundry.data.sync.SyncManager
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The app's objects, made once (the Android app does this with Koin; a hand-written graph
 * is enough here). Also runs sync: soon after every change ([requestSync]) and every minute
 * while the app is open.
 */
class AppGraph(
    client: HttpClient = AuthApi.defaultClient(),
    val prefs: Prefs = Prefs(),
    val store: LocalStore = LocalStore(),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val authApi = AuthApi(client)
    val tokens = TokenManager(prefs, authApi)
    /** Multi-shop: every shop's store ([store] is the main one) and which one is on screen. */
    val shops = ShopDirectory(prefs, store)
    val syncApi = SyncApi(client, tokens, shops = shops)
    val repo = LaundryRepository(shops)
    /** Staff (1.0.20): reserved order / customer numbers. */
    val idPool = IdPool(prefs, syncApi, shops).also { repo.idPool = it }
    val sync = SyncManager(prefs, syncApi, shops, idPool)
    val shopsRepo = ShopsRepository(syncApi, shops, repo, prefs)
    val staff = StaffRepository(client, tokens, shops, prefs)
    val auth = AuthRepository(authApi, prefs, sync, repo, shops, shopsRepo)

    /** Staff (1.0.20): a phone that is only someone's staff — no account of its own (no billing, no shop list). */
    val staffOnly: Boolean get() = shops.list().firstOrNull()?.staff != null
    // ---- logo / sample bill, A/B groups, app config (Android: LogoStore's api, ExperimentsRepository, AppConfigRepository) ----
    val media = ShopMediaApi(client, tokens)
    val experiments = ExperimentsRepository(client, tokens, prefs)
    val appConfig = AppConfigRepository(client, prefs)
    // Get customers (leads, Android 1.0.22): the screen's state + this phone's push registration.
    val leadsApi = com.dailyworks.apnalaundry.data.leads.LeadsApi(client, tokens)
    val leads = com.dailyworks.apnalaundry.data.leads.LeadsRepository(leadsApi, prefs)
    val deviceRegistrar = com.dailyworks.apnalaundry.data.leads.DeviceRegistrar(leadsApi, prefs)
    /** The assistant ("Ask") over /api/laundry/assistant. */
    val assistantApi = com.dailyworks.apnalaundry.data.assistant.AssistantApi(client, tokens, prefs)

    private val _syncing = MutableStateFlow(false)
    /** A sync is running (the Home header shows it). */
    val syncing: StateFlow<Boolean> = _syncing

    private val _lastError = MutableStateFlow<String?>(null)
    /** The last sync's failure (null when it worked); offline is normal, the screens stay usable. */
    val lastSyncError: StateFlow<String?> = _lastError

    private var pending: Job? = null
    private var ticker: Job? = null

    /** Syncs 2 s after the last change (several quick taps → one push). */
    fun requestSync() {
        pending?.cancel()
        pending = scope.launch { delay(2_000); syncOnce() }
    }

    suspend fun syncOnce(): SyncManager.Result {
        _syncing.value = true
        val r = try { sync.syncNow() } finally { _syncing.value = false }
        _lastError.value = (r as? SyncManager.Result.Error)?.message
        if (r is SyncManager.Result.Success) refreshBilling()
        return r
    }

    /** App in front: sync now and every 60 s. */
    fun startForegroundSync() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (true) { syncOnce(); delay(60_000) }
        }
    }

    fun stopForegroundSync() { ticker?.cancel(); ticker = null }

    /** The plan + free orders, saved for the order limit (offline it keeps the last answer). */
    suspend fun refreshBilling() {
        if (staffOnly) return
        val s = runCatching { syncApi.billingStatus() }.getOrNull() ?: return
        if (!s.success) return
        prefs.edit { it.copy(subscriptionActive = s.hasAccess, freeOrders = s.freeOrders) }
    }

    /** A new order may be made: a plan, or under the free orders (deleted ones count). */
    fun orderAllowed(): Boolean = prefs.current.subscriptionActive || repo.freeLimitOrderCount() < prefs.current.freeOrders
}
