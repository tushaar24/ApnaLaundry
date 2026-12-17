package com.dailyworks.apnalaundry.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.dailyworks.apnalaundry.resources.Res
import com.dailyworks.apnalaundry.resources.bricolage_grotesque
import com.dailyworks.apnalaundry.resources.figtree
import org.jetbrains.compose.resources.Font

/**
 * The Android app's look: Bricolage Grotesque (headings, big numbers) + Figtree (everything
 * else), the same bundled variable fonts (composeResources/font), and the same colour
 * tokens (Color.kt, copied from the Android app). Indian scripts fall back to iOS's own fonts.
 */
data class AppFonts(val figtree: FontFamily, val bricolage: FontFamily)

val LocalAppFonts = staticCompositionLocalOf { AppFonts(FontFamily.Default, FontFamily.Default) }

private val LightColors = lightColorScheme(
    primary = Tokens.Blue,
    onPrimary = Tokens.OnDark,
    secondary = Tokens.Ink,
    onSecondary = Tokens.OnDark,
    background = Tokens.Bg,
    onBackground = Tokens.Ink,
    surface = Tokens.Card,
    onSurface = Tokens.Ink,
    error = Tokens.Orange,
    outline = Tokens.CardBorder,
)

@Composable
fun ApnaLaundryTheme(content: @Composable () -> Unit) {
    val figtree = FontFamily(
        Font(Res.font.figtree, FontWeight.Normal),
        Font(Res.font.figtree, FontWeight.Medium),
        Font(Res.font.figtree, FontWeight.SemiBold),
        Font(Res.font.figtree, FontWeight.Bold),
        Font(Res.font.figtree, FontWeight.ExtraBold),
    )
    val bricolage = FontFamily(
        Font(Res.font.bricolage_grotesque, FontWeight.SemiBold),
        Font(Res.font.bricolage_grotesque, FontWeight.Bold),
    )
    val base = Typography()
    val typography = Typography(
        headlineLarge = base.headlineLarge.copy(fontFamily = bricolage),
        headlineMedium = base.headlineMedium.copy(fontFamily = bricolage),
        headlineSmall = base.headlineSmall.copy(fontFamily = bricolage),
        titleLarge = base.titleLarge.copy(fontFamily = figtree),
        titleMedium = base.titleMedium.copy(fontFamily = figtree),
        titleSmall = base.titleSmall.copy(fontFamily = figtree),
        bodyLarge = base.bodyLarge.copy(fontFamily = figtree),
        bodyMedium = base.bodyMedium.copy(fontFamily = figtree),
        bodySmall = base.bodySmall.copy(fontFamily = figtree),
        labelLarge = base.labelLarge.copy(fontFamily = figtree),
        labelMedium = base.labelMedium.copy(fontFamily = figtree),
        labelSmall = base.labelSmall.copy(fontFamily = figtree),
    )
    CompositionLocalProvider(LocalAppFonts provides AppFonts(figtree, bricolage)) {
        MaterialTheme(colorScheme = LightColors, typography = typography, content = content)
    }
}
