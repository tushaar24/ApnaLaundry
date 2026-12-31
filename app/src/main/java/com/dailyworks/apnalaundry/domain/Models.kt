package com.dailyworks.apnalaundry.domain

import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr

import kotlinx.serialization.Serializable

/** Pure domain models. Mapped to/from Room entities in the data layer. */

enum class PricingMode { PIECE, WEIGHT }

enum class OrderStatus { CREATED, RECEIVED, READY, DELIVERED, CANCELLED }

enum class Route { SHOP, HOME }

enum class LedgerKind { BILL, OLD, ADJ, GOT }

/** Payment allocation tag on a `GOT` ledger entry. */
enum class PayTag { PRE, DELIVER, RECEIVE, NONE }

enum class PayMethod { CASH, UPI, NONE }

@Serializable
data class ServiceItem(
    val name: String,
    val price: Int?, // null / blank = not offered by this service
)

data class Service(
    val id: String,
    val name: String,
    val mode: PricingMode,
    val ratePerKg: Int?,     // for WEIGHT
    val minKg: Double?,      // for WEIGHT
    val readyInDays: Int?,   // null = no ready time
    val lockedToPiece: Boolean,
    val items: List<ServiceItem>,
    val sortOrder: Int,
)

data class Customer(
    val id: String,
    val name: String,
    val phone: String,
    val address: String,
    val pastOrders: Int,     // orders from the notebook, before the app
    val lastLabel: String,   // "Today", "Yesterday", "23 Sep", "—"
    val agoRank: Int,        // for sorting recents (0 = most recent)
)

@Serializable
data class OrderLine(
    val serviceId: String,       // service id, or "quick" for a lump bill
    val serviceName: String,     // snapshot so deleting a service never rewrites history
    val itemName: String,        // item name, or "By weight" / "Clothes (not itemised)"
    val qty: Int,
    val price: Int,              // per-piece price used on this order
    val base: Int,               // rate-card price at the time (for the "rate ₹25" note)
    val kg: Double,              // >0 for weight lines
    val amt: Int,
    val isQuick: Boolean = false,
    // Weight lines: what's in the bag, counts only (optional). When set, qty is their total.
    // Older apps drop it (they ignore unknown keys) — the kg, price and qty stay right.
    val clothes: List<ClothCount> = emptyList(),
)

/** One kind of cloth in a by-weight bag: how many, no price ("Shirt × 3"). */
@Serializable
data class ClothCount(val name: String, val qty: Int)

data class Order(
    val id: Int,
    val custId: String,
    val pickup: Route,
    val delivery: Route,
    val pickupDate: String,
    val pickupTime: String,
    val deliveryDate: String,        // "" = no date
    val deliveryTime: String,
    val ddAuto: Boolean,             // delivery date was auto-filled from ready time
    val status: OrderStatus,
    val cancelReason: String,
    val fee: Int,                    // pickup / delivery charge
    val express: Boolean,
    val exAmt: Int,
    val discount: Int,
    val pre: Int,                    // prepaid before delivery
    val paid: Int,                   // total paid toward this bill
    val doneAt: String,              // time string when delivered
    val doneDate: String,            // iso date delivered
    val createdOn: String,
    val billSent: Boolean,
    val pieces: Int,                 // optional piece count for quick bills
    val lines: List<OrderLine>,
    val serialNo: String = "",       // owner-set bill / serial no.; "" = use the order id
    val exPct: Int = 0,              // express as % of the clothes (0 = exAmt is a fixed ₹ amount)
    val discPct: Int = 0,            // discount as % of the clothes (0 = discount is a fixed ₹ amount)
    // GST on this order (see domain/Gst). Orders from before GST have gstOn = false.
    val gstOn: Boolean = false,
    val gstPct: Double = 0.0,        // 18, 5, 12 … may be fractional
    val gstMode: String = Gst.EXCL,  // Gst.EXCL = added on top of the price, Gst.INCL = already in the price
    val note: String = "",           // owner's free-text note ("starch the shirts"); "" = none
    // Date printed on the bill when it isn't the day the order was made (an order entered after the
    // fact: pickup on an earlier day, see BillDate); "" = [createdOn]. App 1.0.24.
    val billDate: String = "",
    // Old baaki / advance from the customer's khata on this order's bill (the owner's choice at New
    // order; true = as every bill before 1.0.24). App 1.0.24.
    val khataOnBill: Boolean = true,
) {
    /** The number shown as "#…" on the order and its bill: the owner's serial, else the id. */
    fun no(): String = serialNo.trim().ifEmpty { id.toString() }
}

data class LedgerEntry(
    val id: String,
    val custId: String,
    val date: String,
    val time: String,
    val ts: Long,                    // stable ordering within a day
    val kind: LedgerKind,
    val amt: Int,                    // adj can be negative
    val method: PayMethod,
    val tag: PayTag,
    val cover: Int,                  // portion that paid this bill
    val toOld: Int,                  // portion that cleared old baaki
    val toAdv: Int,                  // portion kept as advance
    val ref: Int?,                   // order id
    val note: String,
)

data class Shop(
    val name: String,
    val phone: String,
    val expressPct: Int,
    // Optional bill details + the chosen design (see domain/BillDetails.kt).
    val billPhone: String = "",
    val address: String = "",
    val gstin: String = "", // printed only when valid
    val email: String = "", // printed only when valid
    val upiId: String = "", // QR printed only when valid
    val logoId: String = "",
    val terms: List<String> = emptyList(), // preset ids
    val termsCustom: String = "", // the owner's own terms, one on each line
    val billTemplate: String = BillDetails.CLASSIC,
    /** Print the customer's saved address under their name on bills (1.0.18; nothing when they have none). */
    val custAddressOnBill: Boolean = false,
    /** Last line of the order-ready message when the customer collects ("" = "You can collect them anytime."). */
    val readyLine: String = "",
    /** "" = a shop from before onboarding was tracked; else intro|name|services|bill|done. */
    val onboardingStep: String = "",
    /** The id the next new order gets. */
    val nextOrder: Int = 1001,
    // The last-used GST setting: pre-fills every new order (every change on a new order saves it back).
    val gstOn: Boolean = false,
    val gstPct: Double = Gst.DEFAULT_PCT,
    val gstMode: String = Gst.EXCL,
)

data class DayClose(
    val date: String,
    val closedAt: Long,
    val cashCounted: Int?,
)

/** A shop expense (Expenses screen): what was paid, for what, how, on which day. */
data class Expense(
    val id: String,
    val date: String,
    val amt: Int,
    val category: String,
    val method: PayMethod,
    val note: String,
    val ts: Long,
)

/**
 * The common things shop expenses are for. [key] is stored and synced; [label] is shown through
 * tr() (i18n marks it for translation). An owner can add their own category in the expense
 * sheet: it is stored as the name they typed (1.0.19).
 */
enum class ExpenseCategory(val key: String, val label: String, val emoji: String) {
    RENT("rent", i18n("Rent"), "🏠"),
    SALARY("salary", i18n("Staff salary"), "👥"),
    ELECTRICITY("electricity", i18n("Electricity"), "⚡"),
    SUPPLIES("supplies", i18n("Detergent & supplies"), "🧴"),
    FUEL("fuel", i18n("Coal / gas for ironing"), "🔥"),
    WATER("water", i18n("Water"), "💧"),
    PACKING("packing", i18n("Bags & hangers"), "🛍️"),
    TRANSPORT("transport", i18n("Transport & delivery"), "🛵"),
    REPAIRS("repairs", i18n("Repairs & machines"), "🔧"),
    OTHER("other", i18n("Other"), "📌");

    companion object {
        /** The common category stored as [key], or null for a name the owner added. */
        fun known(key: String) = entries.firstOrNull { it.key == key }

        /** What the owner sees for a stored category: a common one in their language, else their name for it. */
        fun label(category: String) = known(category)?.let { tr(it.label) } ?: category.ifBlank { tr(OTHER.label) }

        fun emoji(category: String) = known(category)?.emoji ?: "🏷️"

        /** A name the owner typed as a stored category: the common one's key when it names one (any case, English or their language). */
        fun keyFor(name: String) = entries.firstOrNull {
            it.key.equals(name, ignoreCase = true) || it.label.equals(name, ignoreCase = true) || tr(it.label).equals(name, ignoreCase = true)
        }?.key ?: name
    }
}

/** Everything the domain layer needs to compute derived values. */
data class LaundryState(
    val shop: Shop,
    val services: List<Service>,
    val customers: List<Customer>,
    val orders: List<Order>,
    val ledger: List<LedgerEntry>,
    val closedDays: Set<String>,
    val expenses: List<Expense> = emptyList(),
)
