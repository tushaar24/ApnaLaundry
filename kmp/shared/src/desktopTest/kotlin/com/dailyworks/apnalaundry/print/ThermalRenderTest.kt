package com.dailyworks.apnalaundry.print

import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.LaundryTag
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The tag and bill pictures draw on Skia and turn into ESC/POS bands (desktop JVM; no printer). */
class ThermalRenderTest {
    private val tag = LaundryTag(
        shop = "Sharma Laundry", customer = "रमेश कुमार", orderNo = "000059", date = "2026-10-11", due = "2026-10-15",
        code = "DC", item = "T-Shirt (Kids)", count = "2/5", express = true, note = "Starch", services = listOf("Dry Cleaning"),
    )

    private fun receipt(template: String) = BillReceipt(
        template = template, shopName = "Sharma Laundry", shopPhone = "+91 98765 43210", address = "12 MG Road, Pune", gstin = "",
        email = "", logoId = "", taxInvoice = false, billNo = "Bill #1001", date = "Fri, 9 Oct", customerName = "Ramesh",
        customerPhone = "+91 90000 00000", readyBy = "Ready by Sat, 10 Oct", subtotal = "₹240",
        lines = listOf(BillReceipt.Line("Shirt × 3", "Dry Clean", "₹240", "₹80 each", "Shirt", "3", "₹80.00", "₹240.00")),
        extras = listOf(BillReceipt.Row("Express", "₹20")), total = "₹260", gstNote = "", payStatus = "Not paid",
        upi = BillReceipt.Upi("shop@upi", "https://mylaundry.app/p/abc123", "₹260"), terms = listOf("Collect within 30 days"),
    )

    private fun check(img: ThermalImage, width: Int) {
        assertEquals(width, img.width)
        assertTrue(img.height > 100)
        assertTrue(img.argb.any { EscPos.dark(it) }, "something prints")
        assertTrue(img.argb.count { !EscPos.dark(it) } > img.argb.size / 2, "mostly paper")
        val bands = img.rasterBands(64)
        assertEquals((img.height + 63) / 64, bands.size)
        assertEquals(img.height, bands.sumOf { (it[6].toInt() and 0xFF) or ((it[7].toInt() and 0xFF) shl 8) })
    }

    @Test
    fun tagsAndBillsDraw() = runBlocking {
        ThermalFonts.load()
        check(TagRender.render(tag, TagRender.NARROW), TagRender.NARROW)
        check(TagRender.render(tag.copy(express = false, code = ""), TagRender.WIDE), TagRender.WIDE)
        for (t in listOf(BillDetails.CLASSIC, BillDetails.BOLD, BillDetails.RECEIPT, BillDetails.INVOICE)) {
            check(ReceiptRender.render(receipt(t), TagRender.NARROW), TagRender.NARROW)
        }
    }
}
