# RevaBridge V2 Verification Matrix

Environment: Cloud Linux build container (`node v22.24.0`, Java 21, Android SDK 36, build-tools `36.0.0`). **No Android emulator, physical device, ADB daemon, live OpenAI API key, or ChatGPT Business/Enterprise/Edu OAuth endpoint is available in this container.**

## Summary of Executed Suites

| Suite | Command | Passed | Failed | Skipped | Notes |
|---|---|---|---|---|---|
| Android `offlineDebug` unit + Robolectric | `./gradlew :app:testOfflineDebugUnitTest` | 33 | 0 | 0 | Runs local engine, parser, allowlist, WebViewClient, Compose UI, manifest, debug ingress |
| Android `connectedDebug` unit + Robolectric | `./gradlew :app:testConnectedDebugUnitTest` | 34 | 0 | 0 | Includes all 32 shared/debug checks + 2 connected manifest/origin checks |
| Controller `:controller:testDebugUnitTest` | `./gradlew :controller:testDebugUnitTest` | 2 | 0 | 0 | Intent construction, matching requestId response, Compose dispatch + ActivityResult |
| Node.js Relay / Protocol / MCP / AI / CLI | `npm --prefix relay test` | 12 | 0 | 0 | Server/MCP/CLI tests use explicitly labeled fake-device responders |
| Android Lint | `./gradlew :app:lintOfflineDebug :app:lintConnectedDebug :controller:lintDebug` | PASS | 0 | - | Clean reports in `*/build/reports/lint-results-*.html` |
| Release Manifest Merge Check | `./gradlew :app:processOfflineReleaseMainManifest :app:processConnectedReleaseMainManifest` | PASS | 0 | - | Verified `DebugCommandActivity` and `EXECUTE_DEBUG_COMMAND` absent |

## Acceptance Matrix (A01–A22)

| ID | Requirement | Status | Evidence / Exact Command / Blocker Reason |
|---|---|---|---|
| A01 | Baseline builds; `test.html` preserved and title/code extracted live | **PASS** | Baseline `./gradlew :app:assembleDebug :app:testDebugUnitTest --rerun-tasks` (21/21); V2 `ExampleRobolectricTest`, `DomExtractionParserTest`, `RevaBrowserScreenTest` |
| A02 | Offline APK/manifest has no `INTERNET`; airplane-mode diagnostic on phone | **PARTIAL (APK/Manifest PASS; Device NOT RUN)** | `OfflineFlavorManifestTest`, `aapt2 dump permissions artifacts/RevaBridge-v2.0.0-offline-debug.apk` (no `INTERNET`); physical airplane-mode run blocked (no device/ADB) |
| A03 | 10+ manual repeats match live DOM; JS-generated code | **PARTIAL (Unit PASS; Device NOT RUN)** | `RevaBrowserViewModelTest` & `DomExtractionParserTest` verify JS `evaluateJavascript` extraction & non-hardcoded parsing; hardware 10x tap check blocked (no device/ADB) |
| A04 | Rotation/relaunch/background/renderer crash safe; timeout terminal | **PASS (Robolectric)** | `RevaBrowserViewModelTest` (stale callback, lifecycle unbind, 10s timeout, renderer failure), `ExecutionCoordinatorTest` (`setForeground(false)` -> `NOT_FOREGROUND`) |
| A05 | Missing title/code, invalid regex, bad JSON, null JS -> real error | **PASS** | `DomExtractionParserTest` (6/6) |
| A06 | Unknown action/args, oversize, invalid UUID, concurrent, duplicate/conflict | **PASS** | `CommandProtocolParityTest` (3/3), `ExecutionCoordinatorTest` (`BUSY`, duplicate idempotency, `CONFLICT`) |
| A07 | External URLs/redirects, bad schemes, 403 synthetic paths, popups, SSL cancel | **PASS (Robolectric)** | `UrlAllowlistTest` (3/3), `RevaWebViewClientTest` (2/2) |
| A08 | Separate controller -> approval -> device DOM -> matching response while offline | **PARTIAL (Unit/Intent PASS; 2-App Runtime NOT RUN)** | `ControllerTests` verifies explicit Intent & matching `requestId`; `ExecutionCoordinatorTest` verifies coordinator approval flow; physical 2-APK IPC requires ADB/device |
| A09 | Untrusted caller blocked; release merged manifest excludes `DebugCommandActivity` | **PASS (Manifest/Permission)** | `DebugIngressSecurityTest` (signature permission check & invalid intent rejection); `grep` on `offlineRelease`/`connectedRelease` merged manifests shows component absent |
| A10 | Fixture open/read/click/fill/reset + malicious quotes/HTML/JS stays literal | **PARTIAL (Parser/Coordinator PASS; Live WebView DOM NOT RUN)** | `DomExtractionParserTest` & `ExecutionCoordinatorTest`; actual Chromium JS execution in fixture page awaits physical device |
| A11 | Deny/timeout/stop/background leaves no mutation; stale approval rejected | **PASS** | `ExecutionCoordinatorTest` (verified counter stays `0` on deny, wrong `requestId`/`payloadHash` rejected, 100ms approval timeout -> `EXPIRED`) |
| A12 | Connected pairing opt-in; no network before opt-in; strict HTTPS/no redirect | **PARTIAL (Unit/Code PASS; TLS Device Test NOT RUN)** | `ConnectedRelayAndManifestTest` (`validateAndNormalizeHttpsOrigin` rejects `http://`, userinfo, path, query); `RelayApiClient` disables redirects; bad-cert phone test requires device |
| A13 | Pairing 1-use, 5m TTL, rate limit; scoped/revoked device credentials rejected | **PASS** | `relay/test/relay.test.ts` (`401` on reuse/expired/wrong device/revoked token, `429` on 6th attempt) |
| A14 | Relay queue/lease/complete/get, deduplication/conflict/expiry/cancel transactional | **PASS (Server + Fake Device)** | `relay/test/relay.test.ts` (max 10 queue, 1 lease, `CONFLICT`, 45s lease expiry -> `EXPIRED`, cancel wins race, test-only fake device completion) |
| A15 | CLI -> relay -> physical phone -> relay -> CLI | **PARTIAL (Fake Device PASS; Physical Phone NOT RUN)** | `relay/test/cli.test.ts` passes against live HTTP relay + fake device; physical phone run blocked (no device/ADB) |
| A16 | Backoff/outage, device offline, no queued job runs after session ends | **PASS (Unit/Server)** | `RelayStore.expireStaleJobs` / `revokeDevice`, `ExecutionCoordinatorTest` (`SESSION_REVOKED`), `ConnectedRelayTransport` exponential backoff up to 30s |
| A17 | Public demo reads fixed `https://example.com/` | **PARTIAL (Client/Parser PASS; Live Device Load NOT RUN)** | `UrlAllowlistTest`, `RevaWebViewClientTest`, `DomExtractionParserTest`; live internet WebView fetch on device awaits phone |
| A18 | OpenAI Responses API orchestration + dry-run vs live API | **PARTIAL (Dry-run/Schema PASS; Live API NOT RUN)** | `relay/test/ai-orchestration.test.ts` passes (`MAX_TOOL_CALLS = 4`, strict schema, raw vs summary separation); live OpenAI call blocked (no `OPENAI_API_KEY`) |
| A19 | MCP Streamable HTTP tool discovery & OIDC/bearer authorization | **PASS (Local SDK + JWKS)** | `relay/test/mcp.test.ts` passes with `@modelcontextprotocol/sdk` client, `jose` local JWKS server (`401`/`403` on expired/wrong-aud/wrong-sub/missing-scope + `200` valid JWT) |
| A20 | Live ChatGPT Enterprise/Business/Edu custom MCP tool call matching phone | **NOT RUN / BLOCKED** | Blocked externally: requires ChatGPT Business/Enterprise/Edu workspace web client + remote HTTPS + verified OAuth provider + paired phone (Plus/mobile unsupported) |
| A21 | Light/dark, 200% font, TalkBack semantics, safe bars, screenshots | **PARTIAL (Compose UI Tests PASS; Screenshots NOT RUN)** | `RevaBrowserScreenTest` tests light/dark, bottom tabs, ApprovalSheet, and 200% `LocalDensity.fontScale`; no emulator/device available for pixel screenshots |
| A22 | APK inspection, same signer fingerprint, source ZIP reproducible | **PASS** | Verified via `aapt2`, `apksigner` (`691f52e4...` matches v1.0.0), `unzip -t`, and `SHA256SUMS.txt` |
