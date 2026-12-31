package com.dailyworks.apnalaundry.data.sync

import com.dailyworks.apnalaundry.data.MAIN_SHOP
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.ShopSyncPos
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.shops.StaffEvent
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.local.StoreData
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The offline-first sync engine (port of the Android app's SyncManager). The local stores stay
 * the source of truth for the screens; one sync = push then pull, for every shop on this phone —
 * the one on screen first, each with its own store, positions and X-Laundry-Shop (a staff entry
 * with its own token); one shop failing doesn't stop the others:
 *  - push: every dirty row; on success the dirty flag is cleared, guarded by `updatedAt` so
 *    rows edited while the push was in flight stay dirty. Rows the server kept its own copy
 *    of (`refused`, sync v2) are put back here.
 *  - pull?afterSeq=<server sequence> (or by the time checkpoint before the first sequence):
 *    every row the server wrote since, applied unless the local row still has unsent changes.
 * Wire format and rules are the Android app's, so both apps sync the same shop.
 */
class SyncManager(
    private val prefs: Prefs,
    private val api: SyncApi,
    private val shops: ShopDirectory,
    private val idPool: IdPool? = null,
) {
    /** One shop, the old way (tests): [store] is the main shop. */
    constructor(prefs: Prefs, api: SyncApi, store: LocalStore) : this(prefs, api, ShopDirectory(prefs, store))

    sealed interface Result {
        data object Success : Result
        data object Skipped : Result
        /** [authDead]: the session itself is gone (not a passing network failure). */
        data class Error(val message: String, val authDead: Boolean = false) : Result
    }

    private val mutex = Mutex()

    /** Fires after a pull applies another device's changes (to the shop on screen). */
    val remoteChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** [block] with no sync running (a wipe must not race a pull in flight). */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Staff: a staff member's number switch changed — the re-pull it needs, right away. */
    private var resyncPending = false

    suspend fun syncNow(): Result = runLocked {
        forEachShop { pushOnce(it); pullOnce(it); topUpIds(it) }
        if (resyncPending) { resyncPending = false; forEachShop { pullOnce(it) } }
    }

    /** Push only — a brand-new account right after seeding (a pull can't return anything). */
    suspend fun pushNow(): Result = runLocked { forEachShop { pushOnce(it) } }

    /**
     * Unsent changes anywhere. [skipLocked]: leave out staff shops whose owner's plan has ended —
     * their changes can't go up until the owner renews, so they mustn't block a logout.
     */
    fun hasPendingChanges(skipLocked: Boolean = false): Boolean =
        shops.list().filter { !skipLocked || it.staff?.planOn() != false }.any { shops.db(it.id).current.hasDirty }

    private suspend fun topUpIds(shop: String) {
        val s = shops.db(shop).current.shop ?: return
        idPool?.topUp(shop, s.nextOrder, s.nextCust)
    }

    /** The shop on screen first; a failing shop doesn't stop the rest (its error is reported). */
    private suspend fun forEachShop(work: suspend (String) -> Unit) {
        val ids = (listOf(shops.activeId.value) + shops.list().map { it.id }).distinct()
        var failed: Exception? = null
        for (id in ids) {
            if (shops.ref(id) == null) continue // left the phone during this round
            try {
                work(id)
            } catch (e: NotLoggedInException) {
                throw e
            } catch (e: StaffRemovedException) {
                // Staff (1.0.20): the owner removed this phone from that shop — it leaves the phone.
                val name = shops.ref(e.shop)?.name.orEmpty()
                shops.remove(e.shop)
                shops.staffEvents.tryEmit(StaffEvent.Removed(name))
            } catch (e: OwnerPlanEndedException) {
                // Not an error: the shop shows "ask the owner to renew" until the plan is back.
                shops.updateStaff(e.shop) { it.copy(ownerPlanActive = false) }
            } catch (e: Exception) {
                if (failed == null) failed = e
            }
        }
        failed?.let { throw it }
    }

    private suspend fun runLocked(work: suspend () -> Unit): Result = mutex.withLock {
        if (!prefs.current.loggedIn) return Result.Skipped
        try {
            work()
            Result.Success
        } catch (e: NotLoggedInException) {
            // Staff (1.0.20): a phone that was only someone's staff — its login died because the owner
            // removed it (or deleted the shop). That shop's data leaves the phone now.
            val main = shops.list().firstOrNull()
            if (main?.staff != null) {
                shops.forgetExtraShops()
                shops.db(MAIN_SHOP).clear()
                prefs.resetSyncState()
                prefs.edit { it.copy(setupDone = false) }
                shops.staffEvents.tryEmit(StaffEvent.Removed(main.name))
            }
            Result.Error("Not logged in", authDead = true)
        } catch (e: Exception) {
            Result.Error(e.message ?: "Sync failed")
        }
    }

    private suspend fun pullOnce(shop: String) {
        val store = shops.db(shop)
        // No shop row yet (fresh install, wiped data, a new staff shop): everything, whatever the saved positions say.
        val fresh = store.current.shop == null
        val pos = prefs.syncPos(shop)
        val full = !pos.fullPullDone || fresh
        val since = if (full) 0L else pos.checkpoint
        val seq = if (full) 0L else pos.seq
        val res = api.pull(since, afterSeq = seq, shop = shop)
        if (!res.success) throw IllegalStateException(res.message ?: "Pull failed")
        val newer = applyRows(store, res.changes, overDirty = false)
        // A staff login: the owner's current switches (and the plan is on, or the pull would be 402).
        var phonesChanged = false
        res.staff?.let { st ->
            val before = shops.ref(shop)?.staff
            phonesChanged = before != null && (before.permissions["see_phones"] == true) != (st.permissions["see_phones"] == true)
            shops.updateStaff(shop) {
                it.copy(permissions = st.permissions, ownerPlanActive = st.ownerPlanActive, ownerPlanUntil = st.ownerPlanUntil, name = st.name.ifBlank { it.name })
            }
        }
        // An owner's shop: whether it has staff (then it numbers orders from reserved blocks).
        if (shops.ref(shop)?.staff == null) res.hasStaff?.let { prefs.setShopHasStaff(shop, it) }
        prefs.setSyncPos(shop, ShopSyncPos(res.checkpoint, if (res.seq > 0) res.seq else pos.seq, fullPullDone = true))
        if (phonesChanged) {
            // Customer numbers shown / hidden now: pull every customer again (the server masks them).
            prefs.setSyncPos(shop, ShopSyncPos())
            resyncPending = true
        }
        if (newer && shop == shops.activeId.value) remoteChanges.tryEmit(Unit)
    }

    /** Writes [ch] into [store] (skipping locally dirty rows unless [overDirty]); whether any row was newer than ours. */
    private suspend fun applyRows(store: LocalStore, ch: SyncChanges, overDirty: Boolean): Boolean {
        if (ch.isEmpty) return false
        return store.edit { d -> applyChanges(d, ch, overDirty) }
    }

    private suspend fun pushOnce(shopId: String) {
        val store = shops.db(shopId)
        val d = store.current
        val shop = d.shop?.takeIf { it.dirty }
        val services = d.services.values.filter { it.dirty }
        val customers = d.customers.values.filter { it.dirty }
        val orders = d.orders.values.filter { it.dirty }
        val ledger = d.ledger.values.filter { it.dirty }
        val dayCloses = d.dayCloses.values.filter { it.dirty }
        val expenses = d.expenses.values.filter { it.dirty }
        val changes = SyncChanges(
            shop = shop?.toDto(),
            services = services.map { it.toDto() },
            customers = customers.map { it.toDto() },
            orders = orders.map { it.toDto() },
            ledger = ledger.map { it.toDto() },
            dayCloses = dayCloses.map { it.toDto() },
            expenses = expenses.map { it.toDto() },
        )
        if (changes.isEmpty) return

        val res = api.push(changes, shopId)
        if (!res.success) throw IllegalStateException(res.message ?: "Push failed")

        // Clear dirty flags, each guarded by updatedAt (an edit made mid-push stays dirty).
        store.update { cur ->
            fun <K, V> MutableMap<K, V>.clear(sent: List<V>, key: (V) -> K, at: (V) -> Long, clean: (V) -> V) {
                for (s in sent) { val now = this[key(s)] ?: continue; if (at(now) == at(s)) this[key(s)] = clean(now) }
            }
            cur.copy(
                shop = cur.shop?.let { if (shop != null && it.updatedAt == shop.updatedAt) it.copy(dirty = false) else it },
                services = cur.services.toMutableMap().apply { clear(services, { it.id }, { it.updatedAt }) { it.copy(dirty = false) } },
                customers = cur.customers.toMutableMap().apply { clear(customers, { it.id }, { it.updatedAt }) { it.copy(dirty = false) } },
                orders = cur.orders.toMutableMap().apply { clear(orders, { it.id }, { it.updatedAt }) { it.copy(dirty = false) } },
                ledger = cur.ledger.toMutableMap().apply { clear(ledger, { it.id }, { it.updatedAt }) { it.copy(dirty = false) } },
                dayCloses = cur.dayCloses.toMutableMap().apply { clear(dayCloses, { it.date }, { it.updatedAt }) { it.copy(dirty = false) } },
                expenses = cur.expenses.toMutableMap().apply { clear(expenses, { it.id }, { it.updatedAt }) { it.copy(dirty = false) } },
            )
        }

        // Sync v2: rows the server kept its own copy of — that copy goes back here. Not the shop row:
        // a staff phone's counters always come back, and the next pull brings the shop anyway.
        val refused = refusedChanges(res.refused).copy(shop = null)
        if (!refused.isEmpty) {
            val newer = applyRows(store, refused, overDirty = true)
            if (shops.ref(shopId)?.staff != null) {
                val rows = refused.services.size + refused.customers.size + refused.orders.size + refused.ledger.size +
                    refused.dayCloses.size + refused.expenses.size
                if (rows > 0) com.dailyworks.apnalaundry.analytics.Analytics.staffChangesRefused(rows)
            }
            if (newer && shopId == shops.activeId.value) remoteChanges.tryEmit(Unit)
        }
    }

    companion object {
        /**
         * Pure: [d] with the server's rows in [ch] applied — server over local, except a local row
         * with unsent changes (it goes up next round and, pushed last, wins). Second: whether any
         * row was really newer than ours (not our own push coming back).
         */
        fun applyChanges(d: StoreData, ch: SyncChanges, overDirty: Boolean): Pair<StoreData, Boolean> {
            var newer = false
            fun take(localDirty: Boolean?, localUpdatedAt: Long?, remote: Long): Boolean {
                if (localDirty == true && !overDirty) return false
                if (localUpdatedAt == null || remote > localUpdatedAt) newer = true
                return true
            }
            var shop = d.shop
            ch.shop?.let { dto -> if (take(shop?.dirty, shop?.updatedAt, dto.updatedAt)) shop = dto.toEntity() }
            val services = d.services.toMutableMap()
            for (dto in ch.services) { val l = services[dto.id]; if (take(l?.dirty, l?.updatedAt, dto.updatedAt)) services[dto.id] = dto.toEntity() }
            val customers = d.customers.toMutableMap()
            for (dto in ch.customers) { val l = customers[dto.id]; if (take(l?.dirty, l?.updatedAt, dto.updatedAt)) customers[dto.id] = dto.toEntity() }
            val orders = d.orders.toMutableMap()
            for (dto in ch.orders) { val l = orders[dto.id]; if (take(l?.dirty, l?.updatedAt, dto.updatedAt)) orders[dto.id] = dto.toEntity() }
            val ledger = d.ledger.toMutableMap()
            for (dto in ch.ledger) { val l = ledger[dto.id]; if (take(l?.dirty, l?.updatedAt, dto.updatedAt)) ledger[dto.id] = dto.toEntity() }
            val dayCloses = d.dayCloses.toMutableMap()
            for (dto in ch.dayCloses) { val l = dayCloses[dto.date]; if (take(l?.dirty, l?.updatedAt, dto.updatedAt)) dayCloses[dto.date] = dto.toEntity() }
            val expenses = d.expenses.toMutableMap()
            for (dto in ch.expenses) { val l = expenses[dto.id]; if (take(l?.dirty, l?.updatedAt, dto.updatedAt)) expenses[dto.id] = dto.toEntity() }
            return StoreData(shop, services, customers, orders, ledger, dayCloses, expenses) to newer
        }
    }
}
