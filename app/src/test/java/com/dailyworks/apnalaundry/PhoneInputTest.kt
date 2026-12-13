package com.dailyworks.apnalaundry

import com.dailyworks.apnalaundry.core.PhoneInput
import org.junit.Assert.assertEquals
import org.junit.Test

/** The customer sheet's phone field: pasted numbers with +91 / 0 / 0091 keep the right 10 digits. */
class PhoneInputTest {

    @Test fun plainTenDigits() = assertEquals("9876543210", PhoneInput.normalize("9876543210"))

    @Test fun spacesAndDashes() = assertEquals("9876543210", PhoneInput.normalize("98765-43210 "))

    @Test fun countryCodeWithPlus() = assertEquals("9876543210", PhoneInput.normalize("+91 98765 43210"))

    @Test fun countryCodeWithoutPlus() = assertEquals("9876543210", PhoneInput.normalize("919876543210"))

    @Test fun leadingZero() = assertEquals("9876543210", PhoneInput.normalize("09876543210"))

    @Test fun zeroNineOne() = assertEquals("9876543210", PhoneInput.normalize("091 98765 43210"))

    @Test fun doubleZeroNineOne() = assertEquals("9876543210", PhoneInput.normalize("0091 98765 43210"))

    // While typing: short numbers are left alone, even if they start with 91 or 0.
    @Test fun partialNumbersUntouched() {
        assertEquals("91", PhoneInput.normalize("91"))
        assertEquals("0987", PhoneInput.normalize("0987"))
        assertEquals("9198765432", PhoneInput.normalize("9198765432"))
    }

    // An extra digit typed at the end (no prefix) still keeps the first 10.
    @Test fun extraDigitWithoutPrefix() = assertEquals("9876543210", PhoneInput.normalize("98765432109"))

    @Test fun empty() = assertEquals("", PhoneInput.normalize(""))
}
