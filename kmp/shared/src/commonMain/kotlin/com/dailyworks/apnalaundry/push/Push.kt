package com.dailyworks.apnalaundry.push

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.data.leads.DeviceRegistrar
import com.dailyworks.apnalaundry.data.leads.LeadsRepository
import com.dailyworks.apnalaundry.platform.Context
import com.dailyworks.apnalaundry.platform.Languages
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.koin.compose.Di

/**
 * The parts of the Android app's push/Push.kt that iOS can do today: links into the app
 * (mylaundry://…, and a tapped notification's `link`), a lead push refreshing the leads, and the
 * push token going to [DeviceRegistrar].
 *
 * TODO(APNs): iOS has no push yet. It needs Apple-side setup (Push Notifications capability +
 * entitlement, an APNs auth key) and a backend change (routes/laundry-devices.js records every
 * token as platform 'android' and services/laundry-fcm.js sends through FCM: either FCM with the
 * APNs key uploaded to Firebase and the iOS FCM token, or direct APNs). Then iosApp's AppDelegate
 * calls `PushEntryKt.onPushToken(token:)` with the token and `PushEntryKt.onPushOpened(link:type:)`
 * when a notification is tapped; [canNotify] should read UNUserNotificationCenter's settings and
 * [AskNotificationPermission] ask with requestAuthorization. Until then the Leads screen's
 * "Turn on notifications" card stays hidden (it would promise pushes that never come).
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
object Push {
    private val scope = MainScope()

    /** iOS: no push yet (see above), so there is nothing to turn on. */
    @Suppress("UNUSED_PARAMETER")
    fun canNotify(context: Context): Boolean = true

    /** The platform's push token (APNs / FCM, once wired): the server keeps it per owner. */
    fun onToken(token: String) {
        runCatching { Di.get<DeviceRegistrar>().onToken(token) }
    }

    /**
     * A link the app was opened with (SwiftUI `.onOpenURL`) or a tapped notification's `link`.
     * Its language becomes the app's (Android MainActivity.takeLinkLanguage); its screen opens once
     * the owner is in (AppNavGraph). False when the link isn't one of ours.
     */
    fun openLink(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val ours = DeepLinks.offer(url)
        DeepLinks.language(url)?.let { lang ->
            val from = I18n.language
            val chosen = runCatching { Di.get<Prefs>().current.language != null }.getOrDefault(false)
            if (from != lang || !chosen) {
                runCatching { Languages.switchTo(lang) }
                if (from != lang) Analytics.languageChanged(from.code, lang.code, "link")
            }
        }
        return ours
    }

    /** A push arrived or was tapped ([type] "lead": a new customer — refresh so Home's card shows it). */
    fun onMessage(type: String?, link: String?) {
        if (type == "lead") runCatching { Di.get<LeadsRepository>() }.getOrNull()?.let { repo -> scope.launch { runCatching { repo.refresh() } } }
        if (link != null) openLink(link)
    }
}

/**
 * Android 13+ asks for the notification permission here. iOS: nothing to ask until push exists
 * (see [Push]) — [onDone] runs straight away.
 */
@Composable
fun AskNotificationPermission(where: String, onDone: () -> Unit = {}) {
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(where) { done() }
}
