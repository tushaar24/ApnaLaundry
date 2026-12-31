package com.dailyworks.apnalaundry.ui

import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf

/**
 * The few /api/laundry answers the UI tests need (shapes from the courses backend's
 * routes/laundry*.js). Anything else: 503, as if offline. [calls] records "METHOD path".
 */
class FakeServer {
    val calls = mutableListOf<String>()
    val bodies = mutableListOf<String>()
    /** POST /staff answers with this (null = a created member echoing the request). */
    var staffSaveError: Pair<Int, String>? = null
    var shopsCreated = 0
    /** The shop's staff as the server keeps them (JSON objects), so a reload after an add shows it. */
    private val staff = mutableListOf<String>()

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData? = { req ->
        val path = req.url.encodedPath.substringAfter("/api/laundry")
        val body = (req.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString() ?: ""
        synchronized(calls) { calls += "${req.method.value} $path"; bodies += body }
        when {
            req.method == HttpMethod.Get && path == "/staff" ->
                respond("""{"success":true,"planActive":true,"staff":[${synchronized(staff) { staff.joinToString(",") }}]}""", HttpStatusCode.OK, json)
            req.method == HttpMethod.Post && path == "/staff" -> staffSaveError?.let { (status, code) ->
                respond("""{"success":false,"code":"$code","message":"refused"}""", HttpStatusCode.fromValue(status), json)
            } ?: run {
                val name = Regex("\"name\":\"([^\"]*)\"").find(body)?.groupValues?.get(1) ?: ""
                val phone = Regex("\"phone\":\"([^\"]*)\"").find(body)?.groupValues?.get(1) ?: ""
                val member = """{"id":"st${staff.size + 1}","name":"$name","phone":"$phone","permissions":{}}"""
                synchronized(staff) { staff += member }
                respond("""{"success":true,"staff":$member}""", HttpStatusCode.OK, json)
            }
            req.method == HttpMethod.Post && path == "/shops" -> {
                shopsCreated++
                val name = Regex("\"name\":\"([^\"]*)\"").find(body)?.groupValues?.get(1) ?: ""
                respond("""{"success":true,"shop":{"id":"shop-new-$shopsCreated","name":"$name"}}""", HttpStatusCode.OK, json)
            }
            else -> null
        }
    }

    fun called(call: String) = synchronized(calls) { calls.any { it == call } }
}
