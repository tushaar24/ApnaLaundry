package com.dailyworks.apnalaundry.print

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

/**
 * TSPL: the language of the tag / label printers laundries have (TSC TE244 and
 * alike, 203 dpi). They don't understand the ESC/POS of bill printers, nor the
 * other way round.
 */
object Tspl {
    /** Dots in a mm on a 203 dpi printer. */
    const val DOTS = 8

    /**
     * One tag, [wMm] × [hMm], as a print job. [gap] = stickers with a gap between
     * them (the printer's sensor looks for it); false = a plain roll, e.g. taffeta.
     */
    fun tag(bmp: Bitmap, wMm: Int, hMm: Int, gap: Boolean): ByteArray {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return tag(bmp.width, bmp.height, wMm, hMm, gap) { x, y -> EscPos.dark(px[y * bmp.width + x]) }
    }

    fun tag(width: Int, height: Int, wMm: Int, hMm: Int, gap: Boolean, dark: (Int, Int) -> Boolean): ByteArray {
        val rowBytes = (width + 7) / 8
        val out = ByteArrayOutputStream(rowBytes * height + 128)
        fun text(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        text("SIZE $wMm mm,$hMm mm\r\n")
        text(if (gap) "GAP 3 mm,0 mm\r\n" else "GAP 0 mm,0 mm\r\n")
        text("DIRECTION 0\r\nCLS\r\n")
        text("BITMAP 0,0,$rowBytes,$height,0,")
        for (y in 0 until height) for (b in 0 until rowBytes) {
            // The other way round from ESC/POS: a 0 is a black dot, a 1 stays white (also past the right edge).
            var bits = 0xFF
            for (bit in 0 until 8) {
                val x = b * 8 + bit
                if (x < width && dark(x, y)) bits = bits and (0x80 ushr bit).inv()
            }
            out.write(bits)
        }
        text("\r\nPRINT 1,1\r\n")
        return out.toByteArray()
    }
}
