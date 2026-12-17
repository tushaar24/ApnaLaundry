package com.dailyworks.apnalaundry

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** The app's only screen controller; iosApp/iosApp/ContentView.swift shows it full screen. */
fun MainViewController(): UIViewController = ComposeUIViewController { App() }

/** iOS app in front: sync now and every minute (called from the SwiftUI scene phase). */
fun onAppForeground() {
    if (appGraph.prefs.current.loggedIn) appGraph.startForegroundSync()
}

/** iOS app in the background: stop the timer, push what's pending once. */
fun onAppBackground() {
    appGraph.stopForegroundSync()
    appGraph.requestSync()
}
