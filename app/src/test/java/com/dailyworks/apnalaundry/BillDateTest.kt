package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.BillDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BillDateTest {
    private val today = "2026-12-16"

    @Test fun pickedUpTodayHasNoSeparateBillDate() = assertEquals("", BillDate.of(today, today))
    @Test fun earlierPickupIsTheBillDate() = assertEquals("2026-12-12", BillDate.of("2026-12-12", today))
    @Test fun acrossAYear() = assertEquals("2025-12-31", BillDate.of("2025-12-31", "2026-01-02"))
    @Test fun futurePickupHasNoSeparateBillDate() = assertEquals("", BillDate.of("2026-12-20", today))
    @Test fun blankOrBadDatesHaveNoSeparateBillDate() {
        assertEquals("", BillDate.of("", today))
        assertEquals("", BillDate.of("12/12/2026", today))
        assertEquals("", BillDate.of("2026-12-12", ""))
    }

    @Test fun editMovingPickupEarlier() = assertEquals("2026-12-10", BillDate.forEdit("", today, today, "2026-12-10"))
    @Test fun editMovingPickupBackToTheMadeDay() = assertEquals("", BillDate.forEdit("2026-12-10", today, "2026-12-10", today))
    @Test fun editMovingPickupToAnotherEarlierDay() = assertEquals("2026-12-11", BillDate.forEdit("2026-12-10", today, "2026-12-10", "2026-12-11"))
    @Test fun editNotTouchingPickupKeepsTheBillDate() = assertEquals("2026-12-10", BillDate.forEdit("2026-12-10", today, "2026-12-10", "2026-12-10"))
}
