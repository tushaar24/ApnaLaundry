package com.dailyworks.apnalaundry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.i18n
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.ui.AppState
import com.dailyworks.apnalaundry.ui.Screen
import com.dailyworks.apnalaundry.ui.theme.Tokens

/** The four tabs (the Android app's bottom bar, without Ask). [label] is English, shown with tr(). */
enum class NavTab(val label: String, val icon: ImageVector, val screen: Screen) {
    ORDERS(i18n("Orders"), Icons.Filled.Home, Screen.Orders),
    CUSTOMERS(i18n("Customers"), Icons.Filled.Person, Screen.Customers),
    EARNINGS(i18n("Earnings"), Icons.Filled.DateRange, Screen.Earnings),
    SETTINGS(i18n("Settings"), Icons.Filled.Settings, Screen.Settings),
}

/** A tab screen: content, then (Orders / Customers) the big blue button, then the tab bar. */
@Composable
fun TabScaffold(
    app: AppState,
    current: NavTab,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    content: @Composable (Modifier) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content(Modifier) }
        if (primaryLabel != null && onPrimary != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 52.dp).rounded(14.dp)
                    .background(Tokens.Blue).tap(onClick = onPrimary).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.Add, null, tint = Tokens.OnDark, modifier = Modifier.size(22.dp))
                Text(" $primaryLabel", style = fig(16, FontWeight.Bold, Tokens.OnDark))
            }
        }
        BottomNav(current) { app.selectTab(it.screen) }
    }
}

@Composable
fun BottomNav(current: NavTab, onSelect: (NavTab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Tokens.Card)) {
        Divider()
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            NavTab.entries.forEach { tab ->
                val sel = tab == current
                Column(
                    Modifier.weight(1f).heightIn(min = 56.dp).tap { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tab.icon, null, tint = if (sel) Tokens.Blue else Tokens.Faint, modifier = Modifier.size(24.dp))
                    Text(tr(tab.label), style = fig(12, FontWeight.Bold, if (sel) Tokens.Blue else Tokens.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
