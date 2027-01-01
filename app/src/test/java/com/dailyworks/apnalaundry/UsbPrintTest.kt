package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.print.Tspl
import com.dailyworks.apnalaundry.print.UsbPrinter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Printing on a USB cable: what goes to a tag printer, and which printers count as one. */
class UsbPrintTest {
    @Test fun `a tag as TSPL, black dots are zeros and the spare bits stay white`() {
        // 10 dots wide (2 bytes a row), 2 rows: the first dot black in row 1, the last one in row 2.
        val job = Tspl.tag(10, 2, 50, 25, gap = false) { x, y -> (x == 0 && y == 0) || (x == 9 && y == 1) }
        val head = "SIZE 50 mm,25 mm\r\nGAP 0 mm,0 mm\r\nDIRECTION 0\r\nCLS\r\nBITMAP 0,0,2,2,0,"
        val tail = "\r\nPRINT 1,1\r\n"
        assertEquals(head, String(job, 0, head.length, Charsets.US_ASCII))
        assertEquals(tail, String(job, job.size - tail.length, tail.length, Charsets.US_ASCII))
        val data = job.copyOfRange(head.length, job.size - tail.length).map { it.toInt() and 0xFF }
        assertEquals(listOf(0x7F, 0xFF, 0xFF, 0xBF), data)
    }

    @Test fun `stickers tell the printer to look for the gap`() {
        assertTrue("GAP 3 mm,0 mm" in String(Tspl.tag(8, 1, 50, 50, gap = true) { _, _ -> false }, Charsets.ISO_8859_1))
    }

    @Test fun `TSC and label printers are tag printers, bill printers are not`() {
        assertTrue(UsbPrinter.isTagPrinter(0x1203, ""))
        for (n in listOf("TSC TE244", "TVS LP 46 Lite", "Xprinter Label Printer", "TTP-244 Pro")) assertTrue(n, UsbPrinter.isTagPrinter(1, n))
        for (n in listOf("USB printer", "TVS RP 3200", "POS58 Printer", "EPSON TM-T82", "Help 46")) assertFalse(n, UsbPrinter.isTagPrinter(1, n))
    }

    @Test fun `everything is sent, also when the printer takes only part of a piece`() = runBlocking {
        val data = ByteArray(10_000) { it.toByte() }
        val got = java.io.ByteArrayOutputStream()
        assertTrue(UsbPrinter.writeAll(data, 4096) { from, n -> val take = minOf(n, 1000); got.write(data, from, take); take })
        assertTrue(data.contentEquals(got.toByteArray()))
    }

    @Test fun `a printer that stops taking data is an error, not an endless wait`() = runBlocking {
        var calls = 0
        assertFalse(UsbPrinter.writeAll(ByteArray(9000), 4096) { _, n -> if (calls++ == 0) n else -1 })
        assertEquals(2, calls)
    }
}
