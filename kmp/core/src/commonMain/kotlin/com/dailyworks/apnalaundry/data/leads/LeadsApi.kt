package com.dailyworks.apnalaundry.data.leads

import com.dailyworks.apnalaundry.data.remote.API_BASE_URL
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.data.sync.NotLoggedInException
import com.dailyworks.apnalaundry.data.sync.SyncHttpException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

// Port of the Android app's data/leads/LeadsApi.kt.

@Serializable private data class AmountBody(val amountPaise: Int? = null)
@Serializable private data class ReasonBody(val reason: String)
@Serializable private data class VerifyBody(val orderId: String, val paymentId: String, val signature: String)
@Serializable private data class CodeBody(val serverAuthCode: String)
@Serializable private data class UrlBody(val url: String)
@Serializable private data class NameBody(val name: String)
@Serializable private data class DeviceBody(val token: String, val appVersion: Int? = null)

/** The one key of GET /experiments the iOS app reads (Android: ExperimentGroups.leads). */
@Serializable internal data class LeadsExperimentWire(val leads: Boolean = false)
@Serializable internal data class LeadsExperimentsReply(val success: Boolean = false, val experiments: LeadsExperimentWire = LeadsExperimentWire())

/**
 * Authenticated calls to /api/laundry/leads and /api/laundry/devices. Same Bearer + one-401-refresh
 * pattern as SyncApi. Error replies (4xx) are parsed too, so callers read `code`.
 */
class LeadsApi(private val client: HttpClient, private val tokens: TokenManager, private val root: String = API_BASE_URL) {

    private val base = "$root/leads"

    suspend fun screen(): LeadsScreenWire {
        val res = authed { client.get(base) { bearerAuth(it) } }
        if (res.status.value !in 200..299) throw SyncHttpException(res.status.value)
        return res.body()
    }

    /**
     * Android reads `experiments.leads` from GET /experiments (ExperimentsRepository) and saves it;
     * the iOS app runs none of the other tests, so it asks for this one switch only.
     */
    suspend fun leadsEnabled(): Boolean {
        val res = authed { client.get("$root/experiments") { bearerAuth(it) } }
        if (res.status.value !in 200..299) throw SyncHttpException(res.status.value)
        return res.body<LeadsExperimentsReply>().experiments.leads
    }

    suspend fun lead(id: String): LeadReply = parse(authed { client.get("$base/$id") { bearerAuth(it) } }) { LeadReply(code = it) }

    suspend fun seen(id: String) { runCatching { authed { client.post("$base/$id/seen") { bearerAuth(it) } } } }

    suspend fun accept(id: String): LeadReply = parse(authed { client.post("$base/$id/accept") { bearerAuth(it) } }) { LeadReply(code = it) }

    suspend fun decline(id: String, reason: String): LeadReply =
        parse(authed { client.post("$base/$id/decline") { json(it); setBody(ReasonBody(reason)) } }) { LeadReply(code = it) }

    /** A Razorpay Order that pays this lead (and tops the wallet up with anything above the price). */
    suspend fun payOrder(id: String, amountPaise: Int?): OrderReply =
        parse(authed { client.post("$base/$id/pay-order") { json(it); setBody(AmountBody(amountPaise)) } }) { OrderReply(code = it) }

    suspend fun topup(amountPaise: Int): OrderReply =
        parse(authed { client.post("$base/wallet/topup") { json(it); setBody(AmountBody(amountPaise)) } }) { OrderReply(code = it) }

    suspend fun verify(orderId: String, paymentId: String, signature: String): VerifyReply =
        parse(authed { client.post("$base/wallet/verify") { json(it); setBody(VerifyBody(orderId, paymentId, signature)) } }) { VerifyReply(code = it) }

    suspend fun wallet(): WalletReply = parse(authed { client.get("$base/wallet") { bearerAuth(it) } }) { WalletReply() }

    suspend fun gbpConnect(serverAuthCode: String): GbpReply =
        parse(authed { client.post("$base/gbp/connect") { json(it); setBody(CodeBody(serverAuthCode)) } }) { GbpReply(code = it) }

    suspend fun gbpMapsLink(url: String): GbpReply =
        parse(authed { client.post("$base/gbp/maps-link") { json(it); setBody(UrlBody(url)) } }) { GbpReply(code = it) }

    suspend fun gbpPickLocation(name: String): GbpReply =
        parse(authed { client.post("$base/gbp/location") { json(it); setBody(NameBody(name)) } }) { GbpReply(code = it) }

    suspend fun gbpDisconnect(): GbpReply = parse(authed { client.delete("$base/gbp") { bearerAuth(it) } }) { GbpReply(code = it) }

    /** This phone's push token, so the server can push a new lead. True when the server took it. */
    suspend fun registerDevice(token: String, appVersion: Int): Boolean {
        val res = authed { client.post("$root/devices") { json(it); setBody(DeviceBody(token, appVersion)) } }
        return res.status.value in 200..299
    }

    suspend fun unregisterDevice(token: String) {
        authed { client.delete("$root/devices") { json(it); setBody(DeviceBody(token)) } }
    }

    private fun HttpRequestBuilder.json(token: String) {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
    }

    /** The parsed body, or [fallback] with "HTTP_<status>" when the body isn't JSON of that shape. */
    private suspend inline fun <reified T> parse(res: HttpResponse, fallback: (String) -> T): T =
        runCatching { res.body<T>() }.getOrElse { fallback("HTTP_${res.status.value}") }

    private suspend fun authed(block: suspend (String) -> HttpResponse): HttpResponse {
        val token = tokens.validAccessToken() ?: throw NotLoggedInException()
        val first = block(token)
        if (first.status.value != 401) return first
        val fresh = tokens.forceRefresh() ?: throw NotLoggedInException()
        val second = block(fresh)
        if (second.status.value == 401) throw NotLoggedInException()
        return second
    }
}
