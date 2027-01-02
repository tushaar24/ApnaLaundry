package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.data.assistant.AskPage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chats as the server really sent them (resources/ask, 2 Jan 2027: the real assistant on a practice shop of 1,163
 * orders, made-up people). A card the app can't read is shown by its words alone, which nobody would notice: here
 * every one of them has to be read.
 */
class AskPagesTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = false }

    private fun page(name: String): AskPage {
        val raw = checkNotNull(javaClass.getResource("/ask/$name.json")).readText()
        val sent = json.parseToJsonElement(raw).jsonObject.getValue("messages").jsonArray
        val page = json.decodeFromString(AskPage.serializer(), raw)
        assertEquals("messages of $name", sent.size, page.messages.size)
        assertEquals("cards of $name", sent.count { "card" in it.jsonObject }, page.messages.count { it.card != null })
        return page
    }

    @Test fun `an order changed on its card, then saved`() {
        val order = page("order-changed-and-saved").messages.first { it.card?.kind == "order" }
        assertEquals("saved", order.state)
        assertEquals(listOf(5), order.card!!.lines.map { it.qty })
        assertEquals(order.card!!.lines.sumOf { it.amount }, order.card!!.total)
    }

    @Test fun `seven orders in one message, all saved with one yes`() {
        val cards = page("seven-orders-one-yes").messages.filter { it.card?.kind == "order" }
        assertEquals(7, cards.size)
        assertTrue(cards.all { it.state == "saved" && it.orderNo.isNotBlank() })
    }

    /** On WhatsApp such a card is cut and a PDF has the whole; here the card has every order. */
    @Test fun `25 orders on one card, each of them named`() {
        val m = page("25-orders-ready").messages
        val card = m.single { it.state == "saved" }
        assertEquals((3090..3114).toSet(), Regex("#(\\d+)").findAll(card.text).map { it.groupValues[1].toInt() }.toSet())
        assertTrue(m.none { it.kind == "file" })
    }

    @Test fun `12 orders given on khata`() { assertEquals(1, page("given-on-khata").messages.count { it.state == "saved" }) }
}
