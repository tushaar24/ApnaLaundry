package com.dailyworks.apnalaundry.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import com.dailyworks.apnalaundry.App
import com.dailyworks.apnalaundry.AppGraph
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.wire
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/** A server that answers nothing (offline): every call is a 503 unless [handler] answers it. */
fun mockClient(
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData? = { null },
): HttpClient = HttpClient(MockEngine { req -> handler(req) ?: respond("", HttpStatusCode.ServiceUnavailable) }) {
    install(ContentNegotiation) { json(AuthApi.json) }
    expectSuccess = false
}

/**
 * The desktop demo's state (Main.kt MYLAUNDRY_DEMO): a signed-in sample shop, all in memory
 * (Prefs / LocalStore with no file), wired into Di through the app's own [wire].
 */
fun demoGraph(client: HttpClient = mockClient(), prefs: (com.dailyworks.apnalaundry.data.PrefsData) -> com.dailyworks.apnalaundry.data.PrefsData = { it }): AppGraph {
    val g = AppGraph(client = client, prefs = Prefs(fileName = null), store = LocalStore(fileName = null))
    runBlocking {
        g.repo.ensureSeeded("9000000000")
        g.prefs.edit { prefs(it.copy(loggedIn = true, setupDone = true, userPhone = "9000000000", language = "en", assistantOn = true)) }
        // A signed-in session (tokens far from expiry), so authed calls reach the mock server.
        g.prefs.setCredentials("test-access", Long.MAX_VALUE / 2, "test-refresh", "u1", "9000000000")
    }
    return g
}

/** A phone-sized screen (411 x 860 dp, Android's proportions so App() doesn't scale). */
@OptIn(ExperimentalTestApi::class)
fun phoneUiTest(block: suspend ComposeUiTest.() -> Unit) =
    runSkikoComposeUiTest(size = Size(411f, 860f), density = Density(1f)) {
        try { block() } catch (t: Throwable) {
            // What was on screen, to see why (in the test report's output).
            println("ON SCREEN AT FAILURE: " + runCatching { onAllNodesWithTextList() }.getOrNull())
            throw t
        }
    }

/**
 * The whole app ([App], the same path iOS and the desktop window use) on a phone-sized screen,
 * wired to [g]; [g]'s background work is stopped afterwards.
 */
@OptIn(ExperimentalTestApi::class)
fun appUiTest(g: AppGraph, block: suspend ComposeUiTest.() -> Unit) = try {
    phoneUiTest {
        wire(g)
        setContent { App() }
        waitForIdle()
        block()
    }
} finally {
    g.scope.cancel()
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.dump(label: String = "") = println("---- $label\n" + onAllNodes(isRoot()).printToString(maxDepth = 60))

/**
 * Taps run on the UI thread: navigation's lifecycle insists on the main thread
 * (Swing's, with kotlinx-coroutines-swing on the classpath), and the test body is not on it.
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.ui(action: () -> Unit) { runOnUiThread(action); waitForIdle() }

/** Taps the [n]th node showing [text] (scrolled into view first when it is in a scrolling list). */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.tap(text: String, substring: Boolean = false, n: Int = 0) = ui {
    val node = onAllNodesWithText(text, substring = substring)[n]
    runCatching { node.performScrollTo() }
    node.performClick()
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.tapDesc(desc: String, n: Int = 0) = ui {
    val node = onAllNodesWithContentDescription(desc)[n]
    runCatching { node.performScrollTo() }
    node.performClick()
}

/** Types into the text field showing [label] (its placeholder / prefix / current text). */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.typeInto(label: String, text: String, substring: Boolean = false) = ui {
    val node = onAllNodes(hasSetTextAction() and hasText(label, substring = substring))[0]
    runCatching { node.performScrollTo() }
    node.performClick()
    node.performTextInput(text)
}

/** Replaces the whole text of the field showing [label]. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.replaceText(label: String, text: String, substring: Boolean = false) = ui {
    val node = onAllNodes(hasSetTextAction() and hasText(label, substring = substring))[0]
    runCatching { node.performScrollTo() }
    node.performTextReplacement(text)
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.exists(text: String, substring: Boolean = false) = onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 5_000) =
    waitUntil(timeoutMillis = timeoutMs) { exists(text, substring) }

/** A customer with one quick-bill order (₹[amount], [pieces] clothes), as the New order screen saves it. Returns the order no. */
fun AppGraph.seedOrder(name: String = "Sunita", phone: String = "9812345678", amount: Int = 120, pieces: Int = 3): Int = runBlocking {
    val (custId, _) = repo.saveCustomer(null, name, phone, "", 0)
    val today = com.dailyworks.apnalaundry.core.AppDate.TODAY
    repo.saveOrder(
        editId = null, custId = custId, pickup = com.dailyworks.apnalaundry.domain.Route.SHOP, delivery = com.dailyworks.apnalaundry.domain.Route.SHOP,
        pickupDate = today, pickupTime24 = "", deliveryDate = "", deliveryTime24 = "", ddAuto = false, fee = 0, express = false, exAmt = 0,
        discount = 0, lines = emptyList(), quickAmount = amount, quickPieces = pieces,
    ).orderId
}

/** Closes the open bottom sheet the way a tap on its dimmed backdrop does. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.closeSheet() = ui {
    onAllNodesWithContentDescription("Close sheet").fetchSemanticsNodes().lastOrNull()?.let { node ->
        node.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke()
    } ?: error("no sheet open")
}

/** The texts on the top-most layer (the open sheet / dialog, else the screen). */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.topTexts(): List<String> {
    val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
    val top = roots.last()
    fun walk(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { t -> t.text } + n.children.flatMap { c -> walk(c) }
    return walk(top)
}

/** Every text on screen, top to bottom (all layers). */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.onAllNodesWithTextList(): List<String> {
    fun walk(n: androidx.compose.ui.semantics.SemanticsNode): List<String> {
        val t = n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }
        val mine = if (t.isEmpty()) emptyList() else listOf(t.joinToString(", ") { it.text })
        return mine + n.children.flatMap { c -> walk(c) }
    }
    return onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { walk(it) }
}

/** A text field holds exactly [text]. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.fieldShows(text: String): Boolean =
    onAllNodes(hasSetTextAction()).fetchSemanticsNodes().any {
        it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.EditableText) { androidx.compose.ui.text.AnnotatedString("\u0000") }.text == text
    }

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.onNodeWithContentDescriptionExists(desc: String) {
    check(onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty()) { "no node described \"$desc\"" }
}
