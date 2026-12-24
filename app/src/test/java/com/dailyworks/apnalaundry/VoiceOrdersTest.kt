package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.SpokenPhone
import com.dailyworks.apnalaundry.data.PhoneContact
import com.dailyworks.apnalaundry.domain.Customer
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.Order
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.PricingMode
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.domain.SeedData
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantCard
import com.dailyworks.apnalaundry.ui.screens.assistant.AssistantTools
import com.dailyworks.apnalaundry.ui.screens.assistant.OrderAsk
import com.dailyworks.apnalaundry.ui.screens.assistant.OrderFix
import com.dailyworks.apnalaundry.ui.screens.assistant.VoiceOrders
import com.dailyworks.apnalaundry.ui.screens.assistant.VoiceTurn
import com.dailyworks.apnalaundry.ui.screens.assistant.Whose
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ask's new order card for owners with voice orders on: nothing said is refused. */
class VoiceOrdersTest {
    private val today = "2026-12-24"
    private fun cust(id: String, name: String, phone: String, ago: Int = 1, address: String = "") = Customer(id, name, phone, address, 0, "Today", ago)
    private val rakeshK = cust("c1", "Rakesh Kumar", "9000000001", ago = 3)
    private val rakeshS = cust("c2", "Rakesh Sharma", "9000000002", ago = 1)
    private val sunita = cust("c3", "Sunita", "9000000003")

    private fun order(id: Int, custId: String, svc: String) = Order(
        id = id, custId = custId, pickup = Route.SHOP, delivery = Route.SHOP, pickupDate = today, pickupTime = "", deliveryDate = "", deliveryTime = "",
        ddAuto = false, status = OrderStatus.RECEIVED, cancelReason = "", fee = 0, express = false, exAmt = 0, discount = 0, pre = 0, paid = 0,
        doneAt = "", doneDate = "", createdOn = today, billSent = false, pieces = 0,
        lines = listOf(SeedData.services.first { it.id == svc }.let { OrderLine(it.id, it.name, "Shirt", 1, 10, 10, 0.0, 10) }),
    )

    private fun shop(customers: List<Customer> = listOf(rakeshK, rakeshS, sunita), orders: List<Order> = emptyList()) =
        LaundryState(shop = SeedData.shop, services = SeedData.services, customers = customers, orders = orders, ledger = emptyList(), closedDays = emptySet())

    private fun read(st: LaundryState, args: String, said: String = ""): VoiceOrders.Read =
        VoiceOrders(st, today).read(Json.parseToJsonElement(args).jsonObject, SpokenPhone.find(said))
    private fun ask(st: LaundryState, args: String, said: String = ""): OrderAsk = (read(st, args, said) as VoiceOrders.Read.Card).ask
    private fun plan(st: LaundryState, ask: OrderAsk, fix: OrderFix = OrderFix()) = VoiceOrders(st, today).plan(ask, fix)

    private val shirts = """"items":[{"item":"Shirt","qty":3}]"""

    @Test fun newNameNeedsANumberAndSaysSo() {
        val st = shop()
        val a = ask(st, """{"customer_name":"Vikas",$shirts}""")
        val p = plan(st, a)
        assertEquals(Whose.New("Vikas", ""), p.whose)
        assertFalse(p.ready)
        assertTrue(VoiceOrders(st, today).say(a).startsWith("There is no customer named Vikas. Give their 10-digit mobile number to add them."))
        assertTrue(plan(st, a, OrderFix(phone = "9876543210")).ready)
        assertFalse("9 digits can't be saved", plan(st, a, OrderFix(phone = "987654321")).ready)
    }

    @Test fun theNumberSaidWinsOverTheModels() {
        val st = shop()
        val said = "Vikas athhattar double zero ekasath saath unhattar 3 shirt"
        assertEquals("7800616069", ask(st, """{"customer_name":"Vikas","customer_phone":"780061669",$shirts}""", said).phone)
        assertEquals("7800616069", ask(st, """{"customer_name":"Vikas",$shirts}""", said).phone)
        assertEquals("7800616069", ask(st, """{"customer_name":"Vikas","customer_phone":"7800616096",$shirts}""", said).phone)
        assertEquals("said before in the chat", "9876543210", ask(st, """{"customer_name":"Vikas","customer_phone":"9876543210",$shirts}""", "2 pant bhi").phone)
        val short = ask(st, """{"customer_name":"Vikas",$shirts}""", "Vikas 947885229 4 shirt")
        assertEquals("947885229", short.phone)
        assertTrue(VoiceOrders(st, today).say(short).contains("only 9 digits"))
    }

    @Test fun twoOrdersInOneMessageKeepTheirNumbers() {
        val st = shop()
        val heard = SpokenPhone.find("Vikas 9876543210 3 shirt aur Mohan ke 2 pant")
        val taken = mutableSetOf<String>()
        fun one(args: String) = (VoiceOrders(st, today).read(Json.parseToJsonElement(args).jsonObject, heard, taken) as VoiceOrders.Read.Card).ask.phone
        assertEquals("9876543210", one("""{"customer_name":"Vikas","customer_phone":"9876543210",$shirts}"""))
        assertEquals("", one("""{"customer_name":"Mohan",$shirts}"""))
    }

    @Test fun savedCustomers() {
        val st = shop()
        assertEquals(sunita, (plan(st, ask(st, """{"customer_name":"Suneeta ji",$shirts}""")).whose as Whose.Saved).c)
        // Two of that name: the most recent first, nothing taken until one is tapped.
        val a = ask(st, """{"customer_name":"Rakesh",$shirts}""")
        assertEquals(listOf("c2", "c1"), (plan(st, a).whose as Whose.Choose).from.map { it.id })
        assertFalse(plan(st, a).ready)
        assertEquals(rakeshK, (plan(st, a, OrderFix(custId = "c1")).whose as Whose.Saved).c)
        assertTrue(plan(st, a, OrderFix(custId = "c1")).ready)
        assertEquals(Whose.New("Rakesh", ""), plan(st, a, OrderFix(isNew = true)).whose)
        // The last 4 digits settle it.
        assertEquals("c1", ask(st, """{"customer_name":"Rakesh","customer_phone":"0001",$shirts}""").custId)
        // Only a surname is asked; a first name is that one customer.
        val one = shop(customers = listOf(rakeshK, sunita))
        assertNull(ask(one, """{"customer_name":"Kumar",$shirts}""").custId)
        assertEquals(listOf("c1"), ask(one, """{"customer_name":"Kumar",$shirts}""").choices)
        assertEquals("c1", ask(one, """{"customer_name":"Rakesh",$shirts}""").custId)
        // A roughly heard name is asked, never taken.
        val rough = ask(st, """{"customer_name":"Sunit",$shirts}""")
        assertNull(rough.custId)
        assertEquals(listOf("c3"), rough.choices)
        // A known name with a number nobody has: another person.
        assertEquals(Whose.New("Sunita", "9876543210"), plan(st, ask(st, """{"customer_name":"Sunita","customer_phone":"9876543210",$shirts}""")).whose)
    }

    @Test fun aSavedNumberIsThatCustomer() {
        val st = shop()
        val a = ask(st, """{"customer_name":"Vikas","customer_phone":"9000000003",$shirts}""")
        assertEquals(Whose.Saved(sunita, byNumber = true), plan(st, a).whose)
        assertTrue(VoiceOrders(st, today).say(a).contains("already saved for Sunita"))
        val typed = ask(st, """{"customer_name":"Vikas",$shirts}""")
        assertEquals(Whose.Saved(sunita, byNumber = true), plan(st, typed, OrderFix(phone = "9000000003")).whose)
    }

    @Test fun serviceIsPickedWhenNotSaid() {
        val none = shop()
        val a = ask(none, """{"customer_name":"Sunita",$shirts}""")
        assertEquals("wi", plan(none, a).serviceId)
        // The shop mostly irons; this customer's last order was dry clean.
        val st = shop(orders = listOf(order(1, "c1", "io"), order(2, "c1", "io"), order(3, "c3", "dc")))
        assertEquals("dc", plan(st, a).serviceId)
        assertEquals("io", plan(st, ask(st, """{"customer_name":"Vikas",$shirts}""")).serviceId)
        // Tapped another: priced from that one.
        val p = plan(st, a, OrderFix(serviceId = "io"))
        assertEquals("io", p.lines.single().line.serviceId); assertEquals(30, p.total)
        // Said: that one, and still a tap to change (the model may have misheard).
        val said = plan(st, ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":2,"service_id":"io"}]}"""))
        assertEquals("io", said.serviceId); assertEquals(20, said.total)
        // Two services said: nothing to move. One of them unsaid: only that line moves.
        assertTrue(plan(st, ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":2,"service_id":"io"},{"item":"Saree","qty":1,"service_id":"dc"}]}""")).services.isEmpty())
        val mixed = ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":2,"service_id":"io"},{"item":"Saree","qty":1}]}""")
        assertEquals(listOf("io", "wi"), plan(st, mixed, OrderFix(serviceId = "wi")).lines.map { it.line.serviceId })
        // Only dry clean has a suit.
        assertEquals("dc", plan(st, ask(st, """{"customer_name":"Vikas","items":[{"item":"Suit","qty":1}]}""")).lines.single().line.serviceId)
    }

    @Test fun aNewItemGetsAPriceBoxAndJoinsTheRateCard() {
        val st = shop()
        val a = ask(st, """{"customer_name":"Sunita","items":[{"item":"sofa cover","qty":2,"service_id":"wi"},{"item":"Shirt","qty":1,"service_id":"wi"}]}""")
        val p = plan(st, a)
        assertTrue(p.lines[0].asksPrice); assertFalse(p.ready)
        assertTrue(VoiceOrders(st, today).say(a).contains("Write the price of Sofa Cover."))
        assertEquals(SeedData.services, p.rateCard)
        val done = plan(st, a, OrderFix(prices = mapOf(p.lines[0].priceKey to "90")))
        assertTrue(done.ready); assertEquals(205, done.total)
        assertEquals(90, done.rateCard.first { it.id == "wi" }.items.first { it.name == "Sofa Cover" }.price)
        // Said with a price: nothing to fill in.
        val said = plan(st, ask(st, """{"customer_name":"Sunita","items":[{"item":"sofa cover","qty":2,"price":70,"service_id":"wi"}]}"""))
        assertTrue(said.ready); assertEquals(140, said.total)
    }

    @Test fun aSaidPriceIsForThisOrderOnly() {
        val st = shop()
        val p = plan(st, ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":3,"price":15,"service_id":"io"}]}"""))
        assertEquals(15, plan(st, ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":4,"total_price":60,"service_id":"io"}]}""")).lines.single().line.price)
        assertEquals(45, p.total); assertEquals(10, p.lines.single().line.base)
        assertEquals("the rate card stays", SeedData.services, p.rateCard)
    }

    @Test fun ownersWordsForClothes() {
        val v = VoiceOrders(shop(), today)
        val wi = SeedData.services.first { it.id == "wi" }
        mapOf("trouser" to "Pant", "Pants" to "Pant", "sari" to "Saree", "chadar" to "Bedsheet", "kambal" to "Blanket", "tshirt" to "T-shirt", "shirts" to "Shirt", "शर्ट" to "Shirt", "సారీ" to "Saree")
            .forEach { (said, item) -> assertEquals(said, item, v.item(wi, said)?.name) }
        listOf("curtain", "suit", "coat", "cap", "sofa cover").forEach { assertNull(it, v.item(wi, it)) }
    }

    @Test fun byWeight() {
        val st = shop()
        val p = plan(st, ask(st, """{"customer_name":"Sunita","weights":[{"kg":5}]}"""))
        assertEquals(300, p.total); assertTrue(p.ready)
        val piecesOnly = st.copy(services = st.services.filter { it.mode == PricingMode.PIECE })
        val a = ask(piecesOnly, """{"customer_name":"Sunita","weights":[{"kg":5}]}""")
        val asks = plan(piecesOnly, a)
        assertFalse(asks.ready)
        val done = plan(piecesOnly, a, OrderFix(prices = mapOf(asks.lines[0].priceKey to "50")))
        assertEquals(250, done.total); assertEquals(piecesOnly.services.size + 1, done.rateCard.size)
    }

    @Test fun onlyWhatCannotBeGuessedIsAsked() {
        val st = shop()
        assertEquals("Which clothes did Vikas give, and how many? For example: 3 shirts, 2 pants.", (read(st, """{"customer_name":"Vikas"}""") as VoiceOrders.Read.Question).say)
        assertTrue(read(st, "{$shirts}") is VoiceOrders.Read.Question)
        // Only a number: the name is written on the card.
        assertFalse(plan(st, ask(st, """{"customer_phone":"9876543210",$shirts}""")).ready)
        // Home pickup, clothes counted later; the address is asked on the card.
        val home = ask(st, """{"customer_name":"Sunita","pickup":"home"}""")
        assertTrue(plan(st, home).needsAddress)
        assertTrue(plan(st, home, OrderFix(address = "12 MG Road")).ready)
    }

    @Test fun aPriceStaysWithTheServiceItWasSaidFor() {
        val st = shop()
        val said = ask(st, """{"customer_name":"Sunita","items":[{"item":"Dress","qty":1,"service_id":"wi","price":100}]}""")
        assertEquals(100, plan(st, said).lines[0].line.price)
        assertEquals(0, plan(st, said, OrderFix(serviceId = "io")).lines[0].line.price)
        // No service said: the price is the item's, whichever service it goes to.
        val open = ask(st, """{"customer_name":"Sunita","items":[{"item":"Dress","qty":1,"price":100}]}""")
        assertEquals(100, plan(st, open, OrderFix(serviceId = "io")).lines[0].line.price)
    }

    @Test fun contactsOfThatName() {
        val all = listOf(PhoneContact("Vikas Gupta", "9811111111"), PhoneContact("विकास", "9822222222"), PhoneContact("Akash", "9833333333"))
        assertEquals(listOf("9822222222"), VoiceOrders.contactsNamed("Vikas", all).map { it.phone })
        assertEquals(listOf("9811111111"), VoiceOrders.contactsNamed("vikas gupta", all).map { it.phone })
        assertTrue(VoiceOrders.contactsNamed("Vik", all).isEmpty())
    }

    @Test fun aBareNumberAnswersTheCard() {
        fun only(s: String) = VoiceOrders.onlyNumber(SpokenPhone.find(s), "Vikas")
        assertTrue(only("98765 43210")); assertTrue(only("Vikas ka number hai double nine three zero seven two zero nine two five"))
        assertTrue(only("नंबर है ९८७६५४३२१०"))
        assertFalse(only("Suresh 9876543210")); assertFalse(only("9876543210 3 shirt")); assertFalse(only("98765"))
    }

    @Test fun offForEveryoneElse() {
        val args = """{"customer_name":"Vikas",$shirts}"""
        val off = AssistantTools(shop(), today).run("create_order", args)
        assertNull(off.card); assertTrue(off.json.contains("Ask for their 10-digit mobile number"))
        val on = AssistantTools(shop(), today, VoiceTurn(SpokenPhone.find(""))).run("create_order", args)
        assertTrue(on.card is AssistantCard.VoiceOrder)
        assertFalse(AssistantTools.SCHEMA.toString().contains("total_price"))
        assertTrue(AssistantTools.VOICE_SCHEMA.toString().contains("total_price"))
        assertEquals(AssistantTools.SCHEMA.size, AssistantTools.VOICE_SCHEMA.size)
        assertNotNull(AssistantTools.VOICE_SCHEMA_WITH_REPLY)
    }

    @Test fun whatTheModelPutsInTheWrongPlace() {
        val st = shop()
        val iron = ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":4,"service_id":"wi"}],"note":"iron"}""")
        assertEquals("io", iron.lines[0].serviceId); assertEquals("", iron.note)
        val on = ask(st, """{"customer_name":"Sunita",$shirts,"note":"starch lagana, parso tak delivery by 2026-12-26"}""")
        assertEquals("2026-12-26", on.deliveryDate); assertEquals("starch lagana", on.note)
        val kal = ask(st, """{"customer_name":"Sunita",$shirts,"note":"kal tak chahiye"}""")
        assertEquals("2026-12-25", kal.deliveryDate); assertEquals("", kal.note)
        assertEquals("kalam ka daag hai", ask(st, """{"customer_name":"Sunita",$shirts,"note":"kalam ka daag hai"}""").note)
        // 10 kg is not also a piece called Wash & Fold.
        val kg = ask(st, """{"customer_name":"Sunita","items":[{"item":"Wash & Fold","qty":1}],"weights":[{"kg":10}]}""")
        assertEquals(1, kg.lines.size); assertEquals(600, plan(st, kg).total)
        val twice = ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":4,"total_price":60},{"item":"Shirt","qty":4,"service_id":"io"}]}""")
        assertEquals(1, twice.lines.size); assertEquals("io", twice.lines[0].serviceId); assertEquals(60, plan(st, twice).total)
        assertEquals(2, ask(st, """{"customer_name":"Sunita","items":[{"item":"Shirt","qty":4,"service_id":"wi"},{"item":"Shirt","qty":4,"service_id":"io"}]}""").lines.size)
        assertEquals(2, ask(st, """{"customer_name":"Sunita","items":[{"item":"Saree","qty":2},{"item":"Saree","qty":2,"service_id":"io"}]}""").lines.size)
    }

    @Test fun theNumberGoesToItsOwnOrder() {
        val turn = VoiceTurn(SpokenPhone.find("Rakesh Sharma 2 pant aur Vikas 9876543210 1 saree")).apply { numberGiven = true }
        val tools = AssistantTools(shop(), today, turn)
        fun made(args: String) = (tools.run("create_order", args).card as AssistantCard.VoiceOrder).ask
        assertEquals("c2", made("""{"customer_name":"Rakesh Sharma",$shirts}""").custId)
        assertEquals("9876543210", made("""{"customer_name":"Vikas","customer_phone":"9876543210",$shirts}""").phone)
    }
}
