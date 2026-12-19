package com.dailyworks.apnalaundry.ui.screens.login

import androidx.compose.runtime.Composable

// iOS port: no Google Phone Number Hint and no SMS User Consent. The server sends the
// OTP SMS; the OTP field's NumberPassword keyboard lets iOS offer the code from Messages.
// Kept as no-ops with the Android signatures.

/** Android's SIM number picker: nothing on iOS (the returned launcher does nothing). */
@Composable
fun rememberPhoneHint(onPicked: (String) -> Unit): () -> Unit = {}

/** Android's SMS User Consent: nothing on iOS. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun SmsOtpConsent(key: Any, onCode: (String) -> Unit) {}
