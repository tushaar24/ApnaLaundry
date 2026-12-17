package com.dailyworks.apnalaundry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.ui.theme.Tokens

/** "Loading your shop…" over everything, while an existing shop downloads after login. */
@Composable
fun LoadingShop() {
    Column(
        Modifier.fillMaxSize().background(Tokens.Bg).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Tokens.Blue)
        Text(tr("Loading your shop…"), style = bric(22, FontWeight.Bold), textAlign = TextAlign.Center)
        Text(tr("Your orders and customers are coming from the server. Keep the internet on."), style = fig(14, color = Tokens.Muted), textAlign = TextAlign.Center)
    }
}
