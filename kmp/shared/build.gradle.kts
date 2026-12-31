import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    // iOS: the app's UI + logic as one framework ("Shared") that iosApp/ embeds.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    // Desktop (JVM): the same screens in a window (`./gradlew :shared:run`), for quick UI
    // work without the simulator. Not shipped.
    jvm("desktop")

    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xexpect-actual-classes",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=kotlin.time.ExperimentalTime",
        )
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.ui.backhandler)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.material.icons.core)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.navigation.compose)
            api(project(":core"))
        }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                // Compose UI tests that drive the real screens headless (desktopTest/ui).
                implementation(libs.compose.ui.test)
                implementation(compose.desktop.currentOs)
            }
        }
    }
}

// UI tests: never touch ~/.mylaundry-dev (they run in memory; any stray file lands here).
tasks.withType<Test>().configureEach {
    val dir = layout.buildDirectory.dir("tmp/ui-test-data").get().asFile
    environment("MYLAUNDRY_DATA_DIR", dir.absolutePath)
    doFirst { dir.deleteRecursively(); dir.mkdirs() }
}

compose.resources {
    publicResClass = false
    packageOfResClass = "com.dailyworks.apnalaundry.resources"
}

compose.desktop {
    application {
        mainClass = "com.dailyworks.apnalaundry.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
            packageName = "MyLaundry"
        }
    }
}
