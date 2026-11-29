# Arth — on-device personal finance for India

Arth tracks spending from bank SMS and payment-app notifications, plans a monthly budget, compares the old and
new income-tax regimes, and warns about scam messages and suspicious payments. Everything stays on the phone:
the app has **no internet permission**, and its data is encrypted with a key held in the Android Keystore.

## Install on your phone (test build)

1. Open the latest **Arth test build** under *Releases* in this repository on your phone and download `app-debug.apk`.
2. Tap the file. If asked, allow your browser or Files app to "install unknown apps".
3. Open Arth. Tap **Try with sample data** to explore every screen, or **Get started** to use your own messages.

### Turning on capture

- **Payment notifications** (recommended): Arth opens Android's notification-access screen; turn on *Arth payment alerts*.
- **Bank SMS** (optional): allow SMS when asked; Arth reads the last 12 months once, then new messages.
- On Android 13 and later, apps installed from a file may show **"Restricted setting"**. Open
  *Settings › Apps › Arth*, tap **⋮ › Allow restricted settings**, then turn the switch on again.

### Quick ways to test

- *Privacy › Test a bank SMS*: paste any bank or UPI message to see exactly what Arth reads.
- Share an SMS from your messages app to Arth (Share › Arth).
- *Privacy › Import a bank statement (CSV)*: most banks export one from net banking.

## What is inside

| Area | Where |
| --- | --- |
| SMS and notification parsing, sender checks (DLT headers, OTP drop) | `app/src/main/java/com/arth/core/parse` |
| Pipeline: gate → parse → dedupe → categorise → scam check | `core/engine/Pipeline.kt` |
| Budget, safe-to-spend, recurring payments, advice | `core/engine` |
| Tax engine, one rules pack per tax year (new and old regime, HRA, 80C, 80D, 87A with marginal relief, cess) | `core/tax/TaxEngine.kt` |
| Encrypted ledger file, encrypted backups, CSV import and export | `android/data`, `core/io` |
| Screens (Jetpack Compose) | `android/ui` |
| Unit tests (parsers, pipeline, tax, budget, backup) | `app/src/test` |

The `core` package is plain Kotlin with no Android dependencies, so it is unit-tested on the JVM.

## Build it yourself

Android Studio (Ladybug or newer): open the folder and press Run. Or from a terminal with the Android SDK:

```
./gradlew testDebugUnitTest assembleDebug
```

Every push to GitHub runs the tests and builds the APK (`.github/workflows/build.yml`).

## Known limits of this first build

- Bank SMS formats differ; anything Arth is unsure of goes to *Review*. Use *Test a bank SMS* to report formats it misses.
- Tax figures are estimates for salaried individuals; the app saves a summary to check against Form 16 and AIS, and
  you file on the e-filing portal yourself. Capital gains and business income are not covered yet.
- iPhone is not part of the first release.
