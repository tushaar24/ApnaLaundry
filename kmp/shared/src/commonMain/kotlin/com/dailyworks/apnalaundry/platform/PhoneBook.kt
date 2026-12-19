package com.dailyworks.apnalaundry.platform

/**
 * The phone's contacts (Android: READ_CONTACTS + ContactsContract, and the system contact
 * picker). iOS: the Contacts framework (CNContactStore; Info.plist NSContactsUsageDescription)
 * and CNContactPickerViewController, which needs no permission. Desktop: no contacts.
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect object PhoneBook {
    /** The app may read the contacts (iOS: authorized, or limited to the contacts the owner chose). */
    fun granted(): Boolean

    /** Shows the system's Contacts question when it hasn't been answered; whether reading is allowed now. */
    suspend fun requestAccess(): Boolean

    /** Every (name, number as saved) pair — one per number; empty without access. */
    suspend fun entries(): List<Pair<String, String>>

    /**
     * The system contact picker (no permission needed): the chosen contact's name and all its
     * numbers as saved, or null when the owner closed it without picking.
     */
    suspend fun pickOne(): Pair<String, List<String>>?
}
