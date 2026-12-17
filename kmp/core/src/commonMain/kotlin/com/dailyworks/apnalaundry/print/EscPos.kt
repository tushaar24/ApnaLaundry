package com.dailyworks.apnalaundry.print

/**
 * The few ESC/POS commands tag and bill printing need — understood by any 58 / 80 mm
 * thermal printer. KMP port of the Android app's print/EscPos: the picture comes in
 * as ARGB pixels (0xAARRGGBB, row by row) instead of an android.graphics.Bitmap.
 */
object EscPos {
    /** ESC @ — reset the printer (clears modes another app left on). */
    val INIT: ByteArray = byteArrayOf(0x1B, 0x40)

    /** ESC d n — feed [lines] blank lines, so the last tag clears the tear bar. */
    fun feed(lines: Int): ByteArray = byteArrayOf(0x1B, 0x64, lines.coerceIn(0, 255).toByte())

    /**
     * The picture as one byte array per band of [band] rows — each a complete
     * GS v 0 raster command. A band must reach the printer in one go: pausing
     * inside it makes cheap printers abandon the image and print the remaining
     * bytes as text (seen on the owner's printer, 2026-11-03). Pauses go between bands.
     * Dark pixels print; the rest stays paper.
     */
    fun rasterBands(argb: IntArray, width: Int, height: Int, band: Int = 128): List<ByteArray> {
        require(width > 0 && height >= 0 && argb.size >= width * height) { "bad picture size" }
        val rowBytes = (width + 7) / 8
        val bands = ArrayList<ByteArray>(height / band + 1)
        var top = 0
        while (top < height) {
            val rows = minOf(band, height - top)
            val out = ByteArray(8 + rows * rowBytes)
            out[0] = 0x1D; out[1] = 0x76; out[2] = 0x30; out[3] = 0x00
            out[4] = rowBytes.toByte(); out[5] = (rowBytes shr 8).toByte()
            out[6] = rows.toByte(); out[7] = (rows shr 8).toByte()
            var o = 8
            for (y in top until top + rows) {
                val row = y * width
                for (b in 0 until rowBytes) {
                    var bits = 0
                    for (bit in 0 until 8) {
                        val x = b * 8 + bit
                        if (x < width && dark(argb[row + x])) bits = bits or (0x80 ushr bit)
                    }
                    out[o++] = bits.toByte()
                }
            }
            bands.add(out)
            top += rows
        }
        return bands
    }

    /** All bands joined: the whole picture as GS v 0 commands. */
    fun raster(argb: IntArray, width: Int, height: Int, band: Int = 128): ByteArray {
        val bands = rasterBands(argb, width, height, band)
        val out = ByteArray(bands.sumOf { it.size })
        var o = 0
        for (b in bands) { b.copyInto(out, o); o += b.size }
        return out
    }

    /** A little under mid-grey counts as black: anti-aliased text edges print solid. */
    fun dark(c: Int): Boolean {
        val a = (c ushr 24) and 0xFF
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        return a >= 128 && (r * 299 + g * 587 + b * 114) / 1000 < 160
    }
}
