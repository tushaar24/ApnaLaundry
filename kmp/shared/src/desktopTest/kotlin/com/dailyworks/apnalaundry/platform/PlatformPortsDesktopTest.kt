package com.dailyworks.apnalaundry.platform

import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.LogoStore
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.data.sync.ShopMediaApi
import com.dailyworks.apnalaundry.ui.tour.TourVoice
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class PlatformPortsDesktopTest {
    @Test fun guideWordsAreCleanedForSpeech() {
        assertEquals("Tap ₹ 50 , then Save", TourVoice.spoken("Tap “₹ 50” · then Save ✓ 🎉"))
        assertEquals("", TourVoice.spoken("🎉"))
    }

    @Test fun voicesForEachLanguage() {
        assertEquals(listOf("en-IN", "en-GB", "en-US"), TourVoice.voiceTags(AppLanguage.EN))
        assertEquals(listOf("hi-IN"), TourVoice.voiceTags(AppLanguage.HI))
        assertEquals(listOf("ta-IN"), TourVoice.voiceTags(AppLanguage.TA))
    }

    private fun jpeg(): ByteArray {
        val s = Surface.makeRasterN32Premul(8, 6)
        s.canvas.clear(0xFF1D4ED8.toInt())
        return s.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG)!!.bytes
    }

    @Test fun logoIsFetchedOnceThenCached() = runTest {
        val pic = jpeg()
        var fetches = 0
        val client = HttpClient(MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/public/logos/test-logo-1") -> { fetches++; respond(pic, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/jpeg")) }
                req.url.encodedPath.endsWith("/shop/logo") -> respond("""{"success":true,"logoId":"test-logo-2"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                else -> respond("", HttpStatusCode.NotFound)
            }
        }) {
            install(ContentNegotiation) { json(AuthApi.json) }
            expectSuccess = false
        }
        val prefs = Prefs(fileName = null).apply { setCredentials("A", Long.MAX_VALUE / 2, "R", "u1", "9876543210") }
        val api = ShopMediaApi(client, TokenManager(prefs, AuthApi(client)))
        try {
            val store = LogoStore(api)
            assertNull(store.cached("test-logo-1"))
            val logo = assertNotNull(store.load("test-logo-1"))
            assertEquals(8, logo.width)
            assertSame(logo, store.cached("test-logo-1"))
            // A new run: from the disk copy, not the network.
            assertNotNull(LogoStore(api).load("test-logo-1"))
            assertEquals(1, fetches)
            // Upload: the new id, already cached.
            assertEquals("test-logo-2", store.upload(pic))
            assertNotNull(store.cached("test-logo-2"))
            assertNull(store.load("missing-logo"))
        } finally {
            Platform.deleteFile("logo-test-logo-1.b64")
            Platform.deleteFile("logo-test-logo-2.b64")
        }
    }
}
