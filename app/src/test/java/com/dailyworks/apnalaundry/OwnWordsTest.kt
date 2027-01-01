package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.Money
import com.dailyworks.apnalaundry.data.StatusMessage
import com.dailyworks.apnalaundry.data.sync.toDto
import com.dailyworks.apnalaundry.data.sync.toEntity
import com.dailyworks.apnalaundry.data.toDomain
import com.dailyworks.apnalaundry.data.local.ShopEntity
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.LaundryMath
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.Route
import com.dailyworks.apnalaundry.domain.SeedData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The owner's own terms and own order-ready line (Laundry Express, 28 Dec 2026). */
class OwnWordsTest {
    private val shop = SeedData.state().shop.copy(name = "Laundry Express")
    private val ready = BillDetails.sampleOrder(SeedData.state().services, 50, 1450).copy(status = OrderStatus.READY)

    @Test fun manyOwnTermsEachOnItsOwnLine() {
        val typed = "Please check your clothes at the time of delivery.\n\n  No   refund after 7 days \nDelicate clothes are washed at the owner's risk, please tell us before you leave the shop."
        val kept = BillDetails.cleanTermsCustom(typed)
        assertEquals(3, BillDetails.ownTerms(kept).size)
        assertEquals("No refund after 7 days", BillDetails.ownTerms(kept)[1])
        val lines = BillDetails.termLines(listOf("fade", "pocket", "days"), kept)
        assertEquals(6, lines.size)
        assertTrue(lines.last().endsWith("before you leave the shop."))
    }

    @Test fun oneOldLineStaysAsItWas() =
        assertEquals(listOf("Sunday closed"), BillDetails.termLines(emptyList(), BillDetails.cleanTermsCustom(" Sunday  closed ")))

    @Test fun termsEndAtTheLimit() = assertEquals(BillDetails.TERMS_MAX, BillDetails.cleanTermsCustom("x".repeat(900)).length)

    @Test fun theReadyMessageEndsInTheOwnersWords() {
        assertTrue(StatusMessage.text(shop, "Priya Sharma", ready).endsWith(" You can collect them anytime."))
        val own = StatusMessage.text(shop.copy(readyLine = "Please collect within 3 days."), "Priya Sharma", ready)
        assertTrue(own, own.startsWith("Hi Priya, your clothes are ready at *Laundry Express*") && own.endsWith("*. Please collect within 3 days."))
    }

    @Test fun theReadyMessageSaysWhatIsLeftToPay() {
        val total = LaundryMath.amtOf(ready)
        fun of(pre: Int) = StatusMessage.text(shop, "Priya", ready.copy(pre = pre))
        assertTrue(of(0), "Total *${Money.rupees(total)}*." in of(0))
        assertTrue(of(20), "Total *${Money.rupees(total)} · ${Money.rupees(total - 20)} to pay*." in of(20))
        assertTrue(of(total), "Total *${Money.rupees(total)} · Paid*." in of(total))
    }

    @Test fun aHomeDeliveryStillSaysWhen() {
        val t = StatusMessage.text(shop.copy(readyLine = "Please collect within 3 days."), "Priya", ready.copy(delivery = Route.HOME))
        assertTrue(t, "We'll deliver them on" in t && "collect" !in t)
    }

    @Test fun bothSurviveASync() {
        val e = ShopEntity(1, "LE", "9000000001", 50, 1, 1, termsCustom = "One\nTwo", readyLine = "By 8 PM.")
        val back = e.toDto().toEntity().toDomain()
        assertEquals("One\nTwo", back.termsCustom)
        assertEquals("By 8 PM.", back.readyLine)
    }
}
