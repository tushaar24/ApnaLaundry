package com.dailyworks.apnalaundry.push

import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.urlDecode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Port of the Android app's push/DeepLinks.kt — the same links open the same screens:
 *
 *   mylaundry://home                      Orders (Home)
 *   mylaundry://new-order[?cust=<id>]     New order (for that customer)
 *   mylaundry://customers[?filter=baaki]  Customers (filter: all | baaki | …, the tab's own filters)
 *   mylaundry://customer/<id>             one customer's khata
 *   mylaundry://combined-bill/<id>        one customer's combined bill
 *   mylaundry://order/<id>                one order (id = the app's order number, e.g. 1012)
 *   mylaundry://bill/<id>                 that order's bill
 *   mylaundry://earnings[?period=today|week|month|all]   Earnings, on that period
 *   mylaundry://demo                      Home with the demo video playing
 *   mylaundry://bill-details              Bill design with the details form open
 *   mylaundry://subscription[?plan=annual|monthly]   Plans
 *   mylaundry://rates   (= services)      Services & prices
 *   mylaundry://add-service               Add a service
 *   mylaundry://settings                  Settings
 *   mylaundry://bill-design               Bill design
 *   mylaundry://add-shop                  Add a shop
 *   mylaundry://assistant                 Ask (Home where it isn't on)
 *   mylaundry://expenses                  Expenses
 *   mylaundry://leads                     Get customers
 *   mylaundry://lead/<id>                 one lead — the push for a new customer points here
 *
 *   https://mylaundry.work/open/<screen>[/<id>][?…]   that screen (anything else: Home)
 *   https://mylaundry.work/pay/<code>                 Plans / subscription
 *
 * Language links: https://mylaundry.work/open/hi[/new-order], mylaundry://hi[/new-order], or
 * ?lang=hi on any link — see [language].
 *
 * iOS: the SwiftUI app's `.onOpenURL` (custom scheme from Info.plist CFBundleURLTypes; https
 * links only once Associated Domains + apple-app-site-association are set up) and a tapped push's
 * `link` field go to [offer]; AppNavGraph opens the pending target once the owner is logged in
 * and set up. Kept in :core (pure Kotlin) so the parsing is unit-tested.
 */
object DeepLinks {
    const val SCHEME = "mylaundry"
    const val WEB_HOST = "mylaundry.work"

    /** Where a link points: the screen, an optional id, and the query it carried. */
    data class Target(val screen: String, val id: String = "", val params: Map<String, String> = emptyMap()) {
        /** "order/1012" for analytics. */
        val label: String get() = if (id.isEmpty()) screen else "$screen/$id"
    }

    private val ALIASES = mapOf(
        "services" to "rates", "orders" to "home", "khata" to "customers", "plans" to "subscription", "ask" to "assistant",
        "shop" to "settings", "demo-video" to "demo", "video" to "demo", "bill-fields" to "bill-details", "bill-setup" to "bill-design",
        "get-customers" to "leads", "customers-leads" to "leads",
    )
    val SCREENS = setOf(
        "home", "new-order", "customers", "customer", "combined-bill", "order", "bill", "earnings",
        "subscription", "rates", "add-service", "settings", "bill-design", "bill-details", "add-shop", "assistant", "demo", "expenses",
        "leads", "lead",
    )
    private val WITH_ID = setOf("customer", "combined-bill", "order", "bill", "lead")

    private val _pending = MutableStateFlow<Target?>(null)
    val pending: StateFlow<Target?> = _pending

    /** A link the app was opened with (or a tapped push's `link`). False when it isn't one of ours. */
    fun offer(url: String?): Boolean {
        val target = parse(url ?: return false) ?: return false
        _pending.value = target
        return true
    }

    /** The target a URL names, or null when it isn't one of ours. */
    fun parse(url: String): Target? {
        val uri = Url.of(url) ?: return null
        val parts: List<String> = when {
            uri.scheme == SCHEME -> listOfNotNull(uri.host?.lowercase()) + uri.pathSegments.map { it.lowercase() }
            uri.scheme == "https" && uri.host == WEB_HOST -> when (uri.pathSegments.firstOrNull()?.lowercase()) {
                "open" -> uri.pathSegments.drop(1).map { it.lowercase() }
                "pay" -> listOf("subscription")
                else -> return null
            }
            else -> return null
        }
        val afterLang = if (parts.firstOrNull()?.let(AppLanguage::of) != null) parts.drop(1) else parts
        val raw = afterLang.firstOrNull() ?: "home"
        val screen = ALIASES[raw] ?: raw
        if (screen !in SCREENS) return Target("home")
        val id = if (screen in WITH_ID) afterLang.getOrNull(1).orEmpty() else ""
        if (screen in WITH_ID && id.isEmpty()) return Target("home")
        val params = buildMap {
            for (k in listOf("plan", "filter", "cust", "from", "period")) uri.query(k)?.trim()?.takeIf { it.isNotEmpty() }?.let { put(k, it.lowercase()) }
        }
        return Target(screen, id, params)
    }

    /** The app language a link carries: mylaundry.work/open/hi…, mylaundry://hi…, or ?lang=hi on any link. */
    fun language(url: String?): AppLanguage? = runCatching {
        val uri = Url.of(url ?: return@runCatching null) ?: return@runCatching null
        val code = uri.query("lang") ?: when {
            uri.scheme == SCHEME -> uri.host
            uri.scheme == "https" && uri.host == WEB_HOST && uri.pathSegments.firstOrNull() == "open" -> uri.pathSegments.getOrNull(1)
            else -> null
        }
        AppLanguage.of(code?.lowercase())
    }.getOrNull()

    /** Take the pending target (null when there's none). */
    fun consume(): Target? = _pending.value.also { _pending.value = null }

    // ---- hints a screen reads once after it opens (set by AppNavGraph when it routes a link) ----
    //   plan            "annual" | "monthly"  → Plans pre-selects it
    //   earnings_period "today" | "week" | "month" | "all" → Earnings opens on it
    //   demo            "1" → Home opens the demo video
    //   bill_details    "1" → Bill design opens its details form
    private val hints = mutableMapOf<String, String>()
    fun setHint(key: String, value: String?) { if (value.isNullOrBlank()) hints.remove(key) else hints[key] = value }
    fun takeHint(key: String): String? = hints.remove(key)
    fun setPlanHint(plan: String?) = setHint("plan", plan?.takeIf { it == "annual" || it == "monthly" })
    fun takePlanHint(): String? = takeHint("plan")

    /** The parts of android.net.Uri that [parse] reads: scheme, host, decoded path segments, query. */
    internal class Url(val scheme: String, val host: String?, val pathSegments: List<String>, private val rawQuery: String?) {
        /** The first value of [key], decoded (Uri.getQueryParameter). */
        fun query(key: String): String? = rawQuery?.split('&')?.firstNotNullOfOrNull { pair ->
            val eq = pair.indexOf('=')
            val k = urlDecode(if (eq < 0) pair else pair.substring(0, eq))
            if (k == key) urlDecode(if (eq < 0) "" else pair.substring(eq + 1)) else null
        }

        companion object {
            fun of(text: String): Url? {
                val s = text.trim().substringBefore('#')
                val colon = s.indexOf(':')
                if (colon <= 0) return null
                val scheme = s.substring(0, colon).lowercase()
                if (!scheme.all { it.isLetterOrDigit() || it in "+-." }) return null
                var rest = s.substring(colon + 1)
                val q = rest.indexOf('?')
                val rawQuery = if (q >= 0) rest.substring(q + 1) else null
                if (q >= 0) rest = rest.substring(0, q)
                var host: String? = null
                if (rest.startsWith("//")) {
                    rest = rest.substring(2)
                    val slash = rest.indexOf('/')
                    val authority = if (slash >= 0) rest.substring(0, slash) else rest
                    rest = if (slash >= 0) rest.substring(slash) else ""
                    host = authority.substringAfterLast('@').substringBefore(':').lowercase().ifEmpty { null }
                }
                val segments = rest.split('/').filter { it.isNotEmpty() }.map { urlDecode(it) }
                return Url(scheme, host, segments, rawQuery)
            }
        }
    }
}
