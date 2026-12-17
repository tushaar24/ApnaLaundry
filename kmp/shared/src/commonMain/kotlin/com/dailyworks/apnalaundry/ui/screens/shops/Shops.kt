package com.dailyworks.apnalaundry.ui.screens.shops

import androidx.compose.runtime.Composable
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.data.shops.ShopRef
import com.dailyworks.apnalaundry.ui.ShopViewModel
import com.dailyworks.apnalaundry.ui.nav.AppNavigator

// iOS port: one shop per phone for now — the shop list / add-shop parts draw nothing.
fun shopLabel(s: ShopRef, n: Int): String = s.name.ifBlank { if (n == 0) tr("My shop") else tr("Shop {n}", "n" to n + 1) }
@Composable fun ShopsSheet(shopVm: ShopViewModel, navigator: AppNavigator, from: String, onDismiss: () -> Unit) { onDismiss() }
@Composable fun ShopsCard(shopVm: ShopViewModel, hasPlan: Boolean, onSwitch: () -> Unit, onAdd: () -> Unit) = Unit
