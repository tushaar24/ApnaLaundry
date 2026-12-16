package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.domain.ItemSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemSearchTest {
    @Test fun blankQueryMatchesEverything() {
        assertTrue(ItemSearch.matches("Saree", ""))
        assertTrue(ItemSearch.matches("Saree", "   "))
    }

    @Test fun prefixOfAnyWordCaseInsensitive() {
        assertTrue(ItemSearch.matches("Silk Saree", "sar"))
        assertTrue(ItemSearch.matches("Silk Saree", "SILK"))
        assertTrue(ItemSearch.matches("Silk Saree", "silk sar"))
        assertTrue(ItemSearch.matches("2 pc Blazer", "blazer 2"))
        assertFalse(ItemSearch.matches("Silk Saree", "shirt"))
    }

    @Test fun ignoresSpacesAndPunctuation() {
        assertTrue(ItemSearch.matches("T-Shirt", "tshirt"))
        assertTrue(ItemSearch.matches("T-Shirt", "t shirt"))
        assertTrue(ItemSearch.matches("Coat (long)", "coat"))
        assertTrue(ItemSearch.matches("Kurta Pyjama", "kurtapy"))
    }

    @Test fun middleOfAWordMatches() {
        // "shirt" is inside "T-Shirt" and "Sweatshirt"
        assertTrue(ItemSearch.matches("Sweatshirt", "shirt"))
    }

    @Test fun hindiNamesWork() {
        assertTrue(ItemSearch.matches("साड़ी", "साड़ी"))
        assertTrue(ItemSearch.matches("रेशमी साड़ी", "साड़ी"))
    }

    @Test fun filterKeepsItemsAlreadyOnTheOrder() {
        val items = listOf("Shirt", "Saree", "Blanket", "Coat")
        val onOrder = setOf("Blanket")
        assertEquals(listOf("Saree", "Blanket"), ItemSearch.filter(items, "sar", { it }) { it in onOrder })
        assertEquals(items, ItemSearch.filter(items, "", { it }))
        assertEquals(emptyList<String>(), ItemSearch.filter(items, "xyz", { it }))
    }
}
