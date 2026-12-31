package com.dailyworks.apnalaundry.push

// Called from Swift (iosApp): `PushEntryKt.onOpenUrl(url:)` etc.

/** SwiftUI `.onOpenURL`: mylaundry://… (and https://mylaundry.work/open/… once Associated Domains is set up). */
fun onOpenUrl(url: String): Boolean = Push.openLink(url)

/** TODO(APNs): the device token from didRegisterForRemoteNotificationsWithDeviceToken (hex) or Firebase's FCM token. */
fun onPushToken(token: String) = Push.onToken(token)

/** TODO(APNs): a notification was tapped (or arrived in front) — its `type` and `link` data fields. */
fun onPushOpened(link: String?, type: String?) = Push.onMessage(type, link)
