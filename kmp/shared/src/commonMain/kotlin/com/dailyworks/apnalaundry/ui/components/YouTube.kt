package com.dailyworks.apnalaundry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.core.Platform

/** YouTube's red play mark (for "Demo"). */
@Composable
fun YouTubeMark(modifier: Modifier = Modifier) {
    Box(modifier.size(width = 24.dp, height = 17.dp).rounded(5.dp).background(Color(0xFFFF0000)), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(15.dp))
    }
}

/** iOS port: the demo video opens in YouTube / the browser instead of an in-app player. */
@Composable
fun DemoVideoDialog(url: String, onDismiss: () -> Unit) {
    LaunchedEffect(url) { Platform.openUrl(url); onDismiss() }
}

/**
 * Back from New order before the first order: "Confused how to create an order?" with the
 * demo video (iOS: opens in YouTube). "Make my order" stays; "Leave" goes back.
 */
@Composable
fun FirstOrderHelpDialog(url: String, onStay: () -> Unit, onLeave: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onStay, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.foundation.layout.Column(
            Modifier.padding(16.dp).fillMaxWidth().rounded(20.dp).background(com.dailyworks.apnalaundry.ui.theme.Tokens.Card).padding(16.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Confused how to create an order?"), style = bric(22, FontWeight.Bold))
            Text(tr("Watch this short video — it shows every step."), style = fig(15, color = com.dailyworks.apnalaundry.ui.theme.Tokens.InkSecondary))
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().height(52.dp).rounded(12.dp).background(Color(0xFF111111)).tap { Platform.openUrl(url) },
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                YouTubeMark()
                Text("  " + tr("Watch demo"), style = fig(15, FontWeight.Bold, Color.White))
            }
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                OutlineButton(tr("Leave"), Modifier.weight(1f), height = 52.dp, border = com.dailyworks.apnalaundry.ui.theme.Tokens.CardBorder, fg = com.dailyworks.apnalaundry.ui.theme.Tokens.InkSecondary, onClick = onLeave)
                PrimaryButton(tr("Make my order"), Modifier.weight(1.4f), height = 52.dp, onClick = onStay)
            }
        }
    }
}
