package com.dailyworks.apnalaundry.ui.screens.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.PhoneContact
import com.dailyworks.apnalaundry.data.PhoneContacts
import com.dailyworks.apnalaundry.data.assistant.AskPicked
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.nav.AppNavigator
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * Ask on the WhatsApp assistant's engine (1.0.38): the same assistant, tools and checks as on WhatsApp, with the cards
 * WhatsApp can't draw. Shown where the server says so (prefs.askServer); elsewhere [AssistantScreen] stays.
 *
 * [start]: "mic" = listening at once (the widget, the mic of the Ask bar), "camera" = the camera at once.
 */
@Composable
fun AskScreen(shopVm: ShopViewModel, navigator: AppNavigator, from: String, start: String = "") {
    val vm: AskViewModel = koinViewModel()
    val chat by vm.state.collectAsStateWithLifecycle()
    val shop by shopVm.state.collectAsStateWithLifecycle()
    val loaded by shopVm.loaded.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val attached by vm.attached.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speaker: com.dailyworks.apnalaundry.ui.tour.TourVoice = org.koin.compose.koinInject()
    val prefs: com.dailyworks.apnalaundry.data.Prefs = org.koin.compose.koinInject()
    val speakOn by prefs.assistantSpeak.collectAsStateWithLifecycle(initialValue = true)
    var input by rememberSaveable { mutableStateOf("") }
    var sheet by rememberSaveable { mutableStateOf("") } // attach | contacts
    val list = rememberLazyListState()
    val say: (String) -> Unit = { shopVm.showInfo(it) }

    // New answers come for as long as the screen is there.
    val life = LocalLifecycleOwner.current
    LaunchedEffect(life) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.listen() } }
    LaunchedEffect(Unit) {
        Analytics.screen("assistant")
        snapshotFlow { loaded }.first { it }
        Analytics.assistantOpened(from, firstOrder = shopVm.state.value.orders.isEmpty(), engine = "server")
    }

    // Each answer that comes while the screen is open is read out once.
    val opened = remember { System.currentTimeMillis() }
    var lastRead by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(speakOn) { if (speakOn) speaker.warmUp(forAsk = true) }
    val newest = chat.messages.lastOrNull { !AskRows.hidden(it) }
    LaunchedEffect(newest?.id, speakOn) {
        val m = newest ?: return@LaunchedEffect
        if (m.mine || m.at <= maxOf(lastRead, opened)) return@LaunchedEffect
        lastRead = m.at
        if (speakOn) AskRows.aloud(m).takeIf { it.isNotBlank() }?.let { speaker.read(it, "ask:${m.id}") }
    }
    DisposableEffect(Unit) { onDispose { vm.cancelVoice(); speaker.stopAll() } }

    val rows = remember(chat) { AskRows.of(chat).asReversed() }
    // The newest in sight, unless the owner reads further up.
    LaunchedEffect(rows.firstOrNull()?.key) { if (rows.isNotEmpty() && (list.firstVisibleItemIndex <= 2 || chat.outgoing.isNotEmpty())) list.animateScrollToItem(0) }
    LaunchedEffect(list, chat.more) { snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (chat.more && it >= rows.size - 5) vm.older() } }

    // ---------------- the microphone, the camera ----------------
    val beginVoice = { if (!vm.startVoice()) say(tr("Couldn't start the mic. Close any app using it and try again.")) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) beginVoice() else say(tr("Allow the microphone to speak — or type instead"))
    }
    val startMic = {
        speaker.stopAll() // never record the phone's own voice
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) beginVoice()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val stopMic = { if (!vm.stopVoice()) say(tr("Didn't hear anything. Tap the mic, speak, then tap Send.")) }
    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photoUri?.let { vm.attach(it, say) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.attach(uri, say) }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.attach(uri, say) }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) sheet = "contacts" else say(tr("Allow contacts to choose customers from them"))
    }
    val takePhoto = { vm.files.cameraUri().let { photoUri = it; runCatching { camera.launch(it) }.onFailure { say(tr("The camera can't be opened")) } }; Unit }
    var began by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!began) { began = true; if (start == "mic") startMic() else if (start == "camera") takePhoto() } }

    val send = { via: String -> if (input.isNotBlank() || attached != null) { speaker.stopAll(); vm.send(input, via); input = "" } }
    val ui = AskUi(vm, shop, chat, navigator, read = { m -> Analytics.assistantAnswerReplayed(); speaker.read(AskRows.aloud(m), "ask:${m.id}") }, say = say)

    Column(Modifier.fillMaxSize().background(Tokens.Bg).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))) {
        TopBar(tr("Ask"), onBack = { navigator.back() }, trailing = {
            Box(
                Modifier.size(44.dp).rounded(999.dp).background(if (speakOn) Tokens.BlueLight else Tokens.NeutralFill).tap {
                    val on = !speakOn
                    if (!on) speaker.stopAll()
                    Analytics.assistantSpeakToggled(on)
                    scope.launch { prefs.setAssistantSpeak(on) }
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (speakOn) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff, if (speakOn) tr("Stop reading answers aloud") else tr("Read answers aloud"),
                    tint = if (speakOn) Tokens.Blue else Tokens.InkSecondary, modifier = Modifier.size(22.dp),
                )
            }
        })
        if (chat.offline) Text(tr("No internet. Your messages go as soon as it is back."), style = fig(13, FontWeight.SemiBold, Tokens.OrangeText), modifier = Modifier.fillMaxWidth().background(Tokens.OrangeLight).padding(horizontal = 16.dp, vertical = 8.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                chat.off -> Text(tr("The assistant isn't available right now."), style = fig(16, color = Tokens.InkSecondary), modifier = Modifier.padding(24.dp))
                rows.isEmpty() && !chat.loaded && !chat.offline -> Text(tr("One moment…"), style = fig(15, color = Tokens.Muted), modifier = Modifier.padding(24.dp))
                rows.isEmpty() -> if (loaded && shop.orders.isEmpty()) FirstOrderStart() else AskWelcome { q -> speaker.stopAll(); vm.send(q, "chip") }
                else -> LazyColumn(
                    Modifier.fillMaxSize(), state = list, reverseLayout = true,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(rows, key = { it.key }, contentType = { it::class }) { r ->
                        when (r) {
                            is AskRowItem.Day -> DayLabel(r.date.toString())
                            is AskRowItem.Message -> if (r.m.mine) MyMessage(r.m, ui) else AssistantMessage(r.m, ui)
                            is AskRowItem.Going -> GoingMessage(r.o, ui)
                            AskRowItem.Thinking -> Thinking()
                        }
                    }
                }
            }
        }

        if (!chat.off) Column(Modifier.fillMaxWidth().background(Tokens.Card).border(1.dp, Tokens.Divider, RoundedCornerShape(0.dp))) {
            if (recording == null && input.isBlank() && attached == null && rows.isNotEmpty() && !chat.busy) Shortcuts { q -> speaker.stopAll(); vm.send(q, "chip") }
            attached?.let { Attached(it, vm::detach) }
            val at = recording
            if (at != null) Recording(at, onCancel = vm::cancelVoice, onSend = { stopMic() })
            else Typing(input, { input = it }, ready = input.isNotBlank() || attached != null, hasFile = attached != null, onMore = { sheet = "attach" }, onMic = { startMic() }, onSend = { send("text") })
        }
    }

    when (sheet) {
        "attach" -> AttachSheet({ sheet = "" }) { what ->
            sheet = ""
            when (what) {
                "camera" -> takePhoto()
                "gallery" -> gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                "file" -> runCatching { document.launch(FILES) }.onFailure { say(tr("The files can't be opened on this phone")) }
                "contacts" ->
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) sheet = "contacts"
                    else { Analytics.contactsPermissionAsked("ask_list", "assistant"); contactsPermission.launch(Manifest.permission.READ_CONTACTS) }
            }
        }
        "contacts" -> ContactsSheet(shop.customers.map { it.phone }.toSet(), { sheet = "" }) { people -> sheet = ""; vm.contacts(people.map { it.name to it.phone }) }
    }
}

/** What the assistant reads: PDF, Excel, Word, CSV (backend services/laundry-file-text.js). */
private val FILES = arrayOf(
    "application/pdf", "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/csv", "text/comma-separated-values", "text/plain",
    "application/octet-stream", // an Excel file as some file managers name it
)

@Composable
private fun DayLabel(date: String) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Text(AppDate.short(date), style = fig(12, FontWeight.Bold, Tokens.Muted), modifier = Modifier.rounded(999.dp).background(Tokens.NeutralFill).padding(horizontal = 12.dp, vertical = 5.dp))
}

// ---------------- nothing asked yet ----------------

@Composable
private fun AskWelcome(onAsk: (String) -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
) {
    Box(Modifier.size(64.dp).rounded(999.dp).background(Tokens.BlueLight), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Mic, null, tint = Tokens.Blue, modifier = Modifier.size(32.dp)) }
    Text(tr("Say it, and it is done"), style = bric(24, FontWeight.Bold))
    Text(tr("Speak, type, or send a photo of a bill, a rate list or your diary. For example:"), style = fig(16, color = Tokens.InkSecondary))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { questions().forEach { (_, q) -> AskPick(q, false) { onAsk(q) } } }
    Text(tr("Orders are saved and messages sent only when you tap the button."), style = fig(13, color = Tokens.Muted))
}

/** In short for the row over the keyboard, and as it is asked. */
private fun questions() = listOf(
    tr("Today's deliveries") to tr("Which orders are to be given today?"), tr("Today's sale") to tr("How much did I earn today?"), tr("Who has baaki?") to tr("Which customers have baaki?"),
    tr("Ready orders") to tr("Which orders are ready?"), tr("This month's sales") to tr("How were sales this month?"), "" to tr("What can you do?"),
)

/** The daily questions, one tap away for who doesn't like to type. */
@Composable
private fun Shortcuts(onAsk: (String) -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    val menu = tr("Menu")
    AskPick("☰ $menu", false) { onAsk("menu") }
    questions().dropLast(1).forEach { (short, q) -> AskPick(short, false) { onAsk(q) } }
}

// ---------------- writing ----------------

@Composable
private fun Typing(input: String, onInput: (String) -> Unit, ready: Boolean, hasFile: Boolean, onMore: () -> Unit, onMic: () -> Unit, onSend: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Round(Tokens.NeutralFill, 52, onMore) { Icon(Icons.Filled.Add, tr("Photo, file or contacts"), tint = Tokens.Ink, modifier = Modifier.size(26.dp)) }
        BasicTextField(
            input, { onInput(it.take(4000)) }, textStyle = fig(16, FontWeight.SemiBold), cursorBrush = SolidColor(Tokens.Blue), maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp).rounded(16.dp).background(Tokens.Card).border(1.5.dp, Tokens.FieldBorder, RoundedCornerShape(16.dp)),
            decorationBox = { inner ->
                Box(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (input.isEmpty()) Text(if (hasFile) tr("Add a word about it, or just send") else tr("Type here…"), style = fig(16, FontWeight.SemiBold, Tokens.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (ready) Round(Tokens.Blue, 52, onSend) { Icon(Icons.AutoMirrored.Filled.Send, tr("Send"), tint = Tokens.OnDark, modifier = Modifier.size(24.dp)) }
        else Round(Tokens.Blue, 52, onMic) { Icon(Icons.Filled.Mic, tr("Speak"), tint = Tokens.OnDark, modifier = Modifier.size(27.dp)) }
    }
}

@Composable
private fun Recording(startedAt: Long, onCancel: () -> Unit, onSend: () -> Unit) {
    var secs by remember { mutableIntStateOf(0) }
    LaunchedEffect(startedAt) { while (true) { secs = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt(); delay(250) } }
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(12.dp).rounded(999.dp).background(Tokens.ErrorRed))
        Text(tr("Listening… {time}", "time" to "0:" + secs.toString().padStart(2, '0')), style = fig(16, FontWeight.Bold), modifier = Modifier.weight(1f))
        Text(tr("Cancel"), style = fig(15, FontWeight.Bold, Tokens.InkSecondary), modifier = Modifier.heightIn(min = 44.dp).tap(onClick = onCancel).padding(horizontal = 8.dp, vertical = 12.dp))
        Round(Tokens.Blue, 52, onSend) { Icon(Icons.AutoMirrored.Filled.Send, tr("Send"), tint = Tokens.OnDark, modifier = Modifier.size(24.dp)) }
    }
}

@Composable
private fun Attached(f: AskPicked, onRemove: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp).rounded(12.dp).background(Tokens.BlueLight).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(if (f.mime.startsWith("image/")) Icons.Outlined.Image else Icons.Outlined.Description, null, tint = Tokens.Blue, modifier = Modifier.size(22.dp))
    Text(f.name, style = fig(14, FontWeight.SemiBold, Tokens.BlueText), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Box(Modifier.size(44.dp).tap(onClick = onRemove), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, tr("Remove"), tint = Tokens.BlueText, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun Round(bg: Color, size: Int, onClick: () -> Unit, icon: @Composable () -> Unit) = Box(Modifier.size(size.dp).rounded(999.dp).background(bg).tap(onClick = onClick), contentAlignment = Alignment.Center) { icon() }

// ---------------- photo, file, contacts ----------------

@Composable
private fun AttachSheet(onDismiss: () -> Unit, onPick: (String) -> Unit) = AppBottomSheet(tr("Send"), subtitle = tr("A bill, a rate list, a customer list or a page of your diary: it is read for you."), onDismiss = onDismiss) {
    Column {
        AttachRow(Icons.Outlined.PhotoCamera, tr("Take photo")) { onPick("camera") }
        AttachRow(Icons.Outlined.Image, tr("From gallery")) { onPick("gallery") }
        AttachRow(Icons.Outlined.Description, tr("File: PDF, Excel, Word")) { onPick("file") }
        AttachRow(Icons.Outlined.Contacts, tr("Customers from your contacts")) { onPick("contacts") }
    }
}

@Composable
private fun AttachRow(icon: ImageVector, label: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).tap(onClick = onClick), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Box(Modifier.size(44.dp).rounded(999.dp).background(Tokens.BlueLight), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Tokens.Blue, modifier = Modifier.size(22.dp)) }
    Text(label, style = fig(17, FontWeight.SemiBold))
}

/** Several customers at once; the assistant shows a card before any is saved. */
@Composable
private fun ContactsSheet(saved: Set<String>, onDismiss: () -> Unit, onSend: (List<PhoneContact>) -> Unit) {
    val context = LocalContext.current
    var all by remember { mutableStateOf<List<PhoneContact>?>(null) }
    var q by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf<Map<String, PhoneContact>>(emptyMap()) }
    LaunchedEffect(Unit) { all = runCatching { PhoneContacts.load(context) }.getOrDefault(emptyList()).filter { it.phone !in saved } }
    val digits = q.filter { it.isDigit() }
    val shown = remember(all, q) { all.orEmpty().filter { q.isBlank() || it.name.contains(q.trim(), true) || (digits.isNotEmpty() && it.phone.contains(digits)) } }
    AppBottomSheet(tr("Choose from contacts"), subtitle = tr("People who are already your customers are not shown."), onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FieldBox(q, { q = it }, Modifier.fillMaxWidth(), placeholder = tr("Search name or number"), height = 48.dp)
            when {
                all == null -> Text(tr("Loading contacts…"), style = fig(14, color = Tokens.Muted), modifier = Modifier.padding(vertical = 24.dp))
                shown.isEmpty() -> Text(tr("No match"), style = fig(14, color = Tokens.Muted), modifier = Modifier.padding(vertical = 24.dp))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    items(shown, key = { it.phone }) { c ->
                        val on = c.phone in picked
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).tap { picked = if (on) picked - c.phone else if (picked.size < 200) picked + (c.phone to c) else picked }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.size(26.dp).rounded(8.dp).background(if (on) Tokens.Blue else Tokens.Card).border(1.5.dp, if (on) Tokens.Blue else Tokens.FieldBorder, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                if (on) Text("✓", style = fig(15, FontWeight.Bold, Tokens.OnDark))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = fig(15, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("+91 ${Selectors.fmtPhone(c.phone)}", style = fig(13, color = Tokens.Muted))
                            }
                        }
                    }
                }
            }
            PrimaryButton(if (picked.size > 1) tr("Send {n} contacts", "n" to picked.size) else tr("Send"), enabled = picked.isNotEmpty()) { onSend(picked.values.toList()) }
        }
    }
}
