package com.dailyworks.apnalaundry.print

import androidx.compose.ui.graphics.ImageBitmap
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.ui.screens.bill.QrEncoder
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Image
import kotlin.math.ceil

/**
 * Draws a customer's bill for the shop's 58 / 80 mm thermal printer in the
 * design the owner picked in Settings (BillDetails.CLASSIC / BOLD / RECEIPT /
 * INVOICE) — the same [BillReceipt] the WhatsApp bill image uses, redrawn in
 * black on white at sizes a 203-dpi printer can show (ui/screens/bill/BillRender
 * is the colour original; its type would be ~2 mm tall on 58 mm paper):
 *
 *   Classic  centred shop header, numbered items, heavy rule + large Total
 *   Bold     black header band and black Total band (white type), NO./ITEM/AMOUNT headings
 *   Receipt  monospace, SHOP NAME in capitals, dashed rules, "TOTAL"
 *   Invoice  "Mobile - …" header, Order/Customer/Mobile/dates as label → value, Item·Qty·Rate·Total table, paise
 *
 * The shop logo prints centred at the top in every design (when the shop has one
 * and it has loaded), as black / white dots (print/ThermalLogo). Drawn as a picture
 * so any script prints. KMP port of the Android app's print/ReceiptRender on Skia
 * (call [ThermalFonts.load] first).
 */
object ReceiptRender {
    /** [logo] = the shop's logo ([BillReceipt.logoId]'s picture), or null to print without it. */
    fun render(r: BillReceipt, width: Int, logo: ImageBitmap? = null): ThermalImage {
        // The logo as printer dots, made once for both passes; a logo that can't be made is left off (never the print).
        val mark = if (r.logoId.isNotEmpty() && logo != null) logoDots(logo, width) else null
        return thermalPicture(width) { c -> Pen(c, r, width, mark).layout() }
    }

    /** One pass down the page: measures when [c] is null, draws otherwise. */
    private class Pen(val c: Canvas?, val r: BillReceipt, val width: Int, val logo: Image?) {
        val template = BillDetails.templateOrDefault(r.template)
        val receipt = template == BillDetails.RECEIPT
        val bold = template == BillDetails.BOLD
        val invoice = template == BillDetails.INVOICE
        val s = width / TagRender.NARROW.toFloat()
        val margin = 12 * s
        val left = margin
        val right = width - margin
        val inner = right - left
        val mid = width / 2f
        var y = 8 * s

        fun paint(size: Float, strong: Boolean = false, medium: Boolean = false, white: Boolean = false) = TPaint(
            size * s,
            when {
                receipt -> if (strong) Face.MONO_BOLD else Face.MONO
                strong -> Face.BOLD
                medium -> Face.MEDIUM
                else -> Face.REGULAR
            },
            if (white) INK_WHITE else INK_BLACK,
        )

        fun drawAt(text: String, p: TPaint, x: Float, top: Float) {
            if (c != null) p.draw(c, text, x, top - p.ascent)
        }

        /** One line at [x] with [align]; cut short with … if too long. */
        fun text(text: String, p: TPaint, x: Float, align: TAlign, maxW: Float = inner, gapAfter: Float = 2 * s) {
            if (text.isBlank()) return
            val shown = p.ellipsize(text, maxW.coerceAtLeast(1f))
            val w = p.measure(shown)
            val sx = when (align) { TAlign.LEFT -> x; TAlign.CENTER -> x - w / 2; TAlign.RIGHT -> x - w }
            drawAt(shown, p, sx, y)
            y += p.lineHeight + gapAfter
        }
        fun centred(text: String, p: TPaint, gapAfter: Float = 2 * s) = text(text, p, mid, TAlign.CENTER, inner, gapAfter)

        /** Height of [text] wrapped to [maxW] (StaticLayout.height). */
        fun wrappedHeight(text: String, p: TPaint, maxW: Float): Float = p.wrap(text, maxW.coerceAtLeast(1f)).size * p.lineHeight

        /** A wrapped paragraph from [x], [maxW] wide. */
        fun wrapped(text: String, p: TPaint, maxW: Float = inner, x: Float = left, gapAfter: Float = 2 * s, align: TAlign = TAlign.LEFT) {
            if (text.isBlank()) return
            val w = maxW.coerceAtLeast(1f)
            for (l in p.wrap(text, w)) {
                val lx = when (align) {
                    TAlign.LEFT -> x
                    TAlign.CENTER -> x + (w - p.measure(l)) / 2
                    TAlign.RIGHT -> x + w - p.measure(l)
                }
                drawAt(l, p, lx, y)
                y += p.lineHeight
            }
            y += gapAfter
        }

        /** "label …… value" on one line; the label gives way to the value. */
        fun row(label: String, value: String, pl: TPaint, pv: TPaint = pl, gapAfter: Float = 3 * s) {
            val vw = pv.measure(value)
            val shown = pl.ellipsize(label, (inner - vw - 8 * s).coerceAtLeast(1f))
            val h = maxOf(pl.lineHeight, pv.lineHeight)
            drawAt(shown, pl, left, y)
            drawAt(value, pv, right - vw, y)
            y += h + gapAfter
        }

        fun rule(gap: Float = 6 * s, heavy: Boolean = false, dashed: Boolean = receipt) {
            y += gap
            c?.drawLine(left, y, right, y, strokePaint((if (heavy) 3 else 2) * s, dash = if (dashed) floatArrayOf(6 * s, 5 * s) else null))
            y += gap
        }

        /** A black band [h] tall across the paper; returns its top so white text can go on it. */
        fun band(h: Float): Float {
            val top = y
            c?.rect(0f, top, width.toFloat(), top + h, fillPaint())
            return top
        }

        fun layout(): Float {
            if (invoice) layoutInvoice() else layoutStandard()
            // tear line
            y += 14 * s
            c?.drawLine(0f, y, width.toFloat(), y, strokePaint(3 * s, dash = floatArrayOf(10 * s, 8 * s)))
            y += 3 * s + 12 * s
            return y
        }

        /** The shop logo, centred on whole dots, drawn 1:1 (no filtering) so its black / white dots print as made. */
        fun logoBlock() {
            val m = logo ?: return
            val top = ceil(y).toInt()
            c?.drawImage(m, ((width - m.width) / 2).toFloat(), top.toFloat())
            y = top + m.height + 10 * s
        }

        // ---- blocks shared by Classic / Bold / Receipt ----

        fun shopBlock() {
            val name = if (receipt) r.shopName.trim().uppercase() else r.shopName.trim()
            val details = listOf(r.shopPhone, r.email, r.address, if (r.gstin.isNotEmpty()) "GSTIN ${r.gstin}" else "").filter { it.isNotEmpty() }
            if (bold) {
                // Black header band, shop name and details in white, left-aligned.
                val namePaint = paint(30f, strong = true, white = true)
                val detPaint = paint(18f, white = true)
                var h = 14 * s + wrappedHeight(name, namePaint, inner) + 5 * s
                details.forEach { d -> h += wrappedHeight(d, detPaint, inner) + 2 * s }
                h += 12 * s
                val top = band(h)
                y = top + 14 * s
                wrapped(name, namePaint, gapAfter = 5 * s)
                details.forEach { wrapped(it, detPaint, gapAfter = 2 * s) }
                y = top + h + 12 * s
            } else {
                wrapped(name, paint(if (receipt) 27f else 32f, strong = true), gapAfter = 5 * s, align = TAlign.CENTER)
                details.forEach { wrapped(it, paint(19f), gapAfter = 2 * s, align = TAlign.CENTER) }
                rule(gap = 8 * s)
            }
        }

        fun taxInvoice() {
            if (!r.taxInvoice) return
            centred("TAX INVOICE", paint(20f, strong = true), 6 * s)
        }

        fun payStatus() {
            if (r.payStatus.isBlank()) return
            y += 8 * s
            centred(r.payStatus, paint(23f, strong = true), 6 * s)
        }

        fun gstNote() { if (r.gstNote.isNotBlank()) wrapped(r.gstNote, paint(18f)) }

        /** The payment status — or, for a customer with old baaki / advance, Paid ± previous = Total to pay. */
        fun payBlock() {
            val k = r.khata ?: return payStatus()
            y += 8 * s
            val tl = paint(if (invoice) 20f else 21f)
            val tv = paint(if (invoice) 20f else 21f, strong = invoice, medium = !invoice)
            k.rows.forEach { row(it.label, if (invoice) it.exact else it.value, tl, tv, gapAfter = 5 * s) }
            rule(gap = 4 * s, heavy = !receipt, dashed = receipt)
            row(
                if (receipt) "TOTAL TO PAY" else k.toPay.label, if (invoice) k.toPay.exact else k.toPay.value,
                paint(24f, strong = true), paint(28f, strong = true), gapAfter = 4 * s,
            )
            if (k.advanceLeft.isNotEmpty()) centred(k.advanceLeft, paint(20f, strong = true), 4 * s)
        }

        /** The pay QR's modules, no border (null when there's no UPI QR on this bill, or it can't be made). */
        val qr: Array<BooleanArray>? by lazy { r.upi?.let { u -> runCatching { QrEncoder.encode(u.payload, margin = 0) }.getOrNull() } }

        fun qrBlock() {
            val upi = r.upi ?: return // none when nothing is left to pay
            val m = qr ?: return
            rule(dashed = true)
            centred("Scan to pay ${upi.amount}", paint(22f, strong = true), 0f)
            // Whole printer dots per module, a 4-module white border, centred on whole dots.
            val n = m.size
            val dot = qrDots(n, width)
            val side = (n + 2 * QR_QUIET) * dot
            val x0 = (width - side) / 2
            val y0 = ceil(y).toInt()
            if (c != null) drawQr(c, m, x0 + QR_QUIET * dot, y0 + QR_QUIET * dot, dot)
            y = (y0 + side).toFloat()
            centred(upi.id, paint(18f), 4 * s)
        }

        fun termsAndThanks() {
            if (r.terms.isNotEmpty()) {
                rule(dashed = true)
                r.terms.forEach { wrapped("• $it", paint(17f), gapAfter = 4 * s) }
            }
            y += 10 * s
            centred("Thank you!", paint(23f, medium = true), 3 * s)
            centred("MyLaundry app", paint(17f), 0f)
        }

        // ---- Classic / Bold / Receipt ----

        fun layoutStandard() {
            logoBlock()
            shopBlock()
            taxInvoice()
            // bill no. + date, customer
            row(r.billNo, r.date, paint(23f, strong = true), paint(21f), gapAfter = 6 * s)
            if (r.customerName.isNotBlank()) wrapped(r.customerName.trim(), paint(23f, medium = !receipt), gapAfter = 2 * s)
            if (r.customerPhone.isNotBlank()) text(r.customerPhone, paint(19f), left, TAlign.LEFT)
            if (r.customerAddress.isNotBlank()) wrapped(r.customerAddress, paint(19f), gapAfter = 2 * s)
            rule(gap = 8 * s)

            // items, numbered; Bold has column headings
            val numW = 26 * s
            val itemX = left + numW
            if (bold) {
                val hp = paint(16f, strong = true)
                drawAt("NO.", hp, left, y)
                drawAt("ITEM", hp, itemX, y)
                drawAt("AMOUNT", hp, right - hp.measure("AMOUNT"), y)
                y += hp.lineHeight + 2 * s
                rule(gap = 3 * s)
            }
            val ip = paint(if (receipt) 21f else 23f, strong = !receipt && bold, medium = !receipt && !bold)
            val np = paint(if (receipt) 19f else 21f)
            val sp = paint(18f)
            r.lines.forEachIndexed { n, l ->
                val amtW = ip.measure(l.amount)
                val itemW = right - itemX - amtW - 10 * s
                drawAt("${n + 1}.", np, left, y)
                drawAt(l.amount, ip, right - amtW, y)
                wrapped(l.item, ip, maxW = itemW, x = itemX, gapAfter = 2 * s)
                val sub = listOf(l.rate, l.sub).filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) wrapped(sub, sp, maxW = right - itemX, x = itemX, gapAfter = 7 * s) else y += 6 * s
            }
            if (r.note.isNotBlank()) wrapped("Note: ${r.note}", sp, gapAfter = 3 * s)
            rule(gap = 7 * s)

            // totals
            val tl = paint(21f); val tv = paint(21f, medium = true)
            if (r.pieces.isNotEmpty()) row("Total pieces", r.pieces, tl, tv, gapAfter = 5 * s)
            row("Subtotal", r.subtotal, tl, tv, gapAfter = 5 * s)
            r.extras.forEach { row(it.label, it.value, tl, tv, gapAfter = 5 * s) }
            y += 4 * s
            if (bold) {
                val lp = paint(24f, strong = true, white = true); val vp = paint(30f, strong = true, white = true)
                val h = vp.lineHeight + 16 * s
                val top = band(h)
                drawAt("Total", lp, left + 4 * s, top + (h - lp.lineHeight) / 2)
                drawAt(r.total, vp, right - 4 * s - vp.measure(r.total), top + (h - vp.lineHeight) / 2)
                y = top + h + 6 * s
            } else {
                rule(gap = 4 * s, heavy = !receipt, dashed = receipt)
                row(if (receipt) "TOTAL" else "Total", r.total, paint(26f, strong = true), paint(30f, strong = true), gapAfter = 4 * s)
            }
            gstNote()
            payBlock()
            qrBlock()
            if (r.readyBy.isNotBlank()) { y += 4 * s; centred(r.readyBy, paint(18f)) }
            termsAndThanks()
        }

        // ---- Invoice ----

        fun layoutInvoice() {
            logoBlock()
            val digits = r.shopPhone.filter { it.isDigit() }.takeLast(10)
            wrapped(r.shopName.trim(), paint(30f, strong = true), gapAfter = 3 * s, align = TAlign.CENTER)
            listOf(r.address, if (digits.isNotEmpty()) "Mobile - $digits" else "", r.email, if (r.gstin.isNotEmpty()) "GSTIN ${r.gstin}" else "")
                .filter { it.isNotEmpty() }.forEach { wrapped(it, paint(19f), gapAfter = 1 * s, align = TAlign.CENTER) }
            rule(dashed = false)
            taxInvoice()
            // order details as label → value
            val details = listOf(
                "Order" to r.orderNo, "Customer" to r.customerName.trim().uppercase(), "Mobile" to r.customerMobile,
                "Created At" to r.createdAt, r.dateLabel to r.dateValue,
            ).filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
            val dl = paint(20f); val dv = paint(20f, strong = true)
            details.forEach { (label, value) ->
                // a long value (customer name) shrinks rather than overlapping the label
                val room = inner - dl.measure(label) - 10 * s
                var vp = dv
                var size = 20f
                while (vp.measure(value) > room && size > 13f) { size -= 1f; vp = paint(size, strong = true) }
                row(label, vp.ellipsize(value, room.coerceAtLeast(1f)), dl, vp, gapAfter = 5 * s)
            }
            if (r.customerAddress.isNotBlank()) {
                text("Address", dl, left, TAlign.LEFT, gapAfter = 3 * s)
                wrapped(r.customerAddress, dv, gapAfter = 5 * s)
            }
            rule(gap = 7 * s, dashed = false)

            // Item · Qty · Rate · Total — on thermal paper the item and its total share a line and
            // "qty × rate" sits under the item (four columns collide on 58 mm).
            val hp = paint(19f, strong = true)
            drawAt("Item", hp, left, y)
            drawAt("Qty × Rate", hp, left + 0.48f * inner, y)
            drawAt("Total", hp, right - hp.measure("Total"), y)
            y += hp.lineHeight + 3 * s
            rule(gap = 3 * s, heavy = true, dashed = false)
            val ip = paint(22f); val sp = paint(18f)
            r.lines.forEachIndexed { i, l ->
                if (i > 0) rule(gap = 4 * s, dashed = true)
                val tot = l.totalExact.ifEmpty { l.amount }
                val totW = ip.measure(tot)
                drawAt(tot, ip, right - totW, y)
                wrapped(l.name.ifEmpty { l.item }, ip, maxW = inner - totW - 10 * s, gapAfter = 2 * s)
                val qtyRate = listOf(l.qty, l.unit).filter { it.isNotBlank() }.joinToString(" × ")
                val under = listOf(qtyRate, l.sub).filter { it.isNotBlank() }.joinToString(" · ")
                if (under.isNotBlank()) wrapped(under, sp, gapAfter = 3 * s)
            }
            if (r.note.isNotBlank()) { rule(gap = 4 * s, dashed = true); wrapped("Note: ${r.note}", sp, gapAfter = 3 * s) }
            rule(dashed = false)
            val tl = paint(20f); val tv = paint(20f, strong = true)
            if (r.pieces.isNotEmpty()) row("Total pieces", r.pieces, tl, tv, gapAfter = 5 * s)
            row("Subtotal", r.subtotalExact.ifEmpty { r.subtotal }, tl, tv, gapAfter = 5 * s)
            r.extras.forEach { row(it.label, it.exact, tl, tv, gapAfter = 5 * s) }
            rule(gap = 5 * s, dashed = false)
            row("Total", r.totalExact.ifEmpty { r.total }, paint(26f, strong = true), paint(28f, strong = true), gapAfter = 4 * s)
            gstNote()
            payBlock()
            qrBlock()
            termsAndThanks()
        }
    }

    /** White modules around the QR — the 4 the QR standard asks for; text closer than that stops phones finding it. */
    private const val QR_QUIET = 4

    /**
     * Printer dots per QR module, a whole number: as big as fits ~68% of the paper
     * with its white border, at most 8. A bill's short pay link (BillDetails.upiLink)
     * is a 37–41-module QR: 5 dots (0.6 mm) a module on 58 mm paper, 7–8 on 80 mm.
     * Uneven or 3-dot modules blur together on thermal paper and phones can't read them.
     */
    fun qrDots(modules: Int, width: Int): Int {
        val total = modules + 2 * QR_QUIET
        val fit = (width * 0.68f).toInt() / total
        // A long link: never under 4 dots while the full width still fits it.
        return if (fit >= 4) fit.coerceAtMost(8) else (width / total).coerceIn(1, 4)
    }

    /** Solid black squares on whole dots — no anti-aliasing, so every printed module is crisp. */
    private fun drawQr(c: Canvas, m: Array<BooleanArray>, left: Int, top: Int, dot: Int) {
        val p = fillPaint(antiAlias = false)
        for (yy in m.indices) for (xx in m[yy].indices) {
            if (m[yy][xx]) {
                val x = (left + xx * dot).toFloat()
                val y = (top + yy * dot).toFloat()
                c.rect(x, y, x + dot, y + dot, p)
            }
        }
    }
}
