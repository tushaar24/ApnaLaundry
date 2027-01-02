package com.dailyworks.apnalaundry.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.dailyworks.apnalaundry.MainActivity
import com.dailyworks.apnalaundry.R
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.domain.DayWork
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.ui.Selectors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The home screen widget (1.0.38, Tushar 2 Jan 2027): today's orders, pickups and deliveries, what to do next, and a
 * mic that opens Ask already listening. No amounts on it: anyone who picks up the phone sees a home screen.
 *
 * Android calls this when a widget is placed, resized, removed, and once an hour; [WidgetUpdater] redraws it whenever
 * the orders change. What it says comes from the phone's own database, so it is right without internet too.
 */
class TodayWidget : AppWidgetProvider(), KoinComponent {
    private val updater: WidgetUpdater by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ADDED) { updater.added(); return }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(sync = true)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = redraw(sync = false)
    override fun onEnabled(context: Context) { updater.look(); Analytics.widgetPlaced(true) }
    override fun onDisabled(context: Context) { updater.look(); Analytics.widgetPlaced(false) }

    /** Keeps the process until the widget is drawn (a broadcast may take 10 seconds). */
    private fun redraw(sync: Boolean) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { withTimeoutOrNull(8_000) { updater.draw(sync) } } finally { runCatching { pending?.finish() } }
        }
    }

    companion object { const val ADDED = "com.dailyworks.apnalaundry.WIDGET_ADDED" }
}

/** What the widget says. */
data class WidgetDay(
    /** Nobody is logged in, or the shop isn't set up: the widget only opens the app. */
    val closed: Boolean = false,
    val shop: String = "",
    val today: String = "",
    val at: String = "",
    val orders: Int = 0,
    val pickups: Int = 0,
    val give: Int = 0,
    val late: Int = 0,
    val jobs: List<Row> = emptyList(),
    /** Ask is there for this shop; without it the blue bar is "New order". */
    val ask: Boolean = false,
) {
    data class Row(val orderId: Int, val title: String, val line: String, val pill: String, val look: Look, val pickup: Boolean)
    enum class Look { LATE, READY, PLAIN }

    val allDone get() = pickups == 0 && give == 0

    companion object {
        const val MAX_ROWS = 6

        fun of(state: LaundryState, ask: Boolean, today: String = AppDate.TODAY, now: String = AppDate.nowText()): WidgetDay {
            val names = state.customers.associateBy { it.id }
            return WidgetDay(
                shop = state.shop.name, today = today, at = now, ask = ask,
                orders = DayWork.taken(state.orders, today),
                pickups = DayWork.todo(state.orders, pickup = true, today, today),
                give = DayWork.todo(state.orders, pickup = false, today, today),
                late = DayWork.late(state.orders, today),
                jobs = DayWork.jobs(state.orders, MAX_ROWS, today).map { j ->
                    val o = j.order
                    val date = if (j.pickup) o.pickupDate else o.deliveryDate
                    val time = if (j.pickup) o.pickupTime else o.deliveryTime
                    Row(
                        orderId = o.id, pickup = j.pickup,
                        title = (names[o.custId] ?: Selectors.customer(state, o.custId)).name,
                        line = listOf(
                            "#${o.no()}", Selectors.itemsLabel(o),
                            when {
                                j.late -> AppDate.short(date, today)
                                time.isNotBlank() -> time
                                j.pickup && o.pickup == Route.HOME -> tr("Home pickup")
                                !j.pickup && o.delivery == Route.HOME -> tr("Home delivery")
                                else -> ""
                            },
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        pill = when {
                            j.late -> tr("Late")
                            j.pickup -> tr("To pick up")
                            o.status == OrderStatus.READY -> tr("Ready")
                            else -> tr("Not ready")
                        },
                        look = when { j.late -> Look.LATE; !j.pickup && o.status == OrderStatus.READY -> Look.READY; else -> Look.PLAIN },
                    )
                },
            )
        }
    }
}

/** The widget's pictures: one for each size a home screen may give it. */
object WidgetViews {
    /** What a size has room for. */
    private enum class Kind { LINE, SMALL, DAY }
    private data class Size(val width: Int, val height: Int, val kind: Kind, val head: Boolean = false, val rows: Int = 0)

    /** From small to large, in dp; with a large system font the texts need more height. */
    private fun sizes(fontScale: Float): List<Size> {
        val numbers = (30 * 1.2f + 13 * 1.25f).times(fontScale.coerceAtLeast(1f)).toInt().coerceAtLeast(52)
        val medium = 28 + numbers + 56
        return buildList {
            add(Size(110, 50, Kind.LINE)); add(Size(110, 120, Kind.SMALL)); add(Size(250, 50, Kind.LINE))
            add(Size(250, medium, Kind.DAY))
            for (rows in 0..WidgetDay.MAX_ROWS) add(Size(250, medium + 52 + rows * 48, Kind.DAY, head = true, rows = rows))
        }
    }

    fun build(context: Context, day: WidgetDay, options: Bundle?): RemoteViews {
        val all = sizes(context.resources.configuration.fontScale)
        // Android 12+: the launcher picks by itself, also while the owner drags the edge.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return RemoteViews(all.associate { SizeF(it.width.toFloat(), it.height.toFloat()) to of(context, day, it) })
        // Older: the size in portrait (its narrowest width, its tallest height).
        val w = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0
        val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
        return fitted(context, day, if (w > 0) w else 250, if (h > 0) h else 150)
    }

    /** The largest that fits [width] x [height] dp. */
    fun fitted(context: Context, day: WidgetDay, width: Int, height: Int): RemoteViews {
        val all = sizes(context.resources.configuration.fontScale)
        // A launcher may report a few dp less than four cells need: better a little tight than the small one.
        return of(context, day, all.filter { it.width <= width + 20 && it.height <= height }.maxByOrNull { it.width * 1000 + it.height } ?: all.first())
    }

    private fun of(context: Context, day: WidgetDay, size: Size): RemoteViews = when {
        day.closed -> RemoteViews(context.packageName, R.layout.widget_login).apply {
            val tall = size.height > 120
            setTextViewText(R.id.login_t, tr("See today's work here"))
            setTextViewText(R.id.login_s, if (size.width >= 250) tr("Open MyLaundry and log in.") else "")
            setViewVisibility(R.id.login_b, if (tall) View.VISIBLE else View.GONE)
            setTextViewText(R.id.login_b, tr("Open"))
            setOnClickPendingIntent(android.R.id.background, open(context, "home"))
        }
        size.kind == Kind.DAY -> full(context, day, size)
        else -> short(context, day, size)
    }

    private fun full(context: Context, day: WidgetDay, size: Size) = RemoteViews(context.packageName, R.layout.widget_day).apply {
        setOnClickPendingIntent(android.R.id.background, open(context, "home"))
        setViewVisibility(R.id.head, if (size.head) View.VISIBLE else View.GONE)
        setTextViewText(R.id.shop, day.shop)
        setTextViewText(R.id.`when`, AppDate.plain(day.today) + " · " + tr("Updated {time}", "time" to day.at))
        setTextViewText(R.id.add_t, tr("Order"))
        setContentDescription(R.id.add, tr("New order"))
        setOnClickPendingIntent(R.id.add, open(context, "new-order"))
        // Without Ask the blue bar is the New order button: one of it is enough.
        setViewVisibility(R.id.add, if (day.ask) View.VISIBLE else View.GONE)

        val done = day.allDone && size.head
        setViewVisibility(R.id.numbers, if (done) View.GONE else View.VISIBLE)
        setViewVisibility(R.id.done, if (done) View.VISIBLE else View.GONE)
        setTextViewText(R.id.done_t, tr("All done for today"))
        setTextViewText(R.id.done_s, tr("Nothing left to pick up or deliver.") + " " + if (day.orders == 1) tr("1 order today.") else tr("{n} orders today.", "n" to day.orders))
        number(context, day.orders, R.id.orders, R.id.orders_n, R.id.orders_t, if (day.orders == 1) tr("Order today") else tr("Orders today"), "home")
        number(context, day.pickups, R.id.pickups, R.id.pickups_n, R.id.pickups_t, tr("Pickups left"), "home?tab=pickups")
        number(context, day.give, R.id.give, R.id.give_n, R.id.give_t, tr("Deliveries left"), "home?tab=deliveries")
        // The late ones take the arrow's place, where the digits leave room for them in a third of the width (a shop
        // that never marks what it gave has hundreds: nothing to tell it every day).
        val late = day.late > 0 && "${day.give}${day.late}".length <= 4
        setViewVisibility(R.id.late, if (late) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.give_i, if (late) View.GONE else View.VISIBLE)
        setTextViewText(R.id.late, tr("{n} late", "n" to day.late))

        removeAllViews(R.id.jobs)
        day.jobs.take(size.rows).forEach { addView(R.id.jobs, row(context, it)) }

        setTextViewText(R.id.bar_t, if (day.ask) tr("Ask, or say an order") else tr("New order"))
        setImageViewResource(R.id.bar_i, if (day.ask) R.drawable.widget_ic_mic_blue else R.drawable.widget_ic_add_blue)
        setOnClickPendingIntent(R.id.bar, open(context, if (day.ask) SPEAK else "new-order"))
    }

    private fun row(context: Context, r: WidgetDay.Row) = RemoteViews(context.packageName, R.layout.widget_row).apply {
        setTextViewText(R.id.row_t, r.title)
        setTextViewText(R.id.row_s, r.line)
        setTextViewText(R.id.row_p, r.pill)
        setImageViewResource(R.id.row_i, if (r.pickup) R.drawable.widget_ic_up else R.drawable.widget_ic_down)
        val (bg, ink) = when (r.look) {
            WidgetDay.Look.LATE -> R.drawable.widget_pill_late to R.color.widget_orange_text
            WidgetDay.Look.READY -> R.drawable.widget_pill_ready to R.color.widget_green_text
            WidgetDay.Look.PLAIN -> R.drawable.widget_pill_plain to R.color.widget_ink_2
        }
        setInt(R.id.row_p, "setBackgroundResource", bg)
        setTextColor(R.id.row_p, androidx.core.content.ContextCompat.getColor(context, ink))
        setOnClickPendingIntent(R.id.row, open(context, "order/${r.orderId}"))
    }

    private fun short(context: Context, day: WidgetDay, size: Size): RemoteViews {
        val line = size.kind == Kind.LINE
        return RemoteViews(context.packageName, if (line) R.layout.widget_line else R.layout.widget_small).apply {
            setOnClickPendingIntent(android.R.id.background, open(context, "home"))
            if (line) {
                // Two cells wide: what is left to do, and the mic.
                setViewVisibility(R.id.orders, if (size.width >= 250) View.VISIBLE else View.GONE)
                number(context, day.orders, R.id.orders, R.id.orders_n, R.id.orders_t, tr("Orders"), "home")
            } else {
                setTextViewText(R.id.bar_t, if (day.ask) tr("Tap and speak") else tr("New order"))
                setOnClickPendingIntent(R.id.speak, open(context, if (day.ask) SPEAK else "new-order"))
            }
            number(context, day.pickups, R.id.pickups, R.id.pickups_n, R.id.pickups_t, tr("Pickups"), "home?tab=pickups")
            number(context, day.give, R.id.give, R.id.give_n, R.id.give_t, tr("Deliveries"), "home?tab=deliveries")
            if (line && size.width < 250) {
                // No room for the words: the arrows of the Pickups and Deliveries tabs.
                setViewVisibility(R.id.pickups_t, View.GONE); setViewVisibility(R.id.give_t, View.GONE)
                setViewVisibility(R.id.pickups_i, View.VISIBLE); setViewVisibility(R.id.give_i, View.VISIBLE)
                setContentDescription(R.id.pickups, tr("Pickups")); setContentDescription(R.id.give, tr("Deliveries"))
            }
            setImageViewResource(R.id.bar, if (day.ask) R.drawable.widget_ic_mic_white else R.drawable.widget_ic_add_white)
            setContentDescription(R.id.bar, if (day.ask) tr("Speak") else tr("New order"))
            setOnClickPendingIntent(R.id.bar, open(context, if (day.ask) SPEAK else "new-order"))
        }
    }

    private fun RemoteViews.number(context: Context, n: Int, box: Int, number: Int, label: Int, text: String, to: String) {
        setTextViewText(number, n.toString())
        setTextViewText(label, text)
        setOnClickPendingIntent(box, open(context, to))
    }

    private const val SPEAK = "assistant?start=mic"

    /** A tap opens the app there, by the same links a push uses (push/DeepLinks). */
    private fun open(context: Context, to: String): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(Intent.ACTION_VIEW, Uri.parse("mylaundry://$to" + (if ('?' in to) "&" else "?") + "from=widget"), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
