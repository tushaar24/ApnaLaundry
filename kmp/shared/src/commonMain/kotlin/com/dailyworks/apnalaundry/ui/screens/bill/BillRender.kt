package com.dailyworks.apnalaundry.ui.screens.bill

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.CombinedBill
import com.dailyworks.apnalaundry.domain.CombinedReceipt
import com.dailyworks.apnalaundry.platform.Context
import com.dailyworks.apnalaundry.resources.Res
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.FontVariation
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Text alignment for [BillRender] (android.graphics.Paint.Align). */
enum class Align { LEFT, CENTER, RIGHT }

/**
 * Draws a [BillReceipt] — or a [CombinedReceipt] — in its design (Classic /
 * Bold / Receipt). The same drawing backs the shared bill image, the "View
 * bill" sheet, the combined-bill preview and the onboarding preview, so what
 * the owner picks is what customers get.
 * Geometry matches the web renderer (web/src/ui/billRender.ts): a 380-pt
 * card drawn at [SCALE]× for crisp text.
 * KMP port: the Android version's android.graphics calls, one for one on Skia.
 * Call [loadFonts] once (suspend) before drawing; until then a system font stands in.
 */
object BillRender {
    const val W = 380f
    private const val PAD = 22f
    const val SCALE = 3f

    private fun rgb(hex: String): Int = (0xFF000000L or hex.removePrefix("#").toLong(16)).toInt()
    private val WHITE = 0xFFFFFFFF.toInt()
    private val BLACK = 0xFF000000.toInt()
    private val INK = rgb("#16191D")
    private val MUTED = rgb("#5B6168")
    private val HEADING = rgb("#3F444A")
    private val BORDER = rgb("#E2DED6")
    private val BLUE = rgb("#1D4ED8")
    private val TINT = rgb("#E6ECFB")
    private val BAND_TEXT = rgb("#DCE5FB")
    private val GREEN = rgb("#15803D")
    private val GREEN_LIGHT = rgb("#E3F4E8")
    private val ORANGE = rgb("#8A3A06")
    private val BLUE_TEXT = rgb("#1E3A8A")
    private val SLIP = rgb("#FFFEFA")

    // ---------------- fonts ----------------

    private var figtree: Typeface? = null
    private var bricolage: Typeface? = null
    private val weighted = HashMap<String, Typeface>()

    /** Loads Figtree + Bricolage Grotesque from the app's resources (once). */
    suspend fun loadFonts() {
        if (figtree != null) return
        val mgr = FontMgr.default
        val fig = runCatching { mgr.makeFromData(Data.makeFromBytes(Res.readBytes("font/figtree.ttf"))) }.getOrNull()
        val bric = runCatching { mgr.makeFromData(Data.makeFromBytes(Res.readBytes("font/bricolage_grotesque.ttf"))) }.getOrNull()
        bricolage = bric ?: fig
        figtree = fig
    }

    private fun system(families: List<String>, w: Int): Typeface {
        val style = if (w >= 600) FontStyle.BOLD else FontStyle.NORMAL
        val mgr = FontMgr.default
        for (f in families) mgr.matchFamilyStyle(f, style)?.let { return it }
        return mgr.matchFamilyStyle(null, style) ?: mgr.legacyMakeTypeface("", style)!!
    }

    /** The typeface at weight [w]: the variable fonts' wght axis (Android: Typeface.create(base, w, false)). */
    private fun typeface(receipt: Boolean, display: Boolean, w: Int): Typeface = cachedTypeface("$receipt/$display/$w") {
        if (receipt) return@cachedTypeface system(listOf("Menlo", "Courier New", "Courier", "DejaVu Sans Mono", "monospace"), w)
        val base = (if (display) bricolage else figtree)
            ?: return@cachedTypeface system(listOf("Helvetica Neue", "Arial", "DejaVu Sans", "sans-serif"), w)
        runCatching { base.makeClone(FontVariation("wght", w.toFloat())) }.getOrDefault(base)
    }

    private inline fun cachedTypeface(key: String, make: () -> Typeface): Typeface =
        weighted[key] ?: make().also { if (figtree != null || key.startsWith("true")) weighted[key] = it }

    // ---------------- single bill ----------------

    /** The bill's natural height in points (for equal-height slides). */
    fun height(context: Context, r: BillReceipt, logo: ImageBitmap?): Float =
        layout(context, null, r, logo, draw = false, minH = 0f)

    /** Renders the bill, optionally stretched to [minH] points ("Thank you" pinned to the bottom). */
    fun render(context: Context, r: BillReceipt, logo: ImageBitmap?, minH: Float = 0f): Image =
        toImage(r.template, layout(context, null, r, logo, draw = false, minH = minH)) { c ->
            layout(context, c, r, logo, draw = true, minH = minH)
        }

    // ---------------- combined bill ----------------

    fun height(context: Context, r: CombinedReceipt, logo: ImageBitmap?): Float =
        layoutCombined(context, null, r, logo, draw = false, minH = 0f)

    fun render(context: Context, r: CombinedReceipt, logo: ImageBitmap?, minH: Float = 0f): Image =
        toImage(r.template, layoutCombined(context, null, r, logo, draw = false, minH = minH)) { c ->
            layoutCombined(context, c, r, logo, draw = true, minH = minH)
        }

    /** PNG bytes of a rendered bill (for sharing). */
    fun png(image: Image): ByteArray = image.encodeToData(EncodedImageFormat.PNG)!!.bytes

    // ---------------- shared plumbing ----------------

    private fun paper(template: String) = if (template == BillDetails.RECEIPT) SLIP else WHITE

    private fun toImage(template: String, heightPt: Float, drawOn: (Canvas) -> Unit): Image {
        val h = ceil(heightPt)
        // A very tall bill (long combined bill) draws at a lower scale: past
        // ~9000px a bitmap runs cheap phones out of memory.
        val s = minOf(SCALE, 9000f / h.coerceAtLeast(1f))
        val surface = Surface.makeRasterN32Premul((W * s).toInt(), (h * s).toInt())
        val canvas = surface.canvas
        canvas.scale(s, s)
        canvas.clear(paper(template))
        drawOn(canvas)
        return surface.makeImageSnapshot()
    }

    /**
     * One pass over a bill: a cursor [cy] moving down the card plus the text,
     * rule and logo primitives, and the blocks both bill kinds share (shop
     * header, customer, total band, UPI QR, terms, thank-you). With [draw]
     * off nothing is painted — the pass only measures.
     */
    private class Pen(
        @Suppress("UNUSED_PARAMETER") context: Context, val canvas: Canvas?, val template: String, logoBitmap: ImageBitmap?, val logoId: String, val draw: Boolean,
    ) {
        val receipt = template == BillDetails.RECEIPT
        val bold = template == BillDetails.BOLD
        val invoice = template == BillDetails.INVOICE
        val logo: Image? = logoBitmap?.let { runCatching { Image.makeFromBitmap(it.asSkiaBitmap()) }.getOrNull() }
        val left = PAD
        val right = W - PAD
        val mid = W / 2
        val p = Paint().apply { isAntiAlias = true }
        var cur = Font(typeface(receipt, false, 400), 14f)
        /** Extra space between letters, in ems (Android Paint.letterSpacing). */
        var letterSpacing = 0f
        var cy = 0f

        fun font(size: Float, w: Int = 400, display: Boolean = false) {
            cur = Font(typeface(receipt, display, w), size).apply { isSubpixel = true }
        }

        fun measure(s: String): Float {
            if (s.isEmpty()) return 0f
            return TextLine.make(s, cur).width + letterSpacing * cur.size * s.length
        }

        /** Android Paint.breakText: how many leading chars of [s] fit in [maxW]. */
        fun breakText(s: String, maxW: Float): Int {
            var n = 0
            while (n < s.length && measure(s.take(n + 1)) <= maxW) n++
            return n
        }

        fun wrap(text: String, maxW: Float): List<String> {
            val out = mutableListOf<String>()
            var line = ""
            // A word wider than the line (a long e-mail / UPI id) is cut into pieces that fit.
            val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { w ->
                if (measure(w) <= maxW) listOf(w) else buildList {
                    var rest = w
                    while (rest.isNotEmpty()) {
                        val n = breakText(rest, maxW).coerceAtLeast(1)
                        add(rest.take(n)); rest = rest.drop(n)
                    }
                }
            }
            for (word in words) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && measure(next) > maxW) {
                    out.add(line); line = word
                } else line = next
            }
            if (line.isNotEmpty()) out.add(line)
            return out.ifEmpty { listOf("") }
        }

        fun text(s: String, x: Float, yy: Float, align: Align, color: Int = INK) {
            if (!draw || s.isEmpty()) return
            val c = canvas ?: return
            p.mode = org.jetbrains.skia.PaintMode.FILL
            p.pathEffect = null
            p.color = color
            val w = measure(s)
            val x0 = when (align) {
                Align.LEFT -> x
                Align.CENTER -> x - w / 2
                Align.RIGHT -> x - w
            }
            if (letterSpacing == 0f) {
                c.drawTextLine(TextLine.make(s, cur), x0, yy, p)
            } else {
                // Android spreads the spacing half before, half after each letter.
                val extra = letterSpacing * cur.size
                var cx = x0 + extra / 2
                for (ch in s) {
                    val tl = TextLine.make(ch.toString(), cur)
                    c.drawTextLine(tl, cx, yy, p)
                    cx += tl.width + extra
                }
            }
        }

        fun rule(atY: Float, width: Float = 1f, color: Int = if (receipt) INK else BORDER, dashed: Boolean = false) {
            if (!draw) return
            val c = canvas ?: return
            val rp = Paint().apply {
                isAntiAlias = true
                this.color = color; strokeWidth = width; mode = org.jetbrains.skia.PaintMode.STROKE
                if (dashed || receipt) pathEffect = PathEffect.makeDash(floatArrayOf(4f, 3f), 0f)
            }
            c.drawLine(left, atY, right, atY, rp)
        }

        fun fill(rect: Rect, color: Int, radius: Float) {
            if (!draw) return
            val c = canvas ?: return
            p.mode = org.jetbrains.skia.PaintMode.FILL
            p.pathEffect = null
            p.color = color
            if (radius > 0) c.drawRRect(RRect.makeLTRB(rect.left, rect.top, rect.right, rect.bottom, radius), p) else c.drawRect(rect, p)
        }

        fun drawLogo(size: Float, x: Float, yy: Float, gray: Boolean) {
            val bmp = logo ?: return
            if (!draw) return
            val c = canvas ?: return
            val k = min(size / bmp.width, size / bmp.height)
            val dw = bmp.width * k
            val dh = bmp.height * k
            val lp = Paint().apply { isAntiAlias = true }
            if (gray) {
                // Thermal printers print only black: grayscale + a little contrast.
                val r = 0.213f; val g = 0.715f; val b = 0.072f
                val k2 = 1.25f
                val o = (128f * (1 - k2)) / 255f
                lp.colorFilter = ColorFilter.makeMatrix(
                    ColorMatrix(
                        k2 * r, k2 * g, k2 * b, 0f, o,
                        k2 * r, k2 * g, k2 * b, 0f, o,
                        k2 * r, k2 * g, k2 * b, 0f, o,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
            }
            val dx = x + (size - dw) / 2
            val dy = yy + (size - dh) / 2
            c.drawImageRect(bmp, Rect.makeLTRB(dx, dy, dx + dw, dy + dh), lp)
        }

        /** Wrapped text: each line advances the cursor by [lh] before it is drawn. */
        fun lines(s: String, size: Float, w: Int, display: Boolean, maxW: Float, x: Float, align: Align, color: Int, lh: Float) {
            font(size, w, display)
            for (l in wrap(s, maxW)) {
                cy += lh
                text(l, x, cy, align, color)
            }
        }

        /** 1. Shop block: logo, name, phone / email / address / GSTIN — a blue band on Bold, centred otherwise. */
        fun shopBlock(name: String, phone: String, email: String, address: String, gstin: String) {
            val hasLogo = logo != null && logoId.isNotEmpty()
            val shopName = if (receipt) name.uppercase() else name
            val details = listOf(phone, email, address, if (gstin.isNotEmpty()) "GSTIN $gstin" else "").filter { it.isNotEmpty() }
            if (invoice) {
                // Logo on the left; name, address and "Mobile - 7676373888" centred beside it; a black rule.
                val logoSize = 66f
                val textX0 = if (hasLogo) left + logoSize + 10 else left
                val textW = right - textX0
                val cx = (textX0 + right) / 2
                val digits = phone.filter { it.isDigit() }.takeLast(10)
                val info = listOf(address, if (digits.isNotEmpty()) "Mobile - $digits" else "", email, if (gstin.isNotEmpty()) "GSTIN $gstin" else "")
                    .filter { it.isNotEmpty() }
                font(23f, 700)
                var textH = wrap(name, textW).size * 27f
                font(14.5f, 400)
                info.forEach { textH += wrap(it, textW).size * 19f }
                val blockH = max(if (hasLogo) logoSize else 0f, textH)
                if (hasLogo) drawLogo(logoSize, left, PAD + (blockH - logoSize) / 2, false)
                cy = PAD + (blockH - textH) / 2 - 5
                lines(name, 23f, 700, false, textW, cx, Align.CENTER, INK, 27f)
                info.forEach { lines(it, 14.5f, 400, false, textW, cx, Align.CENTER, INK, 19f) }
                cy = PAD + blockH + 14
                rule(cy, width = 1.2f, color = INK)
            } else if (bold) {
                val textX = left + if (hasLogo) 56f else 0f
                val textW = right - textX
                font(22f, 700, display = true)
                var textH = wrap(shopName, textW).size * 26f
                font(12.5f, 400)
                details.forEach { textH += wrap(it, textW).size * 17f }
                val bandH = max(if (hasLogo) 44f else 0f, textH) + PAD * 2 - 4
                fill(Rect.makeLTRB(0f, 0f, W, bandH), BLUE, 0f)
                if (hasLogo) {
                    val ty = PAD - 2 + (max(44f, textH) - 44f) / 2
                    fill(Rect.makeLTRB(left, ty, left + 44, ty + 44), WHITE, 10f)
                    drawLogo(36f, left + 4, ty + 4, false)
                }
                cy = PAD - 2 + max(0f, ((if (hasLogo) 44f else 0f) - textH) / 2) - 6
                lines(shopName, 22f, 700, true, textW, textX, Align.LEFT, WHITE, 26f)
                details.forEach { lines(it, 12.5f, 400, false, textW, textX, Align.LEFT, BAND_TEXT, 17f) }
                cy = bandH + 6
            } else {
                cy = PAD
                val size = if (receipt) 44f else 52f
                if (hasLogo) {
                    drawLogo(size, mid - size / 2, cy, receipt)
                    cy += size + 4
                }
                if (receipt) lines(shopName, 18f, 700, true, right - left, mid, Align.CENTER, INK, 22f)
                else lines(shopName, 24f, 700, true, right - left, mid, Align.CENTER, INK, 28f)
                details.forEach { lines(it, if (receipt) 12f else 13f, 400, false, right - left, mid, Align.CENTER, MUTED, 17f) }
                cy += 14
                rule(cy)
            }
        }

        /** 3. Customer name + phone, then a rule. */
        fun customerBlock(name: String, phone: String, address: String = "") {
            if (name.isNotEmpty()) lines(name, 15f, 700, false, right - left, left, Align.LEFT, INK, 22f)
            if (phone.isNotEmpty()) lines(phone, 13f, 400, false, right - left, left, Align.LEFT, MUTED, 17f)
            if (address.isNotEmpty()) lines(address, 13f, 400, false, right - left, left, Align.LEFT, MUTED, 17f)
            cy += 12
            rule(cy)
        }

        /** 5. A totals row (Subtotal, Express, …). */
        fun totalRow(label: String, value: String, color: Int = INK) {
            cy += 20
            font(13.5f, 400); text(label, left, cy, Align.LEFT, if (color == INK) MUTED else color)
            font(13.5f, 600); text(value, right, cy, Align.RIGHT, color)
        }

        /** 5. The big total: a tinted pill on Bold, a heavy rule and large type otherwise. */
        fun totalBand(label: String, value: String) {
            if (bold) {
                val h = 44f
                fill(Rect.makeLTRB(left - 8, cy, right + 8, cy + h), TINT, h / 2)
                cy += 29
                font(16f, 700, display = true); text(label, left + 6, cy, Align.LEFT, BLUE)
                font(20f, 700, display = true); text(value, right - 6, cy, Align.RIGHT, BLUE)
                cy += h - 29
            } else {
                rule(cy, width = if (receipt) 1f else 1.5f, color = INK, dashed = receipt)
                cy += 30
                font(if (receipt) 17f else 18f, 700, display = true); text(label, left, cy, Align.LEFT)
                font(if (receipt) 19f else 22f, 700, display = true); text(value, right, cy, Align.RIGHT)
                cy += 8
            }
        }

        /**
         * 6. A customer with old baaki / advance: Paid, Previous due (old baaki) or Advance with
         * shop, then Total to pay — in place of the payment status. [exact] = with paise (Invoice).
         */
        fun khataBlock(k: BillReceipt.Khata, exact: Boolean) {
            cy += 6
            k.rows.forEach { row ->
                val value = if (exact) row.exact else row.value
                val color = if (row.discount) GREEN else INK
                if (invoice) {
                    cy += 24
                    font(14.5f, 400); text(row.label, left, cy, Align.LEFT, color)
                    font(14.5f, 700); text(value, right, cy, Align.RIGHT, color)
                } else totalRow(row.label, value, color)
            }
            cy += 12
            rule(cy, width = if (receipt) 1f else 1.2f, color = INK, dashed = receipt)
            cy += if (invoice) 28 else 26
            val tone = if (bold) BLUE else INK
            font(if (invoice) 17f else 16f, 700, display = !invoice)
            text(if (receipt) "TOTAL TO PAY" else k.toPay.label, left, cy, Align.LEFT, tone)
            font(if (invoice || receipt) 17f else 19f, 700, display = !invoice)
            text(if (exact) k.toPay.exact else k.toPay.value, right, cy, Align.RIGHT, tone)
            cy += 4
            if (k.advanceLeft.isNotEmpty()) lines(k.advanceLeft, 13f, 700, false, right - left, mid, Align.CENTER, GREEN, 20f)
        }

        /**
         * 7. UPI pay QR (valid ids only) with "Scan to pay"; a small gap when there is none.
         * The QR carries the short pay link (BillDetails.upiLink) and a 4-module white
         * border inside its box, the QR standard's quiet zone.
         */
        fun qrBlock(upi: BillReceipt.Upi?) {
            if (upi == null) {
                cy += 4
                return
            }
            cy += 18
            val box = 124f
            val x0 = mid - box / 2
            // zxing's QRCodeWriter with ECL M and a 4-module margin, ported: [QrEncoder].
            val matrix = runCatching { QrEncoder.encode(upi.payload, margin = 4) }.getOrNull()
            val c = canvas
            if (draw && matrix != null && c != null) {
                p.mode = org.jetbrains.skia.PaintMode.FILL
                p.pathEffect = null
                p.color = WHITE
                c.drawRect(Rect.makeLTRB(x0, cy, x0 + box, cy + box), p)
                p.color = BLACK
                val n = matrix.size
                val cell = box / n
                for (ry in 0 until n) for (cx in 0 until n) {
                    if (matrix[ry][cx]) c.drawRect(Rect.makeLTRB(x0 + cx * cell, cy + ry * cell, x0 + (cx + 1) * cell + 0.05f, cy + (ry + 1) * cell + 0.05f), p)
                }
            }
            cy += box
            lines("Scan to pay ${upi.amount}", 14f, 700, false, right - left, mid, Align.CENTER, INK, 20f)
            lines("UPI · ${upi.id}", 12f, 400, false, right - left, mid, Align.CENTER, MUTED, 16f)
        }

        /** 8. Terms and conditions, numbered. */
        fun termsBlock(terms: List<String>) {
            if (terms.isEmpty()) return
            cy += 10
            rule(cy, dashed = true)
            cy += 2
            lines(if (receipt) "TERMS AND CONDITIONS" else "Terms and Conditions", 12.5f, 700, false, right - left, left, Align.LEFT, INK, 18f)
            cy += 2
            terms.forEachIndexed { i, term -> lines("${i + 1}. $term", 11.5f, 400, false, right - left, left, Align.LEFT, MUTED, 15f) }
        }

        /** 9. Thank you — pinned to the bottom when the card is stretched to [minH]. Returns the card height. */
        fun finish(minH: Float): Float {
            val natural = cy + 34 + PAD
            if (minH > natural) cy += minH - natural
            cy += 34
            font(14f, 700)
            text(if (receipt) "*** Thank you ***" else "Thank you!", mid, cy, Align.CENTER, if (receipt) INK else MUTED)
            return max(natural, minH)
        }
    }

    // ---------------- layouts ----------------

    private fun layout(context: Context, canvas: Canvas?, r: BillReceipt, logo: ImageBitmap?, draw: Boolean, minH: Float): Float {
        if (r.template == BillDetails.INVOICE) return layoutInvoice(context, canvas, r, logo, draw, minH)
        return with(Pen(context, canvas, r.template, logo, r.logoId, draw)) {
            // 1. shop block
            shopBlock(r.shopName, r.shopPhone, r.email, r.address, r.gstin)

            // 1b. "TAX INVOICE" — GST on the order and a GSTIN on the bill
            if (r.taxInvoice) {
                cy += 20
                font(12f, 800)
                letterSpacing = 0.14f
                text("TAX INVOICE", mid, cy, Align.CENTER, HEADING)
                letterSpacing = 0f
                cy -= 4
            }

            // 2. bill number + date
            cy += 22
            font(14f, 700); text(r.billNo, left, cy, Align.LEFT)
            font(13f, 400); text(r.date, right, cy, Align.RIGHT, MUTED)

            // 3. customer
            customerBlock(r.customerName, r.customerPhone, r.customerAddress)

            // 4. items — each numbered (serial no.) in a narrow left column
            val snW = 28f
            val itemX = left + snW
            if (bold) {
                cy += 18
                font(11f, 700)
                text("NO.", left, cy, Align.LEFT, MUTED)
                text("ITEM", itemX, cy, Align.LEFT, MUTED)
                text("AMOUNT", right, cy, Align.RIGHT, MUTED)
                cy += 8
                rule(cy)
            }
            val itemW = right - itemX - 90
            r.lines.forEachIndexed { n, l ->
                cy += 21
                font(14f, if (receipt) 400 else 600)
                text(l.amount, right, cy, Align.RIGHT)
                font(14f, 400)
                text("${n + 1}.", left, cy, Align.LEFT, MUTED)
                font(14f, if (receipt) 400 else 600)
                wrap(l.item, itemW).forEachIndexed { i, s ->
                    if (i > 0) cy += 18
                    text(s, itemX, cy, Align.LEFT)
                }
                // price per item, then the service: "₹20 each · Dry Clean"
                val sub = listOf(l.rate, l.sub).filter { it.isNotEmpty() }.joinToString(" · ")
                if (sub.isNotEmpty()) lines(sub, 12f, 400, false, itemW, itemX, Align.LEFT, MUTED, 15f)
            }
            // 4b. the owner's note on the order
            if (r.note.isNotEmpty()) {
                cy += 4
                lines("Note: ${r.note}", 12.5f, 400, false, right - left, left, Align.LEFT, MUTED, 17f)
            }
            cy += 12
            rule(cy)

            // 5. totals — how many clothes first, then the money
            if (r.pieces.isNotEmpty()) totalRow("Total pieces", r.pieces)
            totalRow("Subtotal", r.subtotal)
            r.extras.forEach { totalRow(it.label, it.value, if (it.discount) GREEN else INK) }
            cy += 12
            totalBand(if (receipt) "TOTAL" else "Total", r.total)

            // 5b. inclusive GST: what the total already includes
            if (r.gstNote.isNotEmpty()) {
                cy += 4
                lines(r.gstNote, 11.5f, 400, false, right - left, left, Align.LEFT, MUTED, 15f)
            }

            // 6. payment status (real bills) — or, with old baaki / advance, the sum to pay
            val khata = r.khata
            if (khata != null) {
                khataBlock(khata, exact = false)
            } else if (r.payStatus.isNotEmpty()) {
                cy += 22
                font(13.5f, 700)
                text(r.payStatus, mid, cy, Align.CENTER, if (r.payStatus == "Paid in full") GREEN else INK)
            }

            // 7. UPI pay QR + ready-by
            qrBlock(r.upi)
            if (r.readyBy.isNotEmpty()) lines(r.readyBy, 12.5f, 400, false, right - left, mid, Align.CENTER, MUTED, 18f)

            // 8. terms, 9. thank you
            termsBlock(r.terms)
            finish(minH)
        }
    }

    /**
     * The Invoice design (owner's sample bill, 2026-10-25): logo + shop on top,
     * the order's details as label → value, then a table Item · Qty · Rate ·
     * Total (the service under each item), money with paise.
     */
    private fun layoutInvoice(context: Context, canvas: Canvas?, r: BillReceipt, logo: ImageBitmap?, draw: Boolean, minH: Float): Float =
        with(Pen(context, canvas, r.template, logo, r.logoId, draw)) {
            shopBlock(r.shopName, r.shopPhone, r.email, r.address, r.gstin)

            if (r.taxInvoice) {
                cy += 22
                font(12f, 800)
                letterSpacing = 0.14f
                text("TAX INVOICE", mid, cy, Align.CENTER, HEADING)
                letterSpacing = 0f
            }

            // Order / Customer / Mobile / Created At / Delivered Date
            val details = listOf(
                "Order" to r.orderNo, "Customer" to r.customerName.uppercase(), "Mobile" to r.customerMobile,
                "Created At" to r.createdAt, r.dateLabel to r.dateValue,
            ).filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
            cy += 6
            details.forEach { (label, value) ->
                cy += 23
                font(14.5f, 400)
                text(label, left, cy, Align.LEFT)
                val room = right - left - measure(label) - 16
                var size = 14.5f
                font(size, 700)
                while (measure(value) > room && size > 9f) { size -= 0.5f; font(size, 700) } // a long name shrinks, never overlaps
                text(value, right, cy, Align.RIGHT)
            }
            if (r.customerAddress.isNotEmpty()) {
                // The address is long: its label on one line, the value wrapped under it.
                cy += 23
                font(14.5f, 400); text("Address", left, cy, Align.LEFT)
                lines(r.customerAddress, 14.5f, 700, false, right - left, left, Align.LEFT, INK, 21f)
            }
            cy += 15
            rule(cy, width = 1.2f, color = INK)

            // Item · Qty · Rate · Total
            val qtyX = left + 0.60f * (right - left) // centre of Qty
            val rateR = left + 0.80f * (right - left) // right edge of Rate
            val itemW = qtyX - left - 24
            cy += 25
            font(14.5f, 700)
            text("Item", left, cy, Align.LEFT)
            text("Qty", qtyX, cy, Align.CENTER)
            text("Rate", rateR, cy, Align.RIGHT)
            text("Total", right, cy, Align.RIGHT)
            cy += 10
            rule(cy, width = 2f, color = INK)
            r.lines.forEachIndexed { i, l ->
                if (i > 0) rule(cy, width = 0.8f, color = BORDER)
                cy += 22
                font(14f, 400)
                text(l.qty, qtyX, cy, Align.CENTER)
                // A by-weight line ("3 kg" · "₹60.00/kg") is wider than the Qty/Rate gap: shrink
                // the rate to fit instead of printing it over the quantity.
                val rateRoom = rateR - qtyX - measure(l.qty) / 2 - 8
                val rateW = measure(l.unit)
                if (rateW > rateRoom && rateRoom > 0) font(14f * rateRoom / rateW, 400)
                text(l.unit, rateR, cy, Align.RIGHT)
                font(14f, 400)
                text(l.totalExact.ifEmpty { l.amount }, right, cy, Align.RIGHT)
                wrap(l.name.ifEmpty { l.item }, itemW).forEachIndexed { k, s ->
                    if (k > 0) cy += 18
                    text(s, left, cy, Align.LEFT)
                }
                if (l.sub.isNotEmpty()) lines(l.sub, 12.5f, 400, false, itemW, left, Align.LEFT, HEADING, 16f)
                cy += 10
            }
            if (r.note.isNotEmpty()) {
                rule(cy, width = 0.8f, color = BORDER)
                lines("Note: ${r.note}", 12.5f, 400, false, right - left, left, Align.LEFT, HEADING, 17f)
                cy += 8
            }
            rule(cy, width = 1.2f, color = INK)

            // Subtotal, extras, Total
            fun row(label: String, value: String, strong: Boolean = false, color: Int = INK) {
                cy += if (strong) 28 else 24
                font(if (strong) 17f else 14.5f, if (strong) 700 else 400)
                text(label, left, cy, Align.LEFT, color)
                font(if (strong) 17f else 14.5f, 700)
                text(value, right, cy, Align.RIGHT, color)
            }
            if (r.pieces.isNotEmpty()) row("Total pieces", r.pieces)
            row("Subtotal", r.subtotalExact.ifEmpty { r.subtotal })
            r.extras.forEach { row(it.label, it.exact, color = if (it.discount) GREEN else INK) }
            cy += 12
            rule(cy, width = 1.2f, color = INK)
            row("Total", r.totalExact.ifEmpty { r.total }, strong = true)
            cy += 6

            if (r.gstNote.isNotEmpty()) {
                cy += 4
                lines(r.gstNote, 11.5f, 400, false, right - left, left, Align.LEFT, MUTED, 15f)
            }
            val khata = r.khata
            if (khata != null) {
                khataBlock(khata, exact = true)
            } else if (r.payStatus.isNotEmpty()) {
                cy += 22
                font(13.5f, 700)
                text(r.payStatus, mid, cy, Align.CENTER, if (r.payStatus == "Paid in full") GREEN else INK)
            }
            qrBlock(r.upi)
            termsBlock(r.terms)
            finish(minH)
        }

    private fun tagColor(kind: CombinedBill.TagKind): Int = when (kind) {
        CombinedBill.TagKind.PAID -> GREEN
        CombinedBill.TagKind.DUE -> ORANGE
        CombinedBill.TagKind.OPEN -> BLUE_TEXT
    }

    /**
     * The combined bill: same header and footer as a single bill; in between
     * "COMBINED BILL" + bill date, the period, "Bill to", one row per order
     * (oldest first, optionally with its items), then Total of N orders →
     * Already paid → To pay, and a pay QR or a "Fully paid" strip.
     */
    private fun layoutCombined(context: Context, canvas: Canvas?, r: CombinedReceipt, logo: ImageBitmap?, draw: Boolean, minH: Float): Float =
        with(Pen(context, canvas, r.template, logo, r.logoId, draw)) {
            // 1. shop block
            shopBlock(r.shopName, r.shopPhone, r.email, r.address, r.gstin)

            // 2. title + bill date, period
            cy += 22
            font(14f, 700); text("COMBINED BILL", left, cy, Align.LEFT)
            font(13f, 400); text(r.billDate, right, cy, Align.RIGHT, MUTED)
            if (r.period.isNotEmpty()) {
                cy += 18
                font(12.5f, 400); text("Period", left, cy, Align.LEFT, MUTED)
                val labelW = measure("Period") + 8
                font(13f, 600); text(r.period, left + labelW, cy, Align.LEFT, INK)
            }

            // 3. bill to
            cy += 8
            lines(if (receipt) "BILL TO" else "Bill to", 11f, 700, false, right - left, left, Align.LEFT, MUTED, 16f)
            customerBlock(r.customerName, r.customerPhone, r.customerAddress)

            // 4. one row per order
            val amtW = 90f
            if (bold) {
                cy += 18
                font(11f, 700)
                text("ORDER", left, cy, Align.LEFT, MUTED)
                text("AMOUNT", right, cy, Align.RIGHT, MUTED)
                cy += 8
                rule(cy)
            }
            r.rows.forEachIndexed { n, row ->
                if (n > 0) {
                    cy += 10
                    rule(cy)
                }
                cy += 21
                font(14f, if (receipt) 400 else 700)
                text(row.amount, right, cy, Align.RIGHT)
                wrap(row.title, right - left - amtW).forEachIndexed { i, s ->
                    if (i > 0) cy += 18
                    text(s, left, cy, Align.LEFT)
                }
                // sub line with the status tag on its right
                font(11f, 700)
                val tagW = measure(row.tag.label)
                font(12f, 400)
                val subLines = wrap(row.sub, right - left - tagW - 10)
                subLines.forEachIndexed { i, s ->
                    cy += 16
                    text(s, left, cy, Align.LEFT, MUTED)
                    if (i == 0) {
                        font(11f, 700)
                        text(row.tag.label, right, cy, Align.RIGHT, tagColor(row.tag.kind))
                        font(12f, 400)
                    }
                }
                // every item (optional)
                row.lines.forEach { l ->
                    cy += 16
                    font(12f, 400)
                    text(l.value, right, cy, Align.RIGHT, if (l.discount) GREEN else MUTED)
                    wrap(l.label, right - left - amtW - 12).forEachIndexed { i, s ->
                        if (i > 0) cy += 15
                        text(s, left + 12, cy, Align.LEFT, MUTED)
                    }
                }
            }
            cy += 12
            rule(cy)

            // 5. totals
            totalRow(r.totalLabel, r.total)
            if (r.paid.isNotEmpty()) totalRow("Already paid", "− ${r.paid}", GREEN)
            cy += 12
            totalBand(if (receipt) "TO PAY" else "To pay", r.due)

            // 6. fully paid strip, or 7. the pay QR for what is due
            if (r.fullyPaid) {
                cy += 18
                val h = 36f
                if (!receipt) fill(Rect.makeLTRB(left, cy, right, cy + h), GREEN_LIGHT, 10f)
                cy += 23
                font(13.5f, 700)
                text(if (receipt) "*** FULLY PAID — THANK YOU ***" else "Fully paid — thank you!", mid, cy, Align.CENTER, if (receipt) INK else GREEN)
                cy += h - 23
            } else {
                qrBlock(r.upi)
            }

            // 8. terms, 9. thank you
            termsBlock(r.terms)
            finish(minH)
        }
}
