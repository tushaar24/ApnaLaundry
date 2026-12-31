package com.dailyworks.apnalaundry.ui.sheets

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.LaundryTags
import com.dailyworks.apnalaundry.print.BluetoothStatus
import com.dailyworks.apnalaundry.print.PrintError
import com.dailyworks.apnalaundry.print.PrinterDevice
import com.dailyworks.apnalaundry.print.ReceiptRender
import com.dailyworks.apnalaundry.print.TagPrefs
import com.dailyworks.apnalaundry.print.TagPrinter
import com.dailyworks.apnalaundry.print.TagRender
import com.dailyworks.apnalaundry.print.ThermalFonts
import com.dailyworks.apnalaundry.print.ThermalImage
import com.dailyworks.apnalaundry.print.ThermalPrinters
import com.dailyworks.apnalaundry.ui.Selectors
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PillChip
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.launch

/**
 * Print tags: a tag for each cloth (or one for the whole order) on the shop's
 * Bluetooth thermal printer. First sorts out whatever is missing — Bluetooth
 * allowed, Bluetooth on, a printer — then shows the tag and prints the lot with
 * a running count. [from] = "bill" | "order_detail" | "menu".
 * [bill] = print the customer's bill (print/ReceiptRender) instead of tags —
 * the same printer set-up, one page, no "how many" choice (1.0.18).
 * KMP port of the Android sheet: on iPhone the printer is found by a Bluetooth LE
 * scan (print/ThermalPrinters) instead of the phone's paired-devices list.
 */
@Composable
fun PrintTagsSheet(state: LaundryState, orderId: Int, from: String, vm: ShopViewModel, onDismiss: () -> Unit, bill: Boolean = false) {
    val o = Selectors.order(state, orderId) ?: return onDismiss()
    val c = Selectors.customer(state, o.custId)
    val saved = remember { TagPrefs() }

    val status by ThermalPrinters.status.collectAsState()

    var printerId by remember { mutableStateOf(saved.id) }
    var printerName by remember { mutableStateOf(saved.name) }
    var wide by remember { mutableStateOf(saved.wide) }
    var perPiece by remember { mutableStateOf(saved.perPiece) }
    var choosing by remember { mutableStateOf(false) }
    // The printer chosen last time is tried directly (iOS remembers it); "Change" scans for another.
    val printer = if (printerId.isNotEmpty()) PrinterDevice(printerId, printerName.ifEmpty { tr("Printer") }, true) else null

    val pieces = remember(o) { LaundryTags.pieceCount(o) }
    val tags = remember(state.shop, o, c, perPiece) {
        if (perPiece) LaundryTags.perPiece(state.shop, o, c) else listOf(LaundryTags.forOrder(state.shop, o, c))
    }
    val dots = if (wide) TagRender.WIDE else TagRender.NARROW
    // The bill is English whatever the app's language, like the WhatsApp bill image.
    val receipt = remember(state.shop, o, c, bill) { if (bill) I18n.english { BillReceipt.of(state, o) } else null }
    // The shop logo prints at the top of the bill. It's usually loaded already (the app keeps it
    // ready for bills); if not, it's fetched now — until then (or offline) the bill prints without it.
    val logoId = receipt?.logoId.orEmpty()
    var logo by remember(logoId) { mutableStateOf(if (logoId.isEmpty()) null else vm.logos.cached(logoId)) }
    LaunchedEffect(logoId) {
        if (logoId.isNotEmpty() && logo == null) logo = runCatching { vm.logos.load(logoId) }.getOrNull()
    }
    // Drawn on the main thread, like Android: the fonts' cache isn't shared across threads.
    val images: List<ThermalImage>? by produceState<List<ThermalImage>?>(null, tags, receipt, dots, logo) {
        ThermalFonts.load()
        value = runCatching {
            if (receipt != null) listOf(ReceiptRender.render(receipt, dots, logo)) else tags.map { TagRender.render(it, dots) }
        }.getOrDefault(emptyList())
    }
    val preview = images?.firstOrNull()?.preview

    var printing by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Int?>(null) } // null = still connecting
    var error by remember { mutableStateOf<String?>(null) }
    val open = remember { OpenFlag() }
    DisposableEffect(Unit) { onDispose { open.value = false } }

    fun print() {
        val p = printer ?: return
        val imgs = images ?: return
        error = null; printing = true; sent = null
        // The app's scope, not the sheet's: closing the sheet (swipe, Back) mid-print
        // used to cancel the job and leave half the tags unprinted, silently.
        vm.viewModelScope.launch {
            try {
                TagPrinter.printImages(p.id, p.name, imgs, what = if (bill) "bill" else "tag") { sent = it }
                if (bill) {
                    Analytics.billPrinted(o.id, if (wide) "80mm" else "58mm", from)
                    vm.showInfo(tr("Bill printed"))
                } else {
                    Analytics.tagsPrinted(o.id, tags.size, if (perPiece) "piece" else "order", if (wide) "80mm" else "58mm", from)
                    vm.showInfo(if (tags.size == 1) tr("1 tag printed") else tr("{n} tags printed", "n" to tags.size))
                }
                if (open.value) onDismiss()
            } catch (e: PrintError) {
                error = e.message
                if (bill) Analytics.billPrintFailed(o.id, e.reason, from) else Analytics.tagsPrintFailed(o.id, e.reason, from)
                // The sheet is gone: say it here, or the owner never learns it didn't print.
                if (!open.value) vm.showInfo(if (bill) tr("Bill not printed · {reason}", "reason" to e.message) else tr("Tags not printed · {reason}", "reason" to e.message))
            } finally {
                printing = false
            }
        }
    }

    AppBottomSheet(title = if (bill) tr("Print bill") else tr("Print tags"), subtitle = "${c.name} · #${o.no()}", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                status == BluetoothStatus.UNSUPPORTED -> Notice(tr("This phone has no Bluetooth, so it can't reach a printer."))

                status == BluetoothStatus.NOT_ASKED -> {
                    Notice(tr("To find your printer, tap ‘Allow Bluetooth’. Then tap ‘Allow’ when the phone asks."))
                    PrimaryButton(tr("Allow Bluetooth"), height = 56.dp) { ThermalPrinters.start() }
                }

                status == BluetoothStatus.DENIED -> {
                    Notice(tr("Bluetooth is not allowed yet. Open phone settings, tap MyLaundry and turn on Bluetooth."))
                    OutlineButton(tr("Open phone settings"), Modifier.fillMaxWidth(), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) {
                        ThermalPrinters.openSettings()
                    }
                }

                status == BluetoothStatus.CHECKING -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Tokens.Blue, strokeWidth = 2.dp)
                    Text(tr("Checking Bluetooth…"), style = fig(14, FontWeight.SemiBold, Tokens.Muted))
                }

                status == BluetoothStatus.OFF ->
                    Notice(tr("Bluetooth is off. Turn it on in Control Centre or Settings to print."))

                choosing || printer == null -> PrinterPicker(
                    selected = printerId, wide = wide,
                    onPick = { d ->
                        printerId = d.id; printerName = d.name
                        saved.id = d.id; saved.name = d.name
                        error = null
                        choosing = false
                    },
                    onWide = { wide = it; saved.wide = it },
                    onDone = if (printer != null) ({ choosing = false }) else null,
                )

                else -> {
                    // The printer, and its paper
                    Row(
                        Modifier.fillMaxWidth().rounded(14.dp).background(Tokens.Card)
                            .border(1.dp, Tokens.CardBorder, RoundedCornerShape(14.dp)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.Print, null, tint = Tokens.Blue, modifier = Modifier.size(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(printer.name, style = fig(15, FontWeight.Bold))
                            Text(if (wide) tr("3 inch paper") else tr("2 inch paper"), style = fig(13, color = Tokens.Muted))
                        }
                        Text(
                            tr("Change"), style = fig(14, FontWeight.Bold, Tokens.Blue),
                            modifier = Modifier.tap(enabled = !printing) { choosing = true }.padding(4.dp),
                        )
                    }

                    // How many (tags only — a bill is one page)
                    if (!bill) {
                        Text(tr("How many tags?"), style = fig(15, FontWeight.Bold))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PillChip(tr("One for each cloth · {n}", "n" to pieces), perPiece) { if (!printing) { perPiece = true; saved.perPiece = true } }
                            PillChip(tr("One for the order"), !perPiece) { if (!printing) { perPiece = false; saved.perPiece = false } }
                        }
                    }

                    // What it looks like
                    preview?.let { img ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                when {
                                    bill -> tr("Your bill looks like this")
                                    tags.size > 1 -> tr("Tag 1 of {n} looks like this", "n" to tags.size)
                                    else -> tr("Your tag looks like this")
                                },
                                style = fig(13, FontWeight.SemiBold, Tokens.Muted),
                            )
                            Box(
                                Modifier.fillMaxWidth().rounded(12.dp).background(Color.White)
                                    .border(1.dp, Tokens.CardBorder, RoundedCornerShape(12.dp)).padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    img,
                                    contentDescription = if (bill) tr("Bill for order #{no}", "no" to o.no()) else tr("Tag for order #{no}", "no" to o.no()),
                                    modifier = Modifier.size(width = 220.dp, height = (220f * img.height / img.width).dp),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        }
                    }

                    error?.let {
                        Text(
                            it, style = fig(14, FontWeight.SemiBold, Tokens.OrangeDeep),
                            modifier = Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.OrangeLight).padding(14.dp),
                        )
                    }

                    val n = images?.size ?: 0
                    PrimaryButton(
                        when {
                            printing && sent == null -> tr("Connecting to printer…")
                            bill && printing -> tr("Printing bill…")
                            printing -> tr("Printing {i} of {n}…", "i" to minOf((sent ?: 0) + 1, n), "n" to n)
                            error != null -> tr("Try again")
                            bill -> tr("Print bill")
                            n == 1 -> tr("Print 1 tag")
                            else -> tr("Print {n} tags", "n" to n)
                        },
                        enabled = !printing && n > 0, height = 56.dp,
                    ) { print() }
                    if (!bill) Text(
                        tr("Tear or cut along the dashed line between tags."),
                        style = fig(13, color = Tokens.Muted), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Whether the sheet is still open (read from the print job, which outlives it). Main thread only. */
private class OpenFlag { var value = true }

/**
 * Nearby Bluetooth printers to choose from (printers first; a scan runs while this
 * shows), the paper size, and "Search again".
 */
@Composable
private fun PrinterPicker(
    selected: String, wide: Boolean,
    onPick: (PrinterDevice) -> Unit, onWide: (Boolean) -> Unit, onDone: (() -> Unit)?,
) {
    var round by remember { mutableIntStateOf(0) }
    val devices by produceState(emptyList<PrinterDevice>(), round) {
        ThermalPrinters.scan().collect { value = it }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Choose your printer"), style = fig(15, FontWeight.Bold))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Tokens.Blue, strokeWidth = 2.dp)
            Text(tr("Looking for printers nearby…"), style = fig(13, FontWeight.SemiBold, Tokens.Muted))
        }
        if (devices.isEmpty()) {
            Notice(tr("No printer found yet. Switch on the printer and keep it near the phone. It must be a Bluetooth printer that works with iPhone (Bluetooth LE)."))
        } else {
            devices.forEach { d ->
                val on = d.id == selected
                Row(
                    Modifier.fillMaxWidth().rounded(14.dp)
                        .background(if (on) Tokens.BlueLight else Tokens.Card)
                        .border(1.5.dp, if (on) Tokens.Blue else Tokens.CardBorder, RoundedCornerShape(14.dp))
                        .tap { onPick(d) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        if (d.isPrinter) Icons.Outlined.Print else Icons.Outlined.Bluetooth, null,
                        tint = if (d.isPrinter) Tokens.Blue else Tokens.Muted, modifier = Modifier.size(22.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(d.name, style = fig(15, FontWeight.Bold))
                        Text(if (d.isPrinter) tr("Printer") else tr("Other device"), style = fig(12, color = Tokens.Muted))
                    }
                    if (on) Text(tr("Chosen"), style = fig(12, FontWeight.Bold, Tokens.BlueText))
                }
            }
        }
        OutlineButton(tr("Search again"), Modifier.fillMaxWidth(), height = 48.dp, border = Tokens.CardBorder, fg = Tokens.Ink) {
            round++
        }
        Text(tr("Paper size"), style = fig(15, FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillChip(tr("2 inch · 58 mm"), !wide) { onWide(false) }
            PillChip(tr("3 inch · 80 mm"), wide) { onWide(true) }
        }
        if (onDone != null) PrimaryButton(tr("Done"), height = 56.dp) { onDone() }
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text, style = fig(14, FontWeight.SemiBold, Tokens.InkSecondary),
        modifier = Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.Card)
            .border(1.dp, Tokens.CardBorder, RoundedCornerShape(12.dp)).padding(14.dp),
    )
}
