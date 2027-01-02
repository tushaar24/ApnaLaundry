package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.data.assistant.AskButton
import com.dailyworks.apnalaundry.data.assistant.AskCard
import com.dailyworks.apnalaundry.data.assistant.AskCardChanged
import com.dailyworks.apnalaundry.data.assistant.AskChat
import com.dailyworks.apnalaundry.data.assistant.AskLine
import com.dailyworks.apnalaundry.data.assistant.AskMessage
import com.dailyworks.apnalaundry.data.assistant.AskPage
import com.dailyworks.apnalaundry.data.assistant.AskServer
import com.dailyworks.apnalaundry.data.assistant.AssistantException
import com.dailyworks.apnalaundry.ui.screens.assistant.AskRowItem
import com.dailyworks.apnalaundry.ui.screens.assistant.AskRows
import com.dailyworks.apnalaundry.ui.screens.assistant.AskWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZoneOffset

/** The Ask chat on the server's engine: what is on its way, what came, and an order changed on its card. */
@OptIn(ExperimentalCoroutinesApi::class)
class AskChatTest {
    private class Fake : AskServer {
        var page = AskPage(success = true)
        val news = Channel<AskPage>(Channel.UNLIMITED)
        val got = mutableListOf<String>()
        var fail: Exception? = null
        var changed: (JsonObject) -> AskCardChanged = { AskCardChanged() }
        private fun sent(id: String, what: String, kind: String = "text", text: String = ""): AskMessage {
            fail?.let { throw it }
            got += what
            return AskMessage(id = "s$id", at = 1000L + got.size, from = "me", clientId = id, kind = kind, text = text)
        }
        override suspend fun messages(before: Long): AskPage { fail?.let { throw it }; return if (before > 0) AskPage(true, listOf(AskMessage("old", at = 1))) else page }
        override suspend fun updates(since: Long, wait: Int): AskPage { fail?.let { throw it }; return news.receive() }
        override suspend fun text(clientId: String, text: String) = sent(clientId, "text:$text", text = text)
        override suspend fun tap(clientId: String, on: String, id: String, title: String) = sent(clientId, "tap:$on:$id", "tap")
        override suspend fun contacts(clientId: String, people: List<Pair<String, String>>) = sent(clientId, "contacts:${people.size}", "contact")
        override suspend fun voice(clientId: String, audio: ByteArray) = sent(clientId, "voice:${audio.size}", "voice")
        override suspend fun file(clientId: String, bytes: ByteArray, mime: String, name: String, caption: String) = sent(clientId, "file:$name:$caption", "file")
        override suspend fun edit(card: String, change: JsonObject): AskCardChanged { fail?.let { throw it }; got += "edit:$change"; return changed(change) }
        override suspend fun download(message: String): ByteArray? = null
    }

    private var pushed = 0; private var pulled = 0
    private fun TestScope.chat(f: Fake) = AskChat(f, { pushed++ }, { pulled++ }, CoroutineScope(StandardTestDispatcher(testScheduler)), now = { 5000L })
    private fun order(state: String = "open", qty: Int = 3, key: String = "0:iron:shirt") =
        AskMessage("c1", at = 10, state = state, card = AskCard(kind = "order", ready = true, lines = listOf(AskLine(key, "iron", "Iron", "Shirt", qty, price = 10, amount = 10 * qty))), buttons = listOf(AskButton("vo:save", "Save"), AskButton("vo:cancel", "Cancel")))

    @Test fun `a message is there at once, goes after this phone's own changes, and is one message when the server has it`() = runTest {
        val f = Fake(); val c = chat(f)
        c.say("  Sharma ji ka 3 shirt  ")
        assertEquals("Sharma ji ka 3 shirt", c.state.value.outgoing.single().text)
        assertTrue(c.state.value.busy)
        runCurrent()
        assertEquals(listOf("text:Sharma ji ka 3 shirt"), f.got)
        assertEquals(1, pushed)
        assertTrue(c.state.value.outgoing.isEmpty())
        assertEquals(1, c.state.value.messages.size)
        assertTrue("the answer is awaited", c.state.value.busy)
        // The same message comes again with the updates.
        val job = launch { c.listen() }
        runCurrent()
        f.news.send(AskPage(true, listOf(c.state.value.messages[0].copy(done = true), AskMessage("a", at = 2000, text = "Saved")), at = 2000))
        runCurrent()
        assertEquals(listOf("me", "assistant"), c.state.value.messages.map { it.from })
        assertFalse(c.state.value.busy)
        job.cancel()
    }

    @Test fun `without internet a message waits and goes by itself when it is back`() = runTest {
        val f = Fake().apply { fail = IOException("no route") }; val c = chat(f)
        val job = launch { c.listen() }
        c.say("aaj kitna hua"); runCurrent()
        assertEquals("network", c.state.value.outgoing.single().failed)
        assertTrue(c.state.value.offline); assertFalse(c.state.value.busy)
        f.fail = null
        advanceTimeBy(3_100); runCurrent()
        f.news.send(AskPage(true, at = 1)); runCurrent()
        assertEquals(listOf("text:aaj kitna hua"), f.got)
        assertTrue(c.state.value.outgoing.isEmpty()); assertFalse(c.state.value.offline)
        job.cancel()
    }

    @Test fun `a file that is too big stays with the reason and can be dropped`() = runTest {
        val f = Fake().apply { fail = AssistantException("too_big") }; val c = chat(f)
        val id = c.file(ByteArray(10), "application/pdf", "rates.pdf", ""); runCurrent()
        assertEquals("too_big", c.state.value.outgoing.single().failed)
        f.fail = null
        c.again(); runCurrent()
        assertTrue("only what the internet stopped goes by itself", f.got.isEmpty())
        c.drop(id)
        assertTrue(c.state.value.outgoing.isEmpty())
    }

    @Test fun `a tap works until its answer is there, a second tap in that moment is the same one`() = runTest {
        val f = Fake().apply { page = AskPage(true, listOf(order()), at = 10) }; val c = chat(f)
        val job = launch { c.listen() }; runCurrent()
        c.tap("c1", "vo:save", "Save"); c.tap("c1", "vo:save", "Save"); runCurrent()
        assertEquals(listOf("tap:c1:vo:save"), f.got)
        f.news.send(AskPage(true, emptyList(), at = 10, busy = true)); runCurrent()
        assertEquals("vo:save", c.state.value.working["c1"])
        f.news.send(AskPage(true, listOf(order("saved")), at = 11, sync = true)); runCurrent()
        assertTrue(c.state.value.working.isEmpty())
        assertEquals("this phone fetches the new order", 1, pulled)
        f.news.send(AskPage(true, listOf(order("saved")), at = 11, sync = true)); runCurrent()
        assertEquals("once", 1, pulled)
        job.cancel()
    }

    @Test fun `a tap without internet isn't kept, the button is there again with the reason`() = runTest {
        val f = Fake().apply { page = AskPage(true, listOf(order()), at = 10) }; val c = chat(f)
        val job = launch { c.listen() }; runCurrent()
        f.fail = IOException()
        c.tap("c1", "vo:save", "Save"); runCurrent()
        assertTrue(c.state.value.working.isEmpty()); assertTrue(c.state.value.outgoing.isEmpty())
        assertEquals("network", c.state.value.refused["c1"])
        job.cancel()
    }

    @Test fun `changes on a card go one after the other, each from the card as it is then`() = runTest {
        val f = Fake().apply { page = AskPage(true, listOf(order()), at = 10) }; val c = chat(f)
        val job = launch { c.listen() }; runCurrent()
        // The server gives the rows new names after every change.
        var n = 0
        f.changed = { n++; AskCardChanged(true, card = order(qty = 3 + n, key = "$n:new")) }
        repeat(2) { c.edit("c1") { card -> buildJsonObject { put("line", card.lines[0].key) } } }
        runCurrent()
        assertEquals(listOf("""edit:{"line":"0:iron:shirt"}""", """edit:{"line":"1:new"}"""), f.got)
        assertEquals(5, c.state.value.messages.single().card!!.lines[0].qty)
        // Refused: the card stays as the server has it, with the reason.
        f.changed = { AskCardChanged(false, "An order needs at least one cloth", order(qty = 5)) }
        var taken: Boolean? = null
        c.edit("c1", { taken = it }) { buildJsonObject { } }; runCurrent()
        assertEquals(false, taken); assertEquals("An order needs at least one cloth", c.state.value.refused["c1"])
        job.cancel()
    }

    @Test fun `a card that was saved meanwhile is not changed any more`() = runTest {
        val f = Fake().apply { page = AskPage(true, listOf(order("saved")), at = 10) }; val c = chat(f)
        val job = launch { c.listen() }; runCurrent()
        c.edit("c1") { buildJsonObject { } }; runCurrent()
        assertTrue(f.got.isEmpty())
        job.cancel()
    }

    @Test fun `after a logout nothing stays and nothing goes`() = runTest {
        val f = Fake(); val c = chat(f)
        c.say("one"); c.clear(); runCurrent()
        assertTrue(f.got.isEmpty()); assertEquals(AskChat.State(), c.state.value)
    }

    @Test fun `switched off for this owner`() = runTest {
        val f = Fake().apply { fail = AssistantException("off") }; val c = chat(f)
        c.listen()
        assertTrue(c.state.value.off)
    }

    // ---------------- what is shown ----------------

    @Test fun `days, and neither taps nor replaced cards`() {
        val day = 86_400_000L
        val s = AskChat.State(messages = listOf(
            AskMessage("1", at = day, from = "me", text = "a"), AskMessage("2", at = day + 1, state = "replaced"), AskMessage("3", at = day + 2, from = "me", kind = "tap", text = "Save"), AskMessage("4", at = 2 * day, text = "b"),
        ), answering = true)
        assertEquals(listOf("day:1970-01-02", "1", "day:1970-01-03", "4", "thinking"), AskRows.of(s, ZoneOffset.UTC).map(AskRowItem::key))
    }

    @Test fun `no Undo on what is undone, no Save on what is saved`() {
        val told = AskMessage("2", about = "1", buttons = listOf(AskButton("wx:undo", "Undo"), AskButton("wx:tell:5", "Tell Ramesh")))
        assertEquals(2, AskRows.buttons(told, order("saved")).size)
        assertEquals(0, AskRows.buttons(told, order("undone")).size)
        assertEquals(0, AskRows.buttons(order("saved"), null).size)
        assertEquals(listOf(2, 1, 1), AskRows.pairs(listOf("Bill", "Undo", "A very long button about the customer", "More").mapIndexed { i, t -> AskButton("wx:$i", t) }, AskMessage()).map { it.size })
        assertEquals(2, AskRows.buttons(order(), null).size)
    }

    @Test fun `the words of an answer`() {
        val p = AskWords.parse("*Ramesh* owes ₹200\n_Iron_ 2*3 a_b_c https://mylaundry.work/b/a_b_c?x=*1, done")
        assertEquals("Ramesh owes ₹200\nIron 2*3 a_b_c https://mylaundry.work/b/a_b_c?x=*1, done", p.text)
        assertEquals(listOf("Ramesh", "Iron", "https://mylaundry.work/b/a_b_c?x=*1"), p.spans.map { p.text.substring(it.from, it.to) })
        assertEquals("*_both_*".let(AskWords::plain), "both")
        assertEquals("Ramesh owes ₹200. 2 orders", AskRows.aloud(AskMessage(text = "*Ramesh* owes ₹200.\n\n2 orders")))
    }
}
