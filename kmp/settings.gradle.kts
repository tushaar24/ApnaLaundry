// MyLaundry iOS (Compose Multiplatform). A Gradle build of its own, apart from the Android app
// at the repo root, so the iOS work can use current Kotlin / Compose versions without touching
// the Play release build. See README.md.
pluginManagement {
    repositories {
        maven("https://maven.google.com") // = google(); this host also works behind strict proxies
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        maven("https://maven.google.com") // = google(); this host also works behind strict proxies
        mavenCentral()
    }
}

rootProject.name = "MyLaundryKmp"
include(":core")
include(":shared")
