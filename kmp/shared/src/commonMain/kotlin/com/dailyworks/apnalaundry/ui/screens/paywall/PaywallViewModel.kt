package com.dailyworks.apnalaundry.ui.screens.paywall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyworks.apnalaundry.AppGraph
import com.dailyworks.apnalaundry.data.billing.BillingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * iOS port: plans can't be bought in the iPhone app (App Store rule 3.1.1), so there's no
 * checkout here — only the plan / free-order state from GET /billing/status (a plan bought
 * on Android or the website counts). [PaywallUiState.status] keeps the last good answer.
 */
data class PaywallUiState(
    val status: BillingStatus? = null,
    /** true once a /status attempt resolves (ok or failed). */
    val loaded: Boolean = false,
    /** The last check failed (status keeps its last good value). */
    val failed: Boolean = false,
    /** A check is running ("I have a plan — check again"). */
    val busy: Boolean = false,
    /** A check found no plan — "No plan found on this number yet." (English; shown through tr()). */
    val error: String? = null,
) {
    val hasActive: Boolean get() = status?.hasActiveSubscription == true
    /** Cancelled, still inside the period it paid for. */
    val inGrace: Boolean get() = status?.inCancelGrace == true
    val hasAccess: Boolean get() = status?.hasAccess == true
}

class PaywallViewModel(private val graph: AppGraph) : ViewModel() {
    private val _ui = MutableStateFlow(PaywallUiState())
    val ui: StateFlow<PaywallUiState> = _ui

    init { refresh() }

    /** Reads the plan from the server and saves it for the order limit (as AppGraph.refreshBilling). */
    fun refresh() {
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, error = null)
        viewModelScope.launch {
            val s = runCatching { graph.syncApi.billingStatus() }.getOrNull()?.takeIf { it.success }
            if (s != null) graph.prefs.edit { it.copy(subscriptionActive = s.hasAccess, freeOrders = s.freeOrders) }
            _ui.value = _ui.value.copy(
                status = s ?: _ui.value.status,
                loaded = true,
                failed = s == null,
                busy = false,
            )
        }
    }

    /** "I have a plan — check again": refresh, and say so when there's still none. */
    fun checkAgain() {
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, error = null)
        viewModelScope.launch {
            val s = runCatching { graph.syncApi.billingStatus() }.getOrNull()?.takeIf { it.success }
            if (s != null) graph.prefs.edit { it.copy(subscriptionActive = s.hasAccess, freeOrders = s.freeOrders) }
            _ui.value = _ui.value.copy(
                status = s ?: _ui.value.status,
                loaded = true,
                failed = s == null,
                busy = false,
                error = when {
                    s == null -> NO_INTERNET
                    !s.hasAccess -> NO_PLAN
                    else -> null
                },
            )
        }
    }

    companion object {
        internal val NO_PLAN = com.dailyworks.apnalaundry.core.i18n("No plan found on this number yet.")
        internal val NO_INTERNET = com.dailyworks.apnalaundry.core.i18n("Can't check your subscription — check your internet and try again.")
    }
}
