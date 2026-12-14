# RevaBrowser PoC -> RevaBridge V2 Baseline Audit

Date: 2026-12-14  
Workspace: `/app/applet` (no `.git` repository present; preserved baseline artifacts `RevaBrowser-PoC-v1.0.0-debug.apk` and `RevaBrowser-PoC-v1.0.0-source.zip` verified intact via `unzip -t` and `apksigner verify`).

## 1. Baseline Build & Test Evidence

- **Command**: `./gradlew :app:assembleDebug :app:testDebugUnitTest --rerun-tasks`
  - **Result**: `BUILD SUCCESSFUL` (33 executed tasks).
  - **Unit & Robolectric Test Suites**: 21 tests total, 0 skipped, 0 failures, 0 errors:
    - `DomExtractionParserTest`: 7/7 PASS
    - `ExampleRobolectricTest`: 3/3 PASS
    - `ExampleUnitTest`: 1/1 PASS
    - `RevaBrowserScreenTest`: 1/1 PASS
    - `RevaBrowserViewModelTest`: 6/6 PASS
    - `UrlAllowlistTest`: 3/3 PASS
- **Signing Verification**:
  - `RevaBrowser-PoC-v1.0.0-debug.apk` SHA-256 certificate digest: `69:1F:52:E4:FE:00:93:D6:79:4A:C5:EE:E7:38:93:FA:26:61:5B:B0:F9:12:A6:FF:CB:35:04:89:B3:5A:72:AA`.
  - `debug.keystore` alias `androiddebugkey` SHA-256 digest: identical (`69:1F:52:E4:FE:00:93:D6:79:4A:C5:EE:E7:38:93:FA:26:61:5B:B0:F9:12:A6:FF:CB:35:04:89:B3:5A:72:AA`).
  - Upgrade compatibility confirmed for debug-signed V2 APKs sharing `applicationId = com.revamine.revabrowser.poc`.

## 2. File-by-File Code & Security Audit

| Area | Reference | Status | Findings & V2 Disposition |
|---|---|---|---|
| Gradle & Versions | `app/build.gradle.kts:11-23`, `gradle/libs.versions.toml` | VERIFIED | AGP 9.1.1, Kotlin 2.4.21, compileSdk 36.1, minSdk 26, targetSdk 36, `applicationId = com.revamine.revabrowser.poc`, `versionCode = 1`, `versionName = "1.0.0"`. Add `offline`/`connected` flavors, bump to `2.0.0` / `2`, keep existing `signingConfigs` intact. |
| Manifest & Permissions | `app/src/main/AndroidManifest.xml:1-27`, merged manifest | VERIFIED | Only `MainActivity` exported; `allowBackup="false"`. Merged manifest has zero `INTERNET` / `ACCESS_NETWORK_STATE` permissions (only `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`). Keep `offline` flavor zero-network; limit `INTERNET` to `connected` flavor; add `usesCleartextTraffic="false"`. |
| Bundled Diagnostic HTML | `app/src/main/assets/test.html:1-160` | VERIFIED | Title `RevaBrowser Test`, `#test-code`, `crypto.getRandomValues()` unbiased 8-char `[A-Z0-9]`, strict CSP `default-src 'none'`, zero external URLs. Preserve verbatim for V2. |
| URL Allowlist | `app/src/main/java/com/example/browser/UrlAllowlist.kt:9-25` | RISK | Uses `file:///android_asset/test.html` (opaque origin). Migrate local WebView to `WebViewAssetLoader` synthetic origin `https://appassets.androidplatform.net/assets/test.html` and `.../automation_fixture.html`, rejecting userinfo, ports, queries, fragments, and all other paths with 403. |
| WebView Configurator | `app/src/main/java/com/example/browser/IsolatedWebViewConfigurator.kt:13-63` | RISK | Hardened settings (`allowFileAccess = false`, `allowContentAccess = false`, `blockNetworkLoads = true`, `domStorageEnabled = false`, `safeBrowsingEnabled = true`, no `addJavascriptInterface`). Add explicit `setWebContentsDebuggingEnabled(false)` default and cookie/third-party cookie blocking. |
| WebViewClient | `app/src/main/java/com/example/browser/RevaWebViewClient.kt:18-125` | VERIFIED | Enforces allowlist in `shouldOverrideUrlLoading`, `shouldInterceptRequest` (403), `onPageStarted`, `onPageFinished`; cancels SSL errors; handles `onRenderProcessGone`. Extend with `WebViewAssetLoader` exact-path intercept and separate hardened client for Connected Public Demo. |
| DOM Extraction Parser | `app/src/main/java/com/example/browser/DomExtractionParser.kt:22-96` | RISK | Decodes outer JSON string safely via `JSONTokener` and validates `[A-Z0-9]{8}` and non-blank title. Add explicit max extracted string length bound (512 chars) and extend typed extraction/validation for fixture actions and public demo. |
| ViewModel & Lifecycle | `app/src/main/java/com/example/RevaBrowserViewModel.kt:20-218` | RISK | Tracks `currentExecutionId`, `LoadMode`, 10s timeout, and `unbindWebViewBridge()`. However, rotation tears down `AndroidView` and `startInitialLoad()` resets `ExecutionState.Success` back to `Loading` -> `Ready`, losing completed manual result on rotation. V2 preserves completed manual result across rotation and routes all commands through shared `CommandEngine`. |
| UI & Theme | `app/src/main/java/com/example/ui/RevaBrowserScreen.kt`, `ui/theme/*.kt` | VERIFIED | Clean M3 Compose screen with `testTag`s and edge-to-edge `WindowInsets.safeDrawing`. Update palette tokens to V2 spec, preserve compact Home layout, add Automation, Connection, Activity, Settings, and native Approval Sheet. |
| Launcher Icon | `app/src/main/res/drawable/ic_launcher_*.xml`, `mipmap-*/ic_launcher*.png` | VERIFIED | Custom adaptive icon already configured for `:app`; add distinct custom adaptive icon for new `:controller` module. |
| Physical Device Runtime | Owner report & `RevaBrowser-PoC-v1.0.0-debug.apk` | NOT CHECKED | No physical Android device or emulator/ADB exists in the cloud build container; owner-reported v1.0.0 offline tests cannot be re-executed on hardware by this agent. |
