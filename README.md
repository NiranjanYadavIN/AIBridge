# RevaBrowser PoC

Offline native Android proof-of-concept demonstrating:
1. Loading a self-contained local HTML asset (`app/src/main/assets/test.html`) inside an isolated `android.webkit.WebView`.
2. Generating a fresh 8-character alphanumeric code (`A-Z`, `0-9`) on every page load using `crypto.getRandomValues()`.
3. Executing `WebView.evaluateJavascript()` to extract live `document.title` and `#test-code` DOM content.
4. Safely decoding and validating the JSON result in Kotlin and displaying it in a native Jetpack Compose Material 3 UI.

## Security & Privacy Highlights

- Zero Android permissions (`android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are absent from the merged manifest).
- Strict navigation and resource allowlist permitting only `file:///android_asset/test.html`.
- `allowFileAccess = false`, `allowContentAccess = false`, `blockNetworkLoads = true`, `domStorageEnabled = false`, and no `addJavascriptInterface`.
- Restrictive Content Security Policy inside `test.html` blocking external network requests.

## Build & Verification

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

Debug APK output path:
`app/build/outputs/apk/debug/app-debug.apk`

## Installation & Manual Testing

1. Install the debug APK on an Android 8.0+ (API 26+) device or emulator with `adb install -r app/build/outputs/apk/debug/app-debug.apk` (or `RevaBrowser-PoC-v1.0.0-debug.apk`).
2. Optionally enable Airplane Mode to verify full offline operation.
3. Launch **RevaBrowser PoC** and confirm the status transitions from **Loading** to **Ready** and displays the embedded `test.html` page with an 8-character code.
4. Tap **Run test** and confirm:
   - Status updates to **Running**, then **Success**.
   - **Native Extraction Result** shows **Test successful**, `Page title: RevaBrowser Test`, and `Test code:` matching the 8-character code shown inside the WebView.
5. Tap **Run test** again to confirm a fresh random 8-character code is generated and extracted.
