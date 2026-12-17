package com.dailyworks.apnalaundry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.applyLanguage
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LedgerKind
import com.dailyworks.apnalaundry.domain.PayMethod
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.domain.Service
import com.dailyworks.apnalaundry.domain.ServiceItem
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.Divider
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.KeyValueRow
import com.dailyworks.apnalaundry.ui.components.LabeledField
import com.dailyworks.apnalaundry.ui.components.NavTab
import com.dailyworks.apnalaundry.ui.components.OutlineButton
import com.dailyworks.apnalaundry.ui.components.PillChip
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.SectionLabel
import com.dailyworks.apnalaundry.ui.components.Segmented
import com.dailyworks.apnalaundry.ui.components.TabScaffold
import com.dailyworks.apnalaundry.ui.components.TopBar
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens

/** Earnings: money in (cash / UPI), bills made and baaki outstanding, for today / 7 days / 30 days. */
@Composable
fun EarningsScreen(app: AppState) {
    val state by app.graph.store.state.collectAsStateCompat()
    var days by remember { mutableStateOf(1) }
    val from = AppDate.add(AppDate.TODAY, -(days - 1))
    fun inRange(d: String) = AppDate.isIso(d) && d >= from && d <= AppDate.TODAY
    val got = state.ledger.filter { it.kind == LedgerKind.GOT && inRange(it.date) }
    val cash = got.filter { it.method == PayMethod.CASH }.sumOf { it.amt }
    val upi = got.filter { it.method == PayMethod.UPI }.sumOf { it.amt }
    val billed = state.orders.filter { inRange(it.createdOn) && it.status != com.dailyworks.apnalaundry.domain.OrderStatus.CANCELLED }
    val expenses = state.expenses.filter { inRange(it.date) }.sumOf { it.amt }
    val baaki = state.customers.sumOf { maxOf(0, LaundryMath.balance(it.id, state.ledger, state.orders)) }

    TabScaffold(app, NavTab.EARNINGS) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Earnings"), style = bric(24), modifier = Modifier.padding(top = 12.dp))
            Segmented(listOf(tr("Today") to (days == 1), tr("7 days") to (days == 7), tr("30 days") to (days == 30))) { days = listOf(1, 7, 30)[it] }
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("Money received"), style = fig(14, FontWeight.Bold, Tokens.Muted))
                    Text(Money.rupees(cash + upi), style = bric(34))
                    KeyValueRow(tr("Cash"), Money.rupees(cash))
                    KeyValueRow(tr("UPI"), Money.rupees(upi))
                }
            }
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    KeyValueRow(tr("Orders made"), billed.size.toString())
                    KeyValueRow(tr("Bills made"), Money.rupees(billed.sumOf { LaundryMath.amtOf(it) }))
                    if (expenses > 0) KeyValueRow(tr("Expenses"), "− " + Money.rupees(expenses))
                    Divider(Modifier.padding(vertical = 4.dp))
                    KeyValueRow(tr("Baaki with customers (all time)"), Money.rupees(baaki), bold = true, valueColor = Tokens.OrangeText)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Settings: shop details, rates, language, sync state, logout. */
@Composable
fun SettingsScreen(app: AppState) {
    val state by app.graph.store.state.collectAsStateCompat()
    val prefs by app.graph.prefs.data.collectAsStateCompat()
    val syncError by app.graph.lastSyncError.collectAsStateCompat()
    var pickLang by remember { mutableStateOf(false) }
    var loggingOut by remember { mutableStateOf(false) }

    TabScaffold(app, NavTab.SETTINGS) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Settings"), style = bric(24), modifier = Modifier.padding(top = 12.dp))
            SettingRow(tr("Shop details"), state.shop.name) { app.open(Screen.ShopDetails) }
            SettingRow(tr("Rates"), tr("{n} services", "n" to state.services.size)) { app.open(Screen.Rates) }
            SettingRow(tr("Language"), I18n.language.native) { pickLang = !pickLang }
            if (pickLang) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppLanguage.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { l ->
                                PillChip(l.native, I18n.language == l, Modifier.weight(1f)) {
                                    pickLang = false
                                    app.launch { applyLanguage(l); app.graph.prefs.edit { it.copy(language = l.code) } }
                                }
                            }
                        }
                    }
                }
            }
            SettingRow(tr("Plan"), if (prefs.subscriptionActive) tr("Active") else tr("Free · {n} orders", "n" to prefs.freeOrders)) {}
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(tr("Sync"), style = fig(15, FontWeight.Bold))
                    Text(
                        when {
                            app.graph.sync.hasPendingChanges() -> tr("Changes waiting to upload")
                            syncError != null -> tr("Offline — will sync when online")
                            else -> tr("Everything is saved online")
                        },
                        style = fig(13, FontWeight.Medium, Tokens.Muted),
                    )
                }
            }
            Text(tr("Logged in as +91 {phone}", "phone" to (prefs.userPhone ?: "")), style = fig(13, FontWeight.Medium, Tokens.Muted))
            OutlineButton(if (loggingOut) tr("Logging out…") else tr("Log out"), Modifier.fillMaxWidth(), height = 48.dp, border = Tokens.DeleteRed, fg = Tokens.DeleteRed) {
                if (loggingOut) return@OutlineButton
                loggingOut = true
                app.launch {
                    app.graph.auth.logout().onFailure { app.showToast(it.message ?: tr("Couldn't log out")) }
                    loggingOut = false
                }
            }
            Text("MyLaundry iOS · ${Platform.appVersion}", style = fig(12, FontWeight.Medium, Tokens.Faint))
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingRow(title: String, value: String, onClick: () -> Unit) {
    AppCard(Modifier.fillMaxWidth().tap(onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = fig(16, FontWeight.Bold), modifier = Modifier.weight(1f))
            Text(value, style = fig(14, FontWeight.Medium, Tokens.Muted), maxLines = 1)
            Text("  ›", style = fig(18, FontWeight.Bold, Tokens.Faint))
        }
    }
}

/** The shop's name and what its bills carry (phone, address, GSTIN, UPI id). */
@Composable
fun ShopDetailsScreen(app: AppState) {
    val state by app.graph.store.state.collectAsStateCompat()
    val s = state.shop
    var name by remember { mutableStateOf(s.name) }
    var billPhone by remember { mutableStateOf(s.billPhone.ifBlank { s.phone }) }
    var address by remember { mutableStateOf(s.address) }
    var gstin by remember { mutableStateOf(s.gstin) }
    var upi by remember { mutableStateOf(s.upiId) }
    var expressPct by remember { mutableStateOf(s.expressPct.toString()) }
    val gstinBad = gstin.isNotEmpty() && !BillDetails.isGstinValid(gstin)
    val upiBad = upi.isNotEmpty() && !BillDetails.isUpiValid(upi)

    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Shop details"), onBack = { app.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LabeledField(tr("Shop name"), name, { name = it.take(40) }, capitalization = KeyboardCapitalization.Words)
            LabeledField(tr("Phone on bills"), billPhone, { v -> billPhone = v.filter { it.isDigit() }.take(10) }, keyboardType = KeyboardType.Phone, prefix = "+91")
            LabeledField(tr("Address"), address, { address = it.take(120) }, singleLine = false)
            LabeledField(tr("GSTIN (optional)"), gstin, { gstin = BillDetails.cleanGstin(it) }, capitalization = KeyboardCapitalization.Characters)
            if (gstinBad) Text(tr("Check the GSTIN — it has 15 letters and numbers"), style = fig(13, FontWeight.SemiBold, Tokens.ErrorRed))
            LabeledField(tr("UPI id for the pay QR (optional)"), upi, { upi = BillDetails.cleanUpi(it) }, placeholder = "name@okbank")
            if (upiBad) Text(tr("Check the UPI id (like name@okbank)"), style = fig(13, FontWeight.SemiBold, Tokens.ErrorRed))
            LabeledField(tr("Express charge (%)"), expressPct, { v -> expressPct = v.filter { it.isDigit() }.take(3) }, keyboardType = KeyboardType.Number)
            Spacer(Modifier.height(8.dp))
        }
        PrimaryButton(tr("Save"), Modifier.padding(16.dp), enabled = BillDetails.isNameOk(name) && !gstinBad && !upiBad) {
            val f = BillDetails.fieldsOf(s).copy(
                billPhone = billPhone, address = BillDetails.cleanAddress(address), gstin = gstin, upiId = upi,
            )
            app.quiet {
                app.graph.repo.updateShopDetails(name = BillDetails.cleanName(name), details = f)
                app.graph.repo.updateShop(BillDetails.cleanName(name), expressPct.toIntOrNull() ?: s.expressPct)
            }
            app.showToast(tr("Saved"))
            app.back()
        }
    }
}

/** The rate card: each service's prices (per piece, or per kg), add items and services. */
@Composable
fun RatesScreen(app: AppState) {
    val state by app.graph.store.state.collectAsStateCompat()
    var svcId by remember { mutableStateOf(state.services.firstOrNull()?.id ?: "") }
    var newItem by remember { mutableStateOf("") }
    var newPrice by remember { mutableStateOf("") }
    var newService by remember { mutableStateOf("") }
    val s = state.services.firstOrNull { it.id == svcId } ?: state.services.firstOrNull()

    fun save(updated: Service) = app.quiet { app.graph.repo.upsertService(updated) }

    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Rates"), onBack = { app.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.services.take(4).forEach { sv -> PillChip(sv.name, sv.id == s?.id, Modifier.weight(1f)) { svcId = sv.id } }
            }
            if (state.services.size > 4) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.services.drop(4).forEach { sv -> PillChip(sv.name, sv.id == s?.id) { svcId = sv.id } }
            }
            if (s != null) {
                if (s.mode == PricingMode.WEIGHT) {
                    PriceRow(tr("Rate per kg"), s.ratePerKg ?: 0) { save(s.copy(ratePerKg = it)) }
                    PriceRow(tr("Minimum kg"), (s.minKg ?: 0.0).toInt()) { save(s.copy(minKg = it.toDouble())) }
                }
                SectionLabel(if (s.mode == PricingMode.WEIGHT) tr("Prices per piece (optional)") else tr("Prices per piece"))
                s.items.forEachIndexed { i, item ->
                    PriceRow(item.name, item.price ?: 0) { p ->
                        save(s.copy(items = s.items.toMutableList().also { it[i] = item.copy(price = p.takeIf { v -> v > 0 }) }))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FieldBox(newItem, { newItem = it.take(30) }, Modifier.weight(1f), placeholder = tr("New item"), capitalization = KeyboardCapitalization.Words)
                    FieldBox(newPrice, { v -> newPrice = v.filter { it.isDigit() }.take(5) }, Modifier.width(96.dp), prefix = "₹", keyboardType = KeyboardType.Number)
                    Text(tr("Add"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap {
                        if (newItem.isNotBlank() && s.items.none { it.name.equals(newItem.trim(), true) }) {
                            save(s.copy(items = s.items + ServiceItem(newItem.trim(), newPrice.toIntOrNull())))
                            newItem = ""; newPrice = ""
                        }
                    }.padding(8.dp))
                }
                Text(tr("Delete this service"), style = fig(14, FontWeight.Bold, Tokens.DeleteRed), modifier = Modifier.tap {
                    app.run { app.graph.repo.deleteService(s.id) }
                    svcId = state.services.firstOrNull { it.id != s.id }?.id ?: ""
                }.padding(vertical = 6.dp))
            }
            SectionLabel(tr("New service"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FieldBox(newService, { newService = it.take(30) }, Modifier.weight(1f), placeholder = tr("e.g. Shoe cleaning"), capitalization = KeyboardCapitalization.Words)
                Text(tr("Add"), style = fig(15, FontWeight.Bold, Tokens.Blue), modifier = Modifier.tap {
                    if (newService.isNotBlank()) {
                        val id = app.graph.repo.newServiceId()
                        save(Service(id, newService.trim(), PricingMode.PIECE, null, null, null, false, emptyList(), (state.services.maxOfOrNull { it.sortOrder } ?: 0) + 1))
                        svcId = id; newService = ""
                    }
                }.padding(8.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** A name and its ₹ price, saved when the field loses its last edit (each change is saved). */
@Composable
private fun PriceRow(label: String, value: Int, onSave: (Int) -> Unit) {
    var text by remember(label, value) { mutableStateOf(if (value > 0) value.toString() else "") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = fig(15, FontWeight.SemiBold), modifier = Modifier.weight(1f))
        FieldBox(text, { v ->
            text = v.filter { it.isDigit() }.take(5)
            onSave(text.toIntOrNull() ?: 0)
        }, Modifier.width(110.dp), prefix = "₹", keyboardType = KeyboardType.Number, height = 48.dp)
    }
}

/**
 * The free orders are used up and there's no plan. Buying a plan inside the iOS app has to go
 * through Apple's In-App Purchase (not built yet), so this says so and lets the owner check
 * again (a plan bought on Android or the website counts here too).
 */
@Composable
fun OrderLimitScreen(app: AppState) {
    val prefs by app.graph.prefs.data.collectAsStateCompat()
    var checking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Plan needed"), onBack = { app.back() })
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(tr("Your {n} free orders are used", "n" to prefs.freeOrders), style = bric(24))
            Text(tr("Your shop's plan isn't active. Plans can't be bought in the iPhone app yet."), style = fig(15, FontWeight.Medium, Tokens.InkSecondary))
            Text(tr("Your orders, customers and khata are all still here."), style = fig(15, FontWeight.Medium, Tokens.Muted))
            PrimaryButton(if (checking) tr("Checking…") else tr("I have a plan — check again")) {
                checking = true
                app.launch {
                    app.graph.refreshBilling()
                    checking = false
                    if (app.graph.orderAllowed()) { app.back(); app.openNewOrder() } else app.showToast(tr("No active plan found"))
                }
            }
        }
    }
}
