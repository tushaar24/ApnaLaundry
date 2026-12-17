package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppDate
import com.dailyworks.apnalaundry.data.LaundryRepository
import com.dailyworks.apnalaundry.data.local.LocalStore
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.LedgerKind
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.PayMethod
import com.dailyworks.apnalaundry.domain.Route
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The shop's day end to end on the iOS data layer: customer → order → pickup → ready → delivery → khata → undo. */
class RepositoryFlowTest {
    private lateinit var store: LocalStore
    private lateinit var repo: LaundryRepository

    @BeforeTest fun setUp() {
        AppDate.pinnedNow = LocalDateTime(2026, 12, 17, 11, 30)
        store = LocalStore(fileName = null)
        repo = LaundryRepository(store)
    }

    @AfterTest fun tearDown() { AppDate.pinnedNow = null }

    private fun shirts(n: Int) = OrderLine("wi", "Wash & Iron", "Shirt", n, 25, 25, 0.0, 25 * n)

    private suspend fun newCustomer(baaki: Int = 0) = repo.saveCustomer(null, "Priya Sharma", "9876543210", "", baaki).first

    private suspend fun newOrder(cust: String, lines: List<OrderLine>, pickup: Route = Route.SHOP) = repo.saveOrder(
        editId = null, custId = cust, pickup = pickup, delivery = Route.SHOP, pickupDate = AppDate.TODAY, pickupTime24 = "",
        deliveryDate = AppDate.add(AppDate.TODAY, 2), deliveryTime24 = "", ddAuto = true, fee = 0, express = false, exAmt = 0,
        discount = 0, lines = lines,
    )

    @Test fun seedingGivesTheDefaultRateCardAndSetup() = runTest {
        repo.ensureSeeded("9876500000")
        val st = store.state.value
        assertEquals(4, st.services.size)
        assertEquals("9876500000", st.shop.billPhone)
        assertFalse(repo.isOnboarded())
        repo.setOnboardingStep("done")
        assertTrue(repo.isOnboarded())
        // Seeding twice changes nothing.
        repo.ensureSeeded("1111111111")
        assertEquals("9876500000", store.state.value.shop.billPhone)
    }

    @Test fun ordersAreNumberedFromTheShopCounter() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer()
        assertEquals("c1", c)
        val a = newOrder(c, listOf(shirts(2)))
        val b = newOrder(c, listOf(shirts(1)))
        assertEquals(1001, a.orderId)
        assertEquals(1002, b.orderId)
        assertEquals(1003, store.state.value.shop.nextOrder)
        // Every row is waiting to be pushed.
        assertTrue(store.current.orders.values.all { it.dirty })
        assertTrue(store.current.shop!!.dirty)
    }

    @Test fun shopOrderIsReceivedAndHomePickupIsToPickUp() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer()
        val shop = newOrder(c, listOf(shirts(2)))
        val home = newOrder(c, emptyList(), pickup = Route.HOME)
        assertEquals(OrderStatus.RECEIVED, store.state.value.orders.first { it.id == shop.orderId }.status)
        assertEquals(OrderStatus.CREATED, store.state.value.orders.first { it.id == home.orderId }.status)
        repo.markPickedUp(home.orderId)
        assertEquals(OrderStatus.RECEIVED, store.state.value.orders.first { it.id == home.orderId }.status)
    }

    @Test fun deliveryBillsTheOrderAndSettlesOldBaakiFirst() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer(baaki = 100)
        val o = newOrder(c, listOf(shirts(4))) // ₹100
        var st = store.state.value
        assertEquals(200, LaundryMath.balance(c, st.ledger, st.orders)) // old 100 + open order 100
        repo.markReady(o.orderId, AppDate.add(AppDate.TODAY, 1))
        val res = repo.deliverSplit(o.orderId, listOf(PayMethod.CASH to 150, PayMethod.UPI to 20))
        assertNotNull(res.undo)
        st = store.state.value
        val delivered = st.orders.first { it.id == o.orderId }
        assertEquals(OrderStatus.DELIVERED, delivered.status)
        assertEquals(100, delivered.paid)
        val got = st.ledger.filter { it.kind == LedgerKind.GOT }
        assertEquals(listOf(150, 20), got.map { it.amt })
        assertEquals(100, got[0].cover); assertEquals(50, got[0].toOld)
        assertEquals(0, got[1].cover); assertEquals(20, got[1].toOld)
        assertEquals(30, LaundryMath.balance(c, st.ledger, st.orders)) // 200 − 170
        // Delivering again never bills twice.
        repo.deliver(o.orderId, 50, PayMethod.CASH)
        assertEquals(1, store.state.value.ledger.count { it.kind == LedgerKind.BILL })
    }

    @Test fun receivePaymentGoesToOldBaakiThenAdvance() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer(baaki = 100)
        repo.receivePayment(c, 130, PayMethod.UPI)
        val st = store.state.value
        val e = st.ledger.last()
        assertEquals(100, e.toOld); assertEquals(30, e.toAdv)
        assertEquals(-30, LaundryMath.balance(c, st.ledger, st.orders))
    }

    @Test fun undoRemovesWhatTheCommandMadeAsTombstones() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer()
        val o = newOrder(c, listOf(shirts(2)))
        val res = repo.deliver(o.orderId, 50, PayMethod.CASH)
        repo.restore(res.undo!!)
        val st = store.state.value
        assertEquals(OrderStatus.RECEIVED, st.orders.first { it.id == o.orderId }.status)
        assertTrue(st.ledger.none { it.ref == o.orderId })
        // The undone entries stay as dirty tombstones, so the server deletes them too.
        assertTrue(store.current.ledger.values.filter { it.ref == o.orderId }.all { it.deleted && it.dirty })
    }

    @Test fun undeliverTakesTheBillOffAndKeepsThePayments() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer()
        val o = newOrder(c, listOf(shirts(4))) // ₹100
        repo.deliver(o.orderId, 60, PayMethod.CASH)
        repo.setStatus(o.orderId, OrderStatus.READY)
        val st = store.state.value
        val back = st.orders.first { it.id == o.orderId }
        assertEquals(OrderStatus.READY, back.status)
        assertEquals(60, back.pre)
        assertEquals(0, st.ledger.count { it.kind == LedgerKind.BILL })
        assertEquals(40, LaundryMath.balance(c, st.ledger, st.orders))
    }

    @Test fun editingADeliveredOrderPutsTheDifferenceOnTheKhata() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer()
        val o = newOrder(c, listOf(shirts(4))) // ₹100
        repo.deliver(o.orderId, 100, PayMethod.CASH)
        repo.saveOrder(
            editId = o.orderId, custId = c, pickup = Route.SHOP, delivery = Route.SHOP, pickupDate = AppDate.TODAY,
            pickupTime24 = "", deliveryDate = AppDate.TODAY, deliveryTime24 = "", ddAuto = false, fee = 0, express = false,
            exAmt = 0, discount = 0, lines = listOf(shirts(5)),
        )
        val st = store.state.value
        assertEquals(25, st.ledger.single { it.kind == LedgerKind.ADJ }.amt)
        assertEquals(25, LaundryMath.balance(c, st.ledger, st.orders))
    }

    @Test fun deleteOrderLeavesTheBalanceAsIfItNeverExisted() = runTest {
        repo.ensureSeeded("9876500000")
        val c = newCustomer()
        val o = newOrder(c, listOf(shirts(4)))
        repo.deliver(o.orderId, 0, PayMethod.CASH)
        repo.deleteOrder(o.orderId)
        val st = store.state.value
        assertTrue(st.orders.isEmpty())
        assertEquals(0, LaundryMath.balance(c, st.ledger, st.orders))
        // Deleted orders still count against the free orders.
        assertEquals(1, repo.freeLimitOrderCount())
    }

    @Test fun keepsAtLeastOneService() = runTest {
        repo.ensureSeeded("9876500000")
        for (s in store.state.value.services.drop(1)) repo.deleteService(s.id)
        assertEquals(1, store.state.value.services.size)
        repo.deleteService(store.state.value.services.single().id)
        assertEquals(1, store.state.value.services.size)
    }
}

class BillMessageTest {
    @Test fun billMessageCarriesTheTotalAndLink() = kotlinx.coroutines.test.runTest {
        AppDate.pinnedNow = LocalDateTime(2026, 12, 17, 11, 30)
        try {
            val store = LocalStore(fileName = null)
            val repo = LaundryRepository(store)
            repo.ensureSeeded("9876500000")
            repo.updateShop("Sharma Dry Cleaners", 50)
            val c = repo.saveCustomer(null, "Priya Sharma", "9876543210", "", 0).first
            val o = repo.saveOrder(null, c, Route.SHOP, Route.SHOP, AppDate.TODAY, "", AppDate.TODAY, "", false, 0, false, 0, 0,
                listOf(OrderLine("wi", "Wash & Iron", "Shirt", 4, 25, 25, 0.0, 100)))
            val st = store.state.value
            val order = st.orders.single { it.id == o.orderId }
            val msg = com.dailyworks.apnalaundry.data.BillMessage.text(st, order, "https://mylaundry.work/b/abc")
            assertTrue(msg.startsWith("Hi Priya, here is your bill for order #1001 from *Sharma Dry Cleaners* — Total *₹100*."))
            assertTrue(msg.contains("Download PDF: https://mylaundry.work/b/abc"))
            val offline = com.dailyworks.apnalaundry.data.BillMessage.text(st, order, null)
            assertTrue(offline.contains("Shirt"))
            assertEquals("https://wa.me/919876543210?text=Hi%20there", com.dailyworks.apnalaundry.data.BillMessage.waLink("9876543210", "Hi there"))
        } finally { AppDate.pinnedNow = null }
    }
}
