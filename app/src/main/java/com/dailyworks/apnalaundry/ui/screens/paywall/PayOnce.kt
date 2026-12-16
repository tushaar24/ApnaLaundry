package com.dailyworks.apnalaundry.ui.screens.paywall

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.tap

/**
 * The website's one-time page: a year paid once at the owner's yearly price, no UPI AutoPay
 * mandate (web/src/app/autopay/[id]). The owner's user id is the access, no login.
 */
internal const val PAY_ONCE_URL = "https://mylaundry.work/autopay/"

/** Opens [url] in the phone's browser (nothing happens if there is none). */
internal fun openInBrowser(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No browser to handle it.
    }
}

/**
 * "Pay once — no AutoPay", under the paywall's Pay button. Owners who don't want a UPI
 * AutoPay mandate pay for the year once on the website instead.
 */
@Composable
internal fun PayOnceLink(color: Color, onClick: () -> Unit) {
    Text(
        tr("Pay once — no AutoPay"),
        style = fig(14, FontWeight.Bold, color),
        textAlign = TextAlign.Center,
        modifier = Modifier.tap(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
