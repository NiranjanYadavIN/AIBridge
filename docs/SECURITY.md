# RevaBridge V2 Security & Architecture Specification

## 1. Trust Boundaries

1. **Untrusted Web DOM Surface (`app/src/main/assets/*.html`, `https://example.com/`)**
   - All DOM text, titles, and input echoes returned from WebView JavaScript are untrusted data, never command authority.
   - Local WebView hosts only bundled `test.html` and `automation_fixture.html` via `WebViewAssetLoader` on synthetic origin `https://appassets.androidplatform.net/assets/...`. Unknown synthetic paths and all external URLs fail closed with HTTP `403`.
   - Local WebView sets `blockNetworkLoads = true`, `allowFileAccess = false`, `allowContentAccess = false`, `domStorageEnabled = false`, `javaScriptCanOpenWindowsAutomatically = false`, `setSupportMultipleWindows(false)`, zero `addJavascriptInterface`, and explicit `setWebContentsDebuggingEnabled(false)`.
   - Both HTML assets use strict inline-only CSP (`default-src 'none'; connect-src 'none'; form-action 'none'; frame-src 'none'; base-uri 'none'`).
   - `OPEN_PUBLIC_DEMO` (`connected` flavor only) opens a **separate, short-lived, read-only** `WebView` strictly locked to `https://example.com/`, blocking redirects, frames, third-party subresources, cookies, SSL errors (`handler.cancel()`), and form/write scripts.

2. **Typed Command Contract (`protocol/` v1)**
   - Shared validation between Android (`CommandValidator.kt`) and Relay (`relay/src/protocol.ts`) verified by golden parity fixtures (`protocol/golden/*.json`).
   - Rejects unknown top-level keys, wrong `protocolVersion != 1`, invalid UUID `requestId`, unknown actions, caller selectors/JS, control characters in `FILL_FIXTURE`, inputs > 120 Unicode code points, payloads > 16 KiB, and extracted strings > 512 chars.

3. **Device Execution Engine (`ExecutionCoordinator.kt`, `WebExecutor.kt`, `SessionManager.kt`)**
   - **Single active lock**: concurrent external commands return `BUSY`.
   - **Foreground + Session guard**: external callers (`LOCAL_CONTROLLER`, `RELAY`) require an owner-enabled 15-minute `SessionManager` session (default OFF, resets on process death) and foreground visibility (`NOT_FOREGROUND` cancels pending/active external work if backgrounded).
   - **Owner approval**: external actions display native `ApprovalBottomSheet` (`source`, `origin`, `action`, `target`, exact `FILL_FIXTURE` literal preview, 30s countdown) with `Allow once` / `Deny`. `Allow once` is cryptographically bound (`payloadHash` + exact `requestId`) and expires at 30s (`TIMEOUT`).

4. **Local Controller IPC (`app/src/debug/...`, `:controller`)**
   - `DebugCommandActivity` exists **only** in `app/src/debug/` and is excluded from release builds (`offlineRelease` and `connectedRelease` merged manifests verified clean).
   - Guarded by custom signature-level permission `com.revamine.revabrowser.poc.permission.EXECUTE_DEBUG_COMMAND` so only apps signed with the matching debug key can start it, and uses `ActivityResult` (`callingActivity`) verification.

5. **Connected Phone-to-Relay Transport (`app/src/connected/...`, `relay/`)**
   - Strictly outbound HTTPS from phone to owner-entered, dialog-confirmed base origin (`RelayApiClient.validateAndNormalizeHttpsOrigin` rejects `http://`, userinfo, query, fragment, and paths; OkHttp `followRedirects(false)` and normal system TLS trust).
   - Device credentials (`deviceId`, 256-bit `deviceToken`) stored encrypted via Android Keystore `AES/GCM/NoPadding` (`KeystoreCredentialStore.kt`) with `allowBackup="false"`.
   - Server (`relay/`) stores only SHA-256 hashes of pairing codes and device tokens, compares secrets with `crypto.timingSafeEqual`, scopes device tokens to single `deviceId`, caps pairing attempts (5/min/IP, 20/min/global), bounds device queue (max 10/device, max 1 active lease, TTL 90s, lease 45s), never auto-requeues expired leases (`EXPIRED`), and tags all returned outputs as `resultOrigin: "device_returned"`.

6. **MCP & OpenAI Tool-Calling Adapters (`relay/src/mcpAdapter.ts`, `relay/src/mcpAuth.ts`, `relay/scripts/ai-test.ts`)**
   - Delegate strictly to `RelayJobService` bound to a single configured `deviceId`.
   - `MCP_PUBLIC_ENABLED` defaults to `false`; public OIDC mode validates JWT `iss`, `aud`, `exp`, `scope`, and `sub` via JWKS (`jose`).
   - `OPEN_TEST`, `OPEN_FIXTURE`, `CLICK_FIXTURE`, `FILL_FIXTURE`, `OPEN_PUBLIC_DEMO` set `readOnlyHint: false`; `READ_FIXTURE` sets `readOnlyHint: true`. Device-side owner approval is still always required for every external command.

## 2. Data Retention & Revocation

- **Android app**: `ActivityHistoryStore` is purely in-memory for the current process, capped at 30 entries / 24 hours, and redacts raw fill inputs and credentials. Stopping or revoking (`Stop & revoke credentials`) immediately clears Keystore-encrypted credentials, stops polling, cancels pending work, and calls `POST /v1/devices/:id/revoke`.
- **Relay SQLite**: `purgeExpiredDiagnostics()` deletes terminal job records older than 24 hours; device tokens expire in 24 hours or immediately upon `revoke`.

## 3. Residual Risks & External Limitations

- **Compromised client or server host**: Because the relay is a single-owner server and results carry `resultOrigin: "device_returned"` rather than hardware-backed remote attestation, an attacker with root on the relay host or modified debug APK cannot be prevented from tampering with payloads.
- **No TLS termination inside Node process**: Running `relay` directly on loopback without a TLS reverse proxy (Caddy/nginx) exposes local loopback traffic if proxied improperly; Android refuses cleartext HTTP by design.
- **ChatGPT custom MCP availability**: As documented by OpenAI (verified 2026-12-14), custom remote MCP connectors with OAuth require ChatGPT web on Business/Enterprise/Edu plans; consumer ChatGPT Plus and mobile connector creation are unsupported.
