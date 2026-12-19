package com.dailyworks.apnalaundry.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.dailyworks.apnalaundry.data.MAIN_SHOP
import com.dailyworks.apnalaundry.data.shops.ShopRef
import com.dailyworks.apnalaundry.domain.OrderStatus
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The real shared screens, driven end to end through [com.dailyworks.apnalaundry.App] on a
 * headless phone-sized screen — the interactive flows nobody can tap through on the Mac build.
 * Each test has its own in-memory shop (the MYLAUNDRY_DEMO state) and a fake server.
 */
@OptIn(ExperimentalTestApi::class)
class SharedScreensUiTest {

    // ---- 1. New order ----

    @Test fun newOrderWithATypedNewCustomerLandsOnHome() {
        val g = demoGraph()
        appUiTest(g) {
            tap("Create New Order")
            onNodeWithText("New order").assertIsDisplayed()
            onNodeWithText("Choose a customer").assertExists() // the save button, before a customer
            closeAutoCustomerSheet()

            typeInto("Search name or phone number", "Ravi")
            tap("Add “Ravi” as new customer")
            // The customer sheet comes pre-filled with what was typed.
            assertTrue(exists("New customer"))
            assertTrue(fieldShows("Ravi"))
            typeInto("10-digit number", "9876543210")
            tap("Save customer")
            assertTrue(exists("Ravi", substring = true))
            onNodeWithText("Add clothes first").assertExists()

            tapDesc("Increase") // Shirt ₹25
            tapDesc("Increase")
            tap("Save & make bill")

            // Home: the order card, the "Order created!" dialog and the toast.
            waitForText("Order created!")
            assertTrue(exists("Order #1001 · Ravi"))
            assertTrue(exists("Order #1001 saved · ₹50"))
            tap("OK")
            assertFalse(exists("Order created!"))
            assertTrue(onAllNodesWithTextList().any { it.startsWith("Ravi, ₹50, #1001 · 2 items") })
        }
        val o = g.repo.state.value.orders.single()
        assertEquals(50, o.lines.sumOf { it.amt })
        assertEquals("Ravi", g.repo.state.value.customers.single { it.id == o.custId }.name)
        assertEquals("9876543210", g.repo.state.value.customers.single().phone)
    }

    @Test fun newOrderPicksAnExistingCustomerFromSearch() {
        val g = demoGraph()
        g.seedOrder(name = "Sunita", phone = "9812345678")
        appUiTest(g) {
            tap("New order")
            typeInto("Search name or phone number", "981234")
            tap("Sunita")
            assertTrue(exists("Change")) // the picked customer, with its "Change" link
            tapDesc("Increase", n = 2) // Pant ₹30
            tap("Save & make bill")
            waitForText("Order created!")
            assertTrue(exists("Order #1002 · Sunita"))
        }
        assertEquals(2, g.repo.state.value.orders.size)
    }

    /** A shop with no customers: New order opens the customer sheet by itself (Android's auto-add). */
    private fun androidx.compose.ui.test.ComposeUiTest.closeAutoCustomerSheet() {
        waitUntil(timeoutMillis = 5_000) { topTexts().firstOrNull() == "New customer" }
        closeSheet()
        waitUntil(timeoutMillis = 5_000) { topTexts().firstOrNull() == "New order" }
    }

    // ---- 2. Order detail → View bill ----

    @Test fun viewBillOpensTheBillSheet() {
        val g = demoGraph()
        val no = g.seedOrder(name = "Sunita")
        appUiTest(g) {
            tap("Sunita", substring = true)
            assertTrue(exists("#$no"))
            tap("View bill")
            val sheet = topTexts()
            assertTrue("Bill #$no" in sheet, "sheet: $sheet")
            assertTrue("Sunita · this is what the customer sees" in sheet, "sheet: $sheet")
            waitUntil(timeoutMillis = 5_000) { runCatching { onNodeWithContentDescriptionExists("Bill #$no · total ₹120") }.isSuccess }
            closeSheet()
            assertFalse(exists("Bill #$no"))
        }
    }

    // ---- 3. Print bill / Print tags with no printer (desktop ThermalPrinters) ----

    @Test fun printSheetsShowNoPrinterState() {
        val g = demoGraph()
        val no = g.seedOrder(name = "Sunita")
        appUiTest(g) {
            tap("Sunita", substring = true)
            for (what in listOf("Print bill", "Print tags")) {
                tap(what)
                val sheet = topTexts()
                assertEquals(what, sheet.first(), "sheet: $sheet")
                assertTrue("Sunita · #$no" in sheet, "sheet: $sheet")
                assertTrue("This phone has no Bluetooth, so it can't reach a printer." in sheet, "sheet: $sheet")
                closeSheet()
            }
            assertTrue(exists("View bill")) // back on the order
        }
    }

    // ---- 4. Shops ----

    @Test fun homeShopNameSwitchesShops() {
        val g = demoGraph()
        g.shops.save(g.shops.list() + ShopRef("s2", "Station Road Laundry"))
        runBlocking { g.repo.seedShop("s2", "Station Road Laundry", null) }
        appUiTest(g) {
            assertTrue(exists("MyLaundry"))
            tapDesc("Switch shop")
            val sheet = topTexts()
            assertTrue("Your shops" in sheet && "Station Road Laundry" in sheet && "Open now" in sheet, "sheet: $sheet")
            tap("Station Road Laundry")
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextList().firstOrNull() == "Station Road Laundry" }
            assertFalse(exists("Your shops")) // the sheet closed
            assertEquals("s2", g.shops.activeId.value)

            // Settings: the shops card, and switching back from there.
            tap("Settings")
            assertTrue(exists("2 shops · you're in this one"))
            assertTrue(exists("Add another shop"))
            tap("Switch")
            tap("MyLaundry")
            waitUntil(timeoutMillis = 5_000) { g.shops.activeId.value == MAIN_SHOP }
        }
    }

    @Test fun settingsAddAnotherShopAddsAndSwitches() {
        val server = FakeServer()
        val g = demoGraph(mockClient(server.handler)) { it.copy(subscriptionActive = true) }
        g.shops.save(g.shops.list() + ShopRef("s2", "Station Road Laundry"))
        runBlocking { g.repo.seedShop("s2", "Station Road Laundry", null) }
        appUiTest(g) {
            tap("Settings")
            tap("Add another shop")
            assertEquals("Add a shop", topTexts().first())
            typeInto("e.g. Shine Laundry, Station Road", "Mall Road Laundry")
            tap("Add shop")
            waitForText("Mall Road Laundry added · you're now in this shop")
            assertTrue(server.called("POST /shops"))
            assertEquals("Mall Road Laundry", onAllNodesWithTextList().first()) // Home's shop name
        }
        assertEquals(3, g.shops.list().size)
        assertEquals("shop-new-1", g.shops.activeId.value)
    }

    @Test fun addingAThirdShopOfflineAsksToCheckTheSubscription() {
        val g = demoGraph() // no plan saved, server unreachable
        g.shops.save(g.shops.list() + ShopRef("s2", "Station Road Laundry"))
        runBlocking { g.repo.seedShop("s2", "Station Road Laundry", null) }
        appUiTest(g) {
            tap("Settings")
            tap("Add another shop")
            waitForText("Can't check your subscription")
            assertTrue(exists("Try again"))
        }
    }

    // ---- 5. Staff ----

    @Test fun staffAddFormValidatesAndSaves() {
        val server = FakeServer()
        val g = demoGraph(mockClient(server.handler)) { it.copy(staffEnabled = true) }
        appUiTest(g) {
            tap("Settings")
            assertTrue(exists("Let your workers use MyLaundry on their phones"))
            tap("Staff")
            waitForText("No staff yet")
            tap("+ Add staff")
            assertEquals("Add staff", topTexts().first())

            // Not enough digits: Add staff does nothing (no call).
            typeInto("e.g. Ramesh", "Ramesh")
            typeInto("+91", "98765")
            tap("Add staff", n = 1)
            assertFalse(server.called("POST /staff"))
            assertTrue(exists("What can Ramesh do?"))

            replaceText("98765", "9876543210")
            tap("Counter") // fills the switches
            tap("Add staff", n = 1)
            waitForText("Ramesh can now use MyLaundry")
            assertTrue(exists("Share the app on WhatsApp"))
            val body = server.bodies[server.calls.indexOf("POST /staff")]
            assertTrue("\"phone\":\"9876543210\"" in body && "\"occupation\":\"counter\"" in body && "\"take_orders\":true" in body, body)
            tap("Done")
            waitForText("Ramesh", substring = true)
            assertEquals("Staff", topTexts().first())
        }
        assertEquals(listOf("Ramesh"), g.staff.staff.value?.map { it.name })
    }

    @Test fun staffSaveRefusedOrOfflineShowsTheError() {
        val server = FakeServer().apply { staffSaveError = 409 to "PHONE_TAKEN" }
        val g = demoGraph(mockClient(server.handler)) { it.copy(staffEnabled = true) }
        appUiTest(g) {
            tap("Settings")
            tap("Staff")
            tap("+ Add staff")
            typeInto("e.g. Ramesh", "Suresh")
            typeInto("+91", "9876500000")
            tap("Add staff", n = 1)
            waitForText("This number is already in your staff")
            assertEquals("Add staff", topTexts().first()) // still on the form

            server.staffSaveError = 503 to "DOWN"
            tap("Add staff", n = 1)
            waitForText("Could not save. Check the internet and try again.")
        }
    }

    // ---- 6. Customers ----

    @Test fun addCustomerSheetWithContactsButton() {
        val g = demoGraph()
        appUiTest(g) {
            tap("Customers")
            assertTrue(exists("You have no customers added"))
            tap("Add customers")
            assertEquals("New customer", topTexts().first())
            // Desktop has no phone book: the picker comes back empty and the sheet stays as it was.
            tap("Choose from contacts", substring = true)
            assertEquals("New customer", topTexts().first())

            typeInto("Customer name", "Meena")
            typeInto("10-digit number", "9123456780")
            typeInto("House, area, landmark", "12 Park Street")
            tap("Save customer")
            waitForText("Meena", substring = false)
            assertFalse(exists("You have no customers added"))
        }
        val c = g.repo.state.value.customers.single()
        assertEquals(Triple("Meena", "9123456780", "12 Park Street"), Triple(c.name, c.phone, c.address))
    }

    // ---- 7. Dialogs ----

    @Test fun cancelOrderSheetKeepsThenCancels() {
        val g = demoGraph()
        val no = g.seedOrder(name = "Sunita")
        appUiTest(g) {
            tap("Sunita", substring = true)
            tapDesc("More")
            tap("Cancel order")
            assertEquals("Cancel order?", topTexts().first())
            tap("Keep order")
            assertFalse(exists("Cancel order?"))
            assertEquals(OrderStatus.RECEIVED, g.repo.state.value.orders.single().status)

            tapDesc("More")
            tap("Cancel order")
            tap("Customer cancelled")
            tap("Cancel order") // the sheet's confirm button
            waitUntil(timeoutMillis = 5_000) { g.repo.state.value.orders.single().status == OrderStatus.CANCELLED }
            assertTrue(exists("Cancelled · Customer cancelled · tap to change"))
        }
        assertEquals("Customer cancelled", g.repo.state.value.orders.single { it.id == no }.cancelReason)
    }

    @Test fun firstOrderBackShowsHelpDialogThenLeaves() {
        val g = demoGraph()
        appUiTest(g) {
            tap("Create New Order")
            closeAutoCustomerSheet()
            tapDesc("Back")
            waitForText("Confused how to create an order?")
            tap("Make my order") // stays
            assertFalse(exists("Confused how to create an order?"))
            assertTrue(exists("New order"))
            tapDesc("Back") // once per visit: now it leaves
            waitForText("Your shop is ready!")
        }
    }

    @Test fun khataRemoveConfirmDialogKeepsAndRemoves() {
        val g = demoGraph()
        val (custId, _) = runBlocking { g.repo.saveCustomer(null, "Kamla", "9000011111", "", 0) }
        runBlocking { g.repo.addOldBaaki(custId, 200) }
        appUiTest(g) {
            tap("Customers")
            tap("Kamla", substring = true)
            tap("Tap to remove if put in by mistake")
            assertTrue(exists("Remove this entry?"))
            tap("Keep")
            assertFalse(exists("Remove this entry?"))
            assertEquals(1, g.repo.state.value.ledger.size)

            tap("Tap to remove if put in by mistake")
            tap("Remove")
            waitUntil(timeoutMillis = 5_000) { g.repo.state.value.ledger.isEmpty() }
            waitForText("No khata entries yet")
        }
    }
}
