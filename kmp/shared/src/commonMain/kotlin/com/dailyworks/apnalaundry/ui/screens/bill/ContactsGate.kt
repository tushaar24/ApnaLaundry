package com.dailyworks.apnalaundry.ui.screens.bill

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * The Contacts permission at a bill send ([key] = analytics `contacts` on Bill Sent /
 * Combined Bill Sent); [allowed] = the customer's number may be looked up.
 */
enum class ContactsCheck(val key: String, val allowed: Boolean) {
    /** Already allowed (at an earlier send or in "Choose from contacts"). */
    GRANTED("granted", true),
    /** Asked at this send: yes. */
    GRANTED_NOW("granted_now", true),
    /** Asked at this send: no. */
    DENIED_NOW("denied_now", false),
    /** Asked at an earlier send on this phone and not allowed: never asked again. */
    DENIED("denied", false),
    /** The server switch says don't ask (no_ask, or never fetched). */
    OFF("off", false),
}

/**
 * Whether bills may look the customer up in the phone's contacts. Android asks for
 * READ_CONTACTS at the first bill send (server switch billContactsAsk); the iOS port
 * has no contacts lookup, so the gate passes straight through: never asks, always
 * [ContactsCheck.OFF] — bills go as on Android without the permission. [screen] is
 * kept for the Android call sites.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun rememberContactsCheck(screen: String): suspend () -> ContactsCheck =
    remember { suspend { ContactsCheck.OFF } }
