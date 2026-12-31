package com.dailyworks.apnalaundry.data.local

import kotlinx.serialization.Serializable
import com.dailyworks.apnalaundry.core.SyncClock

// Port of the Android app's Room entities, kept as plain serializable rows in the
// local JSON store (data/local/LocalStore). Every row carries sync metadata (see data/sync/SyncManager):
//   updatedAt — client logical clock (epoch ms); the server resolves conflicts
//               last-write-wins on this value
//   dirty     — true when the row has local changes not yet pushed
//   deleted   — tombstone: hidden from the UI but kept (and pushed) so other
//               devices learn about the deletion
// Constructor defaults stamp rows as fresh local writes; rows applied from a
// server pull are built with explicit values (dirty = false, server updatedAt).

@Serializable
data class ShopEntity(
    val id: Int = 1,
    val name: String,
    val phone: String,
    val expressPct: Int,
    val nextOrder: Int,
    val nextCust: Int,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
    // Bill details + onboarding (v4).
    val billPhone: String = "",
    val address: String = "",
    val gstin: String = "",
    val upiId: String = "",
    val logoId: String = "",
    val termsJson: String = "[]",
    val termsCustom: String = "",
    val billTemplate: String = "classic",
    val onboardingStep: String = "",
    // Email on the bill (v7).
    val email: String = "",
    // Last-used GST setting (v8): pre-fills every new order.
    val gstOn: Boolean = false,
    val gstPct: Double = 18.0,
    val gstMode: String = "excl",
    // Customer's address printed on bills (v10).
    val custAddressOnBill: Boolean = false,
)

@Serializable
data class ServiceEntity(
    val id: String,
    val name: String,
    val mode: String,            // PIECE | WEIGHT
    val ratePerKg: Int?,
    val minKg: Double?,
    val readyInDays: Int?,
    val lockedToPiece: Boolean,
    val sortOrder: Int,
    val deleted: Boolean,
    val itemsJson: String,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
)

@Serializable
data class CustomerEntity(
    val id: String,
    val name: String,
    val phone: String,
    val address: String,
    val pastOrders: Int,
    val lastLabel: String,
    val agoRank: Int,
    val deleted: Boolean = false,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
)

@Serializable
data class OrderEntity(
    val id: Int,
    val custId: String,
    val pickup: String,          // SHOP | HOME
    val delivery: String,
    val pickupDate: String,
    val pickupTime: String,
    val deliveryDate: String,
    val deliveryTime: String,
    val ddAuto: Boolean,
    val status: String,          // OrderStatus
    val cancelReason: String,
    val fee: Int,
    val express: Boolean,
    val exAmt: Int,
    val discount: Int,
    val pre: Int,
    val paid: Int,
    val doneAt: String,
    val doneDate: String,
    val createdOn: String,
    val billSent: Boolean,
    val pieces: Int,
    val linesJson: String,
    val deleted: Boolean = false,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
    val serialNo: String = "", // v5
    val exPct: Int = 0, // v6
    val discPct: Int = 0, // v6
    // GST on the order (v8): on / rate % / "excl" (added on top) or "incl" (already in the price).
    val gstOn: Boolean = false,
    val gstPct: Double = 0.0,
    val gstMode: String = "excl",
    val note: String = "", // v9: owner's note
    val billDate: String = "", // v12: "" = createdOn
    val khataOnBill: Boolean = true, // v12: old baaki / advance on the bill
)

@Serializable
data class LedgerEntity(
    val id: String,
    val custId: String,
    val date: String,
    val time: String,
    val ts: Long,
    val kind: String,            // LedgerKind
    val amt: Int,
    val method: String,          // PayMethod
    val tag: String,             // PayTag
    val cover: Int,
    val toOld: Int,
    val toAdv: Int,
    val ref: Int?,
    val note: String,
    val deleted: Boolean = false,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
)

/** A shop expense — rent, salary, supplies… (Expenses screen, 1.0.19). Synced like the rest. */
@Serializable
data class ExpenseEntity(
    val id: String,
    val date: String,      // yyyy-MM-dd, the day it was paid
    val amt: Int,          // rupees
    val category: String,  // ExpenseCategory key (rent, salary, …) or a name the owner added
    val method: String,    // PayMethod: CASH | UPI (CASH since the sheet stopped asking)
    val note: String,
    val ts: Long,          // when it was written down (orders a day's list)
    val deleted: Boolean = false,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
)

@Serializable
data class DayCloseEntity(
    val date: String,
    val closedAt: Long,
    val cashCounted: Int?,
    val deleted: Boolean = false,
    val updatedAt: Long = SyncClock.now(),
    val dirty: Boolean = true,
)
