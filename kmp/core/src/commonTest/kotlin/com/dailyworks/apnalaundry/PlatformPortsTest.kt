package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.PhoneDigits
import com.dailyworks.apnalaundry.data.AppConfigRepository
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.experiments.CustomerFlow
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.youTubeId
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Android-only stand-ins ported to the iOS app: contacts rules, app config, A/B groups, logo + sample bill calls. */
class PlatformPortsTest {
    private val requests = mutableListOf<HttpRequestData>()
    private val replies = mutableMapOf<String, Pair<HttpStatusCode, String>>()

    private val client = HttpClient(MockEngine { req ->
        requests += req
        val key = replies.keys.firstOrNull { req.url.encodedPath.endsWith(it) }
        val (status, body) = key?.let { replies[it] } ?: (HttpStatusCode.NotFound to "{}")
        if (key == "/public/logos/L1") respond(byteArrayOf(1, 2, 3), status, headersOf(HttpHeaders.ContentType, "image/jpeg"))
        else respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }) {
        install(ContentNegotiation) { json(AuthApi.json) }
        expectSuccess = false
    }

    private fun graph(loggedIn: Boolean = true): AppGraph {
        val prefs = Prefs(fileName = null)
        if (loggedIn) prefs.setCredentials("A", Long.MAX_VALUE / 2, "R", "u1", "9876543210")
        return AppGraph(client, prefs, LocalStore(fileName = null))
    }

    // ---- contacts ----

    @Test fun tenDigitsKeepsIndianMobilesOnly() {
        assertEquals("9876543210", PhoneDigits.tenDigits("+91 98765-43210"))
        assertEquals("9876543210", PhoneDigits.tenDigits("098765 43210"))
        assertEquals("9876543210", PhoneDigits.tenDigits("9876543210"))
        assertNull(PhoneDigits.tenDigits("011 2345 6789"), "a landline isn't a mobile")
        assertNull(PhoneDigits.tenDigits("12345"))
        assertNull(PhoneDigits.tenDigits("+1 415 555 0100"))
    }

    @Test fun contactsAreSortedDedupedAndNamed() {
        val rows = listOf(
            "zoya" to "+91 99999 00000",
            "Amit" to "98765 43210",
            "amit (work)" to "+919876543210", // same number: first by name wins
            "" to "9123456789",
            "Office" to "011 2345 6789",
        )
        assertEquals(
            listOf("9123456789" to "9123456789", "Amit" to "9876543210", "zoya" to "9999900000"),
            PhoneDigits.contacts(rows),
        )
    }

    // ---- app config ----

    @Test fun youTubeIdsFromEveryLinkShape() {
        assertEquals("Z5Si-Uw8euo", youTubeId("https://youtu.be/Z5Si-Uw8euo"))
        assertEquals("Z5Si-Uw8euo", youTubeId("https://www.youtube.com/watch?feature=x&v=Z5Si-Uw8euo"))
        assertEquals("Z5Si-Uw8euo", youTubeId("https://youtube.com/shorts/Z5Si-Uw8euo?si=1"))
        assertNull(youTubeId("https://example.com/video"))
    }

    @Test fun demoVideoComesFromServerAndSurvivesBadAnswers() = runTest {
        val g = graph(loggedIn = false)
        assertEquals(AppConfigRepository.DEFAULT_DEMO_VIDEO, g.appConfig.demoVideoUrl.first())
        replies["/app-config"] = HttpStatusCode.OK to """{"success":true,"demoVideoUrl":" https://youtu.be/abcdefghijk "}"""
        g.appConfig.refresh()
        assertEquals("https://youtu.be/abcdefghijk", g.appConfig.demoVideoUrl.first())
        // Not a YouTube link / server down: the saved one stays.
        replies["/app-config"] = HttpStatusCode.OK to """{"success":true,"demoVideoUrl":"https://example.com"}"""
        g.appConfig.refresh()
        replies["/app-config"] = HttpStatusCode.InternalServerError to "{}"
        g.appConfig.refresh()
        assertEquals("https://youtu.be/abcdefghijk", g.appConfig.demoVideoUrl.first())
        // Kept on logout, like Android.
        g.prefs.logoutAndReset()
        assertEquals("https://youtu.be/abcdefghijk", g.appConfig.demoVideoUrl.first())
    }

    // ---- experiments ----

    @Test fun experimentGroupsAreSaved() = runTest {
        val g = graph()
        replies["/experiments"] = HttpStatusCode.OK to
            """{"success":true,"experiments":{"guide":"guide","customerFlow":"v2_no_address","servicesSetup":"scratch","billContactsAsk":"ask","staff":true,"futureKey":1}}"""
        g.experiments.refresh()
        assertEquals("guide", g.prefs.guideVariant.first())
        assertEquals(CustomerFlow.NO_ADDRESS, CustomerFlow.of(g.prefs.customerFlow.first()))
        assertEquals("scratch", g.prefs.servicesSetup.first())
        assertEquals("ask", g.prefs.billContactsAsk.first())
        assertEquals(true, g.experiments.lastGroups?.staff)
        assertEquals("Bearer A", requests.last().headers[HttpHeaders.Authorization])

        // The server stops a test / sends junk: the old flow; the guide group stays as it was.
        replies["/experiments"] = HttpStatusCode.OK to """{"success":true,"experiments":{"guide":"weird","servicesSetup":"weird"}}"""
        g.experiments.refresh()
        assertEquals("guide", g.prefs.guideVariant.first())
        assertNull(g.prefs.customerFlow.first())
        assertNull(g.prefs.servicesSetup.first())
        assertNull(g.prefs.billContactsAsk.first())

        // Offline: everything saved stays.
        replies["/experiments"] = HttpStatusCode.OK to """{"success":true,"experiments":{"customerFlow":"v1_auto_sheet","billContactsAsk":"no_ask"}}"""
        g.experiments.refresh()
        replies["/experiments"] = HttpStatusCode.BadGateway to "{}"
        g.experiments.refresh()
        assertEquals("v1_auto_sheet", g.prefs.customerFlow.first())
        assertEquals("no_ask", g.prefs.billContactsAsk.first())
    }

    @Test fun billContactsAnswersSurviveLogout() = runTest {
        val g = graph()
        g.prefs.setBillContactsAsk("ask")
        g.prefs.setBillContactsAsked()
        g.prefs.setTourMuted(true)
        g.prefs.setGuideVariant("guide")
        g.prefs.logoutAndReset()
        assertEquals("ask", g.prefs.billContactsAsk.first())
        assertTrue(g.prefs.current.billContactsAsked)
        assertTrue(g.prefs.tourMuted.first())
        assertNull(g.prefs.guideVariant.first(), "the A/B group is the account's")
    }

    // ---- logo + sample bill ----

    @Test fun logoUploadAndDownload() = runTest {
        val g = graph()
        replies["/shop/logo"] = HttpStatusCode.OK to """{"success":true,"logoId":"L9"}"""
        assertEquals("L9", g.media.uploadLogo("AAEC"))
        val body = (requests.last().body as TextContent).text
        assertEquals("""{"contentType":"image/jpeg","dataBase64":"AAEC"}""", body)
        replies["/public/logos/L1"] = HttpStatusCode.OK to ""
        assertContentEquals(byteArrayOf(1, 2, 3), g.media.fetchLogo("L1"))
        assertNull(requests.last().headers[HttpHeaders.Authorization], "logos are public")
        assertNull(g.media.fetchLogo("missing"))
    }

    @Test fun sampleBillLink() = runTest {
        val g = graph()
        replies["/bills/sample/link"] = HttpStatusCode.OK to """{"success":true,"token":"tok42"}"""
        assertEquals("tok42", g.media.sampleBillLink())
        assertEquals("POST", requests.last().method.value)
    }
}
