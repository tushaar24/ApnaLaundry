plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    // Reads app/google-services.json (Firebase project shweta-makeover).
    alias(libs.plugins.google.services)
    // Crash reports in the Firebase console; uploads the R8 mapping on release builds.
    alias(libs.plugins.firebase.crashlytics)
}

android {
    namespace = "com.dailyworks.apnalaundry"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dailyworks.apnalaundry"
        minSdk = 24
        targetSdk = 36
        versionCode = 39
        versionName = "1.0.38"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        debug {
            // Points at the production backend (same as release). For a local
            // `npm run dev:backend` on the host, use the emulator loopback
            // instead: "http://10.0.2.2:5001/api/laundry" (needs the debug-only
            // cleartext manifest).
            buildConfigField("String", "API_BASE_URL", "\"https://shwetamakeover.online/api/laundry\"")
        }
        // Side-by-side preview of one screen on the owner's phone (its own package, so the
        // Play build stays): `./gradlew :app:installPreview`.
        create("preview") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".preview"
            matchingFallbacks += listOf("debug")
        }
        release {
            // R8 shrink + obfuscate; keep rules in proguard-rules.pro. Upload
            // build/outputs/mapping/release/mapping.txt with each bundle so Play
            // deobfuscates crash traces.
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            buildConfigField("String", "API_BASE_URL", "\"https://shwetamakeover.online/api/laundry\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.ui.text.ExperimentalTextApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    // The app's language is picked inside it (core/I18n), not from the phone's, so the
    // Play bundle must keep every language's resources (Android's own pickers and
    // texts in that language) instead of installing only the phone's.
    bundle {
        language {
            enableSplit = false
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.ui.text.google.fonts)
    implementation(libs.androidx.navigation.compose)
    // Paywall intro video (new shops' Monthly-only paywall), streamed from a server-set URL.
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    // CleverTap (events / funnel analytics)
    implementation(libs.clevertap.android.sdk)
    implementation(libs.clevertap.push.templates) // rich CleverTap pushes (carousel, timer, rating…)

    // Google Play Billing (required for Play Store acceptance of a paid app).
    implementation(libs.play.billing)

    // Razorpay Standard Checkout — UPI AutoPay subscription authorization.
    implementation(libs.razorpay.checkout)

    // Login: Google's phone-number picker. Same versions Razorpay already pulls in.
    implementation(libs.play.services.auth)
    implementation(libs.play.services.auth.api.phone)

    // Login OTP: Firebase phone auth (project shweta-makeover) sends, auto-reads
    // and verifies the SMS; the backend trades its ID token for our session.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.messaging) // push (FCM) — also CleverTap's push transport
    implementation(libs.firebase.crashlytics) // crash reports (collection off in debug builds)
    implementation(libs.kotlinx.coroutines.play.services)

    // Chucker: in-app HTTP inspector (notification) on debug builds; no-op in release.
    debugImplementation(libs.chucker)
    releaseImplementation(libs.chucker.no.op)
    "previewImplementation"(libs.chucker.no.op)

    // UPI pay QR on bills (QR matrix only — drawn on our own canvas)
    implementation(libs.zxing.core)

    // Meta (Facebook) SDK — app events only (no Login/Share), for Meta ads.
    implementation(libs.facebook.core)
    // Play's install referrer: a language link's lang=hi on the first open (core/InstallLanguage.kt).
    implementation(libs.installreferrer)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Koin
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    // Ktor
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    // Coroutines / serialization
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Tests
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

