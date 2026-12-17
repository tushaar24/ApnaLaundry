package com.dailyworks.apnalaundry.data.sync

import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.local.StoreData
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The offline-first sync engine (port of the Android app's SyncManager, main shop only).
 * The local store stays the source of truth for the screens; one sync = push then pull:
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
    private val store: LocalStore,
) {
    sealed interface Result {
        data object Success : Result
        data object Skipped : Result
        /** [authDead]: the session itself is gone (not a passing network failure). */
        data class Error(val message: String, val authDead: Boolean = false) : Result
    }

    private val mutex = Mutex()

    /** Fires after a pull applies another device's changes. */
    val remoteChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** [block] with no sync running (a wipe must not race a pull in flight). */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun syncNow(): Result = runLocked { pushOnce(); pullOnce() }

    /** Push only — a brand-new account right after seeding (a pull can't return anything). */
    suspend fun pushNow(): Result = runLocked { pushOnce() }

    fun hasPendingChanges(): Boolean = store.current.hasDirty

    private suspend fun runLocked(work: suspend () -> Unit): Result = mutex.withLock {
        if (!prefs.current.loggedIn) return Result.Skipped
        try {
            work()
            Result.Success
        } catch (e: NotLoggedInException) {
            Result.Error("Not logged in", authDead = true)
        } catch (e: Exception) {
            Result.Error(e.message ?: "Sync failed")
        }
    }

    private suspend fun pullOnce() {
        // No shop row yet (fresh install, wiped data): everything, whatever the saved positions say.
        val fresh = store.current.shop == null
        val full = !prefs.current.fullPullDone || fresh
        val since = if (full) 0L else prefs.current.syncCheckpoint
        val seq = if (full) 0L else prefs.current.syncSeq
        val res = api.pull(since, afterSeq = seq)
        if (!res.success) throw IllegalStateException(res.message ?: "Pull failed")
        val newer = applyRows(res.changes, overDirty = false)
        prefs.edit {
            it.copy(syncCheckpoint = res.checkpoint, syncSeq = if (res.seq > 0) res.seq else it.syncSeq, fullPullDone = true)
        }
        if (newer) remoteChanges.tryEmit(Unit)
    }

    /** Writes [ch] into the store (skipping locally dirty rows unless [overDirty]); whether any row was newer than ours. */
    private suspend fun applyRows(ch: SyncChanges, overDirty: Boolean): Boolean {
        if (ch.isEmpty) return false
        return store.edit { d -> applyChanges(d, ch, overDirty) }
    }

    private suspend fun pushOnce() {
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

        val res = api.push(changes)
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

        // Sync v2: rows the server kept its own copy of — that copy goes back here (not the shop row).
        val refused = refusedChanges(res.refused).copy(shop = null)
        if (!refused.isEmpty && applyRows(refused, overDirty = true)) remoteChanges.tryEmit(Unit)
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
