package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.platform.Context
import com.dailyworks.apnalaundry.platform.PhoneBook

/** A phone contact usable as a customer: name + a 10-digit Indian mobile number. */
data class PhoneContact(val name: String, val phone: String)

/**
 * Reads the phone's contacts for "Choose from contacts" when adding a customer (iOS:
 * the Contacts framework, [PhoneBook]). Numbers are reduced to their last 10 digits (drops
 * +91 / 0 prefixes, spaces and dashes); entries without a 10-digit number are skipped,
 * and each number appears once. Same API as the Android app's data/PhoneContacts.kt.
 */
object PhoneContacts {
    fun tenDigits(raw: String): String? = com.dailyworks.apnalaundry.core.PhoneDigits.tenDigits(raw)

    /** Everyone with a 10-digit mobile, sorted by name (case-insensitive); empty without access. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun load(context: Context): List<PhoneContact> =
        com.dailyworks.apnalaundry.core.PhoneDigits.contacts(PhoneBook.entries()).map { (name, phone) -> PhoneContact(name, phone) }

    /**
     * Whether a 10-digit number is saved in the phone's contacts (false without access).
     * WhatsApp opens a chat straight from a share only for numbers it knows — saved
     * contacts — so bills go as a picture to those and as text + link to the rest (BillShare).
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun isSaved(context: Context, digits: String): Boolean {
        if (digits.length != 10) return false
        return runCatching { PhoneBook.entries().any { (_, raw) -> tenDigits(raw) == digits } }.getOrDefault(false)
    }
}
