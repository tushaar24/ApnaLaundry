package com.dailyworks.apnalaundry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.AppGraph
import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.PhoneInput
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.AuthRepository
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.SeedData
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.LabeledField
import com.dailyworks.apnalaundry.ui.components.PrimaryButton
import com.dailyworks.apnalaundry.ui.components.bric
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.theme.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** First open: the app's language (before login, like the Android app). */
@Composable
fun LanguageScreen(onPick: (AppLanguage) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("MyLaundry", style = bric(34, color = Tokens.Blue))
        Text("Choose your language · अपनी भाषा चुनें", style = fig(16, FontWeight.SemiBold, Tokens.InkSecondary))
        Spacer(Modifier.height(8.dp))
        AppLanguage.entries.forEach { l ->
            AppCard(Modifier.fillMaxWidth().tap { onPick(l) }) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(l.native, style = fig(18, FontWeight.Bold))
                    if (l != AppLanguage.EN) Text(l.english, style = fig(13, FontWeight.Medium, Tokens.Muted))
                }
            }
        }
    }
}

/**
 * Phone → OTP. The server sends the SMS (app-review numbers 10000000xx get no SMS: their
 * OTP is 10000 + the last digit). A login returns what comes next (home, setup, or wait for
 * the shop to download).
 */
@Composable
fun LoginScreen(graph: AppGraph, onLoggedIn: (AuthRepository.LoginOutcome) -> Unit) {
    var phone by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var challenge by remember { mutableStateOf<AuthRepository.Challenge?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(Platform.nowMs()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(challenge) { while (challenge != null) { now = Platform.nowMs(); delay(1_000) } }

    fun send() {
        busy = true; error = null
        scope.launch {
            graph.auth.requestOtp(phone)
                .onSuccess { challenge = it; otp = "" }
                .onFailure { error = tr(it.message ?: "Couldn't send OTP — try again") }
            busy = false
        }
    }

    fun verify() {
        val ch = challenge ?: return
        busy = true; error = null
        scope.launch {
            graph.auth.verifyOtp(ch, otp)
                .onSuccess { onLoggedIn(it) }
                .onFailure { e ->
                    val left = (e as? AuthRepository.AuthException)?.attemptsRemaining
                    error = tr(e.message ?: "Verification failed — try again") +
                        (if (left != null) " · " + tr("{n} tries left", "n" to left) else "")
                }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
        Box(Modifier.fillMaxWidth().background(Tokens.Blue).padding(24.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(24.dp))
                Text("MyLaundry", style = bric(34, color = Tokens.OnDark))
                Text(tr("Orders, bills and khata for your laundry"), style = fig(16, FontWeight.SemiBold, Tokens.OnBlueMuted))
            }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val ch = challenge
            if (ch == null) {
                Text(tr("Your mobile number"), style = bric(22))
                FieldBox(
                    phone, { phone = PhoneInput.normalize(it, phone) }, Modifier.fillMaxWidth(),
                    placeholder = "98765 43210", prefix = "+91", keyboardType = KeyboardType.Phone,
                )
                PrimaryButton(if (busy) tr("Sending…") else tr("Get OTP"), enabled = !busy && PhoneInput.isValid(phone)) { send() }
            } else {
                Text(tr("Enter the OTP"), style = bric(22))
                Text(tr("Sent to +91 {phone}", "phone" to ch.phone), style = fig(15, FontWeight.Medium, Tokens.Muted))
                FieldBox(
                    otp, { v -> otp = v.filter { it.isDigit() }.take(6) }, Modifier.fillMaxWidth(),
                    placeholder = "••••••", keyboardType = KeyboardType.NumberPassword, textAlign = TextAlign.Center,
                )
                PrimaryButton(if (busy) tr("Checking…") else tr("Verify"), enabled = !busy && otp.length >= 4) { verify() }
                val wait = ((ch.nextSendAtMs - now) / 1000).coerceAtLeast(0)
                Text(
                    if (wait > 0) tr("Resend OTP in {s}s", "s" to wait) else tr("Resend OTP"),
                    style = fig(15, FontWeight.Bold, if (wait > 0) Tokens.Faint else Tokens.Blue),
                    modifier = Modifier.tap(enabled = wait == 0L && !busy) { send() }.padding(vertical = 8.dp),
                )
                Text(
                    tr("Change number"), style = fig(15, FontWeight.Bold, Tokens.Blue),
                    modifier = Modifier.tap { challenge = null; error = null }.padding(vertical = 4.dp),
                )
            }
            error?.let { Text(it, style = fig(14, FontWeight.SemiBold, Tokens.ErrorRed)) }
        }
    }
}

/** An existing account whose shop didn't come down at login (offline): never the sample shop. */
@Composable
fun WaitForShopScreen(graph: AppGraph, onDone: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        if (graph.auth.finishShopDownload() != null) onDone() else failed = true
    }
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (!failed) {
            CircularProgressIndicator(color = Tokens.Blue)
            Spacer(Modifier.height(16.dp))
            Text(tr("Loading your shop…"), style = fig(16, FontWeight.SemiBold))
        } else {
            Text(tr("Couldn't load your shop — check internet"), style = fig(16, FontWeight.SemiBold), textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            PrimaryButton(tr("Try again")) { attempt++ }
        }
    }
}

/**
 * A new shop's setup: its name (and the number on its bills). The rate card starts from the
 * same sample services as the Android app; the owner changes prices from Settings → Rates.
 */
@Composable
fun SetupScreen(graph: AppGraph, onDone: () -> Unit) {
    val state by graph.store.state.collectAsStateCompat()
    var name by remember { mutableStateOf(if (SeedData.isDefaultShopName(state.shop.name)) "" else state.shop.name) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(16.dp))
        Text(tr("Set up your shop"), style = bric(28))
        Text(tr("Your shop's name goes on every bill."), style = fig(15, FontWeight.Medium, Tokens.Muted))
        LabeledField(tr("Shop name"), name, { name = it.take(40) }, placeholder = tr("e.g. Sharma Dry Cleaners"), capitalization = KeyboardCapitalization.Words)
        AppCard(Modifier.fillMaxWidth(), bg = Tokens.BlueLight, borderColor = Tokens.BlueBorder) {
            Text(
                tr("Your rate list starts with common services (Wash & Fold, Wash & Iron, Iron, Dry Cleaning). Change prices any time in Settings → Rates."),
                style = fig(14, FontWeight.Medium, Tokens.BlueText), modifier = Modifier.padding(14.dp),
            )
        }
        PrimaryButton(tr("Start"), enabled = BillDetails.isNameOk(name)) {
            scope.launch {
                graph.repo.updateShopDetails(name = BillDetails.cleanName(name))
                graph.repo.setOnboardingStep("done")
                graph.requestSync()
                onDone()
            }
        }
        Box(Modifier.rounded(1.dp))
    }
}
