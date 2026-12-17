package com.dailyworks.apnalaundry.print

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EscPosTest {
    private val BLACK = 0xFF000000.toInt()
    private val WHITE = 0xFFFFFFFF.toInt()

    @Test
    fun rasterBandHeaderAndBits() {
        // 10 px wide → 2 bytes a row; 3 rows. Row 0: x=0 and x=9 black; row 1 all white; row 2 all black.
        val w = 10; val h = 3
        val px = IntArray(w * h) { WHITE }
        px[0] = BLACK; px[9] = BLACK
        for (x in 0 until w) px[2 * w + x] = BLACK
        val bands = EscPos.rasterBands(px, w, h, band = 128)
        assertEquals(1, bands.size)
        val expected = byteArrayOf(
            0x1D, 0x76, 0x30, 0x00, 2, 0, 3, 0,
            0x80.toByte(), 0x40, // row 0: bit 7 of byte 0, bit 6 of byte 1 (x = 9)
            0, 0,
            0xFF.toByte(), 0xC0.toByte(), // row 2: 8 + 2 dots; padding bits stay white
        )
        assertContentEquals(expected, bands[0])
    }

    @Test
    fun splitsIntoBands() {
        val w = 384; val h = 150
        val bands = EscPos.rasterBands(IntArray(w * h) { WHITE }, w, h, band = 64)
        assertEquals(listOf(64, 64, 22), bands.map { (it[6].toInt() and 0xFF) or ((it[7].toInt() and 0xFF) shl 8) })
        assertEquals(listOf(48, 48, 48), bands.map { it[4].toInt() and 0xFF })
        assertEquals(bands.sumOf { it.size }, EscPos.raster(IntArray(w * h) { WHITE }, w, h, band = 64).size)
    }

    @Test
    fun darkThreshold() {
        assertTrue(EscPos.dark(BLACK))
        assertFalse(EscPos.dark(WHITE))
        assertTrue(EscPos.dark(0xFF808080.toInt())) // mid grey (128) prints
        assertFalse(EscPos.dark(0xFFA0A0A0.toInt())) // 160: paper
        assertFalse(EscPos.dark(0x00000000)) // transparent: paper
    }

    @Test
    fun feedAndInit() {
        assertContentEquals(byteArrayOf(0x1B, 0x40), EscPos.INIT)
        assertContentEquals(byteArrayOf(0x1B, 0x64, 4), EscPos.feed(4))
        assertContentEquals(byteArrayOf(0x1B, 0x64, 0xFF.toByte()), EscPos.feed(999))
    }

    @Test
    fun logoTrimsScalesAndDithers() {
        // A 20×10 picture: white border, a black 10×4 block in the middle.
        val w = 20; val h = 10
        val px = IntArray(w * h) { WHITE }
        for (y in 3 until 7) for (x in 5 until 15) px[y * w + x] = BLACK
        val dots = assertNotNull(ThermalLogo.of(px, w, h, paperDots = 384))
        // Trimmed to 10×4, grown at most 3× → 30×12, solid black.
        assertEquals(30, dots.width)
        assertEquals(12, dots.height)
        assertTrue(dots.black.all { it })
        assertNull(ThermalLogo.of(IntArray(w * h) { WHITE }, w, h, 384))
    }

    @Test
    fun printerNames() {
        assertTrue(PrinterNames.looksLikePrinter("MTP-II"))
        assertTrue(PrinterNames.looksLikePrinter("BlueTooth Printer"))
        assertTrue(PrinterNames.looksLikePrinter("XYZ", listOf("18f0")))
        assertFalse(PrinterNames.looksLikePrinter("Rahul's AirPods"))
        val sorted = PrinterNames.sorted(listOf("b speaker", "Z printer", "a watch", "MTP-3"), { it }, { PrinterNames.looksLikePrinter(it) })
        assertEquals(listOf("MTP-3", "Z printer", "a watch", "b speaker"), sorted)
    }
}
