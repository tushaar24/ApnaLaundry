package com.dailyworks.apnalaundry.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.dailyworks.apnalaundry.resources.Res
import com.dailyworks.apnalaundry.resources.bricolage_grotesque
import com.dailyworks.apnalaundry.resources.figtree
import org.jetbrains.compose.resources.Font

/**
 * Bricolage Grotesque (headings, big numbers) + Figtree (everything else), the Android app's
 * bundled variable fonts (composeResources/font); weights come from the `wght` axis.
 * Compose resources load fonts in composition, so [LoadAppFonts] (at the app's root) fills
 * these in; text styles read them as plain values, like on Android.
 */
private object AppFonts {
    var figtree by mutableStateOf<FontFamily>(FontFamily.Default)
    var bricolage by mutableStateOf<FontFamily>(FontFamily.Default)
}

val Figtree: FontFamily get() = AppFonts.figtree
val Bricolage: FontFamily get() = AppFonts.bricolage

@Composable
fun LoadAppFonts() {
    @Composable fun fig(w: Int) = Font(Res.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    @Composable fun bric(w: Int) = Font(Res.font.bricolage_grotesque, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    val f = FontFamily(fig(400), fig(500), fig(600), fig(700))
    val b = FontFamily(bric(600), bric(700))
    if (AppFonts.figtree != f) AppFonts.figtree = f
    if (AppFonts.bricolage != b) AppFonts.bricolage = b
}
