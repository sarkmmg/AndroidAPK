# TeslaKey Companion (Android — Kotlin / Jetpack Compose / Material 3)

Native Android companion app for Tesla vehicles (`minSdk 26`, `targetSdk 35`), featuring:

1. **WebShell (`ui/screens/WebShellScreen.kt`)**: Fullscreen WebView for `https://teslamedia.onrender.com` with JavaScript, DOM storage, Camera + Microphone pass-through, file chooser, back navigation, pull-to-refresh, and `ACTION_SEND` share intent (`https://teslamedia.onrender.com/?title=..&text=..&url=..`).
2. **Vehicle BLE (`ble/`)**:
   - VIN → BLE local name (`"S" + first 8 bytes of SHA1(VIN) in hex + "C"`)
   - GATT service `00000211-b2d1-43f0-9b88-960cebf8b91e`, write `00000212-...`, indicate/read `00000213-...`
   - 2-byte big-endian length framing & MTU fragmentation (`TeslaBleFrameCodec`)
   - Complete `.proto` schemas (`universal_message.proto`, `vcsec.proto`, `signatures.proto`, `keys.proto`, `errors.proto`)
   - ECDH P-256 session handshake (`SessionInfoRequest` / `SessionInfo`) + TLV metadata serialization + HMAC-SHA256 command authentication (`TeslaSessionCrypto`)
   - EC P-256 key pair in Android Keystore (StrongBox when supported) + `WhitelistOperation` enrollment flow
   - Biometric / device-credential prompt before Unlock, Trunk, and Frunk commands
   - `connectedDevice` foreground service (`TeslaBleForegroundService`)
3. **Telemetry Bridge (`telemetry/`)**:
   - Polls Teslemetry or Tessie every 60s (backs off up to 10m when asleep; **never** wakes the vehicle)
   - Maps to `km` / `°C` / `bar` / epoch `ms` and PUTs JSON to `{databaseUrl}/telemetry.json`
4. **Security (`data/SecurePrefsRepository.kt`)**:
   - Stores API tokens, vehicle ID, and Firebase URL inside `EncryptedSharedPreferences`
   - Never logs secrets; deletes Keystore key & preferences on Sign Out

## Option A: Build & Test in Android Studio

1. Open `android-project/` in **Android Studio Ladybug (2024.2+)** or newer with JDK 17.
2. Wait for Gradle Sync (`gradle/wrapper/gradle-wrapper.properties` configures Gradle 8.10.2).
3. Run unit tests:
   ```bash
   gradle testDebugUnitTest
   ```
4. Connect an Android phone (USB Debugging enabled) and press **Run**, or build an APK via **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Option B: Automatic APK Build via GitHub Actions (No Android Studio Required)

1. Push the contents of `android-project/` to a GitHub repository.
2. `.github/workflows/android-build.yml` runs automatically on push (or manually via the **Actions** tab → **Run workflow**).
3. It runs `gradle testDebugUnitTest assembleDebug` and uploads `TeslaKeyCompanion-debug-apk` (`app-debug.apk`) under **Artifacts**, ready to download and install on Android.

## App Setup & Vehicle Notes

- In **Settings (პარამეტრები)**, enter your Teslemetry or Tessie API Token, Vehicle ID / VIN (17 chars), and Firebase Realtime Database URL (`https://<your-db>.firebaseio.com`).
- Disable Android battery optimization for TeslaKey Companion if using background BLE / passive phone-key mode.
- Note on Android Keystore ECDH: `KeyAgreement("ECDH", "AndroidKeyStore")` requires Android 12 (API 31+); Android 8–11 devices support WebShell, Telemetry Bridge, and Keystore signing, while BLE ECDH handshake requires API 31+.
