package com.dailyworks.apnalaundry.data.experiments

import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.remote.API_BASE_URL
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.data.sync.NotLoggedInException
import com.dailyworks.apnalaundry.data.sync.SyncHttpException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** The shop's A/B test groups, as GET /api/laundry/experiments returns them. */
@Serializable
data class ExperimentGroups(
    val guide: String? = null,
    val customerFlow: String? = null,
    val servicesSetup: String? = null,
    val billContactsAsk: String? = null,
    // Staff (1.0.20): Settings → Staff for this owner; absent = the "Coming later" card.
    val staff: Boolean = false,
    // Get customers (1.0.22): Settings → Get customers for this owner; absent = hidden.
    val leads: Boolean = false,
)

/**
 * A/B (2026-10-24, brand-new accounts on 1.0.15+): how a new shop's first
 * customer is added on New order. [LEGACY] = not in the test, the 1.0.14 flow:
 * the New customer sheet opens by itself unless the guide is on (then the
 * guide points at "Add new customer").
 * - [AUTO_SHEET] v1: the sheet (name, phone, address) opens by itself, guide or not.
 * - [NO_ADDRESS] v2: the sheet opens by itself with only name + phone; home
 *   pickup / delivery asks for the address in its own sheet.
 * - [TAP_TO_ADD] v3: never opens by itself; the owner taps "Add new customer".
 */
enum class CustomerFlow(val key: String?) {
    LEGACY(null),
    AUTO_SHEET("v1_auto_sheet"),
    NO_ADDRESS("v2_no_address"),
    TAP_TO_ADD("v3_tap_to_add");

    companion object {
        fun of(key: String?): CustomerFlow = entries.firstOrNull { it.key != null && it.key == key } ?: LEGACY
    }
}

@Serializable
data class ExperimentsResponse(val success: Boolean = false, val experiments: ExperimentGroups = ExperimentGroups())

/**
 * A/B tests decided by the server (a stable 50/50 hash of the user id there),
 * so a split can change without an app release. The group is saved in [Prefs]
 * — screens decide from it, never waiting on the network — and on the shop's
 * CleverTap profile (the server sets it too). Port of the Android app's
 * data/experiments/Experiments.kt.
 *
 * guide: [GUIDE] = the step-by-step guide (ui/tour) for a new shop and the
 * Settings replay; [NO_GUIDE] = neither. Not fetched yet = no guide.
 *
 * customerFlow: a [CustomerFlow] key, or absent = not in that test (the old flow).
 *
 * servicesSetup (2026-10-28, brand-new accounts on 1.0.17+): [SERVICES_SAMPLES] =
 * setup step 2 is the seeded sample list; [SERVICES_SCRATCH] = no services step and
 * no sample services — New order offers "Add service" and the owner types every
 * price. Absent = samples. The scratch group never gets the guide.
 *
 * billContactsAsk (2026-11-04, every account; a server switch, not a new-shop test):
 * [CONTACTS_ASK] = the first WhatsApp bill send asks for the Contacts permission
 * (ui/screens/bill/ContactsGate); [CONTACTS_NO_ASK] = it never does. Absent (an
 * older server, never fetched) = no ask. Read at each send, so a change on the
 * server applies from the shop's next app start.
 *
 * staff / leads: Prefs has no saved switch for them on iOS yet; [lastGroups] keeps them for
 * whoever wires Settings → Staff / Get customers (Android: prefs.setStaffEnabled /
 * setLeadsEnabled here).
 */
class ExperimentsRepository(
    private val client: HttpClient,
    private val tokens: TokenManager,
    private val prefs: Prefs,
    private val base: String = API_BASE_URL,
) {
    /** The groups of the last successful fetch (this app run), null before one. */
    var lastGroups: ExperimentGroups? = null
        private set

    /** Fetch and save the groups (app start, login); a failure keeps the saved ones. */
    suspend fun refresh() {
        val groups = runCatching { fetch().experiments }.getOrNull() ?: return
        lastGroups = groups
        val guide = groups.guide
        if (guide == GUIDE || guide == NO_GUIDE) {
            prefs.setGuideVariant(guide)
            Analytics.updateProfile(mapOf("Guide_Variant" to guide))
        }
        // Absent (not in the test, or the server stopped it) = the old flow.
        val flow = CustomerFlow.of(groups.customerFlow).key
        prefs.setCustomerFlow(flow)
        Analytics.setCustomerFlow(flow)
        val setup = groups.servicesSetup?.takeIf { it == SERVICES_SAMPLES || it == SERVICES_SCRATCH }
        prefs.setServicesSetup(setup)
        Analytics.setServicesSetup(setup)
        val ask = groups.billContactsAsk?.takeIf { it == CONTACTS_ASK || it == CONTACTS_NO_ASK }
        prefs.setBillContactsAsk(ask)
        Analytics.setBillContactsAsk(ask)
    }

    /** App start: stamp the saved groups on events before the fetch answers. */
    suspend fun restore() {
        Analytics.setCustomerFlow(prefs.customerFlow.first())
        Analytics.setServicesSetup(prefs.servicesSetup.first())
        Analytics.setBillContactsAsk(prefs.billContactsAsk.first())
    }

    private suspend fun fetch(): ExperimentsResponse {
        val token = tokens.validAccessToken() ?: throw NotLoggedInException()
        var res: HttpResponse = client.get("$base/experiments") { bearerAuth(token) }
        if (res.status.value == 401) {
            val fresh = tokens.forceRefresh() ?: throw NotLoggedInException()
            res = client.get("$base/experiments") { bearerAuth(fresh) }
        }
        if (res.status.value !in 200..299) throw SyncHttpException(res.status.value)
        return res.body()
    }

    companion object {
        const val GUIDE = "guide"
        const val NO_GUIDE = "no_guide"
        const val SERVICES_SAMPLES = "samples"
        const val SERVICES_SCRATCH = "scratch"
        const val CONTACTS_ASK = "ask"
        const val CONTACTS_NO_ASK = "no_ask"
    }
}
