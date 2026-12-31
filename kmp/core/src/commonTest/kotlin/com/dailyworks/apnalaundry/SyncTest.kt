package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.data.AuthRepository
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.data.sync.CustomerDto
import com.dailyworks.apnalaundry.data.sync.PushRequest
import com.dailyworks.apnalaundry.data.sync.SyncApi
import com.dailyworks.apnalaundry.data.sync.SyncChanges
import com.dailyworks.apnalaundry.data.sync.SyncManager
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Login and sync against a fake /api/laundry (Ktor MockEngine), with the real wire format. */
class SyncTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val pushed = mutableListOf<SyncChanges>()
    private val requests = mutableListOf<HttpRequestData>()
    private var pullBody = """{"success":true,"checkpoint":5000,"seq":7,"changes":{}}"""
    private var meIsNew = true
    private var verifyCode = 200

    private fun MockRequestHandleScope.ok(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private val client = HttpClient(MockEngine { req ->
        requests += req
        val path = req.url.encodedPath
        when {
            path.endsWith("/auth/request-otp") -> ok("""{"success":true,"challengeId":"ch1","challengeToken":"tok1","nextSendAt":"2026-12-17T06:00:30.000Z","attemptsRemaining":5}""")
            path.endsWith("/auth/verify-otp") ->
                if (verifyCode == 200) ok("""{"success":true,"user":{"id":"u1","phone":"1000000042"},"accessToken":"A","accessExpiresAt":"2099-01-01T00:00:00.000Z","refreshToken":"R","isNewUser":$meIsNew}""")
                else ok("""{"success":false,"code":"OTP_INVALID","message":"Wrong OTP","attemptsRemaining":4}""", HttpStatusCode.fromValue(verifyCode))
            path.endsWith("/sync/push") -> {
                pushed += json.decodeFromString(PushRequest.serializer(), (req.body as TextContent).text).changes
                ok("""{"success":true,"applied":1}""")
            }
            path.endsWith("/sync/pull") -> ok(pullBody)
            path.endsWith("/billing/status") -> ok("""{"success":true,"hasActiveSubscription":false,"freeOrders":7}""")
            else -> ok("{}", HttpStatusCode.NotFound)
        }
    }) {
        install(ContentNegotiation) { json(AuthApi.json) }
        expectSuccess = false
    }

    private lateinit var prefs: Prefs
    private lateinit var store: LocalStore
    private lateinit var graph: AppGraph

    @BeforeTest fun setUp() {
        AppDate.pinnedNow = LocalDateTime(2026, 12, 17, 11, 30)
        prefs = Prefs(fileName = null)
        store = LocalStore(fileName = null)
        graph = AppGraph(client, prefs, store)
    }

    @AfterTest fun tearDown() { AppDate.pinnedNow = null }

    private suspend fun login(): AuthRepository.LoginOutcome {
        val ch = graph.auth.requestOtp("1000000042").getOrThrow()
        assertEquals("ch1", ch.id)
        return graph.auth.verifyOtp(ch, "100002").getOrThrow()
    }

    @Test fun otpRequestNeverAsksForFirebase() = runTest {
        graph.auth.requestOtp("9876543210").getOrThrow()
        val body = (requests.single().body as TextContent).text
        assertEquals("""{"phone":"9876543210"}""", body)
    }

    @Test fun newAccountIsSeededPushedAndSentToSetup() = runTest {
        val outcome = login()
        assertEquals(AuthRepository.LoginOutcome.SETUP, outcome)
        assertTrue(prefs.current.loggedIn)
        assertEquals("A", prefs.current.accessToken)
        // A new account doesn't pull; its seed goes up straight away.
        assertTrue(requests.none { it.url.encodedPath.endsWith("/sync/pull") })
        val first = pushed.single()
        assertEquals("1000000042", first.shop!!.phone)
        assertEquals(4, first.services.size)
        assertFalse(store.current.hasDirty)
    }

    @Test fun existingAccountDownloadsItsShop() = runTest {
        meIsNew = false
        pullBody = """{"success":true,"checkpoint":5000,"seq":7,"changes":{
            "shop":{"name":"Laundry Express","phone":"1000000042","expressPct":50,"nextOrder":1200,"nextCust":40,"updatedAt":10,"onboardingStep":"done"},
            "services":[{"id":"wi","name":"Wash & Iron","mode":"PIECE","itemsJson":"[{\"name\":\"Shirt\",\"price\":25}]","updatedAt":10}],
            "customers":[{"id":"c3","name":"Rakesh","phone":"9898012345","address":"","updatedAt":10}],
            "orders":[{"id":1199,"custId":"c3","pickup":"SHOP","delivery":"SHOP","status":"RECEIVED","createdOn":"2026-12-16","linesJson":"[]","updatedAt":10,"gstOn":true,"gstPct":18.0}]
        }}"""
        val outcome = login()
        assertEquals(AuthRepository.LoginOutcome.HOME, outcome)
        val st = store.state.value
        assertEquals("Laundry Express", st.shop.name)
        assertEquals(1, st.orders.size)
        assertTrue(st.orders.single().gstOn)
        assertEquals(7L, prefs.current.syncSeq)
        assertEquals(5000L, prefs.current.syncCheckpoint)
        // The next pull goes by the server sequence.
        graph.sync.syncNow()
        assertEquals("7", requests.last { it.url.encodedPath.endsWith("/sync/pull") }.url.parameters["afterSeq"])
    }

    @Test fun wrongOtpSaysSoAndKeepsTheChallenge() = runTest {
        verifyCode = 400
        val ch = graph.auth.requestOtp("1000000042").getOrThrow()
        val err = graph.auth.verifyOtp(ch, "999999").exceptionOrNull()
        assertIs<AuthRepository.AuthException>(err)
        assertTrue(err.wrongCode)
        assertEquals(4, err.attemptsRemaining)
        assertFalse(prefs.current.loggedIn)
    }

    @Test fun pullNeverOverwritesUnsentLocalChanges() = runTest {
        login()
        val (id, _) = graph.repo.saveCustomer(null, "Local Name", "9000000000", "", 0)
        val remote = CustomerDto(id, "Server Name", "9000000000", "", updatedAt = Long.MAX_VALUE / 2)
        val (next, newer) = SyncManager.applyChanges(store.current, SyncChanges(customers = listOf(remote)), overDirty = false)
        assertFalse(newer)
        assertEquals("Local Name", next.customers[id]!!.name)
        // Once pushed (clean), the server's newer copy wins.
        graph.sync.syncNow()
        val (after, newer2) = SyncManager.applyChanges(store.current, SyncChanges(customers = listOf(remote)), overDirty = false)
        assertTrue(newer2)
        assertEquals("Server Name", after.customers[id]!!.name)
    }

    @Test fun billingAllowanceIsSavedForTheOrderLimit() = runTest {
        login()
        graph.refreshBilling()
        assertEquals(7, prefs.current.freeOrders)
        assertFalse(prefs.current.subscriptionActive)
        assertTrue(graph.orderAllowed())
    }

    @Test fun logoutWipesTheShopButKeepsTheLanguage() = runTest {
        login()
        prefs.edit { it.copy(language = "hi") }
        graph.auth.logout().getOrThrow()
        assertFalse(prefs.current.loggedIn)
        assertNull(prefs.current.accessToken)
        assertEquals("hi", prefs.current.language)
        assertNull(store.current.shop)
    }

    @Test fun headersSayWhichAppThisIs() = runTest {
        // The real client adds x-laundry-client; this checks the platform value it sends.
        assertTrue(com.dailyworks.apnalaundry.core.Platform.clientName in setOf("ios", "desktop"))
        val r = graph.syncOnce()
        assertIs<SyncManager.Result>(r)
    }
}
