package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.CountInput
import com.dailyworks.apnalaundry.domain.ServiceItem
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.domain.Service
import com.dailyworks.apnalaundry.ui.components.ClothesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Typing a cloth's count instead of tapping + (Suresh, S N Laundry, 25 Dec 2026). */
class CountInputTest {
    @Test fun `digits only, no leading zeros`() {
        assertEquals("300", CountInput.clean("300"))
        assertEquals("150", CountInput.clean("0150"))
        assertEquals("15", CountInput.clean("1.5-"))
        assertEquals("", CountInput.clean("0"))
        assertEquals(0, CountInput.count(""))
    }

    @Test fun `a fifth digit is refused, not cut`() {
        assertEquals("9999", CountInput.clean("9999"))
        assertNull(CountInput.clean("12345"))
    }

    @Test fun `zero shows as an empty box`() {
        assertEquals("", CountInput.show(0))
        assertEquals("7", CountInput.show(7))
    }

    @Test fun `a typed count replaces the old one and is billed`() {
        val wash = Service("w", "Wash", PricingMode.PIECE, null, null, null, false, listOf(ServiceItem("Shirt", 10)), 0)
        val state = ClothesState(listOf(wash))
        state.bump("w", "Shirt", 1)
        state.setQty("w", "Shirt", 300)
        assertEquals(3000, state.total(listOf(wash)))
        state.bump("w", "Shirt", 1)
        assertEquals(301, state.lines(listOf(wash)).single().qty)
        state.setQty("w", "Shirt", 0)
        assertEquals(0, state.lines(listOf(wash)).size)
    }

    @Test fun `a typed count in a bag by weight`() {
        val state = ClothesState(emptyList())
        state.setBag("k", "Towel", 120)
        state.setBag("k", "Towel", 100)
        assertEquals(100, state.bagCount("k"))
    }
}
