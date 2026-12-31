package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.urlEncode
import com.dailyworks.apnalaundry.data.remote.parseIsoMs
import com.dailyworks.apnalaundry.domain.Gst
import com.dailyworks.apnalaundry.ui.Selectors
import kotlin.test.Test
import kotlin.test.assertEquals

/** The helpers rewritten for Kotlin Multiplatform (no java.* there) give the Android app's answers. */
class CoreUtilTest {
    @Test fun indianGrouping() {
        assertEquals("₹1,25,000", Money.rupees(125000))
        assertEquals("₹999", Money.rupees(-999))
        assertEquals("₹1,234.05", Money.paise(123405))
        assertEquals("2.3k", Money.short(2345))
        assertEquals("2k", Money.short(2000))
    }

    @Test fun kgTrimmedLikeBigDecimal() {
        assertEquals("4", Selectors.trimKg(4.0))
        assertEquals("7.3", Selectors.trimKg(3.1 + 4.2))
        assertEquals("2.25", Selectors.trimKg(2.25))
        assertEquals("0.13", Selectors.trimKg(0.125))
    }

    @Test fun gstRoundsHalfUpToThePaisa() {
        val g = Gst.calc(105, true, 18.0, Gst.EXCL)
        assertEquals(1890L, g.taxPaise)
        assertEquals(124, g.total)
        assertEquals(10L, g.roundOffPaise)
        val inc = Gst.calc(118, true, 18.0, Gst.INCL)
        assertEquals(10000L, inc.taxablePaise)
        assertEquals("2.5", Gst.fmtPct(2.5))
    }

    @Test fun urlEncodingMatchesUriEncode() {
        assertEquals("Hi%20Priya%2C%20*Shop*%20%E2%82%B9100", urlEncode("Hi Priya, *Shop* ₹100"))
        assertEquals("a-b_c.d~e", urlEncode("a-b_c.d~e"))
    }

    @Test fun isoTimestamps() {
        assertEquals(0L, parseIsoMs(null))
        assertEquals(1_000L, parseIsoMs("1970-01-01T00:00:01.000Z"))
    }

    @Test fun dates() {
        assertEquals("2027-01-01", AppDate.add("2026-12-31", 1))
        assertEquals(2, AppDate.daysBetween("2026-12-30", "2027-01-01"))
        assertEquals("17/12/2026", AppDate.dmy("2026-12-17"))
        assertEquals("5:00 PM", AppDate.to12h("17:00"))
        assertEquals("09:30", AppDate.to24h("9:30 AM"))
        assertEquals("Thu, 17 Dec", AppDate.plain("2026-12-17"))
    }
}
