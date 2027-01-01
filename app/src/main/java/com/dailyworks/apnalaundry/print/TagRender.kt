package com.dailyworks.apnalaundry.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.domain.LaundryTag
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil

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
 */
object TagRender {
    /** Dots across 2-inch (58 mm) paper. */
    const val NARROW = 384
    /** Dots across 3-inch (80 mm) paper. */
    const val WIDE = 576

    fun render(t: LaundryTag, width: Int): Bitmap {
        val h = layout(null, t, width)
        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        layout(c, t, width)
        return bmp
    }

    private val BOLD: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun paint(size: Float, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textSize = size; typeface = face
    }

    private fun lh(p: Paint): Float = p.descent() - p.ascent()

    private fun fit(text: String, p: TextPaint, avail: Float): String =
        TextUtils.ellipsize(text, p, avail, TextUtils.TruncateAt.END).toString()

    /** "11 Oct 2026" */
    private fun day(iso: String, year: Boolean): String = runCatching {
        val d = AppDate.parse(iso)
        "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}" + if (year) " ${d.year}" else ""
    }.getOrDefault("")

    /**
     * The same tag on a tag printer's own paper: exactly [w] × [h] dots. A tag wider
     * than long gets two columns, a long strip is printed sideways: at the usual
     * layout their text would be too small. Twin of the website's tagRender.ts.
     */
    fun label(t: LaundryTag, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val edge = 8f // printers can't reach the very edge
        val turned = h >= w * 1.5f
        if (turned) { c.translate(w.toFloat(), 0f); c.rotate(90f) }
        val iw = (if (turned) h else w) - 2 * edge
        val ih = (if (turned) w else h) - 2 * edge
        c.translate(edge, edge)
        if (iw / ih >= 1.3f) twoColumns(c, t, iw, ih)
        else {
            val tall = layout(null, t, iw.toInt(), tear = false)
            val k = minOf(1f, ih / tall)
            c.translate((iw - iw * k) / 2, (ih - tall * k) / 2)
            c.scale(k, k)
            layout(c, t, iw.toInt(), tear = false)
        }
        return bmp
    }

    /** Left what the eye looks for (number, service, count), right the words. */
    private fun twoColumns(c: Canvas, t: LaundryTag, w: Float, h: Float) {
        var s = w / 430f
        var tall = columns(null, t, w, h, s)
        // Long texts shrink, so the height isn't exactly in step with the scale: try again until it fits.
        repeat(12) { if (tall > h) { s *= minOf(0.98f, h / tall); tall = columns(null, t, w, h, s) } }
        columns(c, t, w, h, s)
    }

    private fun columns(c: Canvas?, t: LaundryTag, w: Float, h: Float, s: Float): Float {
        val pad = 10 * s
        val left = (w - 3 * pad) * 0.44f
        val right = w - 3 * pad - left
        fun a(c: Canvas?, top: Float) = Column(c, pad, left, top, s).apply {
            line("#${t.orderNo}", 54, BOLD, min = 0)
            box(t.code, filled = false)
            if (t.express) box("EXPRESS", filled = true)
            line(t.count, 50, BOLD, min = 0)
        }.y - top
        fun b(c: Canvas?, top: Float) = Column(c, 2 * pad + left, right, top, s).apply {
            line(t.shop, 22, BOLD, min = 18)
            line(t.customer.uppercase(), 27, BOLD, min = 21)
            line(t.item, 28, MEDIUM, min = 21)
            t.services.take(4).forEach { line(it, 23, MEDIUM, min = 18) }
            if (t.services.size > 4) line("+${t.services.size - 4} more", 23, MEDIUM)
            line(dates(t), 21, MEDIUM, min = 0)
            if (t.note.isNotBlank()) line("Note: ${t.note}", 20, MEDIUM)
        }.y - top
        val ha = a(null, 0f)
        val hb = b(null, 0f)
        if (c != null) { a(c, (h - ha) / 2); b(c, (h - hb) / 2) }
        return maxOf(ha, hb)
    }

    /** Centred lines, [w] wide from [x]; only measured when [c] is null. */
    private class Column(val c: Canvas?, val x: Float, val w: Float, var y: Float, val s: Float) {
        /** Too wide = smaller, down to [min], and only then cut; 0 = never cut. */
        fun line(text: String, size: Int, face: Typeface, min: Int = size) {
            val one = text.replace(Regex("\\s+"), " ").trim()
            if (one.isEmpty()) return
            val p = paint(size * s, face)
            val need = p.measureText(one)
            if (need > w) p.textSize = maxOf(p.textSize * w / need * 0.99f, min * s)
            val shown = if (min == 0) one else fit(one, p, w)
            c?.drawText(shown, x + (w - p.measureText(shown)) / 2, y - p.ascent(), p)
            y += lh(p)
        }

        fun box(label: String, filled: Boolean) {
            if (label.isBlank()) return
            val p = paint(32 * s, BOLD)
            val bw = minOf(maxOf(p.measureText(label) + 32 * s, 100 * s), w)
            val h = lh(p) + 12 * s
            val stroke = 3 * s
            y += 6 * s
            val left = x + (w - bw) / 2
            c?.drawRect(RectF(left + stroke / 2, y + stroke / 2, left + bw - stroke / 2, y + h - stroke / 2), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE; strokeWidth = stroke
            })
            // A long code ("DC+WI+WF") gets smaller, never cut.
            val need = p.measureText(label)
            if (need > bw - 12 * s) p.textSize *= (bw - 12 * s) / need
            p.color = if (filled) Color.WHITE else Color.BLACK
            c?.drawText(label, left + (bw - p.measureText(label)) / 2, y + (h - lh(p)) / 2 - p.ascent(), p)
            y += h + 6 * s
        }
    }

    private fun dates(t: LaundryTag): String =
        listOf(day(t.date, year = true), if (t.due.isNotBlank()) "Due ${day(t.due, year = false)}" else "")
            .filter { it.isNotEmpty() }.joinToString(" · ")

    /** Lays the tag out top to bottom; draws when [c] is given. Returns the height in dots. */
    private fun layout(c: Canvas?, t: LaundryTag, width: Int, tear: Boolean = true): Int {
        val s = width / NARROW.toFloat()
        val inner = width - 20 * s
        var y = 10 * s

        fun line(text: String, p: TextPaint, gapAfter: Float = 0f) {
            if (text.isBlank()) return
            val shown = fit(text, p, inner)
            c?.drawText(shown, (width - p.measureText(shown)) / 2, y - p.ascent(), p)
            y += lh(p) + gapAfter
        }

        line(t.shop, paint(24 * s, BOLD), 4 * s)
        line(t.customer.uppercase(), paint(26 * s, MEDIUM))
        line("#${t.orderNo}", paint(52 * s, BOLD))
        line(
            dates(t),
            paint(24 * s, MEDIUM),
        )

        // [ DC ] — and a filled [EXPRESS] beside it on rush orders.
        val boxText = paint(32 * s, BOLD)
        val boxes = listOfNotNull(t.code.ifBlank { null }, if (t.express) "EXPRESS" else null)
        if (boxes.isNotEmpty()) {
            y += 12 * s
            val padX = 26 * s; val boxH = lh(boxText) + 22 * s; val gap = 12 * s; val stroke = 3 * s
            // A short code still gets a good-sized box (about 40% of the tag).
            val widths = boxes.map { minOf(maxOf(boxText.measureText(it) + 2 * padX, 140 * s), inner) }
            var x = (width - (widths.sum() + gap * (boxes.size - 1))) / 2
            boxes.forEachIndexed { i, label ->
                val filled = t.express && i == boxes.lastIndex
                val r = RectF(x + stroke / 2, y + stroke / 2, x + widths[i] - stroke / 2, y + boxH - stroke / 2)
                c?.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; style = if (filled) Paint.Style.FILL else Paint.Style.STROKE; strokeWidth = stroke
                })
                val p = TextPaint(boxText).apply { color = if (filled) Color.WHITE else Color.BLACK }
                val shown = fit(label, p, widths[i] - 2 * padX + 1)
                c?.drawText(shown, x + (widths[i] - p.measureText(shown)) / 2, y + 11 * s - p.ascent(), p)
                x += widths[i] + gap
            }
            y += boxH + 12 * s
        }

        // The cloth: a smaller size before it gets cut short.
        val item = paint(30 * s, MEDIUM)
        if (item.measureText(t.item) > inner) item.textSize = 24 * s
        line(t.item, item)
        // The service in words — the code box above is too terse once an order mixes services.
        val svc = paint(24 * s, MEDIUM)
        t.services.take(4).forEach { line(it, svc) }
        if (t.services.size > 4) line("+${t.services.size - 4} more", svc)
        line(t.note.replace(Regex("\\s+"), " ").let { if (it.isEmpty()) "" else "Note: $it" }, paint(22 * s, MEDIUM))
        line(t.count, paint(52 * s, BOLD))

        if (!tear) return ceil(y).toInt()
        // - - - - tear here - - - -
        y += 10 * s
        c?.drawLine(0f, y, width.toFloat(), y, Paint().apply {
            color = Color.BLACK; strokeWidth = 3 * s; pathEffect = DashPathEffect(floatArrayOf(10 * s, 8 * s), 0f)
        })
        y += 3 * s + 12 * s
        return ceil(y).toInt()
    }
}
