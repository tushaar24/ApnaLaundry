package com.dailyworks.apnalaundry.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dailyworks.apnalaundry.AppGraph
import com.dailyworks.apnalaundry.data.CmdResult
import com.dailyworks.apnalaundry.data.local.StoreData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The screens. The four tabs sit at the bottom of the stack; detail screens go on top. */
sealed interface Screen {
    data object Orders : Screen
    data object Customers : Screen
    data object Earnings : Screen
    data object Settings : Screen
    data class NewOrder(val editId: Int? = null, val custId: String? = null) : Screen
    data class OrderDetail(val id: Int) : Screen
    data class CustomerDetail(val id: String) : Screen
    data object Rates : Screen
    data object ShopDetails : Screen
    data object OrderLimit : Screen
}

val TABS = listOf(Screen.Orders, Screen.Customers, Screen.Earnings, Screen.Settings)

data class Toast(val text: String, val undo: StoreData?, val wa: String?)

/**
 * The UI's state holder (the Android app's ShopViewModel + AppNavigator, trimmed): the
 * screen stack, the toast, and every command a screen runs — each one changes the local data
 * and asks for a sync.
 */
@Stable
class AppState(val graph: AppGraph) {
    /** Screen work (on the main thread: it changes what's on screen). */
    val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Runs [block] for a screen; a failure shows as a toast instead of crashing. */
    fun launch(block: suspend () -> Unit) {
        ui.launch { runCatching { block() }.onFailure { showToast(it.message ?: "Something went wrong") } }
    }

    val stack = mutableStateListOf<Screen>(Screen.Orders)
    val current: Screen get() = stack.last()

    var toast by mutableStateOf<Toast?>(null)
        private set
    private var toastJob: Job? = null

    fun open(s: Screen) {
        if (stack.last() == s) return
        stack.add(s)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun selectTab(tab: Screen) {
        stack.clear(); stack.add(tab)
    }

    /** Opens New order — or the "free orders used" screen when there's no plan and none left. */
    fun openNewOrder(custId: String? = null) {
        if (graph.orderAllowed()) open(Screen.NewOrder(custId = custId)) else open(Screen.OrderLimit)
    }

    fun showToast(text: String, undo: StoreData? = null, wa: String? = null) {
        toast = Toast(text, undo, wa)
        toastJob?.cancel()
        toastJob = ui.launch { delay(if (undo != null || wa != null) 6_000 else 3_500); toast = null }
    }

    fun dismissToast() { toast = null; toastJob?.cancel() }

    /** Runs a command: toast with Undo, then a sync soon. */
    fun run(cmd: suspend () -> CmdResult) {
        ui.launch {
            val r = runCatching { cmd() }.getOrElse { CmdResult(it.message ?: "Something went wrong") }
            showToast(r.toast, r.undo, r.wa)
            graph.requestSync()
        }
    }

    /** A change with no toast (rates, shop details). */
    fun quiet(cmd: suspend () -> Unit) {
        ui.launch { runCatching { cmd() }; graph.requestSync() }
    }

    fun undo() {
        val u = toast?.undo ?: return
        dismissToast()
        ui.launch { graph.repo.restore(u); graph.requestSync() }
    }
}
