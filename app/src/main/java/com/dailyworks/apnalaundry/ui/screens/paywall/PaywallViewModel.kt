package com.dailyworks.apnalaundry.ui.screens.paywall

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.analytics.MetaEvents
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.billing.BillingRepository
import com.dailyworks.apnalaundry.data.billing.BillingStatus
import com.dailyworks.apnalaundry.data.billing.CheckoutBridge
import com.dailyworks.apnalaundry.data.billing.CheckoutResult
import com.dailyworks.apnalaundry.data.billing.PaywallConfig
import com.dailyworks.apnalaundry.data.billing.RazorpayCheckout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// CHECKING: Checkout closed without a success, and we ask the server whether the money arrived anyway.
enum class PaywallStage { PLANS, WAITING, CHECKING, DONE }
enum class PaywallPlan { ANNUAL, MONTHLY }

internal fun String.toPaywallPlan(): PaywallPlan? = when (lowercase()) {
    "annual", "yearly" -> PaywallPlan.ANNUAL
    "monthly" -> PaywallPlan.MONTHLY
    else -> null
}

data class PaywallUiState(
    val status: BillingStatus? = null,
    val loaded: Boolean = false, // true once a /status attempt resolves (ok or failed)
    // The last check failed even after retrying (status keeps its last good value).
    val failed: Boolean = false,
    val stage: PaywallStage = PaywallStage.PLANS,
    val plan: PaywallPlan = PaywallPlan.ANNUAL,
    // The owner tapped a plan card — the server's default no longer overrides it.
    val planPicked: Boolean = false,
    // The plan the SERVER put on the subscription — analytics use this, never
    // the local pick.
    val purchasedPlan: String? = null,
    val busy: Boolean = false,
    // English (texts marked with i18n); the screen shows it through tr() — the
    // same text goes to analytics.
    val error: String? = null,
    // Razorpay Checkout came back without paying (failed, cancelled or Back), and the
    // server has no payment either — show the "try again" sheet over the plans.
    val retrySheet: Boolean = false,
) {
    val hasActive: Boolean get() = status?.hasActiveSubscription == true
    // Cancelled, still inside the period it paid for.
    val inGrace: Boolean get() = status?.inCancelGrace == true
    val annualAmount: Int get() = status?.plans?.annual?.amount ?: 499900
    val monthlyAmount: Int get() = status?.plans?.monthly?.amount ?: 49900
    val trialAmount: Int get() = status?.plans?.trial?.amount ?: 200

    // The server offers Monthly only (new shops on 1.0.12+: ₹199, no Yearly).
    val monthlyOnly: Boolean get() = status?.monthlyOnly == true
    // The server-set paywall (1.0.13+): plans, pre-selected plan, trial days.
    val config: PaywallConfig? get() = status?.paywall?.takeIf { it.plans.isNotEmpty() }
    /** The plans on offer, in the server's order: its config, else Monthly-only, else both. */
    val offeredPlans: List<PaywallPlan> get() = config?.plans?.mapNotNull { it.toPaywallPlan() }?.takeIf { it.isNotEmpty() }
        ?: if (monthlyOnly) listOf(PaywallPlan.MONTHLY) else listOf(PaywallPlan.ANNUAL, PaywallPlan.MONTHLY)
    // The dark video paywall: the server's config, or the legacy Monthly-only offer.
    val videoDesign: Boolean get() = config != null || monthlyOnly
    val videoUrl: String? get() = status?.paywallVideoUrl?.takeIf { it.isNotBlank() }
    /** The plan Pay buys: the only one offered, else the owner's pick. */
    val effectivePlan: PaywallPlan get() = offeredPlans.singleOrNull() ?: plan

    // No ₹2 trial on Android, except where the server offers it (the paywall
    // test: ₹2 today, the plan after [trialDays]). Everyone else is charged the
    // plan in full today (see OrderLimitGate). A config with 0 trial days = upfront.
    val hasTrial: Boolean get() = status?.trialOffered == true && (status.plans.trial.amount) > 0 && config?.trialDays != 0
    val trialDays: Int get() = config?.trialDays?.takeIf { it > 0 } ?: status?.trialDays ?: 7

    // Only an active subscription, or a cancelled one still in the period it
    // paid for, gets in: not "unconfigured", not "not due".
    // (No status at all is undecided; the gate falls back to the local cache.)
    val shouldHardGate: Boolean get() = status != null && !status.hasAccess
}

/**
 * Drives the paywall: loads billing status, creates the subscription, hands it to
 * Razorpay Standard Checkout (which owns the UPI AutoPay approval UI), then
 * waits for the server webhook to confirm activation. A Checkout that ends
 * without a success is checked with the server first ([PaywallStage.CHECKING]), and
 * opens [PaywallUiState.retrySheet] only if no plan is active; other failures surface as
 * [PaywallUiState.error] back on the plans screen.
 */
class PaywallViewModel(
    private val repo: BillingRepository,
    private val bridge: CheckoutBridge,
    private val prefs: Prefs,
) : ViewModel() {

    private val _ui = MutableStateFlow(PaywallUiState())
    val ui: StateFlow<PaywallUiState> = _ui

    private var shownTracked = false
    private var shownAt = 0L
    private var closedTracked = false

    // More than one PaywallViewModel can exist (gate, Settings → Subscription)
    // and all collect the shared CheckoutBridge — only the instance that
    // actually launched Checkout may react to a result.
    private var awaitingCheckout = false

    // The subscription currently open in Checkout, for the Meta events.
    private var checkoutSubscriptionId: String? = null
    private var checkoutChargePaise = 0

    init {
        refresh()
        viewModelScope.launch {
            bridge.results.collect { result ->
                if (!awaitingCheckout) return@collect
                awaitingCheckout = false
                when (result) {
                    is CheckoutResult.Success -> {
                        MetaEvents.subscriptionSuccessful(
                            checkoutSubscriptionId, purchasedOrSelected(), checkoutChargePaise,
                        )
                        onCheckoutApproved()
                    }
                    is CheckoutResult.Failure -> checkBeforeFailing(result)
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            // Before the first good status, go back to "not loaded" so the gate
            // shows its loader while this attempt (with retries) is in flight.
            if (_ui.value.status == null) _ui.value = _ui.value.copy(loaded = false, failed = false)
            val status = repo.statusWithRetry()
            _ui.value = withServerDefault(_ui.value.copy(status = status ?: _ui.value.status, loaded = true, failed = status == null))
        }
    }

    /** Pre-selects the server's default plan (its config) until the owner taps one. */
    private fun withServerDefault(s: PaywallUiState): PaywallUiState {
        // A deep link's ?plan= (mylaundry://subscription?plan=annual) picks that plan when it is offered.
        val wanted = com.dailyworks.apnalaundry.push.DeepLinks.takePlanHint()?.toPaywallPlan()
        if (wanted != null && wanted in s.offeredPlans) return s.copy(plan = wanted, planPicked = true)
        val default = s.config?.defaultPlan?.toPaywallPlan() ?: return s
        return if (s.planPicked || default !in s.offeredPlans) s else s.copy(plan = default)
    }

    /**
     * "Paywall Shown", once per paywall. Called by [PaywallScreen] when the plans
     * are on screen — not from [refresh], which also runs for Settings' status row.
     */
    fun trackShown(from: String, orderCount: Int) {
        if (shownTracked) return
        shownTracked = true
        shownAt = System.currentTimeMillis()
        val s = _ui.value
        Analytics.paywallShown(
            from = from, defaultPlan = s.effectivePlan.arg, orderCount = orderCount,
            amount = if (s.effectivePlan == PaywallPlan.ANNUAL) s.annualAmount else s.monthlyAmount,
            trial = s.hasTrial, video = s.videoDesign && s.videoUrl != null,
        )
    }

    /** "Paywall Closed", once: the ✕ or Back on a paywall whose plans were shown. how: close_button | back. */
    fun trackClosed(from: String, how: String) {
        if (!shownTracked || closedTracked) return
        closedTracked = true
        Analytics.paywallClosed(from, how, (System.currentTimeMillis() - shownAt) / 1000)
    }

    fun selectPlan(plan: PaywallPlan) { _ui.value = _ui.value.copy(plan = plan, planPicked = true) }

    // The one-time page was opened: re-check billing when the app comes back.
    private var payOnceOpened = false

    /**
     * "Pay once — no AutoPay": opens the website's one-time page for this owner (a year at the
     * yearly price, no mandate). [from]: why the paywall opened ("Paywall One Time Tapped").
     */
    fun openPayOnce(context: Context, from: String) {
        Analytics.paywallOneTimeTapped(from, _ui.value.annualAmount)
        viewModelScope.launch {
            val id = runCatching { prefs.userId.first() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@launch
            payOnceOpened = true
            openInBrowser(context, PAY_ONCE_URL + Uri.encode(id))
        }
    }

    /**
     * Back in the app after the one-time page: fetch billing again (status() also saves it,
     * as OrderLimitGate's billing.refreshSaved() does). Paid → [PaywallStage.DONE], so the gate
     * lets the owner through; not yet → the plans stay, and the next return checks again.
     */
    fun recheckAfterPayOnce() {
        if (!payOnceOpened) return
        viewModelScope.launch {
            val status = repo.statusWithRetry(retries = 1) ?: return@launch
            _ui.value = withServerDefault(_ui.value.copy(status = status, loaded = true, failed = false))
            if (status.hasAccess) {
                payOnceOpened = false
                _ui.value = _ui.value.copy(stage = PaywallStage.DONE, busy = false, retrySheet = false)
            }
        }
    }

    /** Create the subscription and open Razorpay Checkout for the mandate. */
    fun pay(activity: Activity) {
        val s = _ui.value
        if (s.busy) return
        _ui.value = s.copy(busy = true, error = null, retrySheet = false)
        // The user's chosen plan; the ₹2 trial is layered on top of it. The
        // server prices it from its own table (never trusts the client for money).
        val planArg = s.effectivePlan.arg
        Analytics.planSelected(planArg)
        viewModelScope.launch {
            try {
                val res = repo.subscribe(planArg, trial = s.hasTrial)
                if (!res.success || res.subscriptionId == null || res.keyId == null) {
                    throw IllegalStateException(res.message ?: i18n("Could not start subscription"))
                }
                // Checkout must match what the screen showed: no ₹2 trial unless this
                // screen offered one (a server without the no-trial change would still
                // add it), and a trial screen needs the server to have added it.
                if ((res.trialAmount > 0) != s.hasTrial) throw IllegalStateException(i18n("Could not start your plan. Please try again later."))
                // The server decides the real plan (never trust the client for money).
                _ui.value = _ui.value.copy(purchasedPlan = res.plan)
                Analytics.checkoutStarted(res.plan, res.amount, res.trialAmount)
                val contact = runCatching { prefs.userPhone.first() }.getOrNull()
                // What this approval charges now: the ₹2 trial, else the plan amount.
                checkoutSubscriptionId = res.subscriptionId
                checkoutChargePaise = if (res.trialAmount > 0) res.trialAmount else res.amount
                MetaEvents.subscriptionInitiated(res.subscriptionId, res.plan, checkoutChargePaise)
                awaitingCheckout = true
                RazorpayCheckout.launch(activity, res, contact = contact, email = null)
            } catch (e: Exception) {
                onCheckoutFailed(0, e.message)
                // e.g. ALREADY_SUBSCRIBED from another device — refetch so the
                // active state renders instead of a broken Pay button.
                refresh()
            }
        }
    }

    /** Retry sheet CTA: open Checkout again — on [plan] (a failed Yearly may switch to Monthly). */
    fun retry(activity: Activity, plan: PaywallPlan) {
        val from = _ui.value.effectivePlan
        Analytics.paymentRetryTapped(plan.arg, switchedFrom = if (plan != from) from.arg else null)
        _ui.value = _ui.value.copy(retrySheet = false, plan = plan)
        pay(activity)
    }

    fun dismissRetry() {
        Analytics.paymentRetryDismissed(_ui.value.effectivePlan.arg)
        _ui.value = _ui.value.copy(retrySheet = false)
    }

    private val PaywallPlan.arg get() = if (this == PaywallPlan.ANNUAL) "annual" else "monthly"

    /** Cancel the active subscription, then refetch status. */
    fun cancel() {
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                Analytics.subscriptionCancelRequested(_ui.value.status?.subscription?.plan ?: "monthly")
                val res = repo.cancel()
                if (!res.success) throw IllegalStateException(res.message ?: i18n("Could not cancel"))
                val status = runCatching { repo.status() }.getOrNull()
                _ui.value = _ui.value.copy(status = status ?: _ui.value.status, busy = false)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(busy = false, error = e.message ?: i18n("Could not cancel — try again"))
            }
        }
    }

    private fun purchasedOrSelected(): String =
        _ui.value.purchasedPlan ?: _ui.value.effectivePlan.name.lowercase()

    private var pollJob: kotlinx.coroutines.Job? = null

    /** Waiting screen escape: stop confirming and go back to the plans. */
    fun backToPlans() {
        pollJob?.cancel()
        pollJob = null
        _ui.value = _ui.value.copy(stage = PaywallStage.PLANS, busy = false)
        refresh()
    }

    private fun onCheckoutApproved() {
        _ui.value = _ui.value.copy(stage = PaywallStage.WAITING)
        pollJob = viewModelScope.launch {
            val status = repo.pollUntilActive()
            if (status?.hasActiveSubscription == true) {
                Analytics.checkoutSucceeded(purchasedOrSelected())
                _ui.value = _ui.value.copy(status = status, stage = PaywallStage.DONE, busy = false)
            } else {
                // Approved on-device but not yet confirmed — let the user re-check.
                Analytics.checkoutUnconfirmed(purchasedOrSelected())
                _ui.value = _ui.value.copy(
                    stage = PaywallStage.PLANS, busy = false,
                    error = i18n("Payment is processing. If it was approved, pull to refresh in a moment."),
                )
            }
        }
    }

    /**
     * Checkout says "failed" or "cancelled": that is not proof that nothing was paid. Ask the
     * server for up to 10 seconds; active → through, like a success; else the "try again" sheet.
     */
    private suspend fun checkBeforeFailing(result: CheckoutResult.Failure) {
        _ui.value = _ui.value.copy(stage = PaywallStage.CHECKING, error = null)
        val status = repo.activeAfterCheckout()
        if (status != null) {
            MetaEvents.subscriptionSuccessful(checkoutSubscriptionId, purchasedOrSelected(), checkoutChargePaise)
            Analytics.checkoutSucceeded(purchasedOrSelected())
            _ui.value = _ui.value.copy(status = status, stage = PaywallStage.DONE, busy = false)
            return
        }
        MetaEvents.subscriptionFailed(
            checkoutSubscriptionId, purchasedOrSelected(),
            result.description?.takeIf { it.isNotBlank() } ?: "code_${result.code}",
        )
        onCheckoutFailed(result.code, result.description)
        // Razorpay's cancel code is 0 (Checkout.PAYMENT_CANCELED).
        Analytics.paymentRetryShown(_ui.value.effectivePlan.arg, if (result.code == 0) "cancelled" else "failed")
        _ui.value = _ui.value.copy(error = null, retrySheet = true)
    }

    private fun onCheckoutFailed(code: Int, description: String?) {
        val msg = description?.takeIf { it.isNotBlank() } ?: i18n("Payment was not completed")
        Analytics.checkoutFailed(purchasedOrSelected(), msg)
        _ui.value = _ui.value.copy(stage = PaywallStage.PLANS, busy = false, error = msg)
    }
}
