package com.dailyworks.apnalaundry.data.assistant

import com.dailyworks.apnalaundry.BuildConfig
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.data.MAIN_SHOP
import com.dailyworks.apnalaundry.data.remote.TokenManager
import com.dailyworks.apnalaundry.data.shops.ShopDirectory
import com.dailyworks.apnalaundry.data.sync.NotLoggedInException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.putJsonObject

// ---------------- what the server tells (backend routes/laundry-ask.js) ----------------

@Serializable data class AskButton(val id: String = "", val title: String = "")
@Serializable data class AskRow(val id: String = "", val title: String = "", val description: String = "")
@Serializable data class AskList(val title: String = "", val rows: List<AskRow> = emptyList())
@Serializable data class AskLink(val title: String = "", val url: String = "")
@Serializable data class AskFile(val name: String = "", val mime: String = "")
@Serializable data class AskContact(val name: String = "", val phone: String = "")

/** The parts of a card; which of them are there depends on [kind]: order | change | customers | open_chat. */
@Serializable
data class AskCard(
    val kind: String = "",
    // order
    val missing: String? = null,
    val ready: Boolean = false,
    val customer: AskCustomer? = null,
    val lines: List<AskLine> = emptyList(),
    val services: List<AskService> = emptyList(),
    val serviceId: String? = null,
    val pickup: String = "SHOP",
    val delivery: String = "SHOP",
    val address: String = "",
    val pickupDate: String = "",
    val pickupTime: String = "",
    val deliveryDate: String = "",
    val deliveryTime: String = "",
    val noDate: Boolean = false,
    val express: Int = 0,
    val fee: Int = 0,
    val discount: Int = 0,
    val discountPct: Int = 0,
    val gst: Boolean = false,
    val total: Int = 0,
    val note: String = "",
    val billNo: String = "",
    /** The question or doubt about the order, in the owner's language; [also] = what the card has no field for (GST, the bill's date…). */
    val says: List<String> = emptyList(),
    val also: List<String> = emptyList(),
    // change: [pay] = the amount a way of paying is asked for; [one] = one payment; [del] = it deletes something
    val pay: Int = 0,
    val one: Boolean = false,
    val del: Boolean = false,
    // customers / open_chat
    val message: String = "",
    val picture: Boolean = false,
    val people: List<AskPerson> = emptyList(),
    val left: AskLeft = AskLeft(),
    val name: String = "",
    val phone: String = "",
    val notes: List<String> = emptyList(),
)

/** kind: saved | new | choose ([from] = the saved ones with that name). */
@Serializable data class AskCustomer(val kind: String = "", val id: String = "", val name: String = "", val phone: String = "", val from: List<AskPerson> = emptyList())
@Serializable data class AskPerson(val id: String = "", val name: String = "", val phone: String = "")
@Serializable data class AskService(val id: String = "", val name: String = "")
@Serializable data class AskCloth(val name: String = "", val qty: Int = 0)
@Serializable data class AskLeft(val noPhone: Int = 0, val stopped: Int = 0, val recent: Int = 0, val over: Int = 0)

@Serializable
data class AskLine(
    /** Names this line in a change; another one after every change. */
    val key: String = "",
    val serviceId: String = "", val service: String = "", val item: String = "", val qty: Int = 0, val kg: Double = 0.0,
    val price: Int = 0, val amount: Int = 0, val weight: Boolean = false, val asksPrice: Boolean = false, val asksKilos: Boolean = false,
    val clothes: List<AskCloth> = emptyList(),
)

@Serializable
data class AskMessage(
    val id: String = "",
    val at: Long = 0,
    /** me | assistant */
    val from: String = "assistant",
    val text: String = "",
    /** text | voice | photo | file | contact | tap (one of [buttons] was tapped: not shown) */
    val kind: String = "text",
    val done: Boolean = true,
    val clientId: String = "",
    val lang: String = "",
    val file: AskFile? = null,
    val buttons: List<AskButton> = emptyList(),
    val list: AskList? = null,
    val link: AskLink? = null,
    val contact: AskContact? = null,
    /** The shop it is about, when the owner has several. */
    val shop: String = "",
    /** open | saved | undone | cancelled | replaced | sent | told; "" = not a card. */
    val state: String = "",
    val orderNo: String = "",
    val orderId: Int = 0,
    val card: AskCard? = null,
    /** The card this message is the answer of ("Saved", with Undo on it). */
    val about: String = "",
) {
    val mine: Boolean get() = from == "me"
}

@Serializable
data class AskPage(
    val success: Boolean = false, @Serializable(with = EachMessage::class) val messages: List<AskMessage> = emptyList(), val more: Boolean = false,
    /** The newest change in it: what /updates goes on from. */
    val at: Long = 0, val busy: Boolean = false,
    /** Something was written to the books: this phone fetches it. */
    val sync: Boolean = false,
    val message: String? = null, val code: String? = null,
)

/**
 * Message by message: one that this app can't read (a newer server) is shown by its words alone, or left out, and never
 * takes the rest of the chat with it.
 */
internal object EachMessage : KSerializer<List<AskMessage>> {
    private val each = ListSerializer(JsonElement.serializer())
    override val descriptor = each.descriptor
    override fun serialize(encoder: Encoder, value: List<AskMessage>) = ListSerializer(AskMessage.serializer()).serialize(encoder, value)
    override fun deserialize(decoder: Decoder): List<AskMessage> {
        val json = (decoder as JsonDecoder).json
        fun read(e: JsonElement) = runCatching { json.decodeFromJsonElement(AskMessage.serializer(), e) }.getOrNull()
        return each.deserialize(decoder).mapNotNull { e -> read(e) ?: (e as? JsonObject)?.let { read(JsonObject(it - "card")) } }
    }
}

@Serializable data class AskSent(val success: Boolean = false, val message: AskMessage? = null)
@Serializable private data class AskProblem(val message: String = "", val code: String = "")
@Serializable data class AskCardChanged(val success: Boolean = false, val message: String? = null, val card: AskMessage? = null)

/** What the chat ([AskChat]) needs of the server. */
interface AskServer {
    suspend fun messages(before: Long = 0): AskPage
    suspend fun updates(since: Long, wait: Int): AskPage
    suspend fun text(clientId: String, text: String): AskMessage
    suspend fun tap(clientId: String, on: String, id: String, title: String): AskMessage
    suspend fun contacts(clientId: String, people: List<Pair<String, String>>): AskMessage
    suspend fun voice(clientId: String, audio: ByteArray): AskMessage
    suspend fun file(clientId: String, bytes: ByteArray, mime: String, name: String, caption: String): AskMessage
    suspend fun edit(card: String, change: JsonObject): AskCardChanged
    suspend fun download(message: String): ByteArray?
}

/**
 * "Ask" on the WhatsApp assistant's engine (/api/laundry/ask, 1.0.38): the server understands, looks into the books
 * and makes the cards; this phone shows them. The answer to a message comes with [updates], not with the call that
 * sent it. Every message has an id from this phone, so one sent twice on a bad network is one message.
 */
class AskApi(
    private val client: HttpClient,
    private val tokens: TokenManager,
    private val shops: ShopDirectory,
) : AskServer {
    private val base = BuildConfig.API_BASE_URL + "/ask"

    /** One page of the chat, oldest first; [before] = the time of the oldest message here. */
    override suspend fun messages(before: Long): AskPage = page(call { t ->
        client.get("$base/messages") { start(t); if (before > 0) parameter("before", before) }
    })

    /** What is new or changed since [since]; the server waits up to [wait] seconds for it. */
    override suspend fun updates(since: Long, wait: Int): AskPage = page(call { t ->
        client.get("$base/updates") {
            start(t); parameter("since", since); parameter("wait", wait)
            timeout { requestTimeoutMillis = (wait + 15) * 1000L; socketTimeoutMillis = (wait + 15) * 1000L }
        }
    })

    override suspend fun text(clientId: String, text: String): AskMessage = sent(json(clientId) { put("text", text) })

    /** A button or a row of a list of the message [on]. */
    override suspend fun tap(clientId: String, on: String, id: String, title: String): AskMessage =
        sent(json(clientId) { putJsonObject("tap") { put("on", on); put("id", id); put("title", title) } })

    override suspend fun contacts(clientId: String, people: List<Pair<String, String>>): AskMessage =
        sent(json(clientId) { putJsonArray("contacts") { people.forEach { (n, p) -> addJsonObject { put("name", n); put("phone", p) } } } })

    /** A voice note (AAC in .m4a). */
    override suspend fun voice(clientId: String, audio: ByteArray): AskMessage = sent(call { t ->
        client.post("$base/voice") { start(t); slow(); parameter("clientId", clientId); setBody(ByteArrayContent(audio, ContentType("audio", "mp4"))) }
    })

    override suspend fun file(clientId: String, bytes: ByteArray, mime: String, name: String, caption: String): AskMessage = sent(call { t ->
        client.post("$base/files") {
            start(t); slow(); parameter("clientId", clientId); parameter("name", name); parameter("caption", caption)
            setBody(ByteArrayContent(bytes, runCatching { ContentType.parse(mime) }.getOrDefault(ContentType.Application.OctetStream)))
        }
    })

    /** An order card changed by tapping on it. → the card as it is now, and why when it couldn't be. */
    override suspend fun edit(card: String, change: JsonObject): AskCardChanged {
        val res = call { t ->
            client.post("$base/cards/$card") { start(t); contentType(ContentType.Application.Json); setBody(buildJsonObject { put("edit", change); put("lang", I18n.language.code) }) }
        }
        return runCatching { res.body<AskCardChanged>() }.getOrNull()?.takeIf { it.card != null } ?: throw failure(res)
    }

    /** The bytes of a message's photo or file; null = it isn't kept any more. */
    override suspend fun download(message: String): ByteArray? {
        val res = call { t -> client.get("$base/files/$message") { start(t); slow() } }
        return if (res.status.value in 200..299) res.body<ByteArray>() else null
    }

    // ---------------- helpers ----------------

    private fun json(clientId: String, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject { put("clientId", clientId); more() }

    private suspend fun sent(body: JsonObject): AskMessage = sent(call { t ->
        client.post("$base/messages") { start(t); contentType(ContentType.Application.Json); setBody(body) }
    })

    private suspend fun sent(res: HttpResponse): AskMessage {
        if (res.status.value !in 200..299) throw failure(res)
        return res.body<AskSent>().message ?: throw AssistantException("server")
    }

    private suspend fun page(res: HttpResponse): AskPage = if (res.status.value in 200..299) res.body() else throw failure(res)

    private suspend fun failure(res: HttpResponse): AssistantException {
        val p = runCatching { res.body<AskProblem>() }.getOrNull()
        return AssistantException(when {
            p?.code == "ASK_OFF" || (res.status.value == 404 && p == null) -> "off"
            res.status.value == 413 -> "too_big"
            else -> "server"
        })
    }

    private fun HttpRequestBuilder.start(token: String) {
        bearerAuth(token)
        parameter("lang", I18n.language.code)
        // The main shop sends nothing, as everywhere (SyncApi).
        val shop = shops.activeId.value
        if (shop != MAIN_SHOP) header("X-Laundry-Shop", shop)
    }

    private fun HttpRequestBuilder.slow() = timeout { requestTimeoutMillis = 90_000; socketTimeoutMillis = 90_000 }

    private suspend fun call(block: suspend (String) -> HttpResponse): HttpResponse {
        val token = tokens.validAccessToken() ?: throw NotLoggedInException()
        val first = block(token)
        if (first.status.value != 401) return first
        val fresh = tokens.forceRefresh() ?: throw NotLoggedInException()
        return block(fresh)
    }
}
