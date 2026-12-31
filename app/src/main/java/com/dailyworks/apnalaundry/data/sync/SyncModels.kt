package com.dailyworks.apnalaundry.data.sync

import com.dailyworks.apnalaundry.data.local.CustomerEntity
import com.dailyworks.apnalaundry.data.local.DayCloseEntity
import com.dailyworks.apnalaundry.data.local.ExpenseEntity
import com.dailyworks.apnalaundry.data.local.LedgerEntity
import com.dailyworks.apnalaundry.data.local.OrderEntity
import com.dailyworks.apnalaundry.data.local.ServiceEntity
import com.dailyworks.apnalaundry.data.local.ShopEntity
import com.dailyworks.apnalaundry.data.decodeTerms
import com.dailyworks.apnalaundry.data.encodeTerms
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.Gst
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.KSerializer

// Wire DTOs for /api/laundry/sync — field-for-field mirrors of the Room
// entities (the server treats itemsJson/linesJson as opaque strings).
// Entity -> DTO for push; DTO -> entity (dirty = false, server updatedAt
// preserved) for pull.

@Serializable
data class ShopDto(
    val name: String, val phone: String, val expressPct: Int,
    val nextOrder: Int, val nextCust: Int, val updatedAt: Long,
    // Bill details + onboarding — absent from servers before 2026-10-09.
    val billPhone: String = "", val address: String = "", val gstin: String = "",
    val upiId: String = "", val logoId: String = "", val terms: List<String> = emptyList(),
    val termsCustom: String = "", val billTemplate: String = "classic", val onboardingStep: String = "",
    val email: String = "", // absent from servers before the email-on-bill field (2026-10-09)
    // Last-used GST setting — absent from servers before the GST release.
    val gstOn: Boolean = false, val gstPct: Double = Gst.DEFAULT_PCT, val gstMode: String = Gst.EXCL,
    // Customer's address on bills — absent from servers before 1.0.18 (2026-11-04).
    val custAddressOnBill: Boolean = false,
    // The owner's last line of the order-ready message — absent from servers before 2027-01.
    val readyLine: String = "",
)

@Serializable
data class ServiceDto(
    val id: String, val name: String, val mode: String, val ratePerKg: Int? = null,
    val minKg: Double? = null, val readyInDays: Int? = null, val lockedToPiece: Boolean = false,
    val sortOrder: Int = 0, val deleted: Boolean = false, val itemsJson: String = "[]",
    val updatedAt: Long,
)

@Serializable
data class CustomerDto(
    val id: String, val name: String, val phone: String, val address: String,
    val pastOrders: Int = 0, val lastLabel: String = "", val agoRank: Int = 0,
    val deleted: Boolean = false, val updatedAt: Long,
)

@Serializable
data class OrderDto(
    val id: Int, val custId: String, val pickup: String, val delivery: String,
    val pickupDate: String = "", val pickupTime: String = "", val deliveryDate: String = "",
    val deliveryTime: String = "", val ddAuto: Boolean = false, val status: String,
    val cancelReason: String = "", val fee: Int = 0, val express: Boolean = false,
    val exAmt: Int = 0, val discount: Int = 0, val pre: Int = 0, val paid: Int = 0,
    val doneAt: String = "", val doneDate: String = "", val createdOn: String = "",
    val billSent: Boolean = false, val pieces: Int = 0, val linesJson: String = "[]",
    val deleted: Boolean = false, val updatedAt: Long,
    // Owner-set bill / serial no. Always sent back (the server writes it only when present).
    val serialNo: String? = null,
    // % extras (0 = fixed ₹); older servers / clients omit them.
    val exPct: Int? = null, val discPct: Int? = null,
    // GST on the order; older servers / clients omit it (the server writes it only when present).
    val gstOn: Boolean? = null, val gstPct: Double? = null, val gstMode: String? = null,
    // The owner's note; older servers / clients omit it (the server writes it only when present).
    val note: String? = null,
    // 1.0.24: bill date of an order entered after the fact ("" = createdOn) and the khata-on-bill
    // choice. Older servers / clients omit them (the server writes them only when present).
    val billDate: String? = null, val khataOnBill: Boolean? = null,
)

@Serializable
data class LedgerDto(
    val id: String, val custId: String, val date: String = "", val time: String = "",
    val ts: Long, val kind: String, val amt: Int, val method: String = "NONE",
    val tag: String = "NONE", val cover: Int = 0, val toOld: Int = 0, val toAdv: Int = 0,
    val ref: Int? = null, val note: String = "", val deleted: Boolean = false,
    val updatedAt: Long,
)

@Serializable
data class DayCloseDto(
    val date: String, val closedAt: Long, val cashCounted: Int? = null,
    val deleted: Boolean = false, val updatedAt: Long,
)

/** An expense (1.0.19). Older servers ignore the key; older apps never send it. */
@Serializable
data class ExpenseDto(
    val id: String, val date: String = "", val amt: Int = 0, val category: String = "other",
    val method: String = "CASH", val note: String = "", val ts: Long = 0,
    val deleted: Boolean = false, val updatedAt: Long,
)

@Serializable
data class SyncChanges(
    val shop: ShopDto? = null,
    val services: List<ServiceDto> = emptyList(),
    val customers: List<CustomerDto> = emptyList(),
    val orders: List<OrderDto> = emptyList(),
    val ledger: List<LedgerDto> = emptyList(),
    val dayCloses: List<DayCloseDto> = emptyList(),
    val expenses: List<ExpenseDto> = emptyList(),
) {
    val isEmpty: Boolean
        get() = shop == null && services.isEmpty() && customers.isEmpty()
            && orders.isEmpty() && ledger.isEmpty() && dayCloses.isEmpty() && expenses.isEmpty()
}

// Multi-shop: GET / POST /api/laundry/shops.
@Serializable data class ShopsResponse(val success: Boolean = false, val shops: List<com.dailyworks.apnalaundry.data.shops.ShopRef> = emptyList())
@Serializable data class AddShopRequest(val name: String)
@Serializable data class AddShopResponse(
    val success: Boolean = false,
    val shop: com.dailyworks.apnalaundry.data.shops.ShopRef? = null,
    val code: String? = null,
)

@Serializable data class PushRequest(val changes: SyncChanges)
/**
 * [refused] (sync v2, servers from 10 Nov 2026): rows the server kept its own copy of — a delete
 * is final against older edits, and a staff member's switches. Read leniently ([refusedChanges]),
 * so one odd row can never fail a push.
 */
@Serializable data class PushResponse(
    val success: Boolean, val applied: Int = 0, val skipped: Int = 0, val message: String? = null,
    val refused: JsonObject? = null,
)
/**
 * [seq] (sync v2): the shop's server sequence — the next pull's afterSeq. 0 from older servers.
 * [staff]: a staff login's current switches (the owner may have changed them).
 */
@Serializable data class PullResponse(
    val success: Boolean, val checkpoint: Long = 0, val changes: SyncChanges = SyncChanges(), val message: String? = null,
    val seq: Long = 0,
    val staff: StaffContextWire? = null,
    /** An owner's shop: whether it has staff (then phones number from reserved blocks). null = older server. */
    val hasStaff: Boolean? = null,
)

/** A shop this phone works at as staff (login `contexts`, GET /me/contexts, a staff pull). */
@Serializable data class StaffContextWire(
    val staffId: String = "",
    val token: String? = null,
    val name: String = "",
    val occupation: String = "",
    val permissions: Map<String, Boolean> = emptyMap(),
    val shopId: String = "main",
    val shopName: String = "",
    val ownerName: String = "",
    val ownerPlanActive: Boolean = true,
    /** When the owner's plan runs out (a cancelled plan's paid period); null = renews by itself. */
    val ownerPlanUntil: Long? = null,
)
@Serializable data class ContextsResponse(val success: Boolean = false, val contexts: List<StaffContextWire> = emptyList(), val hasOwnShop: Boolean = true)
@Serializable data class ReserveRequest(val kind: String, val count: Int, val floor: Int)
@Serializable data class BillNo(val serialNo: String, val createdOn: String)
/** The number the owner began a series with, on [createdOn]; [at] = when (epoch ms): the later one counts. */
@Serializable data class BillStart(val serialNo: String, val createdOn: String, val at: Long)
/** [typed] = the owner's own number ("" = give one); [suggest] = what this phone would give; [mine] = its orders not sent yet; [start] = a series begun here. */
@Serializable data class BillNumberRequest(val custId: String, val createdOn: String, val typed: String, val suggest: String, val mine: List<BillNo>, val start: BillStart?)
@Serializable data class BillNumberResponse(val success: Boolean = false, val serialNo: String = "", val letters: List<String> = emptyList(), val start: BillStart? = null)
@Serializable data class BillPhoneRequest(val device: String)
@Serializable data class BillPhoneResponse(val success: Boolean = false, val letter: String? = null, val letters: List<String> = emptyList(), val start: BillStart? = null)
@Serializable data class ReserveResponse(val success: Boolean = false, val from: Int = 0, val to: Int = 0)

private val lenient = Json { ignoreUnknownKeys = true; coerceInputValues = true }

/** A push's refused rows as changes to apply locally; rows that don't parse are skipped. */
fun refusedChanges(refused: JsonObject?): SyncChanges {
    if (refused == null) return SyncChanges()
    fun <T> list(key: String, ser: KSerializer<T>): List<T> =
        (refused[key] as? JsonArray).orEmpty().mapNotNull { runCatching { lenient.decodeFromJsonElement(ser, it) }.getOrNull() }
    return SyncChanges(
        shop = refused["shop"]?.let { runCatching { lenient.decodeFromJsonElement(ShopDto.serializer(), it) }.getOrNull() },
        services = list("services", ServiceDto.serializer()),
        customers = list("customers", CustomerDto.serializer()),
        orders = list("orders", OrderDto.serializer()),
        ledger = list("ledger", LedgerDto.serializer()),
        dayCloses = list("dayCloses", DayCloseDto.serializer()),
        expenses = list("expenses", ExpenseDto.serializer()),
    )
}

// ---- entity <-> DTO ----

fun ShopEntity.toDto() = ShopDto(
    name, phone, expressPct, nextOrder, nextCust, updatedAt,
    billPhone, address, gstin, upiId, logoId, decodeTerms(termsJson), termsCustom, billTemplate, onboardingStep,
    email = email, gstOn = gstOn, gstPct = gstPct, gstMode = gstMode, custAddressOnBill = custAddressOnBill,
    readyLine = readyLine,
)
fun ShopDto.toEntity() = ShopEntity(
    1, name, phone, expressPct, nextOrder, nextCust, updatedAt, dirty = false,
    billPhone = billPhone.ifBlank { phone }, address = address, gstin = gstin, upiId = upiId, logoId = logoId,
    termsJson = encodeTerms(terms), termsCustom = termsCustom,
    billTemplate = BillDetails.templateOrDefault(billTemplate), onboardingStep = BillDetails.stepOrBlank(onboardingStep),
    email = email, gstOn = gstOn, gstPct = Gst.pctFrom(gstPct, Gst.DEFAULT_PCT), gstMode = Gst.modeOrDefault(gstMode),
    custAddressOnBill = custAddressOnBill, readyLine = readyLine,
)

fun ServiceEntity.toDto() = ServiceDto(id, name, mode, ratePerKg, minKg, readyInDays, lockedToPiece, sortOrder, deleted, itemsJson, updatedAt)
fun ServiceDto.toEntity() = ServiceEntity(id, name, mode, ratePerKg, minKg, readyInDays, lockedToPiece, sortOrder, deleted, itemsJson, updatedAt, dirty = false)

fun CustomerEntity.toDto() = CustomerDto(id, name, phone, address, pastOrders, lastLabel, agoRank, deleted, updatedAt)
fun CustomerDto.toEntity() = CustomerEntity(id, name, phone, address, pastOrders, lastLabel, agoRank, deleted, updatedAt, dirty = false)

fun OrderEntity.toDto() = OrderDto(
    id, custId, pickup, delivery, pickupDate, pickupTime, deliveryDate, deliveryTime, ddAuto, status,
    cancelReason, fee, express, exAmt, discount, pre, paid, doneAt, doneDate, createdOn, billSent,
    pieces, linesJson, deleted, updatedAt, serialNo, exPct, discPct, gstOn, gstPct, gstMode, note,
    billDate, khataOnBill,
)
fun OrderDto.toEntity() = OrderEntity(
    id, custId, pickup, delivery, pickupDate, pickupTime, deliveryDate, deliveryTime, ddAuto, status,
    cancelReason, fee, express, exAmt, discount, pre, paid, doneAt, doneDate, createdOn, billSent,
    pieces, linesJson, deleted, updatedAt, dirty = false, serialNo = serialNo ?: "",
    exPct = exPct ?: 0, discPct = discPct ?: 0,
    gstOn = gstOn ?: false, gstPct = Gst.pctFrom(gstPct), gstMode = Gst.modeOrDefault(gstMode),
    note = note ?: "",
    billDate = billDate ?: "", khataOnBill = khataOnBill ?: true,
)

fun LedgerEntity.toDto() = LedgerDto(id, custId, date, time, ts, kind, amt, method, tag, cover, toOld, toAdv, ref, note, deleted, updatedAt)
fun LedgerDto.toEntity() = LedgerEntity(id, custId, date, time, ts, kind, amt, method, tag, cover, toOld, toAdv, ref, note, deleted, updatedAt, dirty = false)

fun ExpenseEntity.toDto() = ExpenseDto(id, date, amt, category, method, note, ts, deleted, updatedAt)
fun ExpenseDto.toEntity() = ExpenseEntity(id, date, amt, category, method, note, ts, deleted, updatedAt, dirty = false)

fun DayCloseEntity.toDto() = DayCloseDto(date, closedAt, cashCounted, deleted, updatedAt)
fun DayCloseDto.toEntity() = DayCloseEntity(date, closedAt, cashCounted, deleted, updatedAt, dirty = false)

@Serializable data class LogoUpload(val contentType: String, val dataBase64: String)
@Serializable data class LogoUploadResponse(val success: Boolean, val logoId: String? = null, val message: String? = null)
@Serializable data class BillLinkResponse(val success: Boolean, val token: String? = null)
