package com.dailyworks.apnalaundry.ui.screens.assistant

import com.dailyworks.apnalaundry.data.assistant.AskButton
import com.dailyworks.apnalaundry.data.assistant.AskChat
import com.dailyworks.apnalaundry.data.assistant.AskMessage
import com.dailyworks.apnalaundry.data.assistant.AskOutgoing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One row of the Ask chat on the screen. */
sealed interface AskRowItem {
    val key: String

    data class Day(val date: LocalDate) : AskRowItem { override val key get() = "day:$date" }
    data class Message(val m: AskMessage) : AskRowItem { override val key get() = m.clientId.ifEmpty { m.id } }
    data class Going(val o: AskOutgoing) : AskRowItem { override val key get() = o.clientId }
    data object Thinking : AskRowItem { override val key get() = "thinking" }
}

/** What the chat shows, oldest first. Pure. */
object AskRows {
    /**
     * Left out: the taps (the card shows what became of them), and an order card whose order goes on in a newer one.
     * A message on its way keeps its place at the end; its key is the one the server's copy will have.
     */
    fun of(s: AskChat.State, zone: ZoneId = ZoneId.systemDefault()): List<AskRowItem> = buildList {
        var day: LocalDate? = null
        fun on(at: Long) { val d = Instant.ofEpochMilli(at).atZone(zone).toLocalDate(); if (d != day) { day = d; add(AskRowItem.Day(d)) } }
        // A change that was saved is told in full by the message after it: the card itself goes.
        val told = s.messages.mapNotNull { it.about.ifEmpty { null } }.toSet()
        s.messages.forEach { m ->
            if (hidden(m) || (m.id in told && m.card?.kind == "change" && m.state != "open")) return@forEach
            on(m.at); add(AskRowItem.Message(m))
        }
        s.outgoing.forEach { o -> if (o.kind != "tap") { on(o.at); add(AskRowItem.Going(o)) } }
        if (s.busy) add(AskRowItem.Thinking)
    }

    fun hidden(m: AskMessage): Boolean = (m.mine && m.kind == "tap") || m.state == "replaced"

    /** The buttons that still do something: no Undo once it is undone. */
    fun buttons(m: AskMessage, about: AskMessage?): List<AskButton> = when {
        m.state.isNotEmpty() && m.state != "open" && about == null -> m.buttons.filterNot { it.id in ONLY_OPEN || it.id.startsWith("wx:pay:") }
        about?.state == "undone" -> emptyList()
        else -> m.buttons
    }

    private val ONLY_OPEN = setOf("vo:save", "vo:cancel", "vo:add", "vo:service", "vo:other", "wx:save", "wx:cancel", "wx:split", "wx:more", "wx:each")

    /** How a button looks: the one that saves or sends first and in blue, the way out in grey. */
    enum class Look { MAIN, DELETE, PLAIN, QUIET }

    fun look(b: AskButton, m: AskMessage): Look = when {
        b.id.endsWith(":cancel") || b.id.endsWith(":no") -> Look.QUIET
        b.id == "wx:save" && m.card?.del == true -> Look.DELETE
        b.id == "vo:save" || b.id == "wx:save" || b.id.startsWith("cm:send") -> Look.MAIN
        else -> Look.PLAIN
    }

    /** Two short buttons beside each other, a long or important one alone. */
    fun pairs(buttons: List<AskButton>, m: AskMessage): List<List<AskButton>> = buildList {
        var i = 0
        fun small(n: Int) = buttons.getOrNull(n)?.let { it.title.length <= 15 && look(it, m) == Look.PLAIN } == true
        while (i < buttons.size) { val n = if (small(i) && small(i + 1)) 2 else 1; add(buttons.subList(i, i + n)); i += n }
    }

    /** What is read out loud: an answer's words; of a card only its question. */
    fun aloud(m: AskMessage): String {
        val words = when (m.card?.kind) {
            "order" -> m.card.says.joinToString(" ")
            "customers", "open_chat" -> ""
            else -> m.text
        }
        return AskWords.plain(words).lines().filter { it.isNotBlank() }.joinToString(". ") { it.trim().trimEnd('.') }.take(600)
    }
}

/** WhatsApp's *bold* and _italic_, and links, in the assistant's answers. Pure. */
object AskWords {
    enum class Style { BOLD, ITALIC, LINK }
    data class Span(val from: Int, val to: Int, val style: Style, val url: String = "")
    data class Marked(val text: String, val spans: List<Span>)

    private val MARK = Regex("(?<![\\p{L}\\p{N}*_])([*_])(?=\\S)(.+?)(?<=\\S)\\1(?![\\p{L}\\p{N}*_])")
    private val URL = Regex("https?://[^\\s)>\\]]+[^\\s)>\\].,!?;:]")

    fun parse(src: String): Marked {
        val out = StringBuilder(); val spans = mutableListOf<Span>()
        fun put(s: String) {
            var at = 0
            for (m in MARK.findAll(s)) {
                out.append(s, at, m.range.first)
                val from = out.length
                put(m.groupValues[2])
                spans += Span(from, out.length, if (m.groupValues[1] == "*") Style.BOLD else Style.ITALIC)
                at = m.range.last + 1
            }
            out.append(s, at, s.length)
        }
        // A link may hold _ and *: it is kept whole.
        src.replace("**", "*").lines().forEachIndexed { i, line ->
            if (i > 0) out.append('\n')
            var at = 0
            for (u in URL.findAll(line)) {
                put(line.substring(at, u.range.first))
                val from = out.length
                out.append(u.value); spans += Span(from, out.length, Style.LINK, u.value)
                at = u.range.last + 1
            }
            put(line.substring(at))
        }
        return Marked(out.toString(), spans)
    }

    fun plain(src: String): String = parse(src).text
}
