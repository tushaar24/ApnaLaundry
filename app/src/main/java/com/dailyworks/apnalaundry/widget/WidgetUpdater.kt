package com.dailyworks.apnalaundry.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.sync.SyncScheduler
import com.dailyworks.apnalaundry.domain.LaundryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Keeps the home screen widget ([TodayWidget]) up to date, and adds it. While the app is on screen nobody sees the
 * widget, so it is redrawn when the app is left, and after that on every change the background sync brings.
 */
class WidgetUpdater(
    private val context: Context,
    private val repo: LaundryRepository,
    private val prefs: Prefs,
    private val shops: ShopDirectory,
    private val sync: SyncScheduler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manager: AppWidgetManager? get() = AppWidgetManager.getInstance(context) // null on phones without widgets
    private val name = ComponentName(context, TodayWidget::class.java)

    private val _placed = MutableStateFlow(false)
    /** At least one is on the home screen. */
    val placed: StateFlow<Boolean> = _placed
    private val _justAdded = MutableStateFlow(false)
    /** The phone said that the widget the owner added from the app is there: shown once. */
    val justAdded: StateFlow<Boolean> = _justAdded
    private val appOpen = MutableStateFlow(false)

    /** App start, whatever started it. */
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start() {
        look()
        scope.launch {
            // Once the new Ask is on for this owner the widget is in the phone's list, and stays there: taking it
            // out again would remove it from their home screen.
            combine(prefs.loggedIn, prefs.askServer) { a, b -> a && b }.first { it }
            turnOn()
        }
        scope.launch {
            combine(_placed, appOpen) { placed, open -> placed && !open }
                .flatMapLatest { if (it) day() else emptyFlow() }
                .debounce(500)
                .collect { show(it) }
        }
    }

    fun onForeground() { appOpen.value = true; look() }
    fun onBackground() { appOpen.value = false }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun day(): Flow<WidgetDay> = combine(prefs.loggedIn, prefs.setupDone) { a, b -> a && b }.flatMapLatest { open ->
        if (!open) flowOf(WidgetDay(closed = true))
        // Also after a sync that changed nothing: the widget says when it last looked.
        else combine(repo.state, prefs.assistantOn, shops.activeRef, prefs.lastSyncCheckpoint) { s: LaundryState, ask, shop, _ -> WidgetDay.of(s, ask = ask && shop.staff == null) }
    }

    /** Drawn now (the phone asked). [fetch]: also look for changes made elsewhere; they redraw it when they arrive. */
    suspend fun draw(fetch: Boolean) {
        if (fetch && prefs.loggedIn.first()) sync.requestSync()
        show(day().first())
    }

    private fun show(day: WidgetDay) {
        val m = manager ?: return
        runCatching { m.getAppWidgetIds(name).forEach { id -> m.updateAppWidget(id, WidgetViews.build(context, day, m.getAppWidgetOptions(id))) } }
    }

    /** Is one on the home screen? */
    fun look() { _placed.value = runCatching { manager?.getAppWidgetIds(name)?.isNotEmpty() == true }.getOrDefault(false) }

    private fun turnOn() {
        val pm = context.packageManager
        if (pm.getComponentEnabledSetting(name) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return
        runCatching { pm.setComponentEnabledSetting(name, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP) }
    }

    // ---------- adding it from the app ----------

    /** The phone can ask "Add to home screen?" itself (Android 8+, most home screens); else the steps by hand. */
    val canAsk: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && runCatching { manager?.isRequestPinAppWidgetSupported == true }.getOrDefault(false)

    /** The phone's own "Add to home screen?", with the widget as it will look. False: it can't; show the steps. */
    suspend fun ask(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !canAsk) return false
        turnOn()
        val extras = Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, WidgetViews.fitted(context, day().first(), 320, 160)) }
        val told = PendingIntent.getBroadcast(
            context, 1, Intent(TodayWidget.ADDED).setComponent(name),
            // The phone writes the widget's id into it, so it may not be immutable.
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
        )
        return runCatching { manager?.requestPinAppWidget(name, extras, told) == true }.getOrDefault(false)
    }

    internal fun added() { look(); _justAdded.value = true }
    fun addedSeen() { _justAdded.value = false }
}
