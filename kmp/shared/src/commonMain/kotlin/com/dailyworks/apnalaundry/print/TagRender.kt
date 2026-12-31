package com.dailyworks.apnalaundry.print

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.domain.LaundryTag
import kotlinx.datetime.number
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Rect

/**
 * Draws one laundry tag, black on white, [width] printer dots across — the
 * usual shop tag, every line centred:
 *
 *     Shop name
 *     CUSTOMER NAME
 *     #000059
 *     11 Oct 2026 · Due 15 Oct
 *     [ DC ] [EXPRESS]
 *     T-Shirt (Kids)
 *     Dry Cleaning          (the service in words; the order's one tag lists each service × count)
 *     2/5
 *     - - - - - - - -   (tear here)
 *
 * Drawn as a picture (not printer text) so Hindi names print too.
 * KMP port of the Android app's print/TagRender on Skia (call [ThermalFonts.load] first).
 */
object TagRender {
    /** Dots across 2-inch (58 mm) paper. */
    const val NARROW = 384
    /** Dots across 3-inch (80 mm) paper. */
    const val WIDE = 576

    fun render(t: LaundryTag, width: Int): ThermalImage = thermalPicture(width) { c -> layout(c, t, width) }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "11 Oct 2026" */
    private fun day(iso: String, year: Boolean): String = runCatching {
        val d = AppDate.parse(iso)
        "${d.day} ${MONTHS[d.month.number - 1]}" + if (year) " ${d.year}" else ""
    }.getOrDefault("")

    /** Lays the tag out top to bottom; draws when [c] is given. Returns the height in dots. */
    private fun layout(c: Canvas?, t: LaundryTag, width: Int): Float {
        val s = width / NARROW.toFloat()
        val inner = width - 20 * s
        var y = 10 * s

        fun line(text: String, p: TPaint, gapAfter: Float = 0f) {
            if (text.isBlank()) return
            val shown = p.ellipsize(text, inner)
            if (c != null) p.draw(c, shown, (width - p.measure(shown)) / 2, y - p.ascent)
            y += p.lineHeight + gapAfter
        }

        line(t.shop, TPaint(24 * s, Face.BOLD), 4 * s)
        line(t.customer.uppercase(), TPaint(26 * s, Face.MEDIUM))
        line("#${t.orderNo}", TPaint(52 * s, Face.BOLD))
        line(
            listOf(day(t.date, year = true), if (t.due.isNotBlank()) "Due ${day(t.due, year = false)}" else "")
                .filter { it.isNotEmpty() }.joinToString(" · "),
            TPaint(24 * s, Face.MEDIUM),
        )

        // [ DC ] — and a filled [EXPRESS] beside it on rush orders.
        val boxText = TPaint(32 * s, Face.BOLD)
        val boxes = listOfNotNull(t.code.ifBlank { null }, if (t.express) "EXPRESS" else null)
        if (boxes.isNotEmpty()) {
            y += 12 * s
            val padX = 26 * s; val boxH = boxText.lineHeight + 22 * s; val gap = 12 * s; val stroke = 3 * s
            // A short code still gets a good-sized box (about 40% of the tag).
            val widths = boxes.map { minOf(maxOf(boxText.measure(it) + 2 * padX, 140 * s), inner) }
            var x = (width - (widths.sum() + gap * (boxes.size - 1))) / 2
            boxes.forEachIndexed { i, label ->
                val filled = t.express && i == boxes.lastIndex
                val r = Rect.makeLTRB(x + stroke / 2, y + stroke / 2, x + widths[i] - stroke / 2, y + boxH - stroke / 2)
                c?.drawRect(r, if (filled) fillPaint() else strokePaint(stroke))
                val p = boxText.withColor(if (filled) INK_WHITE else INK_BLACK)
                val shown = p.ellipsize(label, widths[i] - 2 * padX + 1)
                if (c != null) p.draw(c, shown, x + (widths[i] - p.measure(shown)) / 2, y + 11 * s - p.ascent)
                x += widths[i] + gap
            }
            y += boxH + 12 * s
        }

        // The cloth: a smaller size before it gets cut short.
        var item = TPaint(30 * s, Face.MEDIUM)
        if (item.measure(t.item) > inner) item = item.withSize(24 * s)
        line(t.item, item)
        // The service in words — the code box above is too terse once an order mixes services.
        val svc = TPaint(24 * s, Face.MEDIUM)
        t.services.take(4).forEach { line(it, svc) }
        if (t.services.size > 4) line("+${t.services.size - 4} more", svc)
        line(t.note.replace(Regex("\\s+"), " ").let { if (it.isEmpty()) "" else "Note: $it" }, TPaint(22 * s, Face.MEDIUM))
        line(t.count, TPaint(52 * s, Face.BOLD))

        // - - - - tear here - - - -
        y += 10 * s
        c?.drawLine(0f, y, width.toFloat(), y, strokePaint(3 * s, dash = floatArrayOf(10 * s, 8 * s)))
        y += 3 * s + 12 * s
        return y
    }
}
