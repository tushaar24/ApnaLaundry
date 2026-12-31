package com.dailyworks.apnalaundry.print

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.dailyworks.apnalaundry.resources.Res
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.FontVariation
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface
import kotlin.math.ceil

/**
 * A picture for the thermal printer: [argb] pixels (0xAARRGGBB, row by row) for
 * [EscPos.rasterBands], and the same picture for the sheet's preview.
 */
class ThermalImage(val width: Int, val height: Int, val argb: IntArray, val preview: ImageBitmap) {
    fun rasterBands(band: Int): List<ByteArray> = EscPos.rasterBands(argb, width, height, band)
}

internal const val INK_BLACK: Int = 0xFF000000.toInt()
internal const val INK_WHITE: Int = 0xFFFFFFFF.toInt()

/** The printers' type: Figtree (the app's font) in three weights, a system monospace for the Receipt design. */
internal enum class Face(val weight: Int, val mono: Boolean = false) {
    REGULAR(400), MEDIUM(500), BOLD(700), MONO(400, true), MONO_BOLD(700, true)
}

/**
 * Fonts for print/TagRender and print/ReceiptRender (Android: Typeface.SANS_SERIF /
 * sans-serif-medium / MONOSPACE). Call [load] once before drawing; until then a
 * system sans stands in. A line with letters the font lacks (a Hindi name) is drawn
 * in a system font that has them.
 */
internal object ThermalFonts {
    private var figtree: Typeface? = null
    private val cache = HashMap<String, Typeface>()

    suspend fun load() {
        if (figtree != null) return
        figtree = runCatching { FontMgr.default.makeFromData(Data.makeFromBytes(Res.readBytes("font/figtree.ttf"))) }.getOrNull()
        if (figtree != null) { cache.clear(); fallbacks.clear() }
    }

    private fun style(w: Int) = if (w >= 600) FontStyle.BOLD else FontStyle.NORMAL

    private fun system(families: List<String>, w: Int): Typeface {
        val mgr = FontMgr.default
        for (f in families) mgr.matchFamilyStyle(f, style(w))?.let { return it }
        return mgr.matchFamilyStyle(null, style(w)) ?: mgr.legacyMakeTypeface("", style(w))!!
    }

    fun typeface(face: Face): Typeface = cache.getOrPut(face.name) {
        if (face.mono) return@getOrPut system(listOf("Menlo", "Courier New", "Courier", "DejaVu Sans Mono", "monospace"), face.weight)
        val base = figtree ?: return@getOrPut system(listOf("Helvetica Neue", "Arial", "DejaVu Sans", "sans-serif"), face.weight)
        runCatching { base.makeClone(FontVariation("wght", face.weight.toFloat())) }.getOrDefault(base)
    }

    /**
     * [text] cut into runs, each with a typeface that has its letters: [face]'s own,
     * or a system one for letters it lacks (a Hindi name, ₹ in the monospace).
     */
    fun runs(face: Face, text: String): List<Pair<String, Typeface>> {
        val tf = typeface(face)
        val out = ArrayList<Pair<String, Typeface>>(1)
        var runStart = 0
        var runTf = tf
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val pair = ch.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
            val cp = if (pair) ((ch.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000 else ch.code
            val len = if (pair) 2 else 1
            val want = when {
                cp <= 0x20 || cp == 0x200C || cp == 0x200D -> runTf // spaces and joiners stay with their run
                tf.getUTF32Glyph(cp).toInt() != 0 -> tf
                // keep a Hindi word in one font, so its letters join up
                runTf !== tf && runTf.getUTF32Glyph(cp).toInt() != 0 -> runTf
                else -> fallback(face, cp) ?: tf
            }
            if (want !== runTf) {
                if (i > runStart) out.add(text.substring(runStart, i) to runTf)
                runStart = i
                runTf = want
            }
            i += len
        }
        if (text.length > runStart) out.add(text.substring(runStart) to runTf)
        return out
    }

    /** System fonts found so far, per face: tried before asking the system again. */
    private val fallbacks = HashMap<Face, MutableList<Typeface>>()

    private fun fallback(face: Face, cp: Int): Typeface? {
        val known = fallbacks.getOrPut(face) { mutableListOf() }
        known.firstOrNull { it.getUTF32Glyph(cp).toInt() != 0 }?.let { return it }
        val fb = runCatching { FontMgr.default.matchFamilyStyleCharacter(null, style(face.weight), null, cp) }.getOrNull() ?: return null
        known.add(fb)
        return fb
    }
}

/** android.text.TextPaint, the bits the printers use: a size, a face, a colour. */
internal class TPaint(val size: Float, val face: Face, val color: Int = INK_BLACK) {
    private val baseFont = Font(ThermalFonts.typeface(face), size)

    /** Above the baseline: negative, like android.graphics.Paint.ascent(). */
    val ascent: Float get() = baseFont.metrics.ascent
    val descent: Float get() = baseFont.metrics.descent
    /** Paint.descent() - Paint.ascent(). */
    val lineHeight: Float get() = descent - ascent

    private fun lines(text: String): List<TextLine> = ThermalFonts.runs(face, text).map { (part, tf) ->
        TextLine.make(part, if (tf === ThermalFonts.typeface(face)) baseFont else Font(tf, size))
    }

    fun measure(text: String): Float = if (text.isEmpty()) 0f else lines(text).sumOf { it.width.toDouble() }.toFloat()

    fun withColor(c: Int) = TPaint(size, face, c)
    fun withSize(s: Float) = TPaint(s, face, color)

    /** Draws [text] with its baseline at [baseline] (Canvas.drawText). */
    fun draw(c: Canvas, text: String, x: Float, baseline: Float) {
        if (text.isEmpty()) return
        val p = Paint().apply { color = this@TPaint.color; isAntiAlias = true }
        var cx = x
        for (tl in lines(text)) {
            c.drawTextLine(tl, cx, baseline, p)
            cx += tl.width
        }
    }

    /** TextUtils.ellipsize(…, END): [text] cut short with … to fit [avail]. */
    fun ellipsize(text: String, avail: Float): String {
        if (measure(text) <= avail) return text
        var lo = 0
        var hi = text.length
        while (lo < hi) {
            val m = (lo + hi + 1) / 2
            if (measure(text.take(m).trimEnd() + "…") <= avail) lo = m else hi = m - 1
        }
        return if (lo == 0) (if (measure("…") <= avail) "…" else "") else text.take(lo).trimEnd() + "…"
    }

    /** StaticLayout's lines: words wrapped to [maxW] (a word wider than a line is cut), newlines kept. */
    fun wrap(text: String, maxW: Float): List<String> {
        val out = mutableListOf<String>()
        for (para in text.split('\n')) {
            var line = ""
            val words = para.split(Regex("[ \\t]+")).filter { it.isNotEmpty() }.flatMap { w ->
                if (measure(w) <= maxW) listOf(w) else buildList {
                    var rest = w
                    while (rest.isNotEmpty()) {
                        var n = 1
                        while (n < rest.length && measure(rest.take(n + 1)) <= maxW) n++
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
            out.add(line)
        }
        return out
    }
}

/** android.graphics.Paint.Align */
internal enum class TAlign { LEFT, CENTER, RIGHT }

internal fun strokePaint(width: Float, color: Int = INK_BLACK, dash: FloatArray? = null) = Paint().apply {
    this.color = color
    mode = PaintMode.STROKE
    strokeWidth = width
    isAntiAlias = true
    if (dash != null) pathEffect = PathEffect.makeDash(dash, 0f)
}

internal fun fillPaint(color: Int = INK_BLACK, antiAlias: Boolean = true) = Paint().apply {
    this.color = color
    mode = PaintMode.FILL
    isAntiAlias = antiAlias
}

/**
 * Draws a [width]-dot-wide picture: [layout] runs once without a canvas to
 * measure (returns the height in dots), then again onto white paper.
 */
internal fun thermalPicture(width: Int, layout: (Canvas?) -> Float): ThermalImage {
    val h = ceil(layout(null)).toInt().coerceAtLeast(1)
    val bmp = Bitmap()
    bmp.allocPixels(ImageInfo(width, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
    val canvas = Canvas(bmp)
    canvas.clear(INK_WHITE)
    layout(canvas)
    val bytes = bmp.readPixels(ImageInfo(width, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), width * 4, 0, 0)
        ?: error("could not read the printed picture")
    val argb = IntArray(width * h) { i ->
        val o = i * 4
        ((bytes[o + 3].toInt() and 0xFF) shl 24) or ((bytes[o].toInt() and 0xFF) shl 16) or
            ((bytes[o + 1].toInt() and 0xFF) shl 8) or (bytes[o + 2].toInt() and 0xFF)
    }
    val preview = Image.makeFromBitmap(bmp).toComposeImageBitmap()
    bmp.close()
    return ThermalImage(width, h, argb, preview)
}

/** The shop logo as black / white printer dots (print/ThermalLogo), ready to draw 1:1; null when it can't be made. */
internal fun logoDots(logo: ImageBitmap, paperDots: Int): Image? = runCatching {
    val w = logo.width
    val h = logo.height
    val px = IntArray(w * h)
    logo.readPixels(px, 0, 0, w, h, 0, w)
    val dots = ThermalLogo.of(px, w, h, paperDots) ?: return@runCatching null
    val bytes = ByteArray(dots.width * dots.height * 4)
    for (i in dots.black.indices) {
        val v: Byte = if (dots.black[i]) 0 else -1
        bytes[i * 4] = v; bytes[i * 4 + 1] = v; bytes[i * 4 + 2] = v; bytes[i * 4 + 3] = -1
    }
    Image.makeRaster(ImageInfo(dots.width, dots.height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE), bytes, dots.width * 4)
}.getOrNull()

internal fun Canvas.rect(l: Float, t: Float, r: Float, b: Float, p: Paint) = drawRect(Rect.makeLTRB(l, t, r, b), p)
