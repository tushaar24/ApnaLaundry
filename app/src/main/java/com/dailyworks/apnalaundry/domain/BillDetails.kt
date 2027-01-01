package com.dailyworks.apnalaundry.domain

import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.core.i18n
import java.net.URLEncoder
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Optional bill details (phone on bill, email, address, GSTIN, UPI, logo, terms) and
 * the bill designs: defaults, validation, and the sample order the onboarding
 * "Your bill" step previews. Port twin: web/src/domain/billDetails.ts.
 */
object BillDetails {
    const val CLASSIC = "classic"
    const val BOLD = "bold"
    const val RECEIPT = "receipt"

    /** A table invoice: logo + shop on top, order details, then Item · Qty · Rate · Total (2026-10-25). */
    const val INVOICE = "invoice"

    // Names shown with tr() (i18n marks them for the catalogue); the design is saved by its id.
    // An app from before a design treats its id as Classic (templateOrDefault).
    val TEMPLATES = listOf(CLASSIC to i18n("Classic"), BOLD to i18n("Bold"), RECEIPT to i18n("Receipt"), INVOICE to i18n("Invoice"))

    val STEPS = listOf("intro", "name", "services", "bill", "done")

    data class Term(val id: String, val text: String)

    val TERM_PRESETS = listOf(
        // Printed on bills in English (saved by id); the form shows them with tr().
        Term("check", i18n("Please check your clothes at delivery. No claims after.")),
        Term("fade", i18n("Not responsible for colour fading or shrinkage.")),
        Term("pocket", i18n("Please empty pockets. Not responsible for things left inside.")),
        Term("days", i18n("Clothes not collected within 30 days are at the owner's risk.")),
    )

    /** The editable bill details of a shop. */
    data class Fields(
        val billPhone: String = "",
        val address: String = "",
        val gstin: String = "",
        val email: String = "",
        val upiId: String = "",
        val logoId: String = "",
        val terms: List<String> = emptyList(),
        val termsCustom: String = "",
        val billTemplate: String = CLASSIC,
        /** Customer's saved address under their name (only when they have one). */
        val custAddressOnBill: Boolean = false,
    )

    fun fieldsOf(s: Shop, loginPhone: String = s.phone) = Fields(
        billPhone = s.billPhone.ifBlank { loginPhone }, address = s.address, gstin = s.gstin, email = s.email,
        upiId = s.upiId, logoId = s.logoId, terms = s.terms, termsCustom = s.termsCustom, billTemplate = s.billTemplate,
        custAddressOnBill = s.custAddressOnBill,
    )

    fun Shop.withFields(f: Fields) = copy(
        billPhone = f.billPhone, address = f.address, gstin = f.gstin, email = f.email, upiId = f.upiId, logoId = f.logoId,
        terms = f.terms, termsCustom = f.termsCustom, billTemplate = f.billTemplate, custAddressOnBill = f.custAddressOnBill,
    )

    /** What the onboarding preview prints as the sample customer's address when [Fields.custAddressOnBill] is on. */
    const val SAMPLE_CUSTOMER_ADDRESS = "Flat 12, Green Park Apartments, Sector 4"

    fun templateOrDefault(t: String) = if (TEMPLATES.any { it.first == t }) t else CLASSIC
    fun stepOrBlank(s: String) = if (s in STEPS) s else ""
    fun templateLabel(t: String) = TEMPLATES.firstOrNull { it.first == t }?.second ?: i18n("Classic")

    // ── input clean-up ──
    fun cleanName(s: String) = s.trim().replace(Regex("\\s+"), " ").take(40)
    fun cleanPhone(s: String) = s.filter { it.isDigit() }.takeLast(10)
    fun cleanAddress(s: String) = s.replace(Regex("\\s+"), " ").trim().take(120)
    fun cleanGstin(s: String) = s.uppercase().filter { it in '0'..'9' || it in 'A'..'Z' }.take(15)
    fun cleanEmail(s: String) = s.trim().replace(Regex("\\s+"), "").lowercase().take(80)
    fun cleanUpi(s: String) = s.trim().replace(Regex("\\s+"), "").take(60)

    /** The owner's own terms, all lines together (the server keeps the same). */
    const val TERMS_MAX = 500
    /** One term on each line, blank lines out. */
    fun ownTerms(s: String): List<String> = s.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
    fun cleanTermsCustom(s: String) = ownTerms(s).joinToString("\n").take(TERMS_MAX).trim()

    /** The owner's last line of the order-ready message: one line. */
    const val READY_LINE_MAX = 200
    fun cleanReadyLine(s: String) = s.replace(Regex("\\s+"), " ").trim().take(READY_LINE_MAX)

    // ── validation (handoff §8) ──
    const val NAME_MIN = 2
    fun isNameOk(s: String) = s.trim().length >= NAME_MIN

    private val GSTIN_RE = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][0-9A-Z]Z[0-9A-Z]$")
    private val UPI_RE = Regex("^[A-Za-z0-9._-]{2,}@[A-Za-z]{2,}$")
    private val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

    fun isGstinValid(s: String) = GSTIN_RE.matches(s)
    fun isUpiValid(s: String) = UPI_RE.matches(s)
    fun isEmailValid(s: String) = EMAIL_RE.matches(s)
    fun isPhoneValid(s: String) = s.length == 10 && s.all { it.isDigit() }

    data class Check(val ok: Boolean, val message: String)

    /** Live message under the GSTIN input; null while empty. Format-only. */
    fun gstinCheck(s: String): Check? = when {
        s.isEmpty() -> null
        s.length != 15 -> Check(false, tr("A GSTIN has 15 characters — you typed {n}", "n" to s.length))
        !isGstinValid(s) -> Check(false, tr("This does not look like a GSTIN — please check it"))
        else -> Check(true, tr("Looks right — prints under your laundry name"))
    }

    fun emailCheck(s: String): Check? = when {
        s.isEmpty() -> null
        !isEmailValid(s) -> Check(false, tr("An email looks like name@gmail.com — please check it"))
        else -> Check(true, tr("Looks right — prints under your laundry name"))
    }

    fun upiCheck(s: String): Check? = when {
        s.isEmpty() -> null
        !isUpiValid(s) -> Check(false, tr("A UPI ID looks like name@bank — please check it"))
        else -> Check(true, tr("A pay QR will print on every bill"))
    }

    /** "9876543210" -> "+91 98765 43210". */
    fun fmtBillPhone(p: String): String = when {
        p.length == 10 -> "+91 ${p.substring(0, 5)} ${p.substring(5)}"
        p.isNotEmpty() -> "+91 $p"
        else -> ""
    }

    /** Terms printed at the bottom of a bill: presets in order, then the owner's own lines. */
    fun termLines(terms: List<String>, custom: String): List<String> =
        TERM_PRESETS.filter { it.id in terms }.map { it.text } + ownTerms(custom)

    /** How many optional fields the owner filled (the "+ Add fields" badge). */
    fun addedCount(f: Fields, loginPhone: String): Int {
        var n = 0
        if (isUpiValid(f.upiId)) n++
        if (f.logoId.isNotEmpty()) n++
        if (f.address.isNotEmpty()) n++
        if (termLines(f.terms, f.termsCustom).isNotEmpty()) n++
        if (isGstinValid(f.gstin)) n++
        if (isEmailValid(f.email)) n++
        if (f.billPhone.isNotEmpty() && f.billPhone != loginPhone) n++
        if (f.custAddressOnBill) n++
        return n
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Longest payee name (pn) / note (tn) the pay QR carries. */
    const val UPI_NAME_MAX = 20
    const val UPI_NOTE_MAX = 30

    /** The payee name when the shop's name has no English letters (a Hindi / Marathi name). */
    const val UPI_NAME_FALLBACK = "Laundry Shop"

    /**
     * [s] in plain English letters, digits, spaces, '.' and '-' only, at most [max]
     * long (cut at a space when it can be) — "" when nothing is left.
     */
    fun upiText(s: String, max: Int): String {
        val ascii = s.map { ch -> if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '-') ch else ' ' }
            .joinToString("").replace(Regex("\\s+"), " ").trim()
        if (ascii.length <= max) return ascii
        val cut = ascii.take(max + 1).lastIndexOf(' ')
        return (if (cut >= max / 2) ascii.take(cut) else ascii.take(max)).trim()
    }

    /** The payee name the pay QR shows: the shop name in English letters, else [UPI_NAME_FALLBACK]. */
    fun upiName(shopName: String): String = upiText(shopName, UPI_NAME_MAX).ifEmpty { UPI_NAME_FALLBACK }

    /**
     * The upi://pay link a pay QR encodes, kept short so the QR stays coarse
     * enough to scan off a 58 mm thermal printer: a Hindi shop name, percent-
     * encoded, made it 2–3× denser and unreadable (owner, 21 Nov 2026). Only
     * pa / pn / am / cu / tn; pn and tn are plain English letters (the UPI app
     * shows the bank's name for the UPI id anyway). The UPI id goes in as is —
     * [isUpiValid] allows only letters, digits, '.', '_', '-' and one '@'.
     * Port twin: web upiLink (domain/billDetails.ts) — both must give the same link.
     */
    fun upiLink(upiId: String, shopName: String, amount: Int, note: String): String {
        val tn = upiText(note, UPI_NOTE_MAX)
        return "upi://pay?pa=$upiId&pn=${enc(upiName(shopName))}&am=$amount&cu=INR" + if (tn.isNotEmpty()) "&tn=${enc(tn)}" else ""
    }

    /** upi://pay link the bill's QR encodes. */
    fun upiPayload(upiId: String, shopName: String, amount: Int, billNo: String): String =
        upiLink(upiId, shopName, amount, "Bill $billNo")

    // ── the sample order for the "Your bill" preview (handoff §9) ──

    private fun priced(s: Service) = s.items.filter { (it.price ?: 0) > 0 }

    private fun pieceLine(s: Service, name: String, qty: Int): OrderLine? {
        val it = priced(s).firstOrNull { i -> i.name.equals(name, ignoreCase = true) } ?: return null
        val p = it.price ?: return null
        return OrderLine(s.id, s.name, it.name, qty, p, p, 0.0, p * qty)
    }

    /** A believable order built from the owner's own rates. */
    fun sampleOrder(services: List<Service>, expressPct: Int, billNo: Int, today: LocalDate = LocalDate.now()): Order {
        val svcs = services.filter { it.mode == PricingMode.PIECE && priced(it).isNotEmpty() }
        val wi = svcs.firstOrNull { Regex("wash\\s*&?\\s*iron", RegexOption.IGNORE_CASE).containsMatchIn(it.name) } ?: svcs.firstOrNull()
        val dc = svcs.firstOrNull { Regex("dry\\s*clean", RegexOption.IGNORE_CASE).containsMatchIn(it.name) }
            ?: svcs.firstOrNull { it != wi }
        val lines = mutableListOf<OrderLine>()
        if (wi != null) {
            pieceLine(wi, "Shirt", 3)?.let(lines::add)
            pieceLine(wi, "Pant", 2)?.let(lines::add)
            if (lines.isEmpty()) {
                priced(wi).take(2).forEachIndexed { i, it -> pieceLine(wi, it.name, if (i == 0) 3 else 2)?.let(lines::add) }
            }
        }
        if (dc != null) {
            (pieceLine(dc, "Saree", 1) ?: priced(dc).firstOrNull()?.let { pieceLine(dc, it.name, 1) })?.let(lines::add)
        }
        if (lines.size < 2) {
            services.firstOrNull { it.mode == PricingMode.WEIGHT && (it.ratePerKg ?: 0) > 0 }?.let { s ->
                val rate = s.ratePerKg ?: 0
                lines.add(OrderLine(s.id, s.name, "By weight", 0, rate, rate, 4.0, rate * 4))
            }
        }
        val subtotal = lines.sumOf { it.amt }
        val exAmt = (subtotal * expressPct / 100.0).roundToInt()
        val t = today.toString()
        return Order(
            id = billNo, custId = "", pickup = Route.SHOP, delivery = Route.SHOP,
            pickupDate = t, pickupTime = "", deliveryDate = today.plusDays(1).toString(), deliveryTime = "6 PM", ddAuto = false,
            status = OrderStatus.RECEIVED, cancelReason = "", fee = 0, express = exAmt > 0, exAmt = exAmt,
            exPct = expressPct, discount = if (subtotal >= 100) 20 else 0, pre = 0, paid = 0, doneAt = "", doneDate = "",
            createdOn = t, billSent = false, pieces = 0, lines = lines,
        )
    }
}
