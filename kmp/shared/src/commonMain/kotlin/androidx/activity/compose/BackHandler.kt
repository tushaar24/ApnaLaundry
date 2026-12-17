package androidx.activity.compose

import androidx.compose.runtime.Composable

/**
 * iOS port: the Android screens' `BackHandler`. On iOS the edge swipe (and Android-style back)
 * comes from Compose's navigation-event back handling, so this forwards to it.
 */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) =
    androidx.compose.ui.backhandler.BackHandler(enabled = enabled, onBack = onBack)
