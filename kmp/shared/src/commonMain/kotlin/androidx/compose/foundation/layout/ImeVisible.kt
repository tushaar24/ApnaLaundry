package androidx.compose.foundation.layout

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

/** iOS port: Android's `WindowInsets.isImeVisible` (the keyboard is up). */
val WindowInsets.Companion.isImeVisible: Boolean
    @Composable get() = WindowInsets.ime.getBottom(LocalDensity.current) > 0
