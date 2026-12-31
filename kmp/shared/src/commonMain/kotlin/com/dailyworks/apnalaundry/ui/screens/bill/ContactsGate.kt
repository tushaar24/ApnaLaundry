package com.dailyworks.apnalaundry.ui.screens.bill

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.experiments.ExperimentsRepository
import com.dailyworks.apnalaundry.platform.PhoneBook
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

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
 * Whether bills may look the customer up in the phone's contacts (iOS: the Contacts
 * permission, [PhoneBook]), asked the first time a bill is sent and never nagged again
 * after a "no" — only when the server's billContactsAsk switch says "ask" (GET
 * /experiments, saved in [Prefs]; read at each send). A permission already given is used
 * either way. `val contactsCheck = rememberContactsCheck("bill")` … `contactsCheck()`
 * inside the send coroutine, which waits for the system dialog when it has to show one.
 * Allowed → the picture goes to saved numbers, text + link to unsaved ones; otherwise
 * every bill goes as a picture, as before. [screen] = where the send is (bill |
 * order_detail | combined_bill | assistant), for analytics. Port of the Android gate.
 */
@Composable
fun rememberContactsCheck(screen: String): suspend () -> ContactsCheck {
    val prefs: Prefs = koinInject()
    return remember(screen) {
        suspend {
            when {
                PhoneBook.granted() -> ContactsCheck.GRANTED
                prefs.current.billContactsAsked -> ContactsCheck.DENIED
                prefs.billContactsAsk.first() != ExperimentsRepository.CONTACTS_ASK -> ContactsCheck.OFF
                else -> {
                    prefs.setBillContactsAsked()
                    val askedAt = Platform.nowMs()
                    Analytics.contactsPermissionAsked("bill_send", screen)
                    val granted = PhoneBook.requestAccess()
                    Analytics.contactsPermissionAnswered(granted, "bill_send", screen, Platform.nowMs() - askedAt)
                    if (granted) ContactsCheck.GRANTED_NOW else ContactsCheck.DENIED_NOW
                }
            }
        }
    }
}
