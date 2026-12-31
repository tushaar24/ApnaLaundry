package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.data.leads.LeadWire
import com.dailyworks.apnalaundry.data.leads.LeadsScreenWire
import com.dailyworks.apnalaundry.data.remote.AuthApi
import com.dailyworks.apnalaundry.push.DeepLinks
import com.dailyworks.apnalaundry.push.DeepLinks.Target
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepLinksTest {
    @Test fun customScheme() {
        assertEquals(Target("home"), DeepLinks.parse("mylaundry://home"))
        assertEquals(Target("order", "1012"), DeepLinks.parse("mylaundry://order/1012"))
        assertEquals(Target("lead", "ld_abc"), DeepLinks.parse("mylaundry://lead/ld_abc"))
        assertEquals(Target("leads"), DeepLinks.parse("mylaundry://leads"))
        assertEquals(Target("leads"), DeepLinks.parse("mylaundry://get-customers"))
        assertEquals(Target("rates"), DeepLinks.parse("mylaundry://services"))
        assertEquals(Target("new-order", params = mapOf("cust" to "c1")), DeepLinks.parse("mylaundry://new-order?cust=C1"))
        assertEquals(Target("subscription", params = mapOf("plan" to "annual")), DeepLinks.parse("mylaundry://plans?plan=Annual&x=1"))
        assertEquals(Target("earnings", params = mapOf("period" to "week")), DeepLinks.parse("MyLaundry://Earnings?period=week#frag"))
    }

    @Test fun unknownOrMissingIdOpensHome() {
        assertEquals(Target("home"), DeepLinks.parse("mylaundry://nope"))
        assertEquals(Target("home"), DeepLinks.parse("mylaundry://order"))
        assertEquals(Target("home"), DeepLinks.parse("mylaundry://"))
    }

    @Test fun webLinks() {
        assertEquals(Target("customer", "abc"), DeepLinks.parse("https://mylaundry.work/open/customer/abc"))
        assertEquals(Target("home"), DeepLinks.parse("https://mylaundry.work/open"))
        assertEquals(Target("subscription"), DeepLinks.parse("https://mylaundry.work/pay/XYZ"))
        assertEquals(Target("customers", params = mapOf("filter" to "baaki")), DeepLinks.parse("https://mylaundry.work/open/hi/khata?filter=baaki"))
        assertNull(DeepLinks.parse("https://mylaundry.work/blog/x"))
        assertNull(DeepLinks.parse("https://example.com/open/home"))
        assertNull(DeepLinks.parse("http://mylaundry.work/open/home"))
        assertNull(DeepLinks.parse("not a link"))
    }

    @Test fun languages() {
        assertEquals(Target("new-order"), DeepLinks.parse("mylaundry://hi/new-order"))
        assertEquals(AppLanguage.of("hi"), DeepLinks.language("mylaundry://hi/new-order"))
        assertEquals(AppLanguage.of("mr"), DeepLinks.language("https://mylaundry.work/open/mr"))
        assertEquals(AppLanguage.of("ta"), DeepLinks.language("mylaundry://leads?lang=ta"))
        assertNull(DeepLinks.language("mylaundry://leads"))
    }

    @Test fun offerAndConsume() {
        assertFalse(DeepLinks.offer("https://example.com"))
        assertTrue(DeepLinks.offer("mylaundry://lead/42"))
        assertEquals(Target("lead", "42"), DeepLinks.consume())
        assertNull(DeepLinks.consume())
        DeepLinks.setPlanHint("weekly"); assertNull(DeepLinks.takePlanHint())
        DeepLinks.setPlanHint("monthly"); assertEquals("monthly", DeepLinks.takePlanHint()); assertNull(DeepLinks.takePlanHint())
    }
}

class LeadsModelsTest {
    @Test fun leadHelpers() {
        val open = LeadWire(id = "a", status = "offered", expiresAt = "2026-12-17T10:00:00.000Z", customerPhone = "******3210")
        val t = open.expiresAtMs
        assertTrue(t > 0)
        assertTrue(open.isOpen(t - 1)); assertFalse(open.isOpen(t))
        assertEquals("", open.phoneDigits)
        val paid = LeadWire(id = "b", status = "paid", customerPhone = "98765 43210")
        assertTrue(paid.isPaid); assertFalse(paid.isOpen(0)); assertEquals("9876543210", paid.phoneDigits)
        assertEquals("", LeadWire(customerPhone = "+91 98765 43210").phoneDigits) // 12 digits: not a bare number
    }

    @Test fun screenParsesWithDefaultsAndUnknownKeys() {
        val s = AuthApi.json.decodeFromString(
            LeadsScreenWire.serializer(),
            """{"success":true,"wallet":{"balancePaise":25000},"config":{"markupPaise":1000,"razorpayConfigured":true,"newKey":1},
               "gbp":{"status":"maps_link","mapsUrl":"https://maps.app.goo.gl/x"},"leads":[{"id":"l1","status":"offered","pricePaise":6000}]}""",
        )
        assertEquals(25000, s.wallet.balancePaise)
        assertTrue(s.config.razorpayConfigured)
        assertEquals(listOf(10000, 20000, 50000, 100000), s.config.topupChoicesPaise)
        assertTrue(s.gbp.hasMapsLink); assertTrue(s.gbp.isSet); assertFalse(s.gbp.isConnected)
        assertEquals(6000, s.leads.single().pricePaise)
    }
}
