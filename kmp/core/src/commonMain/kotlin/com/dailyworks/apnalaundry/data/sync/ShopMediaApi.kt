package com.dailyworks.apnalaundry.data.sync

import com.dailyworks.apnalaundry.data.remote.API_BASE_URL
import com.dailyworks.apnalaundry.data.remote.TokenManager
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType

/**
 * The shop logo (upload / public download) and the sample-bill link — the Android SyncApi's
 * uploadLogo / fetchLogo / sampleBillLink, same endpoints and bodies. The owner's main shop
 * (no X-Laundry-Shop header), like the rest of the iOS app's calls.
 */
class ShopMediaApi(private val client: HttpClient, private val tokens: TokenManager, private val base: String = API_BASE_URL) {

    /** POST /shop/logo with a base64 JPEG; the new logo id. */
    suspend fun uploadLogo(jpegBase64: String): String {
        val res = authed { token ->
            client.post("$base/shop/logo") {
                contentType(ContentType.Application.Json)
                bearerAuth(token)
                setBody(LogoUpload("image/jpeg", jpegBase64))
            }
        }
        val body: LogoUploadResponse = runCatching { res.body<LogoUploadResponse>() }.getOrDefault(LogoUploadResponse(false))
        if (res.status.value !in 200..299 || !body.success || body.logoId.isNullOrBlank()) throw SyncHttpException(res.status.value)
        return body.logoId
    }

    /** A logo's bytes (public, no login); null when the server doesn't have it. */
    suspend fun fetchLogo(logoId: String): ByteArray? {
        val res = client.get("$base/public/logos/$logoId")
        return if (res.status.value in 200..299) res.body<ByteArray>() else null
    }

    /** Token of the shop's sample-bill page (mylaundry.work/b/<token>). */
    suspend fun sampleBillLink(): String {
        val res = authed { token -> client.post("$base/bills/sample/link") { bearerAuth(token) } }
        val body: BillLinkResponse = runCatching { res.body<BillLinkResponse>() }.getOrDefault(BillLinkResponse(false))
        if (res.status.value !in 200..299 || !body.success || body.token.isNullOrBlank()) throw SyncHttpException(res.status.value)
        return body.token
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
