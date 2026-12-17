package com.dailyworks.apnalaundry

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

/**
 * Development only: the iOS app's screens in a phone-sized desktop window
 * (`./gradlew :shared:run`), against the production backend like the app. Data goes to
 * ~/.mylaundry-dev (or MYLAUNDRY_DATA_DIR).
 */
fun main() {
    // MYLAUNDRY_DEMO=1: a signed-in sample shop on this computer only (no server), to look at the screens.
    if (System.getenv("MYLAUNDRY_DEMO") == "1") kotlinx.coroutines.runBlocking {
        appGraph.repo.ensureSeeded("9000000000")
        appGraph.prefs.edit { it.copy(loggedIn = true, setupDone = true, userPhone = "9000000000", language = "en", assistantOn = true) }
    }
    runApp()
}

private fun runApp() = application {
    Window(onCloseRequest = ::exitApplication, title = "MyLaundry (dev)", state = rememberWindowState(width = 400.dp, height = 860.dp)) {
        App()
    }
}
