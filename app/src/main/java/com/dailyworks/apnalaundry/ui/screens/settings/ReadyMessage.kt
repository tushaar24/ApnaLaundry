package com.dailyworks.apnalaundry.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.StatusMessage
import com.dailyworks.apnalaundry.domain.BillDetails
import com.dailyworks.apnalaundry.domain.LaundryState
import com.dailyworks.apnalaundry.domain.OrderStatus
import com.dailyworks.apnalaundry.domain.Shop
import com.dailyworks.apnalaundry.ui.components.AppBottomSheet
import com.dailyworks.apnalaundry.ui.components.AppCard
import com.dailyworks.apnalaundry.ui.components.FieldBox
import com.dailyworks.apnalaundry.ui.components.fig
import com.dailyworks.apnalaundry.ui.components.rounded
import com.dailyworks.apnalaundry.ui.components.tap
import com.dailyworks.apnalaundry.ui.screens.onboarding.EditorFooter
import com.dailyworks.apnalaundry.ui.theme.Tokens

/** Settings: the last line of "your clothes are ready", in the owner's own words (Laundry Express, 28 Dec 2026). */
@Composable
internal fun ReadyMessageCard(shop: Shop, onOpen: () -> Unit) {
    AppCard {
        Row(
            Modifier.fillMaxWidth().tap(onClick = onOpen).padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Order ready message"), style = fig(16, FontWeight.Bold))
                Text(
                    shop.readyLine.ifBlank { tr("You can collect them anytime.") }, style = fig(13, color = Tokens.Muted),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(tr("Edit"), style = fig(15, FontWeight.Bold, Tokens.Blue))
        }
    }
}

@Composable
internal fun ReadyMessageSheet(state: LaundryState, onSave: (String) -> Unit, onClose: () -> Unit) {
    val shop = state.shop
    var line by rememberSaveable { mutableStateOf(shop.readyLine) }
    AppBottomSheet(
        title = tr("Order ready message"),
        subtitle = tr("Customers get this on WhatsApp when their clothes are ready. Write the last line in your own words."),
        onDismiss = onClose,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The whole message as the customer reads it, on a sample order.
            val sample = BillDetails.sampleOrder(state.services, shop.expressPct, shop.nextOrder).copy(status = OrderStatus.READY)
            Text(
                StatusMessage.text(shop.copy(readyLine = BillDetails.cleanReadyLine(line)), "Priya", sample).replace("*", ""),
                style = fig(14, FontWeight.Medium),
                modifier = Modifier.fillMaxWidth().rounded(12.dp).background(Tokens.NeutralFill).padding(14.dp),
            )
            Text(tr("Last line"), style = fig(13, FontWeight.Bold, Tokens.InkSecondary), modifier = Modifier.padding(top = 8.dp))
            FieldBox(
                line, { line = it.take(BillDetails.READY_LINE_MAX) }, placeholder = tr("You can collect them anytime."), height = 104.dp,
                singleLine = false, capitalization = KeyboardCapitalization.Sentences, textStyle = fig(15, FontWeight.Medium),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("For home delivery, the message says when you will deliver instead of this line."), style = fig(13, color = Tokens.Muted), modifier = Modifier.weight(1f))
                Text("${line.length}/${BillDetails.READY_LINE_MAX}", style = fig(12, color = Tokens.Faint))
            }
            EditorFooter(shop.readyLine.isNotEmpty(), onRemove = { onSave("") }, onDone = { onSave(BillDetails.cleanReadyLine(line)) })
        }
    }
}
