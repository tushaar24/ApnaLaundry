package com.dailyworks.apnalaundry.ui.screens.assistant

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.assistant.AskCard
import com.dailyworks.apnalaundry.data.assistant.AskChat
import com.dailyworks.apnalaundry.data.assistant.AskFiles
import com.dailyworks.apnalaundry.data.assistant.AskList
import com.dailyworks.apnalaundry.data.assistant.AskMessage
import com.dailyworks.apnalaundry.data.assistant.AskOutgoing
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.screens.bill.openWhatsApp
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.launch

private val WaGreen = Color(0xFF25D366)
private val WaBubble = Color(0xFFE7F8EE)

/** Everything a message on the screen needs around it. */
internal class AskUi(
    val vm: AskViewModel, val shop: LaundryState, val chat: AskChat.State, val navigator: AppNavigator,
    val read: (AskMessage) -> Unit, val say: (String) -> Unit,
) {
    fun message(id: String) = chat.messages.firstOrNull { it.id == id }
}

// ---------------- what the owner wrote ----------------

@Composable
internal fun MyMessage(m: AskMessage, ui: AskUi) = Mine(m.kind, m.text, m.clientId.ifEmpty { m.id }, m.id, m.file?.name.orEmpty(), ui) { if (m.kind == "photo" || m.kind == "file") OpenFile(m, ui, onBlue = true) }

@Composable
internal fun GoingMessage(o: AskOutgoing, ui: AskUi) {
    Mine(o.kind, o.text, o.clientId, null, if (o.kind == "file") o.text else "", ui) {
        val why = o.failed
        if (why == null) Text(tr("Sending…"), style = fig(12, color = Tokens.OnBlueMuted))
        else Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (why == "network") tr("Not sent: no internet") else tr("Not sent"), style = fig(13, FontWeight.Bold, Tokens.OnDark))
            if (why != "network") Text(refusal(why), style = fig(12, color = Tokens.OnBlueMuted))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (why != "too_big") Text(tr("Send again"), style = fig(14, FontWeight.Bold, Tokens.OnDark), modifier = Modifier.heightIn(min = 40.dp).tap { ui.vm.again(o.clientId) }.padding(vertical = 9.dp))
                Text(tr("Delete"), style = fig(14, FontWeight.Bold, Tokens.OnBlueMuted), modifier = Modifier.heightIn(min = 40.dp).tap { ui.vm.drop(o.clientId) }.padding(vertical = 9.dp))
            }
        }
    }
}

@Composable
private fun Mine(kind: String, text: String, key: String, messageId: String?, fileName: String, ui: AskUi, under: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Column(
            Modifier.widthIn(max = 300.dp).rounded(16.dp).background(Tokens.Blue).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (kind) {
                "photo" -> Picture(key, messageId, ui)
                "file" -> FileName(fileName.ifBlank { tr("File") }, Tokens.OnDark)
                "voice" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Mic, null, tint = Tokens.OnBlueMuted, modifier = Modifier.size(18.dp))
                    Text(tr("Voice note"), style = fig(13, FontWeight.SemiBold, Tokens.OnBlueMuted))
                }
            }
            if (text.isNotBlank() && !(kind == "file" && text == fileName)) Text(text, style = fig(15, FontWeight.SemiBold, Tokens.OnDark))
            under()
        }
    }
}

// ---------------- what the assistant says ----------------

@Composable
internal fun AssistantMessage(m: AskMessage, ui: AskUi) {
    val about = m.about.takeIf { it.isNotEmpty() }?.let(ui::message)
    val card = m.card
    val isCard = card != null || (m.state.isNotEmpty() && m.about.isEmpty())
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isCard) CardBox { CardBody(m, card, ui) }
        else {
            if (m.kind == "photo") Box(Modifier.widthIn(max = 300.dp)) { Picture(m.clientId.ifEmpty { m.id }, m.id, ui) }
            if (m.text.isNotBlank()) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.weight(1f, fill = false).rounded(16.dp).background(Tokens.Card).border(1.dp, Tokens.CardBorder, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                ) { Text(marked(m.text), style = fig(15)) }
                Box(Modifier.size(36.dp).rounded(999.dp).background(Tokens.NeutralFill).tap { ui.read(m) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, tr("Read aloud"), tint = Tokens.InkSecondary, modifier = Modifier.size(18.dp))
                }
            }
            if (m.kind == "file" || m.kind == "photo") CardBox {
                if (m.kind == "file") FileName(m.file?.name?.ifBlank { null } ?: tr("File"), Tokens.Ink)
                OpenFile(m, ui, onBlue = false)
            }
            m.contact?.let { Contact(it.name, it.phone) }
            if (about?.state == "undone") Text(tr("This was taken back"), style = fig(14, FontWeight.Bold, Tokens.Muted))
            Buttons(m, about, ui)
        }
    }
}

@Composable
private fun CardBody(m: AskMessage, card: AskCard?, ui: AskUi) {
    val working = ui.chat.working[m.id]; val refused = ui.chat.refused[m.id]
    when (card?.kind) {
        "order" -> AskOrderCard(m, card, ui.shop, working, refused, ui.vm, actions = { OrderButtons(m, card, working, ui) }, say = ui.say)
        "customers" -> CustomersCard(m, card, ui)
        "open_chat" -> ChatCard(m, card)
        else -> {
            Text(marked(m.text), style = fig(15))
            if (m.state == "open") { if (refused != null) Text(refusal(refused), style = fig(14, FontWeight.SemiBold, Tokens.OrangeText)) }
            if (card != null && card.pay > 0 && card.one && m.state == "open") PayButtons(m, card, working, ui) else Buttons(m, null, ui)
        }
    }
    if (m.shop.isNotBlank()) Text(m.shop, style = fig(12, color = Tokens.Muted))
    Became(m, ui)
}

/** What a card that was tapped came to. */
@Composable
private fun Became(m: AskMessage, ui: AskUi) {
    when (m.state) {
        "saved" -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (m.orderNo.isNotEmpty()) tr("Saved ✓ Order #{no}", "no" to m.orderNo) else tr("Saved ✓"), style = fig(14, FontWeight.Bold, Tokens.GreenText), modifier = Modifier.weight(1f))
            // The order is on this phone as soon as it has fetched it.
            if (m.orderId > 0 && Selectors.order(ui.shop, m.orderId) != null) {
                Text(tr("Open order"), style = fig(14, FontWeight.Bold, Tokens.Blue), modifier = Modifier.heightIn(min = 44.dp).tap { ui.navigator.openOrder(m.orderId, "assistant") }.padding(vertical = 12.dp))
            }
        }
        "sent" -> DoneText(tr("Sent ✓"))
        "undone" -> Text(tr("This was taken back"), style = fig(14, FontWeight.Bold, Tokens.Muted))
        "cancelled" -> Text(tr("Not saved"), style = fig(14, FontWeight.Bold, Tokens.Muted))
    }
}

// ---------------- buttons ----------------

@Composable
private fun OrderButtons(m: AskMessage, card: AskCard, working: String?, ui: AskUi) {
    val save = m.buttons.firstOrNull { it.id == "vo:save" }; val other = m.buttons.firstOrNull { it.id == "vo:other" }
    if (other != null) OutlineButton(other.title, Modifier.fillMaxWidth(), height = 48.dp) { ui.vm.tap(m, other.id, other.title) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlineButton(tr("Cancel"), Modifier.weight(1f), height = 52.dp, border = Tokens.CardBorder, fg = Tokens.InkSecondary) { ui.vm.tap(m, "vo:cancel", tr("Cancel")) }
        PrimaryButton(
            when (working) { null -> tr("Save order"); "vo:save" -> tr("Saving…"); else -> tr("One moment…") }, Modifier.weight(1.6f), height = 52.dp,
            enabled = card.ready && save != null && working == null,
            onDisabledClick = { if (!card.ready) ui.say(card.says.lastOrNull()?.let(AskWords::plain) ?: tr("Something is still missing on this order")) },
        ) { ui.vm.tap(m, "vo:save", tr("Save order")) }
    }
}

/** How one payment was made: the two parts of "Cash + UPI" are typed here, not asked for in another message. */
@Composable
private fun PayButtons(m: AskMessage, card: AskCard, working: String?, ui: AskUi) {
    var split by rememberSaveable(m.id) { mutableStateOf(false) }
    var cash by rememberSaveable(m.id) { mutableStateOf("") }
    fun tap(id: String, title: String) = ui.vm.tap(m, id, title)
    val khata = m.buttons.firstOrNull { it.id == "wx:pay:khata" }; val cancel = m.buttons.firstOrNull { it.id == "wx:cancel" }
    if (working != null) { Text(tr("Saving…"), style = fig(15, FontWeight.Bold, Tokens.Muted)); return }
    if (split) {
        val c = cash.toIntOrNull() ?: 0; val ok = c in 1 until card.pay
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldBox(cash, { v -> cash = v.filter { it in '0'..'9' }.take(6) }, Modifier.weight(1f), prefix = tr("Cash") + " ₹", placeholder = "0", keyboardType = KeyboardType.Number)
            Text("UPI " + Money.rupees((card.pay - c).coerceAtLeast(0)), style = fig(16, FontWeight.Bold), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(tr("Back"), Modifier.weight(1f), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.InkSecondary) { split = false }
            PrimaryButton(tr("Save"), Modifier.weight(1.6f), height = 48.dp, enabled = ok) { tap("wx:pay:split:$c", tr("Cash + UPI") + ": ${Money.rupees(c)} + ${Money.rupees(card.pay - c)}") }
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(tr("Cash"), Modifier.weight(1f), height = 52.dp) { tap("wx:pay:cash", tr("Cash")) }
        PrimaryButton(tr("UPI"), Modifier.weight(1f), height = 52.dp) { tap("wx:pay:upi", tr("UPI")) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (card.pay > 1) OutlineButton(tr("Cash + UPI"), Modifier.weight(1f), height = 48.dp) { split = true }
        if (khata != null) OutlineButton(khata.title, Modifier.weight(1f), height = 48.dp) { tap(khata.id, khata.title) }
    }
    if (cancel != null) Quiet(cancel.title) { tap(cancel.id, cancel.title) }
}

/** The server's buttons, list and link, each as wide as the card: no three of them, and no 20 letters, as on WhatsApp. */
@Composable
private fun Buttons(m: AskMessage, about: AskMessage?, ui: AskUi) {
    val working = ui.chat.working[m.id]
    val shown = AskRows.buttons(m, about)
    val (quiet, others) = shown.partition { AskRows.look(it, m) == AskRows.Look.QUIET }
    val refused = ui.chat.refused[m.id]?.takeIf { m.state != "open" }
    if (refused != null) Text(refusal(refused), style = fig(14, FontWeight.SemiBold, Tokens.OrangeText))
    AskRows.pairs(others, m).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { b ->
                val title = if (working == b.id) tr("One moment…") else b.title
                when (AskRows.look(b, m)) {
                    AskRows.Look.MAIN -> PrimaryButton(title, Modifier.weight(1f), height = 52.dp, enabled = working == null) { ui.vm.tap(m, b.id, b.title) }
                    AskRows.Look.DELETE -> PrimaryButton(title, Modifier.weight(1f), height = 52.dp, enabled = working == null, bg = Tokens.DeleteRed) { ui.vm.tap(m, b.id, b.title) }
                    else -> OutlineButton(title, Modifier.weight(1f), height = 48.dp, bg = Tokens.Card) { ui.vm.tap(m, b.id, b.title) }
                }
            }
        }
    }
    m.list?.takeIf { it.rows.isNotEmpty() && (m.state.isEmpty() || m.state == "open") }?.let { Choices(it, m, working, ui) }
    m.link?.let { l ->
        val context = LocalContext.current
        val wa = "wa.me" in l.url || "whatsapp.com" in l.url
        PrimaryButton(l.title, height = 52.dp, bg = if (wa) WaGreen else Tokens.Blue) { openLink(context, l.url) }
    }
    quiet.forEach { b -> Quiet(b.title) { ui.vm.tap(m, b.id, b.title) } }
}

@Composable
private fun Quiet(title: String, onClick: () -> Unit) = Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).tap(onClick = onClick), contentAlignment = Alignment.Center) {
    Text(title, style = fig(15, FontWeight.Bold, Tokens.InkSecondary))
}

internal fun openLink(context: android.content.Context, url: String) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) return
    openWhatsApp(context, url) // a plain ACTION_VIEW: WhatsApp for its own links, the browser for others
}

/** A list: a few rows are simply there, a long one opens with a search. */
@Composable
private fun Choices(list: AskList, m: AskMessage, working: String?, ui: AskUi) {
    if (list.rows.size <= 4) {
        list.rows.forEach { r -> AskOption(r.title, r.description, working == r.id) { ui.vm.tap(m, r.id, r.title) } }
        return
    }
    var open by rememberSaveable(m.id) { mutableStateOf(false) }
    OutlineButton(list.title, Modifier.fillMaxWidth(), height = 48.dp, bg = Tokens.Card) { open = true }
    if (!open) return
    var q by rememberSaveable(m.id) { mutableStateOf("") }
    val rows = remember(q, list) { list.rows.filter { r -> q.isBlank() || r.title.contains(q.trim(), true) || r.description.contains(q.trim(), true) } }
    AppBottomSheet(list.title, onDismiss = { open = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.rows.size > 8) FieldBox(q, { q = it }, Modifier.fillMaxWidth(), placeholder = tr("Search"), height = 48.dp)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.id }) { r -> AskOption(r.title, r.description, false) { ui.vm.tap(m, r.id, r.title); open = false } }
            }
        }
    }
}

// ---------------- messages to customers ----------------

@Composable
private fun Said(text: String) = Box(
    Modifier.fillMaxWidth().heightIn(max = 260.dp).rounded(12.dp).background(WaBubble).verticalScroll(rememberScrollState()).padding(12.dp),
) { Text(marked(text), style = fig(14)) }

@Composable
private fun CustomersCard(m: AskMessage, card: AskCard, ui: AskUi) {
    val n = card.people.size
    Text(if (n == 1) tr("Message to {name}", "name" to card.people[0].name) else tr("Message to {n} customers", "n" to n), style = bric(18, FontWeight.Bold))
    Said(card.message)
    if (card.picture) Text("🖼 " + tr("With your picture"), style = fig(13, FontWeight.SemiBold, Tokens.InkSecondary))
    if (n > 1) {
        var all by rememberSaveable(m.id) { mutableStateOf(false) }
        Text(
            card.people.take(3).joinToString(", ") { it.name } + if (n > 3) " +${n - 3}" else "", style = fig(14, color = Tokens.InkSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(tr("See everyone it goes to"), style = fig(14, FontWeight.Bold, Tokens.Blue), modifier = Modifier.heightIn(min = 44.dp).tap { all = true }.padding(vertical = 12.dp))
        if (all) PeopleSheet(card) { all = false }
    }
    val l = card.left
    val out = listOfNotNull(
        if (l.noPhone > 0) tr("{n} have no mobile number", "n" to l.noPhone) else null, if (l.stopped > 0) tr("{n} stopped offers", "n" to l.stopped) else null,
        if (l.recent > 0) tr("{n} already got an offer this week", "n" to l.recent) else null, if (l.over > 0) tr("{n} are over the limit", "n" to l.over) else null,
    )
    if (out.isNotEmpty()) Text(tr("Left out: {who}", "who" to out.joinToString(", ")), style = fig(13, color = Tokens.OrangeText))
    val refused = ui.chat.refused[m.id]
    if (refused != null) Text(refusal(refused), style = fig(14, FontWeight.SemiBold, Tokens.OrangeText))
    if (m.state == "open") Buttons(m, null, ui)
}

@Composable
private fun PeopleSheet(card: AskCard, onDone: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val rows = remember(q, card) { card.people.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.phone.contains(q.trim()) } }
    AppBottomSheet(tr("{n} customers", "n" to card.people.size), onDismiss = onDone) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (card.people.size > 8) FieldBox(q, { q = it }, Modifier.fillMaxWidth(), placeholder = tr("Search name or number"), height = 48.dp)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                items(rows, key = { it.id }) { p ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, style = fig(15, FontWeight.SemiBold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Selectors.fmtPhone(p.phone), style = fig(14, color = Tokens.Muted))
                    }
                }
            }
        }
    }
}

/** A message that goes from the owner's own WhatsApp: the chat opens with the words in it. */
@Composable
private fun ChatCard(m: AskMessage, card: AskCard) {
    val context = LocalContext.current
    Text(tr("Message to {name}", "name" to card.name), style = bric(18, FontWeight.Bold))
    Said(card.message)
    card.notes.forEach { Text(AskWords.plain(it), style = fig(13, color = Tokens.InkSecondary)) }
    val url = m.link?.url ?: "https://wa.me/91${card.phone.filter { it.isDigit() }.takeLast(10)}?text=${Uri.encode(card.message)}"
    PrimaryButton(m.link?.title?.ifBlank { null } ?: tr("Open WhatsApp"), height = 52.dp, bg = WaGreen) { openLink(context, url) }
}

@Composable
private fun Contact(name: String, phone: String) {
    val context = LocalContext.current
    val ten = phone.filter { it.isDigit() }.takeLast(10)
    CardBox {
        Text(name, style = fig(16, FontWeight.Bold)); Text("+91 " + Selectors.fmtPhone(ten), style = fig(14, color = Tokens.InkSecondary))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(tr("Call"), Modifier.weight(1f), height = 48.dp) { runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:+91$ten"))) } }
            PrimaryButton("WhatsApp", Modifier.weight(1f), height = 48.dp, bg = WaGreen) { openWhatsApp(context, "https://wa.me/91$ten") }
        }
    }
}

// ---------------- photos and files ----------------

@Composable
private fun Picture(key: String, messageId: String?, ui: AskUi) {
    var bmp by remember(key) { mutableStateOf<Bitmap?>(null) }
    var gone by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, messageId) { if (bmp == null) { bmp = runCatching { ui.vm.files.picture(key, messageId) }.getOrNull(); gone = bmp == null && messageId != null } }
    val b = bmp
    if (b != null) Image(
        b.asImageBitmap(), tr("Photo"), contentScale = ContentScale.Crop,
        modifier = Modifier.width(240.dp).aspectRatio((b.width.toFloat() / b.height).coerceIn(0.7f, 1.8f)).rounded(12.dp),
    ) else Box(Modifier.width(240.dp).heightIn(min = 96.dp).rounded(12.dp).background(Tokens.NeutralFill), contentAlignment = Alignment.Center) {
        if (gone) Text(tr("This photo is not kept any more"), style = fig(13, color = Tokens.Muted)) else Icon(Icons.Outlined.Image, null, tint = Tokens.Faint, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun FileName(name: String, color: Color) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(Icons.Outlined.Description, null, tint = color, modifier = Modifier.size(24.dp))
    Text(name, style = fig(15, FontWeight.Bold, color), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Opened in the phone's own viewer, or handed on (a bill to the customer's WhatsApp). */
@Composable
private fun OpenFile(m: AskMessage, ui: AskUi, onBlue: Boolean) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun go(share: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val uri = runCatching { ui.vm.files.fileUri(m) }.getOrNull()
            busy = false
            val mime = m.file?.mime?.ifBlank { null } ?: if (m.kind == "photo") "image/jpeg" else "application/octet-stream"
            if (uri == null) ui.say(tr("This file can't be opened any more")) else if (!AskFiles.open(context, uri, mime, share)) ui.say(tr("No app on this phone opens this file"))
        }
    }
    if (onBlue) { Text(if (busy) tr("Opening…") else tr("Open"), style = fig(13, FontWeight.Bold, Tokens.OnBlueMuted), modifier = Modifier.tap { go(false) }.padding(vertical = 6.dp)); return }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlineButton(if (busy) tr("Opening…") else tr("Open"), Modifier.weight(1f), height = 48.dp) { go(false) }
        PrimaryButton(tr("Share"), Modifier.weight(1f), height = 48.dp) { go(true) }
    }
}

// ---------------- words ----------------

private val BOLD = SpanStyle(fontWeight = FontWeight.Bold)
private val LINK = SpanStyle(color = Tokens.Blue, textDecoration = TextDecoration.Underline)

internal fun marked(src: String): AnnotatedString {
    val p = AskWords.parse(src)
    return buildAnnotatedString {
        append(p.text)
        p.spans.forEach { s ->
            when (s.style) {
                AskWords.Style.BOLD -> addStyle(BOLD, s.from, s.to)
                AskWords.Style.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.from, s.to)
                AskWords.Style.LINK -> addLink(LinkAnnotation.Url(s.url, TextLinkStyles(LINK)), s.from, s.to)
            }
        }
    }
}
