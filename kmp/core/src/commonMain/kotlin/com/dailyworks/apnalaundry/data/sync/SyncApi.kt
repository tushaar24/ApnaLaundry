package com.dailyworks.apnalaundry.data.sync

import com.dailyworks.apnalaundry.data.billing.BillingStatus
import com.dailyworks.apnalaundry.data.remote.API_BASE_URL
import com.dailyworks.apnalaundry.data.remote.TokenManager
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType

class NotLoggedInException : Exception("Not logged in")
class SyncHttpException(val status: Int) : Exception("Sync request failed with HTTP $status")

/**
 * Authenticated calls to /api/laundry (sync, bill links, billing status). Attaches a valid
 * access token; on a 401 it force-refreshes once and retries, and gives up with
 * [NotLoggedInException] if the session is really dead. The iOS app works the owner's main
 * shop only, so no X-Laundry-Shop header is ever sent (the server's default shop).
 */
class SyncApi(private val client: HttpClient, private val tokens: TokenManager, private val base: String = API_BASE_URL) {

    suspend fun push(changes: SyncChanges): PushResponse {
        val res = authed { token ->
            client.post("$base/sync/push") {
                contentType(ContentType.Application.Json)
                bearerAuth(token)
                setBody(PushRequest(changes))
            }
        }
        if (res.status.value !in 200..299) throw SyncHttpException(res.status.value)
        return res.body()
    }

    /** [afterSeq] (sync v2): rows the server numbered after it; 0 = by the [since] time checkpoint. */
    suspend fun pull(since: Long, afterSeq: Long = 0): PullResponse {
        val res = authed { token ->
            client.get("$base/sync/pull") {
                parameter("since", since)
                if (afterSeq > 0) parameter("afterSeq", afterSeq)
                bearerAuth(token)
            }
        }
        if (res.status.value !in 200..299) throw SyncHttpException(res.status.value)
        return res.body()
    }

    /** Token of an order's public bill page (mylaundry.work/b/<token>); the order must be synced. */
    suspend fun billLink(orderId: Int): String {
        val res = authed { token -> client.post("$base/bills/$orderId/link") { bearerAuth(token) } }
        val body: BillLinkResponse = runCatching { res.body<BillLinkResponse>() }.getOrDefault(BillLinkResponse(false))
        if (res.status.value !in 200..299 || !body.success || body.token.isNullOrBlank()) throw SyncHttpException(res.status.value)
        return body.token
    }

    /** The shop's plan and free-order allowance (GET /billing/status). */
    suspend fun billingStatus(): BillingStatus {
        val res = authed { token -> client.get("$base/billing/status") { bearerAuth(token) } }
        if (res.status.value !in 200..299) throw SyncHttpException(res.status.value)
        return res.body()
    }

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
