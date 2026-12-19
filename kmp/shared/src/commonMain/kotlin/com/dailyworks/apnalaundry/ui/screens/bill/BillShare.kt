package com.dailyworks.apnalaundry.ui.screens.bill

import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.core.urlEncode
import com.dailyworks.apnalaundry.data.LogoStore
import com.dailyworks.apnalaundry.data.PhoneContacts
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.CombinedReceipt
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.platform.Context
import com.dailyworks.apnalaundry.platform.shareImage
import com.dailyworks.apnalaundry.platform.sharePdf
import com.dailyworks.apnalaundry.ui.Selectors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.Di

/**
 * "Download" and "Send on WhatsApp" for a bill (mirror of the web
 * ui/billActions.ts + ui/billPdf.ts). Both hand over the bill as a PDF in the
 * shop's chosen design ([BillRender], vector text) — no storage permission.
 *  - WhatsApp: ACTION_SEND straight into WhatsApp (or WhatsApp Business) with
 *    the customer's chat preselected via the "jid" extra and the bill picture
 *    attached — WhatsApp honours that only for numbers it knows (saved
 *    contacts / earlier chats; an unknown number lands on its "Send to"
 *    picker, which can't even show an unsaved number). So (owner, 4 Nov 2026)
 *    the number is looked up in the phone's contacts first: saved → picture;
 *    not saved → a wa.me chat link with the message + bill page link, which
 *    opens any number's chat. Without the Contacts permission (can't tell)
 *    the wa.me route is used too (1.0.24; it was the picture before).
 *  - Download: the system share sheet with the PDF (save to Files, or send).
 */

/** How a bill left for WhatsApp (analytics `mode`). */
enum class BillSendMode(val key: String) { IMAGE("image"), TEXT("text") }

// iOS port: the bill travels as a PNG through the system share sheet ([shareImage]);
// "Download" shares a one-page PDF ([sharePdf]; Skia on iOS has no PDF backend, so the page
// is the bill picture). BILL_PAGE_URL lives in core (data.BillMessage).

private fun cachedLogo(logoId: String) = runCatching { Di.get<LogoStore>().cached(logoId) }.getOrNull()

/** The bill as PNG bytes in the shop's design (the bill document stays English, like its web page). */
private fun billPng(context: Context, state: LaundryState, o: Order): ByteArray = I18n.english {
    val receipt = BillReceipt.of(state, o)
    BillRender.png(BillRender.render(context, receipt, cachedLogo(receipt.logoId)))
}

private fun combinedBillPng(context: Context, r: CombinedReceipt): ByteArray = I18n.english {
    BillRender.png(BillRender.render(context, r, cachedLogo(r.logoId)))
}

// ---------------- sending ----------------

/**
 * Message that travels with the bill picture — the web's billMessage
 * (asterisks render bold), with the bill page's link so the customer can
 * download the PDF. Offline / not synced yet: the message without the link.
 */
private fun billCaption(state: LaundryState, o: Order, link: String?): String {
    val c = Selectors.customer(state, o.custId)
    val hello = tr("Hi {name}, here is your bill for order #{no} from *{shop}* — Total *{amount}*.",
        "name" to Selectors.firstName(c.name), "no" to o.no(), "shop" to state.shop.name, "amount" to Money.rupees(LaundryMath.amtOf(o)))
    return hello + khataLine(I18n.english { BillReceipt.of(state, o) }.khata) +
        (if (link != null) "\n\n" + tr("Download PDF: {link}", "link" to link) else "") +
        "\n\n" + tr("Thank you!")
}

/**
 * The old baaki / advance on the bill, for the message under it ("" when the customer has
 * neither): the bill page behind the link can't show it (its server copy has no khata).
 */
private fun khataLine(k: BillReceipt.Khata?): String = when {
    k == null -> ""
    k.previous > 0 -> "\n" + tr("Old baaki {old} · total to pay *{amount}*.", "old" to Money.rupees(k.previous), "amount" to Money.rupees(k.toPayAmount))
    else -> "\n" + tr("Advance {advance} · total to pay *{amount}*.", "advance" to Money.rupees(k.previous), "amount" to Money.rupees(k.toPayAmount))
}

private fun combinedBillCaption(shopName: String, r: CombinedReceipt): String {
    val orders = if (r.orders == 1) tr("{n} order", "n" to r.orders) else tr("{n} orders", "n" to r.orders)
    val name = Selectors.firstName(r.customerName)
    val head = if (r.period.isNotEmpty()) {
        tr("Hi {name}, here is your combined bill from {shop} for {period} — {orders}, total {total}.",
            "name" to name, "shop" to shopName, "period" to r.period, "orders" to orders, "total" to r.total)
    } else {
        tr("Hi {name}, here is your combined bill from {shop} — {orders}, total {total}.",
            "name" to name, "shop" to shopName, "orders" to orders, "total" to r.total)
    }
    val pay = if (r.fullyPaid) tr("All paid.") else tr("To pay {amount}.", "amount" to r.due)
    return "$head $pay " + tr("Thank you!")
}

/**
 * Android hands the picture straight to WhatsApp with the customer's chat preselected
 * (the "jid" extra). iOS has no such intent: the share sheet with the picture + message,
 * where the owner taps WhatsApp and picks the chat.
 */
private fun sendImageOnWhatsApp(png: ByteArray, caption: String) = shareImage(png, caption)

private fun phoneDigits(state: LaundryState, custId: String): String =
    Selectors.customer(state, custId).phone.filter { it.isDigit() }.takeLast(10)

/**
 * Opens the customer's chat with [text] typed in (wa.me click-to-chat), which
 * works for any number, saved or not. The owner taps send in WhatsApp.
 */
private fun openChatWithText(context: Context, phoneDigits: String, text: String) {
    val url = if (phoneDigits.length == 10) "https://wa.me/91$phoneDigits?text=${urlEncode(text)}" else "https://wa.me/?text=${urlEncode(text)}"
    openWhatsApp(context, url)
}

/**
 * The bill as text for a customer whose number isn't saved: the usual message
 * with the bill page link; offline (no link) the bill's lines themselves, so
 * the customer still gets the amounts.
 */
private fun billText(state: LaundryState, o: Order, link: String?): String {
    if (link != null) return billCaption(state, o, link)
    val r = I18n.english { BillReceipt.of(state, o) }
    val c = Selectors.customer(state, o.custId)
    return buildString {
        appendLine(tr("Hi {name}, here is your bill for order #{no} from *{shop}* — Total *{amount}*.",
            "name" to Selectors.firstName(c.name), "no" to o.no(), "shop" to state.shop.name, "amount" to Money.rupees(LaundryMath.amtOf(o))))
        appendLine()
        appendLine("${r.billNo} · ${r.date}")
        r.lines.forEach { appendLine("${it.item}  ${it.amount}") }
        r.extras.forEach { appendLine("${it.label}  ${it.value}") }
        appendLine("*Total ${r.total}*")
        val k = r.khata
        if (k != null) {
            k.rows.forEach { appendLine("${it.label}  ${it.value}") }
            appendLine("*${k.toPay.label} ${k.toPay.value}*")
            if (k.advanceLeft.isNotBlank()) appendLine(k.advanceLeft)
        } else if (r.payStatus.isNotBlank()) appendLine(r.payStatus)
        appendLine()
        append(tr("Thank you!"))
    }
}

/**
 * Picture only when WhatsApp is known to open the chat for it (the number is saved in this
 * phone's contacts), else the message + bill link through wa.me, which opens ANY number's chat.
 * Until 1.0.24 a number that couldn't be looked up (no Contacts permission: half the shops are
 * never asked, staff phones rarely allow it) went as a picture, and WhatsApp then showed its
 * "Send to" list, where an unsaved customer can't be found — staff had to save every customer's
 * number first (Tumbler Dry, SM Dry Cleaners; Vishal's report 14 Dec 2026).
 */
private suspend fun modeFor(
    context: Context, phoneDigits: String, contactsAllowed: Boolean,
    // When the number can't be looked up: TEXT for a bill (its message carries the bill page link);
    // a combined bill has no page, so it keeps its picture (code review, 16 Dec).
    unknown: BillSendMode = BillSendMode.TEXT,
): BillSendMode = when {
    phoneDigits.length != 10 -> BillSendMode.IMAGE // no usable number: the picture + WhatsApp's picker, as always
    !contactsAllowed -> unknown // can't tell if it's saved
    PhoneContacts.isSaved(context, phoneDigits) -> BillSendMode.IMAGE
    else -> BillSendMode.TEXT
}

/**
 * Sends the bill to the customer on WhatsApp — their chat opens directly: with
 * the bill picture + message when their number is saved in the phone's contacts
 * ([contactsAllowed] = READ_CONTACTS granted), else with the message + bill page
 * link typed in ([link]; offline, the bill as text). Returns how it went, for
 * analytics. Caller marks it sent.
 */
suspend fun sendBillOnWhatsApp(context: Context, state: LaundryState, o: Order, link: String?, contactsAllowed: Boolean = false): BillSendMode {
    val digits = phoneDigits(state, o.custId)
    val mode = modeFor(context, digits, contactsAllowed)
    if (mode == BillSendMode.TEXT) {
        openChatWithText(context, digits, billText(state, o, link))
        return mode
    }
    // Drawing + saving the picture takes a moment on a cheap phone: off the main thread.
    BillRender.loadFonts()
    val png = withContext(Dispatchers.Default) { billPng(context, state, o) }
    sendImageOnWhatsApp(png, billCaption(state, o, link))
    return mode
}

/** "Download": Bill-<no>.pdf in the share sheet (save to Files, or send), as on Android. */
suspend fun shareBillPdf(context: Context, state: LaundryState, o: Order) {
    BillRender.loadFonts()
    val page = withContext(Dispatchers.Default) {
        I18n.english {
            val receipt = BillReceipt.of(state, o)
            PdfPage.of(BillRender.render(context, receipt, cachedLogo(receipt.logoId)))
        }
    }
    sharePdf(page.png, BillRender.W, page.heightPt, "Bill-${o.no().replace('/', '-')}.pdf")
}

/** A rendered bill as a PDF page: its PNG and its height in points at [BillRender.W] wide. */
private class PdfPage(val png: ByteArray, val heightPt: Float) {
    companion object {
        fun of(image: org.jetbrains.skia.Image) =
            PdfPage(BillRender.png(image), image.height * BillRender.W / image.width.coerceAtLeast(1))
    }
}

/**
 * Sends a combined bill (many orders, one picture + message) to the customer on WhatsApp.
 * A document only — nothing is written to the khata.
 */
suspend fun sendCombinedBillOnWhatsApp(context: Context, state: LaundryState, custId: String, r: CombinedReceipt, contactsAllowed: Boolean = false): BillSendMode {
    val digits = phoneDigits(state, custId)
    val mode = modeFor(context, digits, contactsAllowed, unknown = BillSendMode.IMAGE)
    if (mode == BillSendMode.TEXT) {
        // No picture: the message plus one line per order (the combined bill has no web page).
        val text = buildString {
            appendLine(combinedBillCaption(state.shop.name, r))
            appendLine()
            r.rows.forEach { appendLine("• ${it.title} — ${it.amount}" + if (it.tag.label.isNotBlank()) " · ${it.tag.label}" else "") }
            append("*${r.totalLabel}: ${r.total}*")
        }
        openChatWithText(context, digits, text)
        return mode
    }
    BillRender.loadFonts()
    val png = withContext(Dispatchers.Default) { combinedBillPng(context, r) }
    sendImageOnWhatsApp(png, combinedBillCaption(state.shop.name, r))
    return mode
}

/** Combined-bill-<FirstName>-<period>.pdf in the share sheet (save or send), as on Android. */
suspend fun shareCombinedBillPdf(context: Context, r: CombinedReceipt) {
    BillRender.loadFonts()
    val page = withContext(Dispatchers.Default) { I18n.english { PdfPage.of(BillRender.render(context, r, cachedLogo(r.logoId))) } }
    sharePdf(page.png, BillRender.W, page.heightPt, com.dailyworks.apnalaundry.domain.CombinedBill.fileName(r.customerName, r.period))
}

/**
 * Onboarding "Test on WhatsApp": a message with the link to the shop's sample
 * bill page (in the chosen design), with no number, so WhatsApp lets the
 * owner pick who gets it. Real bills open the customer's chat directly.
 * Offline (no link) it falls back to the bill as text.
 */
fun sendTestBillOnWhatsApp(context: Context, r: BillReceipt, link: String?) {
    val text = if (link != null) {
        tr("Here is a sample bill from *{shop}* — Total *{amount}*.", "shop" to r.shopName, "amount" to r.total) +
            "\n\n" + tr("View / download the bill:") + "\n$link\n\n" + tr("Thank you!")
    } else buildString {
        appendLine(tr("*{shop}* — sample bill", "shop" to r.shopName))
        appendLine("${r.billNo} · ${r.date}")
        r.lines.forEach { appendLine("${it.item}  ${it.amount}") }
        r.extras.forEach { appendLine("${it.label}  ${it.value}") }
        appendLine(tr("*Total {amount}*", "amount" to r.total))
        append(tr("Thank you!"))
    }
    openWhatsApp(context, "https://wa.me/?text=${urlEncode(text)}")
}

// ---------------- khata reminder (text only) ----------------

private fun reminderText(state: LaundryState, custId: String, bal: Int): String {
    val c = Selectors.customer(state, custId)
    return buildString {
        appendLine("*${state.shop.name}*")
        appendLine("+91 ${Selectors.fmtPhone(state.shop.billPhone.ifBlank { state.shop.phone })}")
        appendLine()
        appendLine(tr("{name}, a gentle reminder — your laundry balance is *{amount}*.", "name" to c.name, "amount" to Money.rupees(bal)))
        append(tr("Please clear it on your next visit. Thank you!"))
    }
}

/** Opens WhatsApp to the customer with a khata balance reminder. */
fun sendReminderOnWhatsApp(context: Context, state: LaundryState, custId: String, bal: Int) {
    val c = Selectors.customer(state, custId)
    val digits = c.phone.filter { it.isDigit() }.takeLast(10)
    val text = urlEncode(reminderText(state, custId, bal))
    openWhatsApp(context, if (digits.length == 10) "https://wa.me/91$digits?text=$text" else "https://wa.me/?text=$text")
}

/** Opens a wa.me link (WhatsApp, or the browser if it isn't installed). */
fun openWhatsApp(context: Context, url: String) {
    context.openUrl(url)
}
