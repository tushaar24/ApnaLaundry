package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.data.MAIN_SHOP
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.shops.ShopRef
import com.dailyworks.apnalaundry.data.shops.StaffCtx
import com.dailyworks.apnalaundry.data.shops.staffShopId
import com.dailyworks.apnalaundry.data.sync.PlanRequiredException
import com.dailyworks.apnalaundry.domain.Route
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Multi-shop and staff (data/shops, data/staff, IdPool, SyncManager per shop) against a fake /api/laundry. */
class ShopsStaffTest {
    private val requests = mutableListOf<HttpRequestData>()
    private var addShopStatus = HttpStatusCode.OK
    private var staffPullStatus = HttpStatusCode.OK
    private var contexts = """[]"""
    private var verifyBody = """{"success":true,"user":{"id":"u1","phone":"1000000042"},"accessToken":"A","accessExpiresAt":"2099-01-01T00:00:00.000Z","refreshToken":"R","isNewUser":true}"""

    private fun MockRequestHandleScope.ok(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private val client = HttpClient(MockEngine { req ->
        requests += req
        val path = req.url.encodedPath
        val auth = req.headers[HttpHeaders.Authorization]
        when {
            path.endsWith("/auth/request-otp") -> ok("""{"success":true,"challengeId":"ch1","challengeToken":"tok1","attemptsRemaining":5}""")
            path.endsWith("/auth/verify-otp") -> ok(verifyBody)
            path.endsWith("/sync/push") -> ok("""{"success":true,"applied":1}""")
            path.endsWith("/sync/pull") && auth == "Bearer STAFF" && staffPullStatus != HttpStatusCode.OK -> ok("{}", staffPullStatus)
            path.endsWith("/sync/pull") && auth == "Bearer STAFF" -> ok(
                """{"success":true,"checkpoint":9,"seq":3,"changes":{"shop":{"name":"Sharma Laundry","phone":"9811111111","expressPct":0,"nextOrder":500,"nextCust":20,"updatedAt":5,"onboardingStep":"done"}},
                   "staff":{"staffId":"s1","name":"Ramesh","permissions":{"take_orders":true},"ownerPlanActive":true}}""",
            )
            path.endsWith("/sync/pull") -> ok("""{"success":true,"checkpoint":5000,"seq":7,"changes":{}}""")
            path.endsWith("/shops") && req.method.value == "POST" ->
                if (addShopStatus == HttpStatusCode.OK) ok("""{"success":true,"shop":{"id":"shop-2","name":"Shine Laundry","createdAt":"2026-12-17T00:00:00.000Z"}}""")
                else ok("""{"success":false,"code":"PLAN_REQUIRED"}""", addShopStatus)
            path.endsWith("/shops") -> ok("""{"success":true,"shops":[{"id":"main","name":""},{"id":"shop-2","name":"Shine Laundry"}]}""")
            path.endsWith("/me/contexts") -> ok("""{"success":true,"contexts":$contexts}""")
            path.endsWith("/ids/reserve") -> ok("""{"success":true,"from":700,"to":720}""")
            path.endsWith("/experiments") -> ok("""{"success":true,"experiments":{"guide":"guide","staff":true}}""")
            path.endsWith("/staff") -> ok("""{"success":true,"planActive":true,"staff":[{"id":"st1","name":"Ramesh Kumar","phone":"9822222222","occupation":"counter","permissions":{"take_orders":true,"deliver":false},"today":{"orders":6,"collected":1240}}]}""")
            path.endsWith("/billing/status") -> ok("""{"success":true,"hasActiveSubscription":false,"freeOrders":5}""")
            else -> ok("{}", HttpStatusCode.NotFound)
        }
    }) {
        install(ContentNegotiation) { json(AuthApi.json) }
        expectSuccess = false
    }

    private lateinit var prefs: Prefs
    private lateinit var graph: AppGraph

    @BeforeTest fun setUp() {
        AppDate.pinnedNow = LocalDateTime(2026, 12, 17, 11, 30)
        prefs = Prefs(fileName = null)
        graph = AppGraph(client, prefs, LocalStore(fileName = null))
    }

    @AfterTest fun tearDown() { AppDate.pinnedNow = null }

    private suspend fun login() {
        val ch = graph.auth.requestOtp("1000000042").getOrThrow()
        graph.auth.verifyOtp(ch, "100002").getOrThrow()
    }

    private val ctx = """{"staffId":"s1","token":"STAFF","name":"Ramesh","shopName":"Sharma Laundry","ownerName":"Sharma","permissions":{"take_orders":true}}"""

    @Test fun directoryKeepsMainFirstAndFallsBackWhenTheOpenShopGoes() {
        val dir = ShopDirectory(Prefs(fileName = null), LocalStore(fileName = null))
        assertEquals(listOf(ShopRef(MAIN_SHOP)), dir.list())
        dir.save(listOf(ShopRef("b", "B"), ShopRef(MAIN_SHOP, "Main")))
        assertEquals(listOf(MAIN_SHOP, "b"), dir.list().map { it.id })
        dir.switchTo("b")
        assertEquals("b", dir.activeRef.value.id)
        dir.remove("b")
        assertEquals(MAIN_SHOP, dir.activeId.value)
        dir.remove(MAIN_SHOP) // never
        assertEquals(1, dir.list().size)
    }

    @Test fun eachShopHasItsOwnDataAndTheScreenFollowsTheSwitch() = runTest {
        login()
        graph.repo.saveCustomer(null, "Main Customer", "9000000001", "", 0)
        graph.shopsRepo.add("Shine Laundry", "9876543210")
        // Switched to the new shop: its services came along, its customers didn't.
        assertEquals("shop-2", graph.shops.activeId.value)
        assertEquals("Shine Laundry", graph.repo.state.value.shop.name)
        assertEquals("9876543210", graph.repo.billPhoneOf("shop-2"))
        assertTrue(graph.repo.state.value.customers.isEmpty())
        assertTrue(graph.repo.state.value.services.isNotEmpty())
        graph.shops.switchTo(MAIN_SHOP)
        assertEquals("Main Customer", graph.repo.state.value.customers.single().name)
    }

    @Test fun anExtraShopSyncsWithItsOwnHeader() = runTest {
        login()
        graph.shopsRepo.add("Shine Laundry")
        requests.clear()
        graph.sync.syncNow()
        val pushes = requests.filter { it.url.encodedPath.endsWith("/sync/push") }
        assertTrue(pushes.any { it.headers["X-Laundry-Shop"] == "shop-2" })
        // The main shop sends no header, as before multi-shop.
        assertTrue(requests.filter { it.url.encodedPath.endsWith("/sync/pull") }.any { it.headers["X-Laundry-Shop"] == null })
        assertTrue(prefs.syncPos("shop-2").fullPullDone)
    }

    @Test fun aThirdShopWithoutAPlanSaysPlan() = runTest {
        login()
        addShopStatus = HttpStatusCode.Forbidden
        assertFailsWith<PlanRequiredException> { graph.shopsRepo.add("Third") }
    }

    @Test fun shopListComesFromTheServer() = runTest {
        login()
        graph.shopsRepo.refresh()
        assertEquals(listOf(MAIN_SHOP, "shop-2"), graph.shops.list().map { it.id })
        graph.shopsRepo.refreshStaffEnabled()
        assertTrue(prefs.current.staffEnabled)
    }

    @Test fun staffOnlyLoginOpensTheOwnersShopWithTheStaffToken() = runTest {
        verifyBody = """{"success":true,"phone":"9822222222","contexts":[$ctx]}"""
        login()
        assertTrue(prefs.current.loggedIn)
        assertEquals("STAFF", prefs.current.accessToken)
        val main = graph.shops.list().first()
        assertEquals("s1", main.staff?.staffId)
        assertTrue(graph.staffOnly)
        // Its pull uses the staff token and no shop header; the shop came down.
        val pull = requests.last { it.url.encodedPath.endsWith("/sync/pull") }
        assertEquals("Bearer STAFF", pull.headers[HttpHeaders.Authorization])
        assertNull(pull.headers["X-Laundry-Shop"])
        assertEquals("Sharma Laundry", graph.repo.state.value.shop.name)
        assertTrue(prefs.current.staffWelcomePending)
    }

    @Test fun aStaffShopNumbersOrdersFromItsReservedBlock() = runTest {
        verifyBody = """{"success":true,"phone":"9822222222","contexts":[$ctx]}"""
        login()
        assertEquals(700 to 720, prefs.idBlock(MAIN_SHOP, "order"))
        val (cust, _) = graph.repo.saveCustomer(null, "Asha", "9000000002", "", 0)
        assertEquals("c700", cust)
        val r = graph.repo.saveOrder(
            null, cust, Route.SHOP, Route.SHOP, AppDate.TODAY, "", "", "", true, 0, false, 0, 0, emptyList(), quickAmount = 100,
        )
        assertEquals(700, r.orderId)
    }

    @Test fun ownerAddedAsStaffIsToldAndARemovedStaffShopLeaves() = runTest {
        login()
        contexts = "[$ctx]"
        graph.shopsRepo.refreshStaff()
        val id = staffShopId("s1")
        assertEquals(id, graph.shops.list().last().id)
        // The owner removes them: the staff token now gets 401 — the shop leaves this phone, no logout.
        staffPullStatus = HttpStatusCode.Unauthorized
        graph.sync.syncNow()
        assertTrue(graph.shops.list().none { it.id == id })
        assertTrue(prefs.current.loggedIn)
    }

    @Test fun ownerPlanEndLocksTheStaffShop() {
        val st = StaffCtx("s1", "T", ownerPlanActive = true, ownerPlanUntil = 1_000)
        assertTrue(st.planOn(now = 999))
        assertTrue(!st.planOn(now = 1_000))
        assertTrue(!st.copy(ownerPlanActive = false, ownerPlanUntil = null).planOn(now = 0))
    }

    @Test fun staffListLoadsForTheShopOnScreen() = runTest {
        login()
        graph.staff.refresh()
        val m = graph.staff.staff.value!!.single()
        assertEquals("Ramesh Kumar", m.name)
        assertEquals(6, m.todayOrders)
        assertTrue(prefs.shopHasStaff(MAIN_SHOP))
    }

    @Test fun logoutForgetsExtraShops() = runTest {
        login()
        graph.shopsRepo.add("Shine Laundry")
        graph.auth.logout().getOrThrow()
        assertEquals(listOf(MAIN_SHOP), graph.shops.list().map { it.id })
        assertEquals(MAIN_SHOP, graph.shops.activeId.value)
    }
}
