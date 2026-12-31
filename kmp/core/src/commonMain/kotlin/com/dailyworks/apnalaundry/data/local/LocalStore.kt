package com.dailyworks.apnalaundry.data.local

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.toDomain
import com.dailyworks.apnalaundry.domain.Expense
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.SeedData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything one shop holds on the phone: the same rows as the Android app's Room tables,
 * keyed by id. Kept whole in memory and written to one JSON file after each change.
 * A laundry's data (a few thousand orders) is a few MB at most, so this stays fast and has no
 * schema migrations: new fields get defaults, like the sync DTOs.
 */
@Serializable
data class StoreData(
    val shop: ShopEntity? = null,
    val services: Map<String, ServiceEntity> = emptyMap(),
    val customers: Map<String, CustomerEntity> = emptyMap(),
    val orders: Map<Int, OrderEntity> = emptyMap(),
    val ledger: Map<String, LedgerEntity> = emptyMap(),
    val dayCloses: Map<String, DayCloseEntity> = emptyMap(),
    val expenses: Map<String, ExpenseEntity> = emptyMap(),
) {
    val hasDirty: Boolean
        get() = shop?.dirty == true || services.values.any { it.dirty } || customers.values.any { it.dirty } ||
            orders.values.any { it.dirty } || ledger.values.any { it.dirty } || dayCloses.values.any { it.dirty } ||
            expenses.values.any { it.dirty }

    /** What the screens see: live rows as domain models (tombstones left out). */
    fun toState(): LaundryState = LaundryState(
        shop = shop?.toDomain() ?: SeedData.shop,
        services = services.values.filter { !it.deleted }.map { it.toDomain() }.sortedBy { it.sortOrder },
        customers = customers.values.filter { !it.deleted }.map { it.toDomain() },
        orders = orders.values.filter { !it.deleted }.map { it.toDomain() },
        ledger = ledger.values.filter { !it.deleted }.map { it.toDomain() }.sortedBy { it.ts },
        closedDays = dayCloses.values.filter { !it.deleted }.map { it.date }.toSet(),
        expenses = expenses.values.filter { !it.deleted }.map { it.toDomain() }
            .sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.ts }),
    )
}

/**
 * The local database. [edit] is the only way to change it: one change at a time (a mutex,
 * like Room's transactions), then the new data is published to [state] and saved.
 * [fileName] = null keeps it in memory only (tests).
 */
class LocalStore(private val fileName: String? = "shop-main.json") {
    private val mutex = Mutex()
    private val _data = MutableStateFlow(load())
    val data: StateFlow<StoreData> = _data

    private val _state = MutableStateFlow(_data.value.toState())
    /** The shop as the screens see it, updated after every change. */
    val state: StateFlow<LaundryState> = _state

    val current: StoreData get() = _data.value

    /** Kept on disk (false: in memory only, tests) — extra shops' stores follow the main one. */
    val persistent: Boolean get() = fileName != null

    /** Multi-shop: told the new screen state after every change (ShopDirectory follows the shop on screen). */
    var listener: ((LaundryState) -> Unit)? = null

    /** Reads → changes → writes the whole store as one step; returns what [change] returns. */
    suspend fun <T> edit(change: (StoreData) -> Pair<StoreData, T>): T = mutex.withLock {
        val (next, result) = change(_data.value)
        if (next !== _data.value) {
            _data.value = next
            _state.value = next.toState()
            listener?.invoke(_state.value)
            save(next)
        }
        result
    }

    /** [edit] without a result. */
    suspend fun update(change: (StoreData) -> StoreData) = edit { change(it) to Unit }

    suspend fun clear() = update { StoreData() }

    private fun load(): StoreData {
        val name = fileName ?: return StoreData()
        val text = Platform.readFile(name) ?: return StoreData()
        return runCatching { json.decodeFromString(StoreData.serializer(), text) }.getOrDefault(StoreData())
    }

    private fun save(d: StoreData) {
        val name = fileName ?: return
        Platform.writeFile(name, json.encodeToString(StoreData.serializer(), d))
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; allowStructuredMapKeys = true }
    }
}
