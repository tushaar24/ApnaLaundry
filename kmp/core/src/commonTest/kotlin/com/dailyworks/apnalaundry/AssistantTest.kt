package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.speech
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.assistant.AssistantApi
import com.dailyworks.apnalaundry.data.assistant.AssistantException
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantCard
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The assistant ("Ask"): its API wire format against a fake server, and the on-phone tools. */
class AssistantTest {
    private val requests = mutableListOf<HttpRequestData>()
    private var status = HttpStatusCode.OK
    private var body = """{"success":true,"enabled":true}"""

    private val client = HttpClient(MockEngine { req ->
        requests += req
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }) {
        install(ContentNegotiation) { json(AuthApi.json) }
        install(HttpTimeout)
        expectSuccess = false
    }

    private lateinit var prefs: Prefs
    private lateinit var api: AssistantApi

    @BeforeTest fun setUp() {
        AppDate.pinnedNow = LocalDateTime(2026, 12, 17, 11, 30)
        prefs = Prefs(fileName = null)
        prefs.setCredentials("A", Long.MAX_VALUE, "R", "u1", "9000000000")
        api = AssistantApi(client, TokenManager(prefs, AuthApi(client)), prefs, apiBase = "https://x/api/laundry")
    }

    @AfterTest fun tearDown() { AppDate.pinnedNow = null }

    @Test fun configTurnsAskOnAndOff() = runTest {
        assertFalse(prefs.current.assistantOn)
        api.refreshEnabled()
        assertTrue(prefs.current.assistantOn)
        assertEquals("/api/laundry/assistant/config", requests.single().url.encodedPath)
        assertEquals("Bearer A", requests.single().headers[HttpHeaders.Authorization])

        body = """{"success":false}"""; status = HttpStatusCode.NotFound // an older server
        api.refreshEnabled()
        assertFalse(prefs.current.assistantOn)
    }

    @Test fun notLoggedInKeepsWhatWasSaved() = runTest {
        prefs.setAssistantOn(true)
        prefs.clearCredentials()
        api.refreshEnabled()
        assertTrue(prefs.current.assistantOn)
        assertTrue(requests.isEmpty())
    }

    @Test fun assistantFlagsSurviveAsAndroidDoesOnLogout() = runTest {
        prefs.setAssistantOn(true); prefs.setAssistantSpeak(false)
        prefs.logoutAndReset()
        assertFalse(prefs.current.assistantOn) // per account
        assertFalse(prefs.current.assistantSpeak) // this phone's choice
    }

    @Test fun transcribeSendsTheM4aAsBase64() = runTest {
        body = """{"success":true,"transcript":"Ramesh 3 shirt"}"""
        val audio = ByteArray(2000) { (it % 251).toByte() }
        assertEquals("Ramesh 3 shirt", api.transcribe(audio))
        val sent = Json.parseToJsonElement((requests.single().body as TextContent).text).jsonObject
        assertEquals("/api/laundry/assistant/transcribe", requests.single().url.encodedPath)
        assertEquals("audio/mp4", sent["mime"]!!.jsonPrimitive.content)
        assertTrue(audio.contentEquals(Base64.decode(sent["audio"]!!.jsonPrimitive.content)))
        assertTrue(sent["language"].let { it == null || it is kotlinx.serialization.json.JsonNull }) // English: auto-detect
    }

    @Test fun speechCodesMatchAndroid() {
        assertEquals("od-IN", AppLanguage.OR.speech)
        assertEquals("hi-IN", AppLanguage.HI.speech)
    }

    @Test fun failuresMapToTheOwnersWords() = runTest {
        body = """{"success":false,"code":"DAILY_LIMIT"}"""; status = HttpStatusCode.TooManyRequests
        assertEquals("limit", assertFailsWith<AssistantException> { api.chat(emptyList(), JsonArray(emptyList())) }.code)
        body = """{"success":false,"code":"ASSISTANT_OFF"}"""; status = HttpStatusCode.Forbidden
        assertEquals("off", assertFailsWith<AssistantException> { api.chat(emptyList(), JsonArray(emptyList())) }.code)
        body = "{}"; status = HttpStatusCode.InternalServerError
        assertEquals("server", assertFailsWith<AssistantException> { api.transcribe(ByteArray(10)) }.code)
    }

    @Test fun chatReturnsToolCalls() = runTest {
        body = """{"success":true,"message":{"content":null,"tool_calls":[{"id":"c1","type":"function","function":{"name":"sales_report","arguments":"{}"}}]}}"""
        val m = api.chat(emptyList(), AssistantTools.SCHEMA, mustUseTool = true)
        assertEquals("sales_report", m.tool_calls.single().function.name)
        val sent = Json.parseToJsonElement((requests.single().body as TextContent).text).jsonObject
        assertEquals("required", sent["tool_choice"]!!.jsonPrimitive.content)
    }

    @Test fun createOrderPricesFromTheRateCard() = runTest {
        val repo = LaundryRepository(LocalStore(fileName = null))
        repo.ensureSeeded("9000000000")
        val tools = AssistantTools(repo.state.value)
        val out = tools.run(
            "create_order",
            """{"customer_name":"Ramesh","customer_phone":"9876543210","items":[{"service_id":"wi","item":"Shirt","qty":3}]}""",
        )
        val card = assertIs<AssistantCard.NewOrder>(out.card)
        assertEquals("Ramesh", card.draft.newName)
        assertEquals("9876543210", card.draft.newPhone)
        assertEquals(75, card.draft.total) // 3 × ₹25, Wash & Iron
        assertTrue(tools.rateCard().contains("wi"))
    }

    @Test fun unknownToolIsAnErrorNotACrash() {
        val out = AssistantTools(LocalStore(fileName = null).state.value).run("nope", "{}")
        assertNull(out.card)
        assertTrue(out.json.contains("Unknown tool"))
    }
}
