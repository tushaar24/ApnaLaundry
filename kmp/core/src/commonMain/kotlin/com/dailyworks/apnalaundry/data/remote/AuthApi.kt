package com.dailyworks.apnalaundry.data.remote

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.platformHttpClient
import com.dailyworks.apnalaundry.data.sync.StaffContextWire
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

/** The production backend (same as the Android app's release and debug builds). */
const val API_BASE_URL = "https://shwetamakeover.online/api/laundry"

// Wire types for /api/laundry/auth/* (port of the Android app's data/remote/AuthApi).

@Serializable data class AuthUserDto(val id: String, val phone: String, val name: String? = null)

@Serializable
data class OtpChallengeResponse(
    val success: Boolean,
    val method: String? = null,
    val challengeId: String? = null,
    val challengeToken: String? = null,
    val expiresAt: String? = null,
    val nextSendAt: String? = null,
    val attemptsRemaining: Int? = null,
    val code: String? = null,
    val message: String? = null,
    val retryAt: String? = null,
)

/**
 * No `firebaseOk`: the iOS app has no Firebase phone auth, so the server always sends the
 * SMS itself (its OTP provider) and answers with a challenge — the same path as the
 * Android app's app-review numbers and LAUNDRY_OTP_APP_METHOD=sms.
 */
@Serializable
private data class OtpRequest(val phone: String)

@Serializable
data class CredentialsResponse(
    val success: Boolean,
    val user: AuthUserDto? = null,
    val accessToken: String? = null,
    val accessExpiresAt: String? = null,
    val refreshToken: String? = null,
    val sessionExpiresAt: String? = null,
    val isNewUser: Boolean = false,
    val phone: String? = null,
    val contexts: List<StaffContextWire> = emptyList(),
    val code: String? = null,
    val message: String? = null,
    val attemptsRemaining: Int? = null,
)

/** Parsed response + HTTP status, so callers can tell a 401 from being offline. */
data class ApiReply<T>(val status: Int, val body: T?)

/** Server ISO timestamp (Date.toISOString()) -> epoch ms; 0 if unparseable. */
fun parseIsoMs(iso: String?): Long {
    if (iso.isNullOrBlank()) return 0L
    return runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrDefault(0L)
}

/** OTP login against the backend: request-otp → challenge; verify-otp (Bearer challenge token) → credentials. */
class AuthApi(private val client: HttpClient, private val base: String = API_BASE_URL) {

    suspend fun requestOtp(phone: String): ApiReply<OtpChallengeResponse> {
        val res = client.post("$base/auth/request-otp") {
            contentType(ContentType.Application.Json)
            setBody(OtpRequest(phone))
        }
        return ApiReply(res.status.value, runCatching<OtpChallengeResponse> { res.body() }.getOrNull())
    }

    suspend fun verifyOtp(challengeId: String, challengeToken: String, otp: String, deviceId: String): ApiReply<CredentialsResponse> {
        val res = client.post("$base/auth/verify-otp") {
            contentType(ContentType.Application.Json)
            bearerAuth(challengeToken)
            // staffOk: a staff-only number gets its shops instead of an account (the app then says
            // staff logins aren't on iPhone yet).
            setBody(buildJsonObject { put("challengeId", challengeId); put("otp", otp); put("deviceId", deviceId); put("staffOk", true) })
        }
        return ApiReply(res.status.value, runCatching<CredentialsResponse> { res.body() }.getOrNull())
    }

    suspend fun refresh(refreshToken: String): ApiReply<CredentialsResponse> {
        val res = client.post("$base/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("refreshToken", refreshToken) })
        }
        return ApiReply(res.status.value, runCatching<CredentialsResponse> { res.body() }.getOrNull())
    }

    suspend fun logout(accessToken: String): Int =
        client.post("$base/auth/logout") { bearerAuth(accessToken) }.status.value

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

        /**
         * The app's HTTP client. x-laundry-client says which app this is (the server stores it
         * as the shop's signup / login platform); x-laundry-app-version lets the server serve
         * what this build understands.
         */
        fun defaultClient(): HttpClient = platformHttpClient {
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 10_000
            }
            expectSuccess = false // 4xx bodies are parsed, not thrown
            defaultRequest {
                header("x-laundry-client", Platform.clientName)
                header("x-laundry-app-version", Platform.appVersion)
            }
        }
    }
}
