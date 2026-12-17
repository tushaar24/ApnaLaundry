# MyLaundry for iPhone (Compose Multiplatform)

The iOS app, written in Kotlin with Compose Multiplatform. It is a Gradle build of its own,
apart from the Android app at the repo root, so the Play release build is untouched.

```
kmp/
  core/     the app's logic, no UI — ported from the Android app (app/src/main/java/…):
            domain/ (LaundryMath, Gst, BillReceipt, SeedData…), data/ (local store, sync, login,
            LaundryRepository commands), core/ (dates, money, i18n, platform bits)
  shared/   the Compose screens (commonMain) + the iOS entry point (iosMain) + a desktop
            window for quick UI work (desktopMain). Builds the "Shared" iOS framework.
  iosApp/   the Xcode project: a SwiftUI shell that shows the Compose UI.
```

It talks to the same backend as the Android app (`https://shwetamakeover.online/api/laundry`),
with the same sync wire format, so one shop can be worked from both apps at once.
Requests carry `x-laundry-client: ios`.

## What's in it (v1)

- Language picker (the Android app's 11 languages and word lists), phone + OTP login
  (the server sends the SMS — no Firebase on iOS), shop download on login, setup for a new shop.
- Orders: by stage (to pick up / in shop / ready / delivered today), search, next step on each card.
- New order / edit: customer (search or add), shop or home pickup, home delivery, ready-by
  date, clothes by piece or by weight from the rate card, or one lump amount, express,
  discount, GST (exclusive / inclusive), note, live total.
- Order: the bill, picked up → ready → delivered with cash / UPI / both, paid in advance,
  move back, cancel, delete (with Undo), send the bill on WhatsApp (bill page link), call.
- Customers: khata balance, baaki filter, add (with old baaki), edit, receive payment,
  remove a wrong khata entry, WhatsApp reminder, their orders and khata history.
- Earnings (today / 7 / 30 days), Rates (prices, items, services), Shop details
  (bill phone, address, GSTIN, UPI id, express %), Settings (language, sync state, logout).
- Offline first: everything works offline and syncs every minute and right after each change.
- Printing bills and laundry tags on a Bluetooth thermal printer (58 / 80 mm, ESC/POS raster) over
  Bluetooth LE (`shared/.../print/`): iPhones can't use classic Bluetooth serial, so the printer
  must also speak BLE. Not yet tried on a real printer.
- Phone platform bits, as on Android (not yet tried on a real iPhone): "Choose from contacts" and
  the bill-send Contacts check (Contacts framework / system contact picker), the shop logo
  (photo library / camera, resized and uploaded), the guide's voice (AVSpeechSynthesizer in the
  app's language), the order chime, "Download" as a PDF (the bill picture on a PDF page), the
  sample-bill link, the server's A/B groups and demo video link.

- The assistant ("Ask"), shown where the server turns it on (`GET /assistant/config`, saved in
  Prefs): the Android screen, cards and on-phone tools (`core/.../ui/screens/assistant/AssistantTools.kt`).
  Voice notes are recorded with AVAudioRecorder as AAC .m4a, 16 kHz mono (the same as Android);
  needs `NSMicrophoneUsageDescription`. Answers aren't read aloud yet (TourVoice is a stub).

- Multiple shops and staff, leads ("Get customers", Razorpay web checkout) and deep links
  (`mylaundry://…`), as on Android.

Not yet on iOS: buying a plan (needs Apple In-App Purchase — over the free orders the app says
"Plan needed"; a plan bought on Android / the website works), push notifications (APNs),
analytics SDKs.

## Checks (run locally, no GitHub workflow)

There is no automatic GitHub workflow for `kmp/` (removed on purpose; no CI notifications, no
paid Mac minutes). Before pushing, run from `kmp/`:

    ./gradlew :shared:compileKotlinDesktop :shared:compileCommonMainKotlinMetadata \
      :shared:compileIosMainKotlinMetadata :shared:compileKotlinIosArm64 :core:jvmTest :shared:desktopTest

`compileKotlinIosArm64` is the real Kotlin/Native compile (it catches Native-only errors such as
ObjC-subclass rules that the metadata compile misses); only the final link needs a Mac.
App Store / TestFlight builds go through Xcode Cloud.

## Xcode Cloud, Revyl and App Store releases

- **Xcode Cloud** builds the app (product "MyLaundry", project `kmp/iosApp/iosApp.xcodeproj`, scheme `iosApp`).
  `iosApp/ci_scripts/ci_post_clone.sh` installs a JDK (Homebrew `openjdk@21`) and points Gradle at the
  build proxy, because the "Compile Kotlin Framework" build phase runs Gradle.
- Workflow **Revyl (simulator)**: Build action for "Any iOS Simulator Device". `ci_post_xcodebuild.sh`
  zips `MyLaundry.app` and uploads it to Revyl when the workflow has `REVYL_API_KEY` (secret) and
  `REVYL_IOS_APP_ID`.
- Workflow **Release**: on `prod`, clean build, Archive with "TestFlight and App Store", post-action
  TestFlight internal testing. Xcode Cloud sets the build number; the app version is `MARKETING_VERSION`
  in the Xcode project (bump it for every App Store release, like `versionName` on Android).
- GitHub Actions → **MyLaundry App Store** (`.github/workflows/mylaundry-appstore.yml`): `status`, `build`
  (start an Xcode Cloud workflow), `submit` (send to App Review, release type manual) and `release`
  (make the approved version live). `submit` / `release` run only on `prod` with the exact commit SHA
  as confirmation. Needs the secrets `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_PRIVATE_KEY`.

## Build on a Mac

Needs Xcode 16+ and JDK 17+.

```bash
cd kmp
./gradlew :core:jvmTest                 # logic tests (any machine)
./gradlew :core:iosSimulatorArm64Test   # same tests on the iOS simulator
open iosApp/iosApp.xcodeproj            # pick an iPhone simulator → Run
```

Xcode's "Compile Kotlin Framework" phase runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`
(the first build downloads Kotlin/Native and takes a few minutes). From the command line:

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator \
  -destination 'platform=iOS Simulator,name=iPhone 16' -derivedDataPath build/xcode build
xcrun simctl install booted build/xcode/Build/Products/Debug-iphonesimulator/MyLaundry.app
xcrun simctl launch booted com.dailyworks.apnalaundry
```

`./gradlew :shared:run` opens the same screens in a desktop window (handy for UI work).

A real iPhone / TestFlight build needs the Apple developer team set in Xcode
(Signing & Capabilities) — `DEVELOPMENT_TEAM` is empty in the project.

## Test login

App-review numbers work in every environment with no SMS: `10000000xx` logs in with OTP
`10000` + the last digit (e.g. `1000000042` → `100002`). Each is its own account on the
production backend, so use one that's meant for testing.

The manual test cases are in [TESTING.md](TESTING.md).
