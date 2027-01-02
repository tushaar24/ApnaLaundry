package com.dailyworks.apnalaundry.data.assistant

import com.dailyworks.apnalaundry.data.sync.NotLoggedInException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/** A message on its way: shown at once, and taken off when the server's own copy of it is there. */
data class AskOutgoing(
    val clientId: String,
    /** text | voice | photo | file | contact | tap */
    val kind: String,
    val text: String = "",
    val at: Long = 0,
    /** null = on its way; else why it didn't go: network | too_big | login | server. */
    val failed: String? = null,
    /** The card a tap is on. */
    val on: String = "",
)

/**
 * The owner's chat with the assistant on this phone: what the server has, what is still on its way there, and what
 * is being changed on a card. One for the whole app, so a message goes on being sent when the owner leaves the
 * screen, and the chat is there at once when they come back.
 */
class AskChat(
    private val server: AskServer,
    /** What this phone hasn't sent yet goes up first: the assistant answers from the server's books. */
    private val beforeAsking: suspend () -> Unit,
    /** Something was written to the books there: this phone fetches it. */
    private val afterSaving: suspend () -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class State(
        /** Oldest first. */
        val messages: List<AskMessage> = emptyList(),
        val outgoing: List<AskOutgoing> = emptyList(),
        val loaded: Boolean = false,
        /** There are older ones on the server. */
        val more: Boolean = false,
        val loadingOlder: Boolean = false,
        /** The server works on an answer. */
        val answering: Boolean = false,
        /** The last call didn't get through. */
        val offline: Boolean = false,
        /** The server says that Ask isn't on for this owner (any more). */
        val off: Boolean = false,
        /** Cards with a change or a tap on its way: card → the button (or "edit"). */
        val working: Map<String, String> = emptyMap(),
        /** Why the last change or tap on a card was not taken. */
        val refused: Map<String, String> = emptyMap(),
    ) {
        /** An answer is awaited: for what is on its way too. */
        val busy: Boolean get() = answering || outgoing.any { it.failed == null }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var at = 0L // the newest change seen
    private val sends = HashMap<String, suspend () -> AskMessage>() // for "send again"
    private val inTurn = Mutex() // messages reach the server in the order they were written
    private val edits = HashMap<String, Mutex>()
    /** Everything above belongs to one login: [clear] makes what is still on its way count for nothing. */
    private val jobs = SupervisorJob(scope.coroutineContext[Job])

    // ---------------- reading ----------------

    /** Keeps the chat as it is on the server, for as long as it is called (the screen is there). */
    suspend fun listen() {
        while (true) {
            val back = _state.value.offline
            try {
                if (!_state.value.loaded) {
                    val page = server.messages()
                    at = page.at
                    take(page, first = true)
                }
                // Back after a time without internet: an answer at once, not in 20 seconds.
                val page = server.updates(at, if (back) 0 else WAIT)
                at = maxOf(at, page.at)
                take(page)
                if (back) again()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is AssistantException && e.code == "off") { _state.update { it.copy(off = true, loaded = true) }; return }
                _state.update { it.copy(offline = e !is AssistantException, answering = false) }
                delay(RETRY_MS)
            }
        }
    }

    private suspend fun take(page: AskPage, first: Boolean = false) {
        val before = _state.value.messages.associateBy { it.id }
        // The same change is told twice at times (the server looks back a little): fetch the books once for it.
        val written = !first && page.messages.any { it.state in WRITTEN && before[it.id]?.state != it.state }
        _state.update { s ->
            val all = merged(s.messages, page.messages)
            val arrived = all.mapNotNull { m -> m.clientId.takeIf { m.mine && it.isNotEmpty() } }.toSet()
            s.copy(
                messages = all, loaded = true, offline = false, off = false, answering = page.busy,
                more = if (first) page.more else s.more,
                outgoing = s.outgoing.filter { it.clientId !in arrived },
                // A tap shows as working until its answer is there.
                working = if (page.busy) s.working else s.working.filter { (card, what) -> what == EDIT || s.outgoing.any { it.on == card && it.failed == null && it.clientId !in arrived } },
                refused = s.refused.filterKeys { card -> page.messages.none { it.id == card && it != before[card] } },
            )
        }
        if (written) scope.launch(jobs) { runCatching { afterSaving() } }
    }

    private fun merged(old: List<AskMessage>, new: List<AskMessage>): List<AskMessage> =
        if (new.isEmpty()) old else (old.associateBy { it.id } + new.associateBy { it.id }).values.sortedWith(compareBy({ it.at }, { it.id }))

    /** The page before the oldest message here. */
    fun older() {
        val s = _state.value
        if (!s.more || s.loadingOlder) return
        val oldest = s.messages.firstOrNull() ?: return
        _state.update { it.copy(loadingOlder = true) }
        scope.launch(jobs) {
            val page = attempt { server.messages(oldest.at) }.getOrNull()
            _state.update { if (page == null) it.copy(loadingOlder = false) else it.copy(messages = merged(it.messages, page.messages), more = page.more, loadingOlder = false) }
        }
    }

    // ---------------- writing ----------------

    fun say(text: String) { val t = text.trim(); if (t.isNotEmpty()) send("text", t) { id -> server.text(id, t) } }

    fun voice(audio: ByteArray) = send("voice") { id -> server.voice(id, audio) }

    /** → the id the message goes by, for the picture on the screen until the server has it. */
    fun file(bytes: ByteArray, mime: String, name: String, caption: String): String =
        send(if (mime.startsWith("image/")) "photo" else "file", caption.ifBlank { name }) { id -> server.file(id, bytes, mime, name, caption) }

    fun contacts(people: List<Pair<String, String>>) = send("contact", people.joinToString("\n") { "${it.first} · ${it.second}" }) { id -> server.contacts(id, people) }

    /** A button or a row of a list on the message [card]. One at a time: a second tap in that moment is the same tap. */
    fun tap(card: String, id: String, title: String) {
        if (_state.value.working.containsKey(card)) return
        _state.update { it.copy(working = it.working + (card to id), refused = it.refused - card) }
        send("tap", title, on = card) { client -> server.tap(client, card, id, title) }
    }

    /** "Not sent" was tapped, or the internet is back. */
    fun again(clientId: String? = null) {
        val ids = _state.value.outgoing.filter { it.failed != null && (clientId == it.clientId || (clientId == null && it.failed == "network")) }.map { it.clientId }
        ids.forEach { id -> _state.update { s -> s.copy(outgoing = s.outgoing.map { if (it.clientId == id) it.copy(failed = null) else it }) }; go(id) }
    }

    /** A message that didn't go and isn't wanted any more. */
    fun drop(clientId: String) { sends.remove(clientId); _state.update { s -> s.copy(outgoing = s.outgoing.filter { it.clientId != clientId }) } }

    private fun send(kind: String, text: String = "", on: String = "", how: suspend (String) -> AskMessage): String {
        val id = UUID.randomUUID().toString()
        synchronized(sends) { sends[id] = { how(id) } }
        _state.update { it.copy(outgoing = it.outgoing + AskOutgoing(id, kind, text, now(), on = on)) }
        go(id)
        return id
    }

    private fun go(id: String) {
        scope.launch(jobs) {
            inTurn.withLock {
                val how = synchronized(sends) { sends[id] } ?: return@withLock
                runCatching { beforeAsking() }.onFailure { if (it is CancellationException) throw it }
                attempt { how() }.onSuccess { m ->
                    synchronized(sends) { sends.remove(id) }
                    _state.update { s -> s.copy(messages = merged(s.messages, listOf(m)), outgoing = s.outgoing.filter { it.clientId != id }, answering = true, offline = false) }
                }.onFailure { e -> failed(id, reasonOf(e)) }
            }
        }
    }

    private fun failed(id: String, why: String) = _state.update { s ->
        val o = s.outgoing.firstOrNull { it.clientId == id } ?: return@update s
        // A tap isn't kept: the button is still there to be tapped again.
        if (o.kind == "tap") s.copy(outgoing = s.outgoing - o, working = s.working - o.on, refused = s.refused + (o.on to why), offline = why == "network")
        else s.copy(outgoing = s.outgoing.map { if (it == o) it.copy(failed = why) else it }, offline = why == "network")
    }

    // ---------------- an order changed on its card ----------------

    /**
     * One change, worked out from the card as it is when its turn comes (a change gives the lines new names).
     * [done] says whether it was taken.
     */
    fun edit(card: String, done: (Boolean) -> Unit = {}, change: (AskCard) -> JsonObject?) {
        scope.launch(jobs) {
            val turn = synchronized(edits) { edits.getOrPut(card) { Mutex() } }
            turn.withLock {
                val now = _state.value.messages.firstOrNull { it.id == card }?.takeIf { it.state == "open" }?.card
                val json = now?.let(change) ?: return@withLock done(false)
                _state.update { it.copy(working = it.working + (card to EDIT), refused = it.refused - card) }
                val res = attempt { server.edit(card, json) }
                _state.update { s ->
                    val why = res.exceptionOrNull()?.let(::reasonOf) ?: res.getOrNull()?.takeIf { !it.success }?.message
                    s.copy(
                        messages = merged(s.messages, listOfNotNull(res.getOrNull()?.card)), working = s.working - card,
                        refused = if (why != null) s.refused + (card to why) else s.refused,
                        offline = if (res.isSuccess) false else s.offline,
                    )
                }
                done(res.getOrNull()?.success == true)
            }
        }
    }

    /** The owner logged out: nothing of the chat stays on the phone. */
    fun clear() {
        jobs.cancelChildren()
        synchronized(sends) { sends.clear() }
        synchronized(edits) { edits.clear() }
        at = 0
        _state.value = State()
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try { Result.success(block()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

    private fun reasonOf(e: Throwable): String = when (e) { is AssistantException -> e.code; is NotLoggedInException -> "login"; else -> "network" }

    companion object {
        const val EDIT = "edit"
        private const val WAIT = 20 // seconds the server holds the question "anything new?"
        private const val RETRY_MS = 3_000L
        private val WRITTEN = setOf("saved", "undone", "sent")
    }
}
