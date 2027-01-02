package com.dailyworks.apnalaundry.analytics

import android.app.Application
import android.content.Context
import com.clevertap.android.sdk.ActivityLifecycleCallback
import com.clevertap.android.sdk.CleverTapAPI
import com.dailyworks.apnalaundry.R
import com.dailyworks.apnalaundry.domain.OrderLine
import com.dailyworks.apnalaundry.domain.PayMethod

/**
 * CleverTap event tracker for the ApnaLaundry funnel taxonomy (see
 * docs/analytics-events.md). One method per event, with the SAME names and
 * property keys as the website's `Analytics` wrapper (web/src/analytics/
 * events.ts), so CleverTap funnels line up across platforms.
 *
 * No-ops entirely until the manifest CleverTap account id/token are set, so
 * nothing breaks before credentials are provided.
 */
object Analytics {
    private var ct: CleverTapAPI? = null
    private var enabled = false

    /**
     * Register CleverTap's activity-lifecycle callbacks. MUST run before
     * Application.super.onCreate(). Skipped when unconfigured.
     */
    fun registerLifecycle(app: Application) {
        if (accountId(app).isBlank()) return
        ActivityLifecycleCallback.register(app)
    }

    /** Resolve the default instance. Call after super.onCreate(). */
    fun init(app: Application) {
        if (accountId(app).isBlank()) return
        // Debug builds: CleverTap logs (incl. push token + received pushes) in Logcat, tag "CleverTap".
        if (com.dailyworks.apnalaundry.BuildConfig.DEBUG) CleverTapAPI.setDebugLevel(CleverTapAPI.LogLevel.VERBOSE)
        ct = CleverTapAPI.getDefaultInstance(app)
        enabled = ct != null
    }

    private fun accountId(context: Context): String =
        runCatching { context.getString(R.string.clevertap_account_id) }.getOrDefault("")

    // ---- identity ----

    fun identify(userId: String, phone: String, name: String?) {
        if (!enabled) return
        val profile = hashMapOf<String, Any>(
            "Identity" to userId,
            "Phone" to if (phone.startsWith("+")) phone else "+91$phone",
        )
        if (!name.isNullOrBlank()) profile["Name"] = name
        // Agreed on the login screen ("…and to get updates on WhatsApp"); CleverTap
        // sends WhatsApp only to profiles with this set.
        profile["MSG-whatsapp"] = true
        ct?.onUserLogin(profile)
    }

    fun updateProfile(fields: Map<String, Any>) {
        if (!enabled) return
        // Staff (1.0.20): work in someone else's shop never lands on the person's own profile
        // (order counts, shop name … are the owner's shop's).
        if (staffMode != null) return
        ct?.pushProfile(HashMap(fields))
    }

    // ---- the paywall test (2026-10-14) ----
    // The shop's group (hard_trial | free1) from /billing/status: saved on the
    // CleverTap profile as Paywall_Variant (the server saves it too) and stamped
    // on every event as paywall_variant, so any funnel or export splits by it.
    // null = not in the test: nothing saved, nothing stamped.
    @Volatile private var paywallVariant: String? = null
    @Volatile private var paywallVariantSaved: String? = null

    fun setPaywallVariant(group: String?) {
        val g = group?.takeIf { it.isNotBlank() }
        paywallVariant = g
        if (g == null || g == paywallVariantSaved) return
        paywallVariantSaved = g
        updateProfile(mapOf("Paywall_Variant" to g))
    }

    // The first-customer test (2026-10-24): the account's CustomerFlow key from
    // GET /experiments, saved on the profile as Customer_Flow (the server saves
    // it too) and stamped on every event as customer_flow. null = not in the test.
    @Volatile private var customerFlow: String? = null
    @Volatile private var customerFlowSaved: String? = null

    fun setCustomerFlow(flow: String?) {
        customerFlow = flow
        if (flow == null || flow == customerFlowSaved) return
        customerFlowSaved = flow
        updateProfile(mapOf("Customer_Flow" to flow))
    }

    // The services-setup test (2026-10-28): "samples" | "scratch" from GET /experiments,
    // saved on the profile as Services_Setup (the server saves it too) and stamped on
    // every event as services_setup. null = not in the test.
    @Volatile private var servicesSetup: String? = null
    @Volatile private var servicesSetupSaved: String? = null

    fun setServicesSetup(v: String?) {
        servicesSetup = v
        if (v == null || v == servicesSetupSaved) return
        servicesSetupSaved = v
        updateProfile(mapOf("Services_Setup" to v))
    }

    // The send-bill contacts ask (2026-11-04): "ask" | "no_ask" from GET /experiments,
    // saved on the profile as Bill_Contacts_Ask (the server saves it too) and stamped on
    // every event as bill_contacts_ask. null = never got it (doesn't ask).
    @Volatile private var billContactsAsk: String? = null
    @Volatile private var billContactsAskSaved: String? = null

    fun setBillContactsAsk(v: String?) {
        billContactsAsk = v
        if (v == null || v == billContactsAskSaved) return
        billContactsAskSaved = v
        updateProfile(mapOf("Bill_Contacts_Ask" to v))
    }

    // Whether this phone lets the app read contacts, on the profile as Contacts_Permission
    // (granted | not_granted): checked at every app start and after each answer.
    @Volatile private var contactsPermissionSaved: Boolean? = null

    fun setContactsPermission(granted: Boolean) {
        if (granted == contactsPermissionSaved) return
        contactsPermissionSaved = granted
        updateProfile(mapOf("Contacts_Permission" to if (granted) "granted" else "not_granted"))
    }

    // Staff (1.0.20): while the shop on screen is someone else's (worked as staff), every event
    // carries role = staff, the staff id and the owner's shop — staff use never looks like an
    // owner's (sign-ups, funnels). null = the person's own shop (events as before).
    @Volatile private var staffMode: Map<String, Any>? = null

    fun setStaffMode(staffId: String?, shopName: String?) {
        staffMode = staffId?.let { mapOf("role" to "staff", "staff_id" to it, "owner_shop" to shopName.orEmpty()) }
    }

    private fun track(name: String, props: Map<String, Any?> = emptyMap()) {
        if (!enabled) return
        val clean = HashMap<String, Any>()
        for ((k, v) in props) if (v != null) clean[k] = v
        staffMode?.let { clean.putAll(it) }
        paywallVariant?.let { clean["paywall_variant"] = it }
        customerFlow?.let { clean["customer_flow"] = it }
        servicesSetup?.let { clean["services_setup"] = it }
        billContactsAsk?.let { clean["bill_contacts_ask"] = it }
        // Stamped last so no event prop can override them.
        clean["platform"] = "android"
        clean["source"] = "android"
        ct?.pushEvent(name, clean)
    }

    private fun methodName(m: PayMethod): String = when (m) {
        PayMethod.CASH -> "cash"; PayMethod.UPI -> "upi"; PayMethod.NONE -> "none"
    }

    // ---- screens ----

    fun screen(screen: String) = track("Screen Viewed", mapOf("screen" to screen))

    // ---- auth ----

    fun otpRequested(phoneType: String, isResend: Boolean) =
        track("OTP Requested", mapOf("phone_type" to phoneType, "is_resend" to isResend))

    /** [method]: firebase | sms (the server's own, MSG91) | review. */
    fun otpSent(method: String) = track("OTP Sent", mapOf("method" to method))

    fun otpRequestFailed(reason: String) =
        track("OTP Request Failed", mapOf("reason" to reason))

    fun otpSubmitted() = track("OTP Submitted")

    fun otpVerificationFailed(reason: String, attemptsRemaining: Int?) =
        track("OTP Verification Failed", mapOf("reason" to reason, "attempts_remaining" to attemptsRemaining))

    fun loggedIn(isNewUser: Boolean, needsSetup: Boolean) {
        // A date property, for "signed up in the last 7 days" segments and journeys.
        if (isNewUser) updateProfile(mapOf("signup_date" to java.util.Date()))
        track("Logged In", mapOf("is_new_user" to isNewUser, "needs_setup" to needsSetup))
    }

    fun setupCompleted(servicesCount: Int, expressPct: Int) =
        track("Setup Completed", mapOf("services_count" to servicesCount, "express_pct" to expressPct))

    fun loggedOut() {
        track("Logged Out")
        paywallVariant = null
        paywallVariantSaved = null
        customerFlow = null
        customerFlowSaved = null
        billContactsAsk = null
        billContactsAskSaved = null
        contactsPermissionSaved = null
    }

    // ---- onboarding (after the paywall: intro -> name -> services -> bill) ----

    /** Each onboarding step as it appears, incl. a resumed step after a restart. */
    fun onboardingStepViewed(step: String, index: Int) =
        track("Onboarding Step Viewed", mapOf("step" to step, "step_index" to index))

    fun logoUploaded() = track("Logo Uploaded")

    /** "Test on WhatsApp" on the bill step: a sample bill sent to the owner's own chat. */
    fun testBillSent(template: String, editing: Boolean) =
        track("Test Bill Sent", mapOf("template" to template, "from" to if (editing) "settings" else "onboarding"))

    // ---- order creation & lifecycle ----

    fun newOrderStarted(entryPoint: String, isEdit: Boolean) =
        track("New Order Started", mapOf("entry_point" to entryPoint, "is_edit" to isEdit))

    /**
     * Left New/Edit order without saving. `stage` is how far they got:
     * customer (none chosen) → clothes (customer, no clothes) → save (both, never tapped save).
     */
    fun newOrderAbandoned(
        entryPoint: String, isEdit: Boolean, stage: String, customerSet: Boolean, customerAdded: Boolean,
        customerFormOpened: Boolean, clothesAdded: Boolean, pieces: Int, kg: Double, total: Int, seconds: Long,
        customerSheetOpens: Int = 0, saveBlockedTaps: Int = 0, addressNeeded: Boolean = false, addressSheetOpened: Boolean = false,
    ) = track(
        "New Order Abandoned",
        mapOf(
            "entry_point" to entryPoint, "is_edit" to isEdit, "stage" to stage,
            "customer_set" to customerSet, "customer_added" to customerAdded,
            "customer_form_opened" to customerFormOpened, "clothes_added" to clothesAdded,
            "pieces" to pieces, "kg" to kg, "total" to total, "seconds_on_screen" to seconds,
            "customer_sheet_opens" to customerSheetOpens, "save_blocked_taps" to saveBlockedTaps,
            "address_needed" to addressNeeded, "address_sheet_opened" to addressSheetOpened,
        ),
    )

    // ---- adding a customer on New order (the first-customer test, 2026-10-24) ----

    /** An existing customer picked on New order. [from] = recent | search; [queryLength] = what was typed. */
    fun customerSelected(from: String, queryLength: Int) =
        track("Customer Selected", mapOf("from" to from, "query_length" to queryLength))

    /** The customer search on New order was typed in (once per screen). */
    fun customerSearchUsed() = track("Customer Search Used")

    /** Pickup or delivery switched. [leg] = pickup | delivery, [to] = shop | home. */
    fun orderRouteChanged(leg: String, to: String, customerSet: Boolean, hasAddress: Boolean) =
        track("Order Route Changed", mapOf("leg" to leg, "to" to to, "customer_set" to customerSet, "has_address" to hasAddress))

    /** The greyed New order button tapped. [reason] = customer | address | clothes. */
    fun orderSaveBlocked(reason: String, isEdit: Boolean) =
        track("Order Save Blocked", mapOf("reason" to reason, "is_edit" to isEdit))

    /**
     * The customer sheet appeared. [ctx] = order | list; [mode] = new | edit;
     * [trigger] = auto (opened by itself) | add_button | add_with_query (typed a
     * name/number first) | address_card | list | other; [addressShown] = the
     * address field is on the sheet; [prefilled] = none | name | phone.
     */
    fun customerSheetOpened(
        ctx: String, mode: String, trigger: String, addressShown: Boolean, addressNeeded: Boolean,
        prefilled: String, customers: Int, guideOn: Boolean,
    ) = track(
        "Customer Sheet Opened",
        mapOf(
            "ctx" to ctx, "mode" to mode, "trigger" to trigger, "address_shown" to addressShown,
            "address_needed" to addressNeeded, "prefilled" to prefilled, "customers" to customers, "guide_on" to guideOn,
        ),
    )

    /** First typing in a field of the customer sheet (once per field per sheet). [field] = name | phone | address | old_khata. */
    fun customerSheetFieldEdited(field: String, ctx: String, seconds: Long) =
        track("Customer Sheet Field Edited", mapOf("field" to field, "ctx" to ctx, "seconds_since_open" to seconds))

    /**
     * A field of the customer sheet tapped into (focused) — once per field per sheet, typed in
     * or not, so "tapped the name but never typed" (keyboard trouble) shows. [field] as above.
     */
    fun customerSheetFieldFocused(field: String, ctx: String, seconds: Long) =
        track("Customer Sheet Field Focused", mapOf("field" to field, "ctx" to ctx, "seconds_since_open" to seconds))

    /**
     * More than 10 digits typed or pasted in the phone field (it keeps the
     * first 10). [lead] = 91 | 0 | other: what the extra digits most likely were.
     */
    fun customerPhoneTrimmed(digits: Int, lead: String) =
        track("Customer Phone Trimmed", mapOf("digits" to digits, "lead" to lead))

    /** "Choose from contacts" tapped. [permission] = granted | asking. */
    fun customerContactsTapped(permission: String) =
        track("Customer Contacts Tapped", mapOf("permission" to permission))

    /**
     * The system Contacts permission dialog requested. [from] = customer_sheet ("Choose
     * from contacts") | bill_send (the first WhatsApp bill send, 1.0.18); [screen] = where:
     * order | list (customer sheet), bill | order_detail | combined_bill | assistant (bill send).
     */
    fun contactsPermissionAsked(from: String, screen: String) =
        track("Contacts Permission Asked", mapOf("from" to from, "screen" to screen))

    /**
     * The contacts permission dialog answered. [from] / [screen] as [contactsPermissionAsked];
     * [ms] = from the request to the answer (a few ms = Android said no by itself, the dialog
     * never showed). Customer sheet: no = Android's own picker opens. Bill send: the bill goes
     * either way (yes = picture or text by saved contact, no = picture as before).
     */
    fun contactsPermissionAnswered(granted: Boolean, from: String, screen: String, ms: Long) {
        setContactsPermission(granted)
        track("Contacts Permission Answered", mapOf("granted" to granted, "from" to from, "screen" to screen, "ms" to ms))
    }

    /**
     * A contact tapped. [source] = in_app (our list) | system (Android's picker);
     * [ok] = it had a 10-digit mobile; [alreadySaved] = that number is already a customer.
     */
    fun customerContactPicked(source: String, ok: Boolean, alreadySaved: Boolean) =
        track("Customer Contact Picked", mapOf("source" to source, "ok" to ok, "already_saved" to alreadySaved))

    /** The contact list left without picking. [contacts] = how many it listed (in_app); [searched] = typed in its search. */
    fun customerContactsClosed(source: String, contacts: Int?, searched: Boolean) =
        track("Customer Contacts Closed", mapOf("source" to source, "contacts" to contacts, "searched" to searched))

    /** "Already saved as …" shown: the number typed/picked is an existing customer. */
    fun customerDuplicateShown(ctx: String) = track("Customer Duplicate Shown", mapOf("ctx" to ctx))

    /**
     * The greyed "Save customer" tapped. [reason] = the first thing missing:
     * name | phone_empty | phone_short | duplicate | address.
     */
    fun customerSaveBlocked(reason: String, ctx: String, nameFilled: Boolean, phoneDigits: Int, addressFilled: Boolean) =
        track(
            "Customer Save Blocked",
            mapOf("reason" to reason, "ctx" to ctx, "name_filled" to nameFilled, "phone_digits" to phoneDigits, "address_filled" to addressFilled),
        )

    /**
     * The customer sheet went away. [how] = saved | used_existing | dismissed
     * (back, swipe, tap outside); [missing] = what still blocked Save when it
     * was dismissed (name | phone_empty | phone_short | duplicate | address | none);
     * [method] = typed | contacts (where the saved number came from).
     *
     * What the owner did in it (2026-10-25): [interacted] = anything at all (a field
     * tapped, typing, contacts, Save); [focused] / [edited] = the fields tapped into /
     * typed in, in order ("name,phone"); [firstActionSecs] = seconds to the first of
     * those (-1 = none); [keyboardShown] = the keyboard came up; [duplicateShown];
     * [steps] = the whole trail, e.g. "focus_name>type_name>focus_phone>type_phone>
     * save_blocked_phone_short>save" (capped at 300 characters).
     */
    fun customerSheetClosed(
        ctx: String, mode: String, trigger: String, how: String, seconds: Long, nameFilled: Boolean, phoneDigits: Int,
        addressShown: Boolean, addressFilled: Boolean, contactsTapped: Boolean, contactPicked: Boolean,
        blockedTaps: Int, missing: String, method: String?,
        interacted: Boolean = false, focused: String = "", edited: String = "", firstActionSecs: Long = -1,
        keyboardShown: Boolean = false, duplicateShown: Boolean = false, steps: String = "",
    ) = track(
        "Customer Sheet Closed",
        mapOf(
            "ctx" to ctx, "mode" to mode, "trigger" to trigger, "how" to how, "seconds_on_screen" to seconds,
            "name_filled" to nameFilled, "phone_digits" to phoneDigits, "address_shown" to addressShown,
            "address_filled" to addressFilled, "contacts_tapped" to contactsTapped, "contact_picked" to contactPicked,
            "blocked_taps" to blockedTaps, "missing" to missing, "method" to method,
            "interacted" to interacted, "fields_focused" to focused, "fields_edited" to edited,
            "first_action_secs" to firstActionSecs, "keyboard_shown" to keyboardShown,
            "duplicate_shown" to duplicateShown, "steps" to steps,
        ),
    )

    /**
     * v2's address-only sheet appeared. [trigger] = route (switched to home) |
     * customer_saved | customer_picked (a customer set while home was on) |
     * address_card ("Add"/"Change" next to Address) | save_button (the greyed
     * "Add address first"); [hadAddress] = the customer already has one.
     */
    fun addressSheetOpened(trigger: String, hadAddress: Boolean, guideOn: Boolean) =
        track("Address Sheet Opened", mapOf("trigger" to trigger, "had_address" to hadAddress, "guide_on" to guideOn))

    /** The address sheet went away. [how] = saved | dismissed; [focused] = the field was tapped into; [keyboardShown]. */
    fun addressSheetClosed(
        trigger: String, how: String, seconds: Long, edited: Boolean, filled: Boolean, blockedTaps: Int,
        focused: Boolean = false, keyboardShown: Boolean = false,
    ) =
        track(
            "Address Sheet Closed",
            mapOf(
                "trigger" to trigger, "how" to how, "seconds_on_screen" to seconds, "edited" to edited, "filled" to filled,
                "blocked_taps" to blockedTaps, "focused" to focused, "keyboard_shown" to keyboardShown,
            ),
        )

    fun orderSaved(
        orderId: Int, isEdit: Boolean, hasBill: Boolean, pickup: String, delivery: String,
        express: Boolean, discount: Int, fee: Int, pieces: Int, kg: Double,
        servicesCount: Int, total: Int, quickBill: Boolean, ordersCount: Int? = null,
    ) = track(
        "Order Saved",
        mapOf(
            "order_id" to orderId, "is_edit" to isEdit, "has_bill" to hasBill, "pickup" to pickup,
            "delivery" to delivery, "express" to express, "discount" to discount, "fee" to fee,
            "pieces" to pieces, "kg" to kg, "services_count" to servicesCount, "total" to total,
            "quick_bill" to quickBill,
            // New orders only: the shop's orders after this one, deleted ones not
            // counted — CleverTap journeys trigger on it (1st, 2nd, 3rd order).
            "orders_count" to ordersCount,
        ),
    )

    fun orderPickedUp(orderId: Int) = track("Order Picked Up", mapOf("order_id" to orderId))

    fun clothesCounted(orderId: Int, nextStatus: String, total: Int) =
        track("Clothes Counted", mapOf("order_id" to orderId, "next_status" to nextStatus, "total" to total))

    fun orderMarkedReady(orderId: Int) = track("Order Marked Ready", mapOf("order_id" to orderId))

    fun orderDelivered(
        orderId: Int, total: Int, amountReceived: Int, method: PayMethod,
        toKhata: Int, fromAdvance: Int, lines: List<OrderLine>,
    ) {
        track(
            "Order Delivered",
            mapOf(
                "order_id" to orderId, "total" to total, "amount_received" to amountReceived,
                "method" to methodName(method), "to_khata" to toKhata, "from_advance" to fromAdvance,
            ),
        )
        charged(total, methodName(method), orderId, lines)
    }

    fun orderStatusChanged(orderId: Int, from: String, to: String) =
        track("Order Status Changed", mapOf("order_id" to orderId, "from" to from, "to" to to))

    fun orderCancelled(orderId: Int, reason: String) =
        track("Order Cancelled", mapOf("order_id" to orderId, "reason" to reason))

    fun orderRescheduled(orderId: Int, kind: String, notify: Boolean) =
        track("Order Rescheduled", mapOf("order_id" to orderId, "kind" to kind, "notify" to notify))

    // ---- payments & khata ----

    /**
     * [from]: a prepay from a "Paying now?" card — order_detail, or how the bill was reached (new …).
     * [split]: one part of a part-cash, part-UPI payment before delivery.
     */
    fun paymentReceived(
        amount: Int, method: PayMethod, type: String, customerId: String, orderId: Int?,
        from: String? = null, split: Boolean = false,
    ) =
        track(
            "Payment Received",
            mapOf(
                "amount" to amount, "method" to methodName(method), "type" to type,
                "customer_id" to customerId, "order_id" to orderId,
            ) + (if (from != null) mapOf("from" to from) else emptyMap()) + (if (split) mapOf("split" to true) else emptyMap()),
        )

    /** "Part cash, part UPI" on a "Paying now?" card (the split sheet opens). */
    fun payingNowSplitTapped(orderId: Int, from: String) =
        track("Paying Now Split Tapped", mapOf("order_id" to orderId, "from" to from))

    fun oldBaakiAdded(amount: Int, customerId: String) =
        track("Old Baaki Added", mapOf("amount" to amount, "customer_id" to customerId))

    /** CleverTap reserved revenue event. */
    private fun charged(amount: Int, paymentMethod: String, orderId: Int, lines: List<OrderLine>) {
        if (!enabled) return
        val details = hashMapOf<String, Any>(
            "platform" to "android",
            "source" to "android",
            "Amount" to amount,
            "payment_method" to paymentMethod,
            "order_id" to orderId,
        )
        val items = ArrayList<HashMap<String, Any>>()
        for (l in lines) {
            items.add(
                hashMapOf(
                    "service" to l.serviceName, "item" to l.itemName, "qty" to l.qty, "amount" to l.amt,
                ),
            )
        }
        ct?.pushChargedEvent(details, items)
    }

    // ---- customers, bills, rates, engagement ----

    fun customerAdded(entryPoint: String, withOldBaaki: Boolean) =
        track("Customer Added", mapOf("entry_point" to entryPoint, "with_old_baaki" to withOldBaaki))

    /**
     * An existing customer's details changed and saved (only when something really changed).
     * [changed] = the fields, in order: name, phone, address (e.g. "name,phone"). [from] = where the
     * edit was opened: customer_top_bar | customer_page | order_menu | bill | address_card (New order)
     * | address_sheet | assistant | other. [orders] = that customer's orders (they stay linked by id).
     */
    fun customerEdited(customerId: String, changed: List<String>, from: String, orders: Int) =
        track(
            "Customer Edited",
            mapOf(
                "customer_id" to customerId, "changed" to changed.joinToString(","), "from" to from, "orders" to orders,
                "name_changed" to ("name" in changed), "phone_changed" to ("phone" in changed), "address_changed" to ("address" in changed),
            ),
        )

    fun reminderSent(customerId: String, amount: Int) =
        track("Reminder Sent", mapOf("customer_id" to customerId, "amount" to amount))

    /**
     * [mode]: image (picture + caption into the chat) | text (wa.me message + bill link: number not saved).
     * [contacts] (1.0.18): the Contacts permission at this send, a [ContactsCheck] key.
     */
    fun billSent(orderId: Int, mode: String = "image", contacts: String? = null) =
        track("Bill Sent", mapOf("order_id" to orderId, "channel" to "whatsapp", "mode" to mode, "contacts" to contacts))

    fun billViewed(orderId: Int) = track("Bill Viewed", mapOf("order_id" to orderId))

    /** Bill PDF opened in the system share sheet ("Download"). [from] = "bill" | "order_detail". */
    fun billDownloaded(orderId: Int, from: String) =
        track("Bill Downloaded", mapOf("order_id" to orderId, "from" to from))

    /**
     * Laundry tags sent to the Bluetooth printer (Android). [mode] = "piece" | "order",
     * [paper] = "58mm" | "80mm", [from] = "bill" | "order_detail" | "menu".
     */
    fun tagsPrinted(orderId: Int, tags: Int, mode: String, paper: String, from: String, via: String) =
        track("Tags Printed", mapOf("order_id" to orderId, "tags" to tags, "mode" to mode, "paper" to paper, "from" to from, "via" to via))

    /**
     * [reason] = "connect" | "write" | "bluetooth_off" | "permission" | "no_bluetooth", and on a cable
     * "usb_gone" | "usb_permission" | "usb_open" | "write". [via] = "bluetooth" | the USB printer's ids ("usb:1203:0272").
     */
    fun tagsPrintFailed(orderId: Int, reason: String, from: String, via: String) =
        track("Tags Print Failed", mapOf("order_id" to orderId, "reason" to reason, "from" to from, "via" to via))

    /** The customer's bill printed on the Bluetooth printer (1.0.18). [paper] = "58mm" | "80mm"; [from] as for tags. */
    fun billPrinted(orderId: Int, paper: String, from: String, via: String) =
        track("Bill Printed", mapOf("order_id" to orderId, "paper" to paper, "from" to from, "via" to via))

    fun billPrintFailed(orderId: Int, reason: String, from: String, via: String) =
        track("Bill Print Failed", mapOf("order_id" to orderId, "reason" to reason, "from" to from, "via" to via))

    fun combinedBillSent(customerId: String, orders: Int, total: Int, toPay: Int, mode: String = "image", contacts: String? = null) =
        track("Combined Bill Sent", mapOf("customer_id" to customerId, "orders" to orders, "total" to total, "to_pay" to toPay, "channel" to "whatsapp", "mode" to mode, "contacts" to contacts))

    fun summaryShared(period: String) = track("Summary Shared", mapOf("period" to period))

    fun ratesOpened(from: String) = track("Rates Opened", mapOf("from" to from))

    fun serviceAdded(mode: String) = track("Service Added", mapOf("mode" to mode))

    fun serviceEdited(serviceId: String) = track("Service Edited", mapOf("service_id" to serviceId))

    fun serviceDeleted(serviceId: String) = track("Service Deleted", mapOf("service_id" to serviceId))

    // ---- expenses (1.0.19) ----
    // mode: new | edit (the add / change page). category: an ExpenseCategory key, or the name
    // of a category the owner added (custom = true).

    /** An entry point tapped. [from]: settings (row) | earnings (top-right button) | earnings_card (Profit card). */
    fun expensesEntryTapped(from: String) = track("Expenses Entry Tapped", mapOf("from" to from))

    /** The Expenses screen shown. [from]: as Entry Tapped, or push (a mylaundry://expenses link); [expenses] = how many the shop has. */
    fun expensesOpened(from: String, expenses: Int) = track("Expenses Opened", mapOf("from" to from, "expenses" to expenses))

    fun expensesPeriodChanged(period: String) = track("Expenses Period Changed", mapOf("period" to period))

    /** A Custom period's From / To picked: [which] from | to, [days] = how many days the period covers. */
    fun expensesCustomDateSet(which: String, days: Int) = track("Expenses Custom Date Set", mapOf("which" to which, "days" to days))

    /** "+ Add expense" at the bottom of Expenses. */
    fun expenseAddTapped(expenses: Int) = track("Expense Add Tapped", mapOf("expenses" to expenses))

    /** An expense in the list tapped (opens it to change or delete). */
    fun expenseRowTapped(category: String, custom: Boolean, amount: Int) =
        track("Expense Row Tapped", mapOf("category" to category, "custom" to custom, "amount" to amount))

    /** The add / change expense page shown. */
    fun expensePageShown(mode: String) = track("Expense Page Shown", mapOf("mode" to mode))

    /** The page left without Save or Delete (the back arrow or the phone's Back). */
    fun expensePageClosed(mode: String, amountEntered: Boolean, categoryPicked: Boolean) =
        track("Expense Page Closed", mapOf("mode" to mode, "amount_entered" to amountEntered, "category_picked" to categoryPicked))

    /** The sheet's date changed: [daysAgo] = how many days before today. */
    fun expenseDateChanged(mode: String, daysAgo: Int) = track("Expense Date Changed", mapOf("mode" to mode, "days_ago" to daysAgo))

    /** "+ Add category" ([action] add) or the chosen category's box ([action] change) tapped in the form — opens the category list. */
    fun expenseCategoryTapped(mode: String, action: String) = track("Expense Category Tapped", mapOf("mode" to mode, "action" to action))

    /** A category tapped in the list; [searched] = something was typed in the search. */
    fun expenseCategoryPicked(mode: String, category: String, custom: Boolean, searched: Boolean) =
        track("Expense Category Picked", mapOf("mode" to mode, "category" to category, "custom" to custom, "searched" to searched))

    /**
     * "+ New" beside the search ([from] button — the sheet switches to a name box, [typed] = the
     * search was filled in) or the "Add … as a new category" row ([from] search_row — adds at once).
     */
    fun expenseNewCategoryTapped(mode: String, from: String, typed: Boolean) =
        track("Expense New Category Tapped", mapOf("mode" to mode, "from" to from, "typed" to typed))

    /** Cancel on the new-category name box (back to the list); [typed] = a name was in it. */
    fun expenseNewCategoryCancelled(mode: String, typed: Boolean) =
        track("Expense New Category Cancelled", mapOf("mode" to mode, "typed" to typed))

    /** A new category added: the name the owner typed; [from] as New Category Tapped. */
    fun expenseCategoryAdded(mode: String, name: String, from: String) =
        track("Expense Category Added", mapOf("mode" to mode, "name" to name, "from" to from))

    /** The edit button on one of the shop's own categories tapped; [expenses] = how many use it. */
    fun expenseCategoryEditTapped(mode: String, category: String, expenses: Int) =
        track("Expense Category Edit Tapped", mapOf("mode" to mode, "category" to category, "expenses" to expenses))

    /** Cancel on the edit-category box (back to the list). */
    fun expenseCategoryEditCancelled(mode: String, category: String) =
        track("Expense Category Edit Cancelled", mapOf("mode" to mode, "category" to category))

    /** Renamed: [expenses] moved to the new name; [merged] = it named a category that already existed. */
    fun expenseCategoryRenamed(mode: String, from: String, to: String, expenses: Int, merged: Boolean) =
        track("Expense Category Renamed", mapOf("mode" to mode, "from" to from, "to" to to, "expenses" to expenses, "merged" to merged))

    /** "Delete category" tapped (the confirm opens). */
    fun expenseCategoryDeleteTapped(mode: String, category: String, expenses: Int) =
        track("Expense Category Delete Tapped", mapOf("mode" to mode, "category" to category, "expenses" to expenses))

    fun expenseCategoryDeleteCancelled(mode: String, category: String) =
        track("Expense Category Delete Cancelled", mapOf("mode" to mode, "category" to category))

    /** Deleted: its [expenses] moved to Other. */
    fun expenseCategoryDeleted(mode: String, category: String, expenses: Int) =
        track("Expense Category Deleted", mapOf("mode" to mode, "category" to category, "expenses" to expenses))

    /** The category list closed. [how]: picked | added | dismissed; [query] = what was in the search box ("" = nothing). */
    fun expenseCategorySheetClosed(mode: String, how: String, query: String) =
        track("Expense Category Sheet Closed", mapOf("mode" to mode, "how" to how, "query" to query))

    /** The greyed Save tapped. [missing]: amount (the only thing Save needs). */
    fun expenseSaveBlocked(mode: String, missing: String) = track("Expense Save Blocked", mapOf("mode" to mode, "missing" to missing))

    /** [categoryPicked] false = no category chosen, so it went to Other. */
    fun expenseSaved(category: String, amount: Int, custom: Boolean, isNew: Boolean, hasNote: Boolean, daysAgo: Int, categoryPicked: Boolean) =
        track(
            if (isNew) "Expense Added" else "Expense Edited",
            mapOf(
                "category" to category, "custom" to custom, "amount" to amount, "has_note" to hasNote, "days_ago" to daysAgo,
                "category_picked" to categoryPicked,
            ),
        )

    /** "Delete expense" tapped (the confirm dialog opens). */
    fun expenseDeleteTapped(category: String, amount: Int) = track("Expense Delete Tapped", mapOf("category" to category, "amount" to amount))

    /** The confirm dialog's Cancel (or a tap outside it). */
    fun expenseDeleteCancelled(category: String, amount: Int) = track("Expense Delete Cancelled", mapOf("category" to category, "amount" to amount))

    fun expenseDeleted(category: String, amount: Int) =
        track("Expense Deleted", mapOf("category" to category, "amount" to amount))

    // ---- staff, the staff member's side (1.0.20, docs/specs/staff.md) ----

    /**
     * A staff login (never a sign-up: no Logged In / Meta events for it). [shops] = how many shops
     * this number works at as staff; [hasOwnShop] = it also runs a shop of its own.
     */
    fun staffLoggedIn(shops: Int, hasOwnShop: Boolean) =
        track("Staff Logged In", mapOf("shops" to shops, "has_own_shop" to hasOwnShop))

    /** A staff shop opened. [how]: login | switch | added_prompt. */
    fun staffShopOpened(how: String) = track("Staff Shop Opened", mapOf("how" to how))

    /** Back to the person's own shop from a staff one (the shop switcher). */
    fun staffOwnShopOpened() = track("Staff Own Shop Opened")

    /** The once-only "Welcome Ramesh — you're staff at …" card on Home. [how]: shown | closed. */
    fun staffWelcome(how: String) = track(if (how == "shown") "Staff Welcome Shown" else "Staff Welcome Closed")

    /** "Sharma Laundry added you as staff. Open it?" — [answer]: shown | open | later. */
    fun staffAddedPrompt(answer: String) = track("Staff Added Prompt", mapOf("answer" to answer))

    /** The owner removed this phone from a shop; the person is told. */
    fun staffRemovedNotice() = track("Staff Removed Notice Shown")

    /** The owner's plan has ended: the staff shop shows "ask the owner to renew". */
    fun staffRenewShown() = track("Staff Renew Shown")

    /** On that screen: "Switch shop" / "Call the owner". */
    fun staffRenewAction(action: String) = track("Staff Renew Action", mapOf("action" to action))

    /** The server put back changes this staff member isn't allowed to make. [rows] = how many. */
    fun staffChangesRefused(rows: Int) = track("Staff Changes Refused", mapOf("rows" to rows))

    // ---- staff, the owner's side (1.0.20, docs/specs/staff.md) ----

    /** The Settings → Staff row tapped. [staff] = how many the shop has (-1 = not loaded yet). */
    fun staffEntryTapped(from: String, staff: Int) = track("Staff Entry Tapped", mapOf("from" to from, "staff" to staff))

    /** The Staff screen shown (Settings, or a link). [staff] = how many the shop has (-1 = not loaded). */
    fun staffOpened(from: String, staff: Int) = track("Staff Opened", mapOf("from" to from, "staff" to staff))

    /** The owner has no plan: Staff shows "needs a plan". */
    fun staffPlanRequiredShown(from: String) = track("Staff Plan Required Shown", mapOf("from" to from))

    fun staffAddTapped(staff: Int) = track("Staff Add Tapped", mapOf("staff" to staff))

    fun staffRowTapped(staffId: String) = track("Staff Row Tapped", mapOf("staff_id" to staffId))

    /** mode: new | edit. */
    fun staffFormShown(mode: String) = track("Staff Form Shown", mapOf("mode" to mode))

    fun staffOccupationPicked(mode: String, occupation: String) =
        track("Staff Occupation Picked", mapOf("mode" to mode, "occupation" to occupation))

    fun staffPermissionToggled(mode: String, permission: String, on: Boolean) =
        track("Staff Permission Toggled", mapOf("mode" to mode, "permission" to permission, "on" to on))

    /** [permissions]: the switches on, comma-separated keys. */
    fun staffSaved(isNew: Boolean, staffId: String, occupation: String, permissions: List<String>) =
        track(
            if (isNew) "Staff Added" else "Staff Edited",
            mapOf("staff_id" to staffId, "occupation" to occupation, "permissions" to permissions.joinToString(","), "permissions_on" to permissions.size),
        )

    /** [code]: the server's (PLAN_REQUIRED, PHONE_TAKEN, OWN_NUMBER, PHONE_INVALID, STAFF_LIMIT…) or the field missing. */
    fun staffSaveFailed(mode: String, code: String) = track("Staff Save Failed", mapOf("mode" to mode, "code" to code))

    /** The form closed without saving. */
    fun staffFormClosed(mode: String, nameEntered: Boolean, phoneEntered: Boolean) =
        track("Staff Form Closed", mapOf("mode" to mode, "name_entered" to nameEntered, "phone_entered" to phoneEntered))

    /** "Share the app on WhatsApp" after adding (or on the staff page). */
    fun staffAppLinkShared(staffId: String, from: String) = track("Staff App Link Shared", mapOf("staff_id" to staffId, "from" to from))

    /** A staff member's page with their 7-day log. */
    fun staffActivityViewed(staffId: String, rows: Int) = track("Staff Activity Viewed", mapOf("staff_id" to staffId, "rows" to rows))

    fun staffRemoveTapped(staffId: String) = track("Staff Remove Tapped", mapOf("staff_id" to staffId))
    fun staffRemoveCancelled(staffId: String) = track("Staff Remove Cancelled", mapOf("staff_id" to staffId))
    fun staffRemoved(staffId: String) = track("Staff Removed", mapOf("staff_id" to staffId))

    fun earningsPeriodChanged(period: String) =
        track("Earnings Period Changed", mapOf("period" to period))

    // ---- the guide (first order → ready → delivered + money → khata → earnings) ----
    // part: 1–5, part_name: new_order | ready | deliver | khata | earnings.

    /** source: auto (a new shop's first Home) | settings (Settings → How to use the app). */
    fun tourStarted(source: String) = track("Tour Started", mapOf("source" to source))

    /** A guide card on screen (or a tip inside a sheet); sound = its voice is on. */
    fun tourStepViewed(step: String, part: Int, partName: String, sound: Boolean) =
        track("Tour Step Viewed", mapOf("step" to step, "part" to part, "part_name" to partName, "sound" to sound))

    fun tourPartCompleted(part: Int, partName: String) =
        track("Tour Part Completed", mapOf("part" to part, "part_name" to partName))

    /** "Later" on the order's card: hidden until the app is opened again. */
    fun tourLater(step: String, part: Int) = track("Tour Later", mapOf("step" to step, "part" to part))

    fun tourSkipped(step: String, part: Int) = track("Tour Skipped", mapOf("step" to step, "part" to part))

    /** The last card's Finish: all five parts seen. */
    fun tourCompleted() = track("Tour Completed")

    /** The guide's sound button: on = turned the voice back on. */
    fun tourSound(on: Boolean, step: String) =
        track(if (on) "Tour Sound On" else "Tour Sound Off", mapOf("step" to step))

    // ---- multi-shop (paid) ----
    /** from: home | settings; has_plan; free = the 2nd shop (no plan needed). Neither = the paywall. */
    fun addShopTapped(from: String, hasPlan: Boolean, free: Boolean) =
        track("Add Shop Tapped", mapOf("from" to from, "has_plan" to hasPlan, "free" to free))

    fun shopAdded(shopCount: Int) = track("Shop Added", mapOf("shop_count" to shopCount))

    fun shopSwitched(shopCount: Int) = track("Shop Switched", mapOf("shop_count" to shopCount))

    /** shop_count: shops left after the delete. */
    fun shopDeleted(shopCount: Int) = track("Shop Deleted", mapOf("shop_count" to shopCount))

    /** Earnings: which shops are counted — this | all | some. */
    fun earningsShopsChanged(selection: String, shops: Int) =
        track("Earnings Shops Changed", mapOf("selection" to selection, "shops" to shops))

    // ---- support ----
    /** method: call | whatsapp; from: settings | tour_end | paywall | login (the "Need help?" link). */
    fun supportContacted(method: String, from: String) =
        track("Support Contacted", mapOf("method" to method, "from" to from))

    fun orderSearchOpened() = track("Order Search Opened")

    // ---- demo video (YouTube, played in the app; link from the server) ----
    /** from: home (the "Demo" chip). */
    fun demoVideoOpened(from: String) = track("Demo Video Opened", mapOf("from" to from))

    /** The demo video's dialog closed; seconds: how long it was open (≈ watched). */
    fun demoVideoClosed(from: String, seconds: Long) = track("Demo Video Closed", mapOf("from" to from, "seconds" to seconds))

    /** Back on New order before the shop's first order: the help dialog with the video. */
    fun firstOrderHelpShown() = track("First Order Help Shown")

    /** choice: stay ("Make my order") | leave. */
    fun firstOrderHelpChoice(choice: String) = track("First Order Help Choice", mapOf("choice" to choice))

    // ---- language ----
    /**
     * from / to: language codes (en, hi, ta…); where: login_first | login_open (the dialog that opens
     * with login) | login (the top-right chip) | settings | link | install_link. Also sets profile Language.
     */
    fun languageChanged(from: String, to: String, where: String) {
        track("Language Changed", mapOf("from" to from, "to" to to, "where" to where))
        updateProfile(mapOf("Language" to to))
    }

    /** The language dialog appeared. where: login_first | login_open | login (chip) | settings; current: the code shown selected. */
    fun languageDialogShown(where: String, current: String) =
        track("Language Dialog Shown", mapOf("where" to where, "current" to current))

    /** The language dialog closed without a pick (back / tap outside) — the language stays. */
    fun languageDialogDismissed(where: String, current: String) =
        track("Language Dialog Dismissed", mapOf("where" to where, "current" to current))

    // ---- bottom bar ----
    /**
     * A bottom-bar button tapped. button: orders | customers | earnings | settings | ask |
     * new_order | add_customer; on: the tab it was tapped on; style: pills (Ask + New order /
     * Add customer over the tabs) | notched (Ask in the middle) | flat (no Ask).
     */
    fun bottomBarTapped(button: String, on: String, style: String) =
        track("Bottom Bar Tapped", mapOf("button" to button, "on" to on, "style" to style))

    // ---- order created ----
    /** The "Order created!" dialog closed. how: auto (after 3 s) | ok | outside; orderId. */
    fun orderCreatedDialogClosed(orderId: Int, how: String) =
        track("Order Created Dialog Closed", mapOf("order_id" to orderId, "how" to how))

    // ---- bill design ----
    /** Bill design saved. template: classic | … | invoice; from: settings | onboarding; changed: a different design than before. */
    fun billDesignSaved(template: String, from: String, changed: Boolean) =
        track("Bill Design Saved", mapOf("template" to template, "from" to from, "changed" to changed))

    // ---- assistant ("Ask": Sarvam AI through our server) ----
    /**
     * from: nav (bottom bar — see Bottom Bar Tapped for which tab) | push | widget; firstOrder: the shop has no order yet (Ask shows
     * only "create your first order"); engine: app (tools on the phone) | server (the WhatsApp assistant's, 1.0.38).
     */
    fun assistantOpened(from: String, firstOrder: Boolean? = null, engine: String = "app") =
        track("Assistant Opened", mapOf("from" to from, "first_order" to firstOrder, "engine" to engine))

    /** The 🔊 at the top: reading answers aloud switched on / off. */
    fun assistantSpeakToggled(on: Boolean) = track("Assistant Speak Toggled", mapOf("on" to on))

    /** The 🔊 next to an answer: read again. */
    fun assistantAnswerReplayed() = track("Assistant Answer Replayed")

    /** "New chat": the conversation cleared. messages: how many bubbles it had. */
    fun assistantNewChat(messages: Int) = track("Assistant New Chat", mapOf("messages" to messages))

    /** via: text | voice | chip, and photo | file | contacts (1.0.38); chars: the question's length (never its words). */
    fun assistantAsked(via: String, chars: Int) = track("Assistant Asked", mapOf("via" to via, "chars" to chars))

    /** rounds: model calls; tools: tool names run, comma-separated; cards: buttons shown; ms: wait. */
    fun assistantAnswered(rounds: Int, tools: String, cards: Int, ms: Long) =
        track("Assistant Answered", mapOf("rounds" to rounds, "tools" to tools, "cards" to cards, "ms" to ms))

    /** reason: network | server | limit | off | login. */
    fun assistantFailed(reason: String) = track("Assistant Failed", mapOf("reason" to reason))

    /** A voice note: seconds long; ok = turned into words; reason when not (short | empty | mic | network | server | limit | off). */
    fun assistantVoice(seconds: Int, ok: Boolean, reason: String) =
        track("Assistant Voice", mapOf("seconds" to seconds, "ok" to ok, "reason" to reason.ifBlank { null }))

    /** A reply said to tap a button but no tool made a card; it was sent back once to do it (or just answer). */
    fun assistantNudged() = track("Assistant Nudged")

    /** card: new_order | send_bill | status_update | reminder | whatsapp_message | change_status | payment | edit_order | rate_card | customer | old_baaki | delete_order. */
    fun assistantCardShown(card: String) = track("Assistant Card Shown", mapOf("card" to card))

    /**
     * A new-order card from VoiceOrders. customer: saved | choose | new; number (new only): said | contacts |
     * partial | missing; newItems: how many aren't on the rate card; serviceGuessed: the app picked the service.
     */
    fun assistantOrderDrafted(customer: String, number: String?, newItems: Int, serviceGuessed: Boolean) =
        track("Assistant Order Drafted", mapOf("customer" to customer, "number" to number, "new_items" to newItems, "service_guessed" to serviceGuessed))

    /** The owner tapped a card's button (order saved, WhatsApp opened, order marked). */
    fun assistantCardUsed(card: String) = track("Assistant Card Used", mapOf("card" to card))

    /** An order card changed by tapping on it (1.0.38). what: count | price | kilos | service | remove | add | customer | address | date | express | discount | home | note. */
    fun assistantCardEdited(what: String) = track("Assistant Card Edited", mapOf("what" to what))

    // ---- the home screen widget (1.0.38) ----
    /** The widget offered: where = orders (the card) | settings | link; what = shown | asked (the phone's own question) | steps (by hand) | not_now | added. */
    fun widgetOffer(where: String, what: String) = track("Widget Offer", mapOf("where" to where, "what" to what))

    /** The first one is on the home screen / the last one was taken off. */
    fun widgetPlaced(on: Boolean) = track(if (on) "Widget Placed" else "Widget Removed")

    /** A tap on the widget: to = home | pickups | deliveries | order | new-order | assistant. */
    fun widgetTapped(to: String) = track("Widget Tapped", mapOf("to" to to))

    // ---- billing / paywall funnel (₹2 trial hard gate) ----
    // The client fires the UI funnel; the backend fires the money-confirmed
    // events (Subscription Activated / Charged / Payment Failed / Halted /
    // Cancelled) from the Razorpay webhook.
    // from: free_orders (the gate after the free orders) | plan_ended | add_shop | settings
    // (Settings → Subscription, or a mylaundry://subscription push) | hard_trial (the paywall
    // test's no-close paywall after login) | first_order (the test's paywall after the first
    // order + guide). order_count: the shop's orders, deleted ones not counted.
    // amount: the default plan's price (paise); trial: the ₹2 trial is offered; video: the intro video is on it.
    fun paywallShown(from: String, defaultPlan: String, orderCount: Int, amount: Int, trial: Boolean, video: Boolean) =
        track(
            "Paywall Shown",
            mapOf(
                "from" to from, "default_plan" to defaultPlan, "order_count" to orderCount,
                "amount" to amount, "trial" to trial, "video" to video,
            ),
        )

    /** Left a shown paywall without paying. how: close_button | back; seconds: since it was shown. */
    fun paywallClosed(from: String, how: String, seconds: Long) =
        track("Paywall Closed", mapOf("from" to from, "how" to how, "seconds_on_screen" to seconds))

    /**
     * "Pay once — no AutoPay" on the paywall: opens the website's one-time page (a year at the
     * yearly price, no UPI AutoPay mandate). from: as Paywall Shown; amount: the yearly price (paise).
     */
    fun paywallOneTimeTapped(from: String, amount: Int) =
        track("Paywall One Time Tapped", mapOf("from" to from, "amount" to amount))

    /** The billing check before a paywall failed even after retries (offline); the owner sees "Try again". */
    fun paywallCheckFailed(from: String) = track("Paywall Check Failed", mapOf("from" to from))

    // ---- push ----
    // A push tap's deep link opened a screen (mylaundry://<screen>).
    fun deepLinkOpened(screen: String) = track("Deep Link Opened", mapOf("screen" to screen))

    // Push permission on the login screen (where = "login"). prompted = false:
    // no dialog was needed (Android 12 and older, or already allowed).
    fun notificationPermissionAnswered(granted: Boolean, where: String, prompted: Boolean) =
        track("Notification Permission Answered", mapOf("granted" to granted, "where" to where, "prompted" to prompted))

    // Notifications switched on/off for the app (any Android version, incl. from
    // phone Settings) — fired when the status differs from the last one seen.
    fun notificationsStatusChanged(enabled: Boolean) =
        track("Notifications Status Changed", mapOf("enabled" to enabled))

    // Free orders used up (Android): the notice before the paywall, and its "See plans" tap.
    fun freeOrdersOverShown(orders: Int) = track("Free Orders Over Shown", mapOf("orders" to orders))
    fun freeOrdersOverPlansTapped() = track("Free Orders Over Plans Tapped")


    fun paywallFaqOpened() = track("Paywall FAQ Opened")

    // Paywall intro video (autoplays with sound; muted = the user muted it).
    fun paywallVideoStarted(muted: Boolean) =
        track("Paywall Video Started", mapOf("muted" to muted))

    fun paywallVideoUnmuted() = track("Paywall Video Unmuted")

    fun paywallVideoCompleted() = track("Paywall Video Completed")

    fun planSelected(plan: String) =
        track("Plan Selected", mapOf("plan" to plan))

    fun checkoutStarted(plan: String, amount: Int, trialAmount: Int) =
        track("Checkout Started", mapOf("plan" to plan, "amount" to amount, "trial_amount" to trialAmount))

    fun checkoutSucceeded(plan: String) =
        track("Checkout Succeeded", mapOf("plan" to plan))

    // The "try again" sheet shown when Razorpay Checkout closes unpaid.
    // reason: "failed" | "cancelled".
    fun paymentRetryShown(plan: String, reason: String) =
        track("Payment Retry Shown", mapOf("plan" to plan, "reason" to reason))

    /** [switchedFrom] = "annual" when a failed Yearly attempt switched to Monthly. */
    fun paymentRetryTapped(plan: String, switchedFrom: String? = null) =
        track("Payment Retry Tapped", if (switchedFrom != null) mapOf("plan" to plan, "switched_from" to switchedFrom) else mapOf("plan" to plan))

    fun paymentRetryDismissed(plan: String) =
        track("Payment Retry Dismissed", mapOf("plan" to plan))

    /** Razorpay reported success but the server didn't confirm the subscription in time. */
    fun checkoutUnconfirmed(plan: String) =
        track("Checkout Unconfirmed", mapOf("plan" to plan))

    fun checkoutFailed(plan: String, reason: String) =
        track("Checkout Failed", mapOf("plan" to plan, "reason" to reason))

    fun subscriptionCancelRequested(plan: String) =
        track("Subscription Cancel Requested", mapOf("plan" to plan))

    // ---- Get customers (1.0.22): customers from our Google ads, paid per lead (docs/specs/leads.md) ----
    // Money-confirmed twins come from the server: Lead Offered / Lead Paid / Lead Declined / Lead Expired /
    // Lead Refunded / Wallet Topped Up / GBP Connected (platform: backend).

    /** from: settings | home_card | push. */
    fun leadsEntryTapped(from: String) = track("Leads Entry Tapped", mapOf("from" to from))
    fun leadsOpened(from: String, offered: Int, paid: Int, balancePaise: Int, gbp: String) =
        track("Leads Opened", mapOf("from" to from, "offered" to offered, "paid" to paid, "wallet_paise" to balancePaise, "gbp" to gbp))
    fun leadViewed(leadId: String, pricePaise: Int, from: String) =
        track("Lead Viewed", mapOf("lead_id" to leadId, "price" to pricePaise, "from" to from))
    /** how: wallet | razorpay (pay now) | topup (add money and pay). */
    fun leadPayTapped(leadId: String, pricePaise: Int, how: String, balancePaise: Int) =
        track("Lead Pay Tapped", mapOf("lead_id" to leadId, "price" to pricePaise, "how" to how, "wallet_paise" to balancePaise))
    /** The app saw the lead paid (the number shown); via: wallet | razorpay. */
    fun leadPaid(leadId: String, pricePaise: Int, via: String) =
        track("Lead Pay Succeeded", mapOf("lead_id" to leadId, "price" to pricePaise, "via" to via))
    /** Razorpay Checkout closed unpaid; code 0 = the owner closed it. */
    fun leadPayFailed(leadId: String?, amountPaise: Int, code: Int) =
        track("Lead Pay Failed", mapOf("lead_id" to leadId, "amount" to amountPaise, "code" to code))
    /** The wallet was short for the lead: pay now / add money shown. */
    fun leadPayBlocked(leadId: String, shortPaise: Int) = track("Lead Pay Blocked", mapOf("lead_id" to leadId, "short_paise" to shortPaise))
    fun leadDeclined(leadId: String, pricePaise: Int, reason: String) =
        track("Lead Not Now Tapped", mapOf("lead_id" to leadId, "price" to pricePaise, "reason" to reason))
    fun walletTopupStarted(amountPaise: Int, forLead: Boolean) = track("Wallet Topup Started", mapOf("amount" to amountPaise, "for_lead" to forLead))
    fun walletToppedUp(amountPaise: Int, forLead: Boolean) = track("Wallet Topup Succeeded", mapOf("amount" to amountPaise, "for_lead" to forLead))
    fun leadCallTapped(leadId: String) = track("Lead Call Tapped", mapOf("lead_id" to leadId))
    fun leadWhatsAppTapped(leadId: String) = track("Lead WhatsApp Tapped", mapOf("lead_id" to leadId))
    /** existing: the number was already a customer (opened them instead of adding). */
    fun leadSavedAsCustomer(leadId: String, existing: Boolean) = track("Lead Saved As Customer", mapOf("lead_id" to leadId, "existing" to existing))
    /** how: google | maps_link. */
    fun gbpConnectTapped(how: String) = track("GBP Connect Tapped", mapOf("how" to how))
    fun gbpConnected(how: String, locations: Int) = track("GBP Connect Succeeded", mapOf("how" to how, "locations" to locations))
    fun gbpConnectFailed(how: String, reason: String?) = track("GBP Connect Failed", mapOf("how" to how, "reason" to (reason ?: "cancelled")))
    fun gbpDisconnected() = track("GBP Disconnected")
    fun leadsNotificationsNudgeTapped() = track("Leads Notifications Nudge Tapped")
}
