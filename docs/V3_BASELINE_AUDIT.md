# AIBridge V3 partial implementation — baseline audit

Input: owner-supplied `AIBridge-main.zip`. Archive contained a V2 project, not a V3 implementation. Actual app applicationId `com.revamine.revabrowser.poc`, versionName 2.0.0, versionCode 2, minSdk 26, targetSdk 36, compileSdk release 36 minor 1; controller `com.revamine.revabridge.controller` version 2.0.0/code 2. The original archive is the rollback snapshot; no Git history was included. Existing V2 artifacts and older V1 archives were present; they are not V3 builds and are excluded from the new source-only archive.

## Verified source findings and decisions

| ID | Classification | Original source | Finding / change | Evidence status |
|---|---|---|---|---|
| B01 | VERIFIED | app/build.gradle.kts, controller/build.gradle.kts | Both still V2. Bumped both to 3.0.0/code 3, preserved IDs and signing configuration. | Source only, build blocked. |
| B02 | VERIFIED DEFECT | RevaBrowserViewModel.kt, bindWebViewBridge/startSilentReload/onPageLoadFinished | A recreated WebView could load a fresh random code while keeping previous Success result. Reset to fresh Loading/Ready; no automatic command replay. Added regression test. | Source only; Android test blocked. |
| B03 | VERIFIED DEFECT | engine/WebExecutor.kt, invalidateActiveLoad/evaluateJs | Invalidating work incremented the generation counter without changing activeGenerationId, allowing an older callback to pass generation comparison. Assign new generation. Added regression test. | Source only; Android test blocked. |
| B04 | VERIFIED RISK | debug/DebugCommandActivity.kt, onExecute/onResume/onPause | Composition previously marked coordinator foreground without waiting for actual Activity resume; finishing Activity skipped foreground reset. Wait for RESUMED, let Activity lifecycle own foreground flag, reset on pause. Retain true background cancellation. | Cause of user's NOT_FOREGROUND cases not established; device regression required. |
| B05 | VERIFIED RISK | engine/ExecutionCoordinator.kt | Background transition after approval deferred completion and before RUNNING could lose cancellation if foreground returned before next check. Latch cancellation for active request, check before executor, return actual boolean from one-time approval. Added regression test. | Android test blocked. |
| B06 | VERIFIED RISK | relay/src/mcpAuth.ts | Public MCP config allowed blank authorized subject and scope; a valid token could be insufficiently scoped. Require both; existing nonempty configurations unaffected. | Node build/tests blocked; public MCP remains unverified. |
| B07 | VERIFIED UI ISSUE | app/src/main/res/values/strings.xml, RevaBrowserScreen | Connected flavor badge could be mistaken for live connection. Changed badge to Network capable; actual relay connection remains separate. Renamed visible brand AIBridge; legacy fixture title, protocol identifiers and package retained. | Source only. |
| B08 | VERIFIED GAP | relay/src/app.ts, db.ts, existing Android screens | V2 relay uses single-owner admin/controller secrets and device-bound tokens, not consumer multi-tenant auth. No V3 cloud worker, scheduler, billing, native AI UI, or integrated cloud task service existed. | Added separate local fixture worker and local job ledger only; all other gaps remain. |
| B09 | BUILD BLOCKER | gradle wrapper; app/controller debug signing | Wrapper 9.3.1 needs download; DNS fails. Android SDK, adb, and original debug.keystore not found. Do not generate substitute key and call upgrade compatible. | Actual command logs attached. |
| B10 | BUILD BLOCKER | relay/package-lock.json | Offline npm cache missing required packages. | Actual npm ci --offline failure attached. |

## Runtime boundary

New Python Playwright worker is an internal development reference, using the exact existing Android assets with actual Chromium DOM. It does not navigate public websites; about:blank plus set_content avoids network requests, all intercepted network routes are denied. Browser sandbox required by default. This environment cannot start sandboxed Chromium, so the explicitly labelled trusted-fixture-only test mode ran without sandbox for the supplied local HTML; this is not evidence of production security. New local SQLite queue is single-owner, process-local CLI, not multi-tenant server. No production network deployment, paid provider calls or secret creation occurred.

V2 reports in `docs/VERIFICATION.md` are preserved historical reports from the input archive, not this execution's results. For current evidence see V3_VERIFICATION.md and evidence logs.
