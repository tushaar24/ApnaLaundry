package com.dailyworks.apnalaundry.ui.screens.paywall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

// Paywall test (Android, 2026-10-14): server-decided groups for brand-new accounts. iOS
// can't sell plans in the app, so neither gate draws anything here: same signatures, pass-through.
const val PAYWALL_HARD_TRIAL = "hard_trial"
const val PAYWALL_FREE1 = "free1"

/** Android: the no-close paywall after login. iOS: never blocks — [onUnblocked] right away. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun HardTrialGate(active: Boolean, pending: Boolean, onUnblocked: () -> Unit) {
    LaunchedEffect(active) { onUnblocked() }
}

/** Android: the paywall once after the first order. iOS: nothing. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun FirstOrderPaywall(eligible: Boolean, onMainScreen: Boolean) {}
