package com.dailyworks.apnalaundry.ui.screens.bill

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.data.LogoStore
import com.dailyworks.apnalaundry.domain.BillReceipt
import com.dailyworks.apnalaundry.domain.CombinedReceipt
import com.dailyworks.apnalaundry.platform.Context
import com.dailyworks.apnalaundry.platform.LocalContext
import com.dailyworks.apnalaundry.ui.ShopViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

/** Renders bills off the main thread for display (null while drawing). */
@Composable
fun rememberBillImages(shopVm: ShopViewModel, receipts: List<BillReceipt>, equalHeight: Boolean, debounceMs: Long = 0): State<List<ImageBitmap>?> {
    val context = LocalContext.current
    val tick by shopVm.logoTick.collectAsStateWithLifecycle()
    return produceState<List<ImageBitmap>?>(initialValue = null, receipts, tick) {
        if (debounceMs > 0) delay(debounceMs)
        BillRender.loadFonts()
        value = withContext(Dispatchers.Default) { renderAll(context, shopVm.logos, receipts, equalHeight).map { it.toComposeImageBitmap() } }
    }
}

/** The combined bill drawn off the main thread (null while drawing). */
@Composable
fun rememberCombinedBillImage(shopVm: ShopViewModel, receipt: CombinedReceipt): State<ImageBitmap?> {
    val context = LocalContext.current
    val tick by shopVm.logoTick.collectAsStateWithLifecycle()
    return produceState<ImageBitmap?>(initialValue = null, receipt, tick) {
        BillRender.loadFonts()
        value = withContext(Dispatchers.Default) {
            I18n.english { BillRender.render(context, receipt, shopVm.logos.cached(receipt.logoId)) }.toComposeImageBitmap()
        }
    }
}

/** Every receipt drawn (in English, like the bill's web page); with [equalHeight] all stretch to the tallest. */
fun renderAll(context: Context, logos: LogoStore, receipts: List<BillReceipt>, equalHeight: Boolean): List<Image> = I18n.english {
    val h = if (equalHeight) receipts.maxOf { BillRender.height(context, it, logos.cached(it.logoId)) } else 0f
    receipts.map { BillRender.render(context, it, logos.cached(it.logoId), h) }
}
