package com.dailyworks.apnalaundry.data.shops

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.MAIN_SHOP
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.StaffPermission
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Shops an owner can run without a plan: their first shop + one more. A 3rd
 * shop and more need a plan (the server checks too: POST /shops).
 */
const val FREE_SHOPS = 2

/**
 * Staff (1.0.20, docs/specs/staff.md): this phone works in someone else's shop as staff. [token]
 * is the staff member's own login for it (the server acts as the owner on that one shop, within
 * [permissions]). Comes from login / GET /me/contexts; the pull keeps [permissions] fresh.
 */
@Serializable
data class StaffCtx(
    val staffId: String,
    val token: String,
    val name: String = "", // the staff member
    val ownerName: String = "",
    val permissions: Map<String, Boolean> = emptyMap(),
    val ownerPlanActive: Boolean = true,
    /** The owner's plan ends at this time (epoch ms): the shop locks then, even offline. null = renews by itself. */
    val ownerPlanUntil: Long? = null,
) {
    fun can(p: StaffPermission) = permissions[p.key] == true

    /** Whether staff may work now: the server hasn't said the plan ended, and its known end hasn't passed. */
    fun planOn(now: Long = Platform.nowMs()) = ownerPlanActive && (ownerPlanUntil == null || now < ownerPlanUntil)
}

/**
 * One shop this phone works on. [id] [MAIN_SHOP] = the shop from before multi-shop (or, for
 * someone who is only staff, their staff shop). [staff] set = a staff entry: its own token and
 * switches; null = the owner's own shop.
 */
@Serializable
data class ShopRef(val id: String, val name: String = "", val staff: StaffCtx? = null)

/** Staff (1.0.20): things to tell the person — removed from a shop, added to one. */
sealed interface StaffEvent {
    data class Removed(val shopName: String) : StaffEvent
    data class Added(val ref: ShopRef) : StaffEvent
}

/** The local id of a staff entry (its own store file and sync positions). */
fun staffShopId(staffId: String) = "staff-$staffId"

/**
 * The owner's shops and which one the app is on (port of the Android app's ShopDirectory). Each
 * shop has its own [LocalStore] file — the main shop keeps the original one (shop-main.json), so a
 * one-shop owner is untouched — and its own sync positions (Prefs.syncPos); the server keeps each
 * shop's rows apart (X-Laundry-Shop). Customers, khata, services, bills and counters are per shop
 * by construction.
 *
 * [state] is the shop on screen's data, switched synchronously with [switchTo] (no flash of the
 * other shop), which is what LaundryRepository and the screens read.
 */
class ShopDirectory(
    private val prefs: Prefs,
    main: LocalStore = LocalStore(),
    /** Makes the store of an extra shop (tests: in memory). */
    private val makeStore: (String) -> LocalStore = { id -> LocalStore(if (main.persistent) fileOf(id) else null) },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val ser = ListSerializer(ShopRef.serializer())

    private val stores = MutableStateFlow<Map<String, LocalStore>>(emptyMap())

    private val _shops = MutableStateFlow(decode(prefs.current.shops))
    /** Every shop, the main one first; always at least the main one. */
    val shops: StateFlow<List<ShopRef>> = _shops

    // Read once at start, so the very first screen already shows the right shop.
    private val _active = MutableStateFlow(prefs.current.activeShop.takeIf { id -> _shops.value.any { it.id == id } } ?: MAIN_SHOP)
    /** The shop on screen. */
    val activeId: StateFlow<String> = _active

    private val _activeRef = MutableStateFlow(refOf(_active.value))
    /** The shop on screen's entry — its [ShopRef.staff] says whether this is staff mode. */
    val activeRef: StateFlow<ShopRef> = _activeRef

    /** Staff (1.0.20): removed from / added to a shop — the app tells the person. */
    val staffEvents = MutableSharedFlow<StaffEvent>(extraBufferCapacity = 4)

    init { adopt(MAIN_SHOP, main) }

    private val _state = MutableStateFlow(db(_active.value).state.value)
    /** The shop on screen's data, as the screens see it. */
    val state: StateFlow<LaundryState> = _state

    /** The shop on screen's store (what the repository reads and writes). */
    val current: LocalStore get() = db(_active.value)

    fun list(): List<ShopRef> = _shops.value

    /** A shop entry by id (null = gone). */
    fun ref(id: String): ShopRef? = _shops.value.firstOrNull { it.id == id }

    /** [id]'s store, opened on first use. */
    fun db(id: String): LocalStore {
        stores.value[id]?.let { return it }
        val made = makeStore(id)
        stores.update { if (it.containsKey(id)) it else it + (id to adopted(id, made)) }
        return stores.value.getValue(id)
    }

    private fun adopt(id: String, s: LocalStore) = stores.update { it + (id to adopted(id, s)) }

    private fun adopted(id: String, s: LocalStore): LocalStore = s.also {
        it.listener = { st -> if (_active.value == id) _state.value = st }
    }

    fun switchTo(id: String) {
        _active.value = id
        _state.value = db(id).state.value
        _activeRef.value = refOf(id)
        prefs.setActiveShop(id)
    }

    /**
     * Saves the owner's shop list (main kept first); the staff entries this phone has stay (they
     * come from [saveStaff]). If the shop on screen is gone, back to the main one.
     */
    fun save(list: List<ShopRef>) {
        val current = list()
        // Someone who is only staff: the main slot is their staff shop — never overwritten here.
        val main = current.first().takeIf { it.staff != null } ?: list.firstOrNull { it.id == MAIN_SHOP } ?: ShopRef(MAIN_SHOP)
        val staffEntries = current.filter { it.id != MAIN_SHOP && it.staff != null }
        val all = listOf(main) + (list.filter { it.id != MAIN_SHOP } + staffEntries).distinctBy { it.id }
        write(all)
    }

    /**
     * The staff entries (login, GET /me/contexts): [mainStaff] = the main slot is a staff shop
     * (this phone has no shop of its own). Returns the ids of staff entries that went away (their
     * stores are deleted), so the caller can tell the person.
     */
    fun saveStaff(entries: List<ShopRef>, mainStaff: Boolean): List<String> {
        val current = list()
        val owner = current.filter { it.staff == null && (it.id != MAIN_SHOP || !mainStaff) }
        val all = if (mainStaff && entries.isNotEmpty()) {
            listOf(entries.first().copy(id = MAIN_SHOP)) + owner.filter { it.id != MAIN_SHOP } + entries.drop(1)
        } else {
            (owner.ifEmpty { listOf(ShopRef(MAIN_SHOP)) }) + entries
        }
        val gone = current.filter { it.staff != null && it.id != MAIN_SHOP && all.none { a -> a.id == it.id } }.map { it.id }
        write(all)
        gone.forEach { id -> drop(id); prefs.clearShopState(id) }
        return gone
    }

    /** One entry's staff details changed (new switches from a pull, the owner's plan). */
    fun updateStaff(id: String, f: (StaffCtx) -> StaffCtx) {
        val list = list()
        if (list.none { it.id == id && it.staff != null }) return
        write(list.map { if (it.id == id && it.staff != null) it.copy(staff = f(it.staff)) else it })
    }

    private fun write(all: List<ShopRef>) {
        prefs.setShops(json.encodeToString(ser, all))
        _shops.value = all
        if (all.none { it.id == _active.value }) switchTo(MAIN_SHOP) else _activeRef.value = refOf(_active.value)
    }

    /** A shop's name changed on this phone (Settings, bill details): keep the list in step. */
    fun rename(id: String, name: String) {
        val list = list()
        if (list.any { it.id == id && it.name != name }) save(list.map { if (it.id == id) it.copy(name = name) else it })
    }

    /**
     * A deleted shop leaves this phone: off the list (back to the main shop if
     * it was open), its store file and sync positions gone. Never the main one.
     */
    fun remove(id: String) {
        if (id == MAIN_SHOP) return
        if (_active.value == id) switchTo(MAIN_SHOP)
        write(list().filter { it.id != id }) // not save(): that keeps staff entries, and this may be one
        drop(id)
        prefs.clearShopState(id) // its sync positions, number blocks and flags too: nothing of it is left
    }

    /**
     * Logout / another account: back to the main shop and every extra shop's
     * store deleted (the main one is cleared by the repository).
     */
    fun forgetExtraShops() {
        switchTo(MAIN_SHOP)
        list().filter { it.id != MAIN_SHOP }.forEach { drop(it.id) }
        write(listOf(ShopRef(MAIN_SHOP)))
    }

    /** Any staff entry on this phone (the main slot included). */
    fun hasStaffEntries(): Boolean = _shops.value.any { it.staff != null }

    private fun drop(id: String) {
        if (id == MAIN_SHOP) return
        val s = stores.value[id]
        stores.update { it - id }
        s?.listener = null
        if (s?.persistent != false) Platform.deleteFile(fileOf(id))
    }

    private fun refOf(id: String): ShopRef = _shops.value.firstOrNull { it.id == id } ?: _shops.value.first()

    private fun decode(raw: String?): List<ShopRef> {
        val list = raw?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() }.orEmpty()
        val main = list.firstOrNull { it.id == MAIN_SHOP } ?: ShopRef(MAIN_SHOP)
        return listOf(main) + list.filter { it.id != MAIN_SHOP }
    }

    companion object {
        /** A shop's store file: the main shop keeps the original one. */
        fun fileOf(id: String): String =
            if (id == MAIN_SHOP) "shop-main.json" else "shop-" + id.filter { it.isLetterOrDigit() || it == '-' } + ".json"
    }
}
