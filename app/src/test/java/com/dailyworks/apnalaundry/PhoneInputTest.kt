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

    // A real number starting with 91 (Jio/Airtel 91xx series) with a digit typed into the middle:
    // was cut to 9 digits ("234567801") by the first version; keeps its first 10 now (code review, 16 Dec).
    @Test fun realNumberStartingWith91PlusExtraDigit() = assertEquals("9123456780", PhoneInput.normalize("91234567801"))

    @Test fun realNumberStartingWith91() = assertEquals("9123456780", PhoneInput.normalize("9123456780"))

    @Test fun countryCodeOnANumberStartingWith91() = assertEquals("9123456780", PhoneInput.normalize("+91 91234 56780"))

    // On-device test 17 Dec: a digit typed into the middle of a full number was inserted and the
    // last digit dropped ("9123455678"). The full number now stays as it was.
    @Test fun extraDigitTypedIntoFullNumberIsIgnored() =
        assertEquals("9123456780", PhoneInput.normalize("91234556780", previous = "9123456780"))

    // Pasting "+91 …" over a full number still replaces it.
    @Test fun pasteWithPrefixOverFullNumber() =
        assertEquals("9876543210", PhoneInput.normalize("+91 98765 43210", previous = "9123456780"))
}
