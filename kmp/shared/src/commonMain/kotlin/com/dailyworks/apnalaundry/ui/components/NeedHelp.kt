package com.dailyworks.apnalaundry.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.dailyworks.apnalaundry.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.analytics.Analytics
import com.dailyworks.apnalaundry.core.tr

private val WhatsAppGreen = Color(0xFF25D366)

/**
 * A small "Need help?" text button for screens with no other way out (the hard paywall,
 * the OTP step). It opens a sheet with Settings' support actions: Call us / WhatsApp us.
 * [from] goes on "Support Contacted" (paywall | login).
 */
@Composable
fun NeedHelpLink(from: String, color: Color, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Text(
        tr("Need help?"),
        style = fig(14, FontWeight.Bold, color),
        textAlign = TextAlign.Center,
        modifier = modifier.tap { open = true }.padding(horizontal = 12.dp, vertical = 8.dp),
    )
    if (open) NeedHelpSheet(from) { open = false }
}

@Composable
private fun NeedHelpSheet(from: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AppBottomSheet(title = tr("Need help? Talk to us"), onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(tr("Call us"), Modifier.weight(1f), height = 48.dp) {
                Analytics.supportContacted("call", from)
                callSupport(context)
                onDismiss()
            }
            PrimaryButton(tr("WhatsApp us"), Modifier.weight(1f), height = 48.dp, bg = WhatsAppGreen) {
                Analytics.supportContacted("whatsapp", from)
                whatsAppSupport(context, "")
                onDismiss()
            }
        }
    }
}
