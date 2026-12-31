package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.core.urlEncode
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.ui.Selectors

/** Public bill pages: mylaundry.work/b/<token> (the same page the Android app links). */
const val BILL_PAGE_URL = "https://mylaundry.work/b/"

/**
 * The bill as a WhatsApp message (port of the Android app's BillShare captions): the hello
 * with the total, old baaki / advance, and the bill page link (the customer downloads the
 * PDF there). Offline (no link): the bill's lines themselves.
 */
object BillMessage {
    fun text(state: LaundryState, o: Order, link: String?): String {
        val c = Selectors.customer(state, o.custId)
        val hello = tr(
            "Hi {name}, here is your bill for order #{no} from *{shop}* — Total *{amount}*.",
            "name" to Selectors.firstName(c.name), "no" to o.no(), "shop" to state.shop.name, "amount" to Money.rupees(LaundryMath.amtOf(o)),
        )
        val r = BillReceipt.of(state, o)
        if (link != null) {
            return hello + khataLine(r.khata) + "\n\n" + tr("Download PDF: {link}", "link" to link) + "\n\n" + tr("Thank you!")
        }
        return buildString {
            appendLine(hello)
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

    private fun khataLine(k: BillReceipt.Khata?): String = when {
        k == null -> ""
        k.previous > 0 -> "\n" + tr("Old baaki {old} · total to pay *{amount}*.", "old" to Money.rupees(k.previous), "amount" to Money.rupees(k.toPayAmount))
        else -> "\n" + tr("Advance {advance} · total to pay *{amount}*.", "advance" to Money.rupees(k.previous), "amount" to Money.rupees(k.toPayAmount))
    }

    /** wa.me link: the customer's chat (any number, saved or not) with [text] typed in. */
    fun waLink(phone: String, text: String): String {
        val digits = phone.filter { it.isDigit() }.takeLast(10)
        return if (digits.length == 10) "https://wa.me/91$digits?text=${urlEncode(text)}" else "https://wa.me/?text=${urlEncode(text)}"
    }
}
