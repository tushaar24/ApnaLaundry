package com.dailyworks.apnalaundry

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Amounts come with their ₹ (Money.rupees), so a translation must not add one: "₹₹200" on the order page in Tamil (1 Jan 2027). */
class TranslationRupeeTest {
    private val rupeeBeforeValue = Regex("₹\\s*\\{")

    @Test fun noTranslationAddsASecondRupeeSign() {
        val files = File("src/main/assets/i18n").listFiles { f -> f.extension == "json" }.orEmpty()
        assertEquals(10, files.size)
        val wrong = files.flatMap { f ->
            Json.parseToJsonElement(f.readText()).jsonObject
                .filter { (key, text) -> rupeeBeforeValue.containsMatchIn(text.jsonPrimitive.content) && !rupeeBeforeValue.containsMatchIn(key) }
                .map { "${f.name}: ${it.key}" }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
