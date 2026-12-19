package com.dailyworks.apnalaundry.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Contacts.CNAuthorizationStatusAuthorized
import platform.Contacts.CNContact
import platform.Contacts.CNContactFetchRequest
import platform.Contacts.CNContactFormatter
import platform.Contacts.CNContactFormatterStyle
import platform.Contacts.CNContactPhoneNumbersKey
import platform.Contacts.CNContactStore
import platform.Contacts.CNEntityType
import platform.Contacts.CNLabeledValue
import platform.Contacts.CNPhoneNumber
import platform.ContactsUI.CNContactPickerDelegateProtocol
import platform.ContactsUI.CNContactPickerViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import kotlin.coroutines.resume

/** The contact picker holds its delegate weakly; keep it alive here (no companion: not allowed on an ObjC subclass). */
private val livePickerDelegates = mutableListOf<Any>()

/** iOS: CNContactStore (Info.plist NSContactsUsageDescription) + CNContactPickerViewController. */
@OptIn(ExperimentalForeignApi::class, kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
actual object PhoneBook {
    private val store by lazy { CNContactStore() }

    /** CNAuthorizationStatusLimited (iOS 18: only the contacts the owner chose) — reading works too. */
    private const val LIMITED = 4L

    actual fun granted(): Boolean {
        val s = CNContactStore.authorizationStatusForEntityType(CNEntityType.CNEntityTypeContacts)
        return s == CNAuthorizationStatusAuthorized || s == LIMITED
    }

    actual suspend fun requestAccess(): Boolean {
        if (granted()) return true
        val ok = suspendCancellableCoroutine { cont ->
            store.requestAccessForEntityType(CNEntityType.CNEntityTypeContacts) { yes, _ ->
                if (cont.isActive) cont.resume(yes)
            }
        }
        return ok || granted()
    }

    actual suspend fun entries(): List<Pair<String, String>> {
        if (!granted()) return emptyList()
        return withContext(Dispatchers.Default) {
            val out = ArrayList<Pair<String, String>>()
            val keys = listOf(
                CNContactFormatter.descriptorForRequiredKeysForStyle(CNContactFormatterStyle.CNContactFormatterStyleFullName),
                CNContactPhoneNumbersKey,
            )
            val request = CNContactFetchRequest(keysToFetch = keys)
            runCatching {
                store.enumerateContactsWithFetchRequest(request, error = null) { contact, _ ->
                    if (contact != null) {
                        val name = displayName(contact)
                        numbers(contact).forEach { out += name to it }
                    }
                }
            }
            out
        }
    }

    actual suspend fun pickOne(): Pair<String, List<String>>? = withContext(Dispatchers.Main) {
        val top = topController() ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            val picker = CNContactPickerViewController()
            val delegate = PickerDelegate { picked ->
                livePickerDelegates.clear()
                if (cont.isActive) cont.resume(picked?.let { displayName(it) to numbers(it) })
            }
            livePickerDelegates += delegate // the picker holds its delegate weakly
            picker.delegate = delegate
            top.presentViewController(picker, animated = true, completion = null)
            cont.invokeOnCancellation { livePickerDelegates.clear() }
        }
    }

    private fun displayName(c: CNContact): String =
        CNContactFormatter.stringFromContact(c, CNContactFormatterStyle.CNContactFormatterStyleFullName) ?: ""

    private fun numbers(c: CNContact): List<String> =
        c.phoneNumbers.mapNotNull { ((it as? CNLabeledValue)?.value as? CNPhoneNumber)?.stringValue }

    private class PickerDelegate(val done: (CNContact?) -> Unit) : NSObject(), CNContactPickerDelegateProtocol {
        override fun contactPicker(picker: CNContactPickerViewController, didSelectContact: CNContact) = done(didSelectContact)
        override fun contactPickerDidCancel(picker: CNContactPickerViewController) = done(null)

    }

    private fun topController(): UIViewController? {
        val window = UIApplication.sharedApplication.connectedScenes
            .filterIsInstance<UIWindowScene>()
            .flatMap { it.windows.filterIsInstance<UIWindow>() }
            .firstOrNull { it.isKeyWindow() }
        var top = window?.rootViewController
        while (top?.presentedViewController != null) top = top.presentedViewController
        return top
    }
}
