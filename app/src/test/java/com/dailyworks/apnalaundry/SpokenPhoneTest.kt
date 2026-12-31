package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.NumberWords
import com.dailyworks.apnalaundry.core.SoundText
import com.dailyworks.apnalaundry.core.SpokenPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sentences are how owners said numbers to Ask (Oct-Dec 2026), with made-up digits. */
class SpokenPhoneTest {
    private fun full(text: String, lang: String = "en") = SpokenPhone.find(text, lang).number

    @Test fun writtenNumbers() {
        assertEquals("9876543210", full("Rakesh 9876543210 3 shirt"))
        assertEquals("9876543210", full("Rakesh 98765 43210, 3 shirt"))
        assertEquals("9876543210", full("+919876543210"))
        assertEquals("9876543210", full("+91 98765-43210"))
        assertEquals("6389172000", full("06389172000"))
        assertEquals("9876543210", full("९८७६५४३२१०"))
        assertEquals("9876543210", full("ராகேஷ் 98765 43210"))
    }

    @Test fun countsAreNotTheNumber() {
        assertNull(full("Rakesh ke 3 shirt 2 pant"))
        assertEquals("", SpokenPhone.find("teen shirt, do pant, das saree 250 rupaye").partial)
        assertEquals("9876543210", full("phone no nine eight seven six five four three two one zero"))
        assertEquals("9876543210", full("98 76 54 32 10 3 shirt"))
        assertEquals("9876543210", full("do shirt 98 76 54 32 10"))
    }

    @Test fun englishWords() {
        assertEquals("7905796552", full("Kishan Mishra seven nine zero five seven nine six five five two chhah kapde dry clean shirt."))
        assertEquals("9930720925", full("Double nine three zero seven two zero nine two five."))
        assertEquals("9876543210", full("ninety eight seventy six fifty four thirty two ten"))
        assertEquals("9998887776", full("triple nine triple eight triple seven six"))
    }

    @Test fun hindiInEnglishLetters() {
        assertEquals("7800616069", full("Sapna ka mobile hai athhattar double zero ekasath saath unhattar."))
        assertEquals("7800616059", full("Athahattar double zero ekasath saath unansath."))
        assertEquals("9560323010", full("Panchaanve saath battees tees das."))
        assertEquals("8825115825", full("mobile number athasi pachis gyarah athavan pachis"))
    }

    @Test fun indianScripts() {
        assertEquals("6389172556", full("तिरसठ नवासी सत्रह पच्चीस छप्पन", "hi"))
        assertEquals("9359315029", full("Miss अनु mobile number त्र्याण्णव एकोणसाठ एकतीस पन्नास एकोणतीस.", "mr"))
        assertEquals("9697697070", full("शहाण्णव सत्त्याण्णव एकोणसत्तर सत्तर सत्तर.", "mr"))
        assertEquals("6351046517", full("રમેશભાઈ ત્રેસઠ એકાવન zero ચાર પાંસઠ સત્તર.", "gu"))
    }

    /** 98 76 54 32 10 in every language's own words. */
    @Test fun everyLanguage() {
        NumberWords.BY_LANGUAGE.forEach { (lang, all) ->
            val words = all.split(";").map { it.split("|").first() }
            assertEquals("$lang needs 0-99", 100, words.size)
            assertEquals(lang, "9876543210", full("Rakesh " + listOf(98, 76, 54, 32, 10).joinToString(" ") { words[it] } + " shirt", lang))
            assertEquals(lang, "9876543210", full(listOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0).joinToString(" ") { words[it] }, lang))
        }
    }

    @Test fun shortNumberIsKeptToComplete() {
        val h = SpokenPhone.find("समीर mobile number है 947885229 4 shirt")
        assertNull(h.number)
        assertEquals("947885229", h.partial)
        assertNull(SpokenPhone.tenDigits("987654321"))
        assertEquals("9876543210", SpokenPhone.tenDigits("+91 98765 43210"))
    }

    @Test fun severalNumbersAndTheOtherWords() {
        val h = SpokenPhone.find("Rakesh 9876543210 3 shirt and Suresh 98765 43211 2 pant")
        assertEquals(listOf("9876543210", "9876543211"), h.all)
        assertEquals("9876543211", h.number)
        assertEquals(listOf("number", "hai"), SpokenPhone.find("number double nine 876 54321 hai").rest)
    }

    @Test fun namesAcrossScripts() {
        listOf("राकेश", "রাকেশ", "રાકેશ", "ਰਾਕੇਸ਼", "ରାକେଶ", "ராகேஷ்", "రాకేష్", "ರಾಕೇಶ್", "രാകേഷ്", "Rakish", "Raakesh").forEach {
            assertTrue(it, SoundText.same(it, "Rakesh"))
        }
        assertTrue(SoundText.same("சமிர்", "Samir"))
        assertTrue(SoundText.same("सुनीता", "Sunita"))
        assertFalse(SoundText.same("Ramesh", "Rakesh"))
        assertFalse(SoundText.same("Suresh", "Ramesh"))
        assertFalse(SoundText.same("Anil", "Sunil"))
        assertFalse(SoundText.same("Rina", "Rani"))
        assertTrue(SoundText.same("Mohammed", "Mohmad"))
    }
}
