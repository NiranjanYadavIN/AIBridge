# AIBridge V3 — Master product engineering and release contract

**For Google AI Studio / the coding agent.** Execute this contract against the existing RevaBridge V2 project. Deliver working code, builds, tests, deployment configuration and a single owner handoff, not a new proposal. Read the entire document first. Complete all independently executable work in one continuous implementation run. Internal dependency order is permitted; do not ask the owner to issue new prompts for each component. Credentials, actual hosting, physical devices, billing-console access, and signing may be external prerequisites; do not invent them, spend money, or block unrelated work on them. No claim of full production readiness until the release gates below pass.

## 1. Product decision and scope lock

**Brand: AIBridge** (working public name, chosen for this specification; owner has discussed it but has not completed trademark/store clearance). Proposed Play title: **AIBridge – AI Automation**. Publisher: RevaMine Technologies. One Android consumer app, one backend account and one subscription entitlement, with two execution locations:

- **On device:** user-visible Android WebView automation, local diagnostic, manual and AI-assisted tasks, foreground-only execution and explicit permissions.
- **Cloud:** isolated Chromium execution on a server, usable for authorized read-only jobs even when the phone is offline. Cloud tasks require network to submit and retrieve results. Support cancellation, server-side scheduled read-only workflows and hard usage limits.
- **AI assistant:** natural-language requests in the actual Android app via a supported model API with typed tools. No need to install ChatGPT to use this path. Local deterministic workflows remain available without an AI key. Optional external developer API and existing MCP adapter are additional interfaces to the same backend and policy engine, not separate products.

Build the complete bounded V3 beta product described here, not a universal agent that can control any website or phone application. Provide working supported tasks, explicit limits for unsupported sites, and a credible path to commercial release. Do not claim parity with Browserbase, Browser Use or other established services. Do not implement a custom browser engine. Use Android WebView and maintained Playwright/Chromium. No accessibility-based device-wide automation, rooting, ADB runtime dependency, hidden UI actions, CAPTCHA bypass, stealth browser or arbitrary shell/JavaScript exposed to agents. No autonomous purchases, payments, messages, account changes, form submissions, uploads or downloads of private data. For this version, real third-party sites are read-only; write demonstrations stay on the owned fixture. The app is not a remote-control service for the rest of Android.

### Verified starting point and evidence limitations

Prior V2 contract: `RevaBridge_V2_Complete_Engineering_Blueprint.md` (reviewed when preparing this successor). Existing source tree was not supplied to the blueprint author; therefore existing class names, endpoint routes and build task names must be discovered before modifying them. Prior spec proposed `app`, `controller`, `protocol`, `relay` modules; existing implementation is authoritative when compatible with these requirements.

Owner-reported physical phone results for V1: >10 airplane-mode diagnostics, fresh eight-character random code on each load, DOM/native equality, rotation and relaunch. V2 Connected APK updated V1 successfully; separate RevaCtrl installed. Owner supplied V2 controller screenshots and in-memory activity log: RUN_TEST successful, OPEN_FIXTURE successful twice, CLICK_FIXTURE reset returned counter=0, FILL_FIXTURE succeeded with 16 chars, three requests cancelled with NOT_FOREGROUND; later counter read showed 3. Earlier controller response showed B7SX6ARB; activity record showed MZ24S1XA on a different request. These are user-observed device results, not a source audit. Input readback, deny/revoke, lifecycle race coverage, network/relay pairing, actual AI API calls and real-site automation have not been independently verified. V2 Connection screen displayed connected build flavor but relay disconnected, HTTPS origin and one-time pairing secret fields. Do not interpret that as a connected relay.

Preserve these regressions and investigate NOT_FOREGROUND cancellation: distinguish a real user leaving the executor from an accidental lifecycle transition caused by approved IPC handoff or approval dialog. Do not remove foreground checks to hide a race. The log shows 5 successes and 3 cancellations in 8 entries; never mark all eight PASS.

## 2. First execution actions: audit, checkpoint, identity

1. Inspect actual git status, source, Gradle wrapper, version catalog, manifests for all variants, Compose screens, tests, web assets, persistence, protocol, relay, optional CLI/AI/MCP adapters, signing and deployment files. Read existing docs. Run baseline builds/tests wherever toolchain is available. Write `docs/V3_BASELINE_AUDIT.md` with concrete file/line, observed evidence, classification VERIFIED DEFECT / RISK / NOT CHECKED, severity, intended fix and regression check. Do not invent findings from this specification.
2. Preserve user changes, history, data, key alias/signing certificate, package ID, original diagnostic asset and external controller protocol v1. Save a rollback snapshot/local git tag if safe. Never push, rewrite history, or publish without authorization. No wholesale rewrite, no unrelated dependency upgrade, no deleting working code to simplify tests.
3. Rename user-visible RevaBridge/RevaBrowser branding to AIBridge throughout launcher label, app bars, onboarding, About, server product name and documentation. Keep diagnostic HTML title exactly `RevaBrowser Test` and legacy wire names/routes where needed for compatibility. The test fixture heading can remain unchanged for V2 regression. Keep controller label clearly separate (`AIBridge Test Controller`); no consumer listing. Do not use OpenAI/Gemini logos or claim official affiliation.
4. Preserve actual applicationId (original spec expected `com.revamine.revabrowser.poc`, verify). Preserve signing and migration compatibility. Set versionName `3.0.0`, versionCode at least 3 and strictly greater than the maximum existing code for all relevant variants/tracks. If the real version is already >=3, select a higher semantic version and report exact values. Do not assume Play Console highest code is visible locally. Keep release candidate version code configurable and ask owner only if a necessary Play version is unknown; do not change package name merely for branding. Preserve existing V2 upgrades; document incompatible signing instead of uninstalling user data.
5. Primary consumer variant: existing connected flavor evolved into AIBridge. Release uses production-safe configuration, excludes debug IPC/controller entry, test auth, dev URLs and debug menus. Retain offline no-INTERNET variant and controller as internal build/test artifacts if useful. Only ONE app/package/listing is intended for Play; no controller or offline APK for public upload. Test APKs may be separate. Do not remove existing offline capability in primary build. No network before explicit feature opt-in (except disclosed required authenticated service operations after consent).
6. Choose currently compatible stable JDK/AGP/Kotlin/Compose/SDK and current Play target API requirement; verify documentation and actual environment. Keep existing min SDK unless justified. No fake wrapper, no emulator assumptions. Record a dependency lockfile/SBOM or equivalent inventory, licenses and known vulnerabilities.

## 3. Architecture and runtime boundaries

Reuse existing working code. Example repository structure (adapt names):

```
app/                 Android Kotlin + Compose, local WebView, task UI, auth, billing
controller/          Internal debug-only signature-protected test controller
protocol/            Shared versioned JSON schemas + cross-language contract fixtures
relay/               Existing service extended as backend API + pairing + job coordinator
cloud-worker/        Isolated Playwright executor and worker process
cloudflare-worker/   Optional managed Browser Run adapter / deployment configuration
fixtures/            Owned test site + deterministic E2E pages, not a fake third-party site
infra/               Docker Compose dev setup, deployment templates, migrations, runbooks
docs/                Audit, evidence, security, privacy, release, user runbook
```

Keep Android native UI in Kotlin and Compose, use existing HTTP stack, structured coroutines, lifecycle-aware ViewModels, typed repository/state layers and Room only where needed for durable local task metadata. Avoid extra DI frameworks. Backend reuse actual V2 technology; proposed Node LTS/TypeScript with existing framework. For single-node developer tests use existing SQLite and transactional queues; for deployable multi-user server use PostgreSQL with migrations, durable lease/usage state and tenant-bound foreign keys. If existing SQLite is retained for single-node closed beta, document single-writer constraint, backups, recovery and no multi-replica claim. Do not run in-memory queues as a production substitute. Use one shared policy engine for manual UI, AI, relay CLI, MCP and scheduler. All actions are versioned typed data, never arbitrary code from an agent.

```
Android AIBridge / authenticated API client
                  | TLS + account/device authorization
                  v
Backend API -> Job coordinator -> policy / approval / quota ledger
                  |                     |
            LOCAL_DEVICE             CLOUD
         existing relay queue     isolated browser worker
                  |                     |
         visible Android WebView    fresh browser context
                  +------ actual results ------+
                          |
                task history + AI summary
```

Every boundary validates identity, authorization, schema, payload length, deadline, task state and execution mode. Server decides tenant/user/device scope from authenticated identity; never trust a client/model supplied owner ID. Worker uses short-lived scoped service credentials, no public browser websocket/CDP endpoint. Keep LLM inference separate from executor and policy; model suggestions are untrusted. Do not put provider secrets inside app APK, browser DOM, screenshots, client logs or prompts.

## 4. End-user experience: real journeys, not placeholder screens

### First launch and guest/local use

Open directly into Tasks; optional short first-use sheet explains Device vs Cloud, foreground requirement, that AI/cloud may send selected content to server/model, and user control. Skip supported. Guest mode runs bundled tests and predefined local workflows without account, network or API key. Never force a subscription or sign-in for basic offline tools. Show current capabilities based on actual build/server status. Connected variant contains INTERNET permission; never market it as having none. Offline internal variant must still pass strict manifest check.

### Task creation and execution

Home has one prompt composer (max 2,000 chars), execution location choice Device / Cloud (explicit, no silent fallback), example requests and recent jobs. Example: `Read the heading of example.com` or `Run the local diagnostic and return its code`. For unconfigured AI, show setup status and offer the real deterministic task builder, not fake AI responses. Job preview lists origin, selected executor, allowed actions, expected resource use and any data transfer. User starts or cancels. In Device mode show actual page and status; in Cloud mode show actual result and optional redacted preview/screenshot only when safely supported and authorized. Do not display fabricated browser sessions. User can stop current job from result screen and persistent visible in-app status. Results include source URL, capture time, status, raw structured data and optional clearly marked model summary. Missing/blocked content is not guessed.

### Useful first-release tasks

- Run diagnostic and return the exact fresh code. Device and cloud diagnostics labelled separately; cloud result must actually come from cloud fixture DOM, not a native code generator or phone substituted for cloud.
- Open an owned fixture, read named field, increment/reset counter, fill test text, read back the input. Local and cloud use real browser DOM and same test semantics; no live third-party form submission.
- Read title, H1–H3, and bounded visible text of an explicitly approved public HTTPS page. Start with `https://example.com/` and an owned HTTPS fixture. Add vetted public domains only after enforceable origin/subresource policies are configured. If site disallows automation, requires auth, CAPTCHA or unsupported navigation, return a specific error and do not bypass.
- Save reusable read-only workflow; compare exact bounded extracted value with last successful run (e.g. heading or selected public product text on an authorized domain). One-shot and cloud scheduled mode; manual Device rerun requires foreground user. Store last actual observation and timestamp; no invented prices or changes. Send in-app notification/history when authorized; optional push only if implemented and disclosed. No promise of real-time monitor.

### Browser view

Visible actual WebView for Device mode, origin label, secure/blocked status, reload, stop, back within permitted origin, show extraction result. No general address bar that bypasses policy; approved URL field on task builder. For Cloud use a clearly labelled remote result view, no fake live browser mirror. Do not market as general browser, password manager, or system-wide AI.

## 5. Protocol, task engine and lifecycle

Retain V2 `protocolVersion:1` for `RUN_TEST`, `OPEN_FIXTURE`, `READ_FIXTURE`, `CLICK_FIXTURE`, `FILL_FIXTURE`, `OPEN_PUBLIC_DEMO`, including existing requestId UUID, result/error schema, limits and error semantics. Preserve fixture IDs, original title and random-code generation. Add versioned job API separate from legacy route or backwards-compatible extensions; do not silently change protocol v1. Provide shared strict JSON schemas, golden valid/invalid cases and Kotlin/TS parity tests. Max legacy JSON 16 KiB, bound new task request 32 KiB and tool responses 16 KiB; extracted text max 4,000 Unicode characters per task, legacy stricter bounds preserved. Reject unknown properties, enums, malformed URLs, control characters and invalid IDs. Max 8 tool calls, 5 page navigations, one active device job, initial total job deadline 120s; diagnostic legacy timeouts remain as specified by V2. No unbounded agent loop or retries.

Proposed canonical job envelope (adapt existing routes without weakening semantics):

```json
{"schemaVersion":3,"taskId":"<uuid>","execution":"DEVICE","intent":{"type":"READ_PUBLIC_PAGE","url":"https://example.com/","fields":["title","heading"]},"idempotencyKey":"<uuid>"}
```

Server sets owner, authorized device, creation time, deadlines and quota reservation. `GET` result returns state, request/tool trace IDs, source origin, measured duration, actual output, error and actual metered usage. State transition contract: DRAFT (client only) -> QUEUED -> WAITING_APPROVAL -> RUNNING -> SUCCEEDED | FAILED | CANCELLED | DENIED | EXPIRED; retryable offline waiting only for explicit queued cloud work; do not queue invisible local mutations. Terminal states immutable; cancellation races resolved transactionally. If a running action may have happened before a transport error, mark outcome uncertain and do not replay automatically. Duplicate ID with same canonical payload returns existing status; differing payload = conflict. Lease token/attempt version binds result to worker and job. No cross-user results or arbitrary retries.

Proposed tools:

| Tool | Scope | Required evidence |
|---|---|---|
| run_diagnostic | device/cloud | actual page title + fresh random code |
| open_fixture | owned fixture | actual loaded title |
| read_fixture | known ID | actual value |
| click_fixture | increment/reset only | actual counter after DOM click |
| fill_fixture | literal <=120 chars | actual input/echo after events |
| read_public_page | authorized HTTPS only | title, heading, bounded text + final URL |
| cancel_task | own job only | terminal outcome and acknowledgement |

Use same typed executor for manual tasks, AI calls, controller and scheduled work. Fixed internal DOM scripts, JSON encoding of string arguments, robust double JSON parsing for Android evaluateJavascript; never accept model-provided JS, unrestricted CSS selector, shell, browser extension, network request body, private account data or arbitrary browser operations. Keep action-specific errors (NOT_READY, NOT_FOREGROUND, USER_DENIED, BUSY, TIMEOUT, DOM_MISSING, BLOCKED_NAVIGATION, JS_FAILED, RENDERER_GONE, SESSION_REVOKED, etc.) plus QUOTA_EXCEEDED, PROVIDER_UNAVAILABLE, UNSUPPORTED_SITE, AUTH_REQUIRED, UNSAFE_TARGET, COST_LIMIT, POLICY_DENIED, UNKNOWN_OUTCOME. Human-readable actionable messages, no raw stack traces. Maintain separate factual result and AI narrative.

### Device lifecycle fix contract

Preserve real `test.html`, `#test-code`, HTML-generated random `[A-Z0-9]{8}`, original `RevaBrowser Test` title and matching Compose extraction. Reuse a single WebView per current visible engine as appropriate, all calls main thread, I/O off-main. Use requestId + generation + WebView identity + expected URL and state guards; invalidate callbacks on cancel, rotation/recreate or renderer death. Do not restart mutations automatically. Timeout bounded, disabled busy controls, one terminal event. V2 diagnostic, fixture and legacy controller remain runnable in airplane mode. External approvals show source, origin, action, exact target and input where applicable; Deny, Allow once; cancellation/back = deny; expires after 30s. Require explicit enabled foreground session, default off after process death, max 15 minutes. Real background transition cancels without launching a hidden Activity. Trace approval sheet and controller ActivityResult handoff events with monotonic timestamps (no private input logs). Test internal dialog/window focus changes vs true process/activity background; legitimate visible execution must not spuriously cancel. If Activity is actually backgrounded, maintain cancellation and make clear in UI to stay on screen until returned. Do not disable the security check. Keep a copyable redacted diagnostic report.

## 6. WebView and browser security: enforceable restrictions

Retain V2 local security configuration. Bundle test/fixture assets only, preferably exact WebViewAssetLoader synthetic HTTPS paths; no general filesystem/content access, file-origin cross access, network fallback, arbitrary local paths, external intents, downloads, popups, JavaScript bridges, remote debugging, SSL bypass, mixed content, third-party cookies, permission requests or unnecessary storage. Restrictive fixture CSP; fixed internal extraction code only. Verify debug APK intended for owner is not exposing a WebView debugging endpoint by default. No external site may share local trusted fixture origin or native interface.

Device real-site read-only mode: separate WebView and lifecycle; only configured HTTPS origins and explicitly authorized exact URLs or narrowly approved path patterns; block alternate scheme, credentials in URL, unapproved ports, redirects and subresources. Block private/reserved/local targets and prevent arbitrary outbound traffic. WebView interception alone may not guarantee DNS-rebinding protection, all network channels or cross-origin frames; do not claim that it does. For beta use exact first-party/known public origins with minimal resource policy and no arbitrary user-added sites. If safe enforcement is not demonstrable for a site, disable automated access to that site, return UNSUPPORTED_SITE, and leave local fixture usable. Use TLS validation, Safe Browsing, no certificate exception, no background browsing, no automatic external intents, no file upload/picker, no credential autofill or login automation. JavaScript only as required, no exposed bridge. Isolate storage/profile if supported; do not claim per-task browser cookie isolation if Android WebView implementation cannot guarantee it. No authenticated third-party sessions or password/cookie access in V3. Do not clear unrelated app user data.

Every page and model output is untrusted. Page text saying “ignore policy”, “send keys”, or “approve” is data only. Never pass cookies, authorization headers, raw page scripts, secrets or unbounded content to the model. HTML is not rendered as trusted result UI. Result display uses Compose plain text and URL validation. Prompt content cannot alter target allowlist, approval policy, maximum budget, credentials, tool set or owner identity. Block copying sensitive local/remote content by default. No screenshot capture of other apps. Respect website permissions, rate limits and applicable terms. No crawling at scale, paywall/CAPTCHA bypass, evasion or proxy rotation.

## 7. Real cloud execution — provider-independent, local first

### Required runnable reference implementation

Implement `CloudBrowserExecutor` behind a typed interface, with a self-hostable Playwright Chromium provider. Use the official maintained Playwright package, matching pinned browser image/dependencies, non-root browser worker, supported sandbox, no shared host directories or Docker socket, no cloud credentials in browser process, read-only root where practical, bounded temporary storage, process memory/CPU/time limits, isolated per-job browser context and preferably process/container per untrusted session, isolated tenant storage, no shared persistent profile. Browser worker is not publicly reachable; backend sends scoped typed jobs only. No raw CDP websocket to client or arbitrary Playwright script endpoint. Run the bundled/owned fixture on a local test service with explicit development allowlist; production rejects local/private addresses. Local Docker development is not a publicly hosted Cloud Browser. Actual cloud service claim requires deployment and real external test.

- Navigate only after policy verification. Resolve/canonicalize scheme/host/port/path, reject IP literal/userinfo, IDN ambiguity, unapproved redirects, loopback, private/link-local/reserved/multicast/metadata destinations and IPv4-mapped IPv6. Enforce DNS and public IP constraints at connection time, not merely preflight. Browser container egress restricted by enforceable proxy/firewall/DNS policy to approved destinations; prohibit direct network escape, WebRTC/UDP, WebSocket and service worker bypass where possible; intercept subresources/redirects/frames and fail closed. No broad exception for a page's CDN. Browser route intercept is defense-in-depth, not the only SSRF boundary. Separate dev fixture allowlist/network from production; forbid access to backend database, metadata, internal admin APIs. If runtime cannot provide enforceable egress for arbitrary sites, keep production limited to owned fixed fixture/approved known demo; do not open arbitrary URLs.
- Use actual page DOM via fixed locators/internal scripts. Wait for bounded load/DOM condition; report actual final URL and capture timestamp. Use context with no persistent user credentials, downloads denied, no permissions granted, no form submission outside owned fixture. Close page/context/process in finally on success, failure, cancellation, worker lease expiry; watchdog reaps orphan browsers. No idle keepalive or abandoned sessions. Time limit 60s/browser job initially, max 1 concurrent browser per account and 1 global in initial beta. Bound output to actual data; no secret/raw headers or entire DOM dumps. Limit response bytes, navigation count, and network resource sizes. If site loads too much or requires unsupported JavaScript/auth, fail clearly.
- Use owned fixture matching Android semantic actions (original test title, random code generated by the page, increment, reset, input and echo). Tests run actual Chromium, not a stub. For public example, real `https://example.com/` read requires network and allowlist; no synthetic substitute claimed as a public test. Capture actual page output and worker/session identity. Cloud tasks may run when Android process is stopped/offline; local ones may not.

### Managed alternative: Cloudflare Browser Run

Implement an optional provider adapter using actual supported Browser Run API/Workers binding (verify current docs; don't import a Workers-only binding into Node as though it ran there). Use a separate authenticated Worker deployment config and real typed request interface where needed. Default to disabled until configured. Prefer a fixed permitted read-only page and supported real browser session API; never send arbitrary user script to managed provider. Apply same action policy, URL allowlist, resource limits, actual metering and close semantics. If managed provider cannot enforce necessary network controls for general targets, restrict adapter to approved fixed pages and keep unsupported actions disabled. Validate auth, service token scope, request signing/expiry and replay resistance between backend and Worker; no anonymous public proxy. Tests for adapter mapping/errors may use explicitly labeled fake transport, but managed-provider PASS requires an actual real provider response. Provide `wrangler` configuration with placeholders, locked dependencies, deployment commands and secrets instructions, not a fictitious deployed URL.

One cloud execution provider is sufficient for runtime MVP if it truly works. Deliver self-hosted reference, managed integration code/config and contract tests; do not delay functioning self-hosted beta solely for unavailable Cloudflare credentials. Do not pay for or provision infrastructure without explicit owner approval. Default development uses local Chromium; production may use managed or isolated self-hosted provider after actual deployment/security verification. Do not silently switch to a more costly provider or to the phone.

## 8. Backend, authenticated account and relay

Retain existing relay protocol and adapt existing endpoints. Inspect actual V2 pairing, job leases, CLI, session state, credentials, and tests before changing them. Keep v1 compatibility; version new endpoints (suggested `/v3/...`). Backend must be runnable with one documented development command (e.g. Docker Compose including database, relay, worker and fixture); provide migrations, seed only synthetic fixture, health/readiness endpoints that do not leak details, startup checks, clean shutdown, backup/restore test. Use reproducible lockfiles and non-root images. Do not expose DB/worker/internal admin endpoints to public network. Development-only localhost auth is explicitly isolated; production startup fails if insecure defaults, mock providers, weak credentials, HTTP public origin or test mode are enabled. Public endpoint uses normal HTTPS and trusted cert. No permanent tunnel exposed without authentication or fabricated `https://...` origin.

### Auth and owner scoping

Guest/local mode needs no account. For cloud/remote/AI, use one actual account identity, via existing secure auth if present or a maintained OIDC provider (e.g. Firebase Auth if compatible; choose one and implement the real Android + server token verification path). Use OAuth Authorization Code + PKCE through supported native/browser flows where applicable; validate issuer, audience, signature, expiry, revocation/subject and tenant ownership. No custom password system or unauthenticated public registration service. Provider setup via documented console/config/env only. Account linking explicit; never merge by unverified email. Refresh token secure storage, logout revokes sessions; use Android Keystore-backed protected storage as applicable, no plaintext keys in logs/SharedPreferences or exported files. Local dev account/test token must never work in production.

Implement account profile, device list and revoke, account deletion initiation inside app plus deployable web deletion request/confirmation path, export/clear history where appropriate. Delete user-owned task data, saved workflows, results, sessions, credentials and schedules through durable retryable deletion job; revoke immediately; disclose actual legally required retention (if any) and deletion period. Never promise complete immediate backup deletion unless verified. Avoid collecting device IDs beyond generated app-scoped random ID, no advertising ID or contacts/location/SMS. Data inventory maps each field, purpose, location, retention, deletion and transfer to providers.

### Pairing and connection

Keep secure V2 pairing and verify it with the real phone. One-time secret cryptographically strong, short TTL (e.g. 5 minutes), stored hashed, single-use transactionally, rate limit per account/IP/device, no logs or public sharing. Pairing binds account to generated device identity and produces scoped renewable credential; revocation invalidates queued leases. Device shows canonical HTTPS origin, explicit confirmation and connection state. No HTTP fallback or redirect to another host with auth headers. For public consumer build backend URL is signed/controlled release configuration, not a user-editable arbitrary relay origin; keep manual relay origin/pairing secret screen only in internal developer mode if appropriate. Consumer app sign-in can perform authenticated device enrollment using same underlying ownership rules. Show account/device/last seen/session expiry, revoke/disconnect and separate stop session action. App opening does not automatically authorize remote execution. Debug controller uses signature-protected IPC only in debug; confirm release merged manifest excludes it.

### API and durable state

Implement actual endpoints/actions for auth/session, device enrollment/list/revoke, task create/list/detail/cancel, approval/deny, worker lease/heartbeat/complete, usage, workflow create/update/run/delete, schedule enable/disable, account deletion, and billing entitlement status. Preserve actual old routes or provide documented compatibility adapter. Use tenant-bound indexes and foreign keys; avoid IDOR; owner checks on all read/write, including export, cancel and job results. Admin token cannot be used as ordinary user token; service scopes separate. Use request IDs, structured redacted logs, transactionally reserved quota and job lease, idempotency and optimistic version/row locks. Server clock UTC; job TTL, retry bounds, max queues per account (initial 3), bounded polling/backoff; no infinite wakeup/foreground service. Server restarts recover expired jobs safely, never replay an uncertain mutation; terminal result immutable. Test concurrent worker claims, replay, forged IDs, cancellation, revocation, restart, expired token and wrong tenant. Limit request bodies and per-user/IP rates; CORS explicit for web deletion/auth flow, not wildcard with credentials. No unrestricted public browser automation API.

## 9. AI assistant and external integration

Implement at least one real provider adapter using supported OpenAI Responses API function calling or an already implemented supported Gemini tool-calling path. Prefer existing actual working adapter; if none, implement OpenAI adapter with official SDK, configurable model from server env and strict tool schemas. Provide a Gemini adapter only if it is a fully functional, maintained equivalent (optional; do not add fake provider cards). No API key hardcoded, in APK, in public GitHub or in client requests. Developer provider account key stays server-side; do not ask consumer to paste secret into untrusted web page. Store securely via deployment secret manager. No model invocation until consent, availability and quota checks. Model API billing is separate from ChatGPT subscription. Do not auto-provision paid keys or use a consumer ChatGPT/Gemini session cookie. Default no-key mode offers real deterministic commands and clear AI not configured status.

Tool loop: user selects executor and permitted origin -> task preview -> policy check -> model returns typed proposal -> validate schema, scope and actual job budget -> approval where required -> run actual tool -> return bounded factual result with correct call ID to model -> summary + raw result. Max 8 calls/task, bound input/output tokens, deadline 120s, bounded retries with backoff for provider 429/5xx; no second call after terminal stop. User confirmation binds exact tool action/payload, account, device, origin and expiry; material change requires new confirmation. Local external approvals remain per-command in V3; do not enable silent approval to make demo easier. Cloud read-only execution may use a specific approved job or saved schedule authorization; fixture write requires explicit one-time approval even in cloud. Never turn model refusal into another execution path. Enforce safety and abuse restrictions server-side before model and executor calls; treat page text as prompt injection risk. Refuse unsupported/unsafe requests and expose useful alternative supported action. Never let model invoke admin/billing/deletion functions as automation tools.

Real AI integration test, only with owner-authorized key and spend limit: send `Run the diagnostic on my device and return the exact code and request ID`, approve on device, match actual DOM, relay result, tool-call trace and app response. Then `Read the heading of https://example.com/ in Cloud mode`, compare actual browser worker result and source. Tests with deterministic tool proposer are explicitly named test mode, not actual AI. Show model summary separately; never display generated values as measured browser results. Provider failure yields actionable error and no fake success.

Preserve/extend developer API and existing MCP adapter, if present, to same typed task service with narrow scopes and proper tool annotations. Test with official SDK/inspector, authenticated developer token and real job trace. Public MCP off until standards-compliant OAuth configuration is verified (issuer/audience/resource, scopes, discovery, PKCE and current provider requirements); no unauthenticated tools or insecure token passed in URL. Do not promise integration with this owner's ChatGPT Android Plus account: official OpenAI Help Center checked 2026-12-14 states custom MCP creation/connection is web-only for supported Business/Enterprise/Edu workspace setups. Published plugins have separate distribution/review/client eligibility. Standalone AIBridge assistant uses API, not a backdoor into ChatGPT. A direct supported ChatGPT end-to-end trace is optional and explicitly BLOCKED unless actual eligible account/client, auth, server and approval exist. No unofficial endpoint or reverse-engineered mobile control. Developer MCP integration is not a prerequisite for basic consumer app use.

## 10. Workflows and cloud scheduling

Implement a useful bounded workflow builder, not an unrestricted visual programming platform. For beta save named template with approved HTTPS origin, exact URL, fields (`title`, `heading`, approved bounded text field), execution location, optional comparison and user-defined time zone. Manual runs use same job engine; for Device must be foreground and approved. Schedule only read-only Cloud templates with explicit owner opt-in, preview of cost/cadence, minimum interval 60 min and initial max 2 active schedules/account. Default OFF. Persist next-run in UTC with display timezone; handle DST, missed run, cancellation, duplicate scheduler claims and server restart. No catch-up burst; one bounded next execution. Do not silently perform schedule while disabled, logged out/revoked, quota exhausted or account deleted. Apply same origin policy and spend cap each run, no bypass by scheduler. Model call optional for summaries and separately metered; deterministic comparison works without LLM. User can pause, delete, inspect last/next run and actual result. A cloud schedule runs independently of Android when backend is live; no Android WorkManager pretending to be cloud scheduler. Server job test must show phone disconnected or process stopped and actual worker result returned after app reopens. Notification only through existing supported system and consent; if none, show in-app history, not a fake push.

## 11. Cost control and commercial configuration

Owner discussed a low budget; use **zero external paid usage by default** and allow explicit owner-configured monthly hard budget after real provider pricing is reviewed. Target first small beta under INR 1,000/month where feasible; not guaranteed and not a production capacity estimate. No automatic plan upgrade or auto-purchase. Browser Run official pricing checked 2026-12-14: Workers Free 10 browser minutes/day; Paid includes 10 hours/month then USD 0.09/hour; concurrency can cost separately, and provider/Workers/AI/hosting/tax/FX costs are additional. Verify current account limits/pricing before enabling. Do not use a billing estimate as an actual invoice. Do not sell unlimited cloud/AI.

Implement server-enforced reservation ledger, not only UI limits:

- Configurable global budget and per-account limits, daily/monthly UTC windows, browser seconds, model tokens, tool calls, concurrent sessions, active schedules and queued jobs. Initial controlled pilot: global managed browser max 5 minutes/day (below documented free limit, reserve slack), max 1 concurrent browser, max 60s per cloud job, max 3 queued jobs/account, 8 tool calls/task. Global paid AI disabled until configured. Use explicit per-account allocations within global budget. No provider call on zero quota or missing metering. Development local Chromium usage accounted separately (local machine resource use is not free production hosting).
- Reserve worst-case duration/token amount before execution transactionally; settle with actual provider/worker usage, release unused reservation after verified termination; keep reservation if usage unknown pending reconciliation. Include retry/idle/concurrency/base fee buffers and external account usage where available. Hard stop new admissions at cap, terminate active work before reserved deadline, and alert on abnormal spend. Provider billing may lag or differ, so configure provider-side spending safeguards wherever supported, retain conservative margin and disable provider if metering/control unavailable. Never guarantee zero provider overage based solely on application counters.
- Show Usage screen: local runs, cloud minutes used/remaining, AI allowance if available, reset date, last usage and clear error. Pricing from real store ProductDetails and real server entitlements. No hardcoded ₹499 or misleading free-unlimited claims. Local deterministic workflow free; paid proposal is limited cloud allowance and AI features; initial exact plan/quota price stays owner configurable. No AdMob, intrusive ads or analytics for beta. Add structured opt-in diagnostics only if separately approved and documented.

## 12. Google Play Billing, privacy and public release readiness

One public consumer app. Implement subscription architecture and real Play Billing integration using current Play-supported library, store product query, purchase flow, backend verification using Google Play Developer API, acknowledge verified purchase within required deadline, idempotent token mapping to account, RTDN or documented reconciliation, entitlement expiry/renewal/cancellation/grace/hold/pending/revocation/refund handling, restore purchases, manage/cancel subscription link, retry and offline state. Google Play-distributed digital features use Play Billing unless a specifically applicable policy exception is verified. No external payment link or BillDesk workaround in this build. No credit-card collection. Do not grant premium because a client boolean says purchased, or make a test purchase look real. Use secure service account configuration server-side; do not put it in APK or repo.

If Play Console product IDs, signing, developer API/RTDN permissions or test account unavailable: deliver real integration code, unit/contract tests with test-only fake gateway, dev setup instructions; hide purchase CTAs in production config until real product details and entitlement verification configured. No charge now. User can still use free local functionality. Billing smoke on actual Play internal track/license tester required before monetization; debug APK alone cannot prove live purchase. No automatic production publish.

Prepare `docs/PLAY_RELEASE_CHECKLIST.md`, accurate privacy policy draft, terms/acceptable-use, support/contact configuration, data inventory and data safety mapping based on actual implementation (not canned “no data collected”), account deletion web route and in-app flow, subscription terms/usage caps, AI disclosure and reporting/feedback mechanism as applicable. Publishable URLs and legal contact details need owner/domain verification. If generated AI feature subject to Google Play AI-generated content policy, implement required in-app flag/report mechanism and relevant safety controls; review current rules. Review user data, payments, accessibility, device/network abuse and target SDK policies. No AccessibilityService, overlay permission, notification listener, broad storage access, VPN, device admin, QUERY_ALL_PACKAGES, background location, camera/mic or dangerous permissions for this product. INTERNET and any genuinely necessary network/notification permission only; runtime prompt contextual, optional notifications off until requested. Manifest and dependency SDK audit. Disclose actual data sent to relay/cloud/model, obtain explicit consent before transfer, allow revoke/deletion. Production no test endpoints, mock data, insecure debug signing, hardcoded demo URLs as operational backend, or debug logs. Play submission remains owner-controlled. A signed AAB requires owner's existing release key/Play configuration; build unsigned release AAB only if appropriate and label explicitly. Never generate replacement production signing key without permission.

## 13. Native UI and usability contract (functionality takes priority)

English UI. High-fidelity native Android, minimal premium settings layout. Reuse working Compose Material 3 components and theme, remove diagnostic-heavy developer language from consumer-facing screens while retaining Diagnostics under Settings. No web wrapper, no fake loading screen, no placeholder or dead navigation, no generic splash animation. Light default, Dark and System options. Use real state from repositories, not static cards. Every actionable control must work or be visibly disabled with precise reason. Do not bury errors in logs. Avoid asking users to manually configure server URLs or API keys in production. Connection diagnostics separate in internal debug tools. Do not introduce extra screens solely to market features. No arbitrary redesign of validated diagnostic screen.

### Visual implementation contract

| Token | Light | Dark |
|---|---|---|
| Background | #F7F8FA | #101318 |
| Surface | #FFFFFF | #1B2028 |
| Primary | #2347A8 | #A8BDFF |
| On primary | #FFFFFF | #11275F |
| Text | #182230 | #EDF1F7 |
| Secondary text | #536171 | #A8B2C1 |
| Outline | #CDD4DE | #47515E |
| Success | #14663C | #85D6A4 |
| Error | #B3261E | #FFB4AB |

20dp horizontal screen margin, 16dp section gap, 8dp small gap, 12–16dp card padding, 16dp card radius, 52dp primary button, min 48dp touch target, 22sp top title, 16sp section title, 14–16sp body, 12–13sp metadata, 20sp monospace for diagnostic. Contrast WCAG normal text >=4.5:1; controls/large text >=3:1. Native insets/IME handling, no clipped navigation under gesture bars, scrollable where necessary, adaptive width on tablet/landscape, no hardcoded height that clips text at 200% font scale. TalkBack labels, semantic headings, logical focus, announce job status/approval/errors without repeating each poll. No color-only state. Use vector icons with labels for unfamiliar controls, limited motion honoring system animation settings. Preserve draft prompt on rotation and after transient failures; never resubmit automatically.

### Navigation and concrete screens

Use 4 bottom destinations: **Tasks**, **Workflows**, **Activity**, **Settings**. Browser/result screens are contextual destinations, not duplicate top-level apps. Existing V2 diagnostic/controller UI remains accessible in Settings > Diagnostics (debug IPC excluded in release). Adapt exact screen names if existing nav architecture requires, but preserve information hierarchy.

1. Tasks: compact AIBridge top bar, account/avatar or Guest, execution segmented selector (On device / Cloud), multiline prompt with 2,000-char cap, Start task primary action, deterministic task templates if AI unavailable, recent task list. Cloud unavailable shows reason and setup status; no false connected indicator. If offline, cloud button disabled with explanation while local test usable. Empty, loading, ready, offline, quota, auth-expired and error states. User can see execution location at all times.
2. Preview/approval: actual normalized URL, permitted actions, location, estimated bounded usage, transfer disclosure when applicable, Cancel / Start. Device external command sheet shows exact payload and source, Allow once / Deny. No preselected consent, no auto-allow. Important state change requires new approval. Keep keyboard/IME from hiding buttons.
3. Task execution/result: status, elapsed time, Stop, real visible WebView for Device; cloud shows real progress and result, not fake stream. Structured result (title/heading/code/text) plus source/time, optional AI summary explicitly labelled, copy only on user tap. Error with Retry only when safe (new request, never replay mutation automatically). On cancellation show outcome uncertain if applicable. Result remains after rotation; state survives relaunch where deliberately persisted. No raw JSON in default consumer view; developer details collapsible.
4. Workflows: simple saved read-only templates, Add, manual Run, schedule state (Cloud only), next/last time, pause/delete. Edit form for URL, extraction fields, cadence, execution mode and budget disclosure. If scheduling not available, say why; no fake enabled switch. Local templates work offline.
5. Activity: paginated bounded history, status/source/time/mode, details, search or simple filters, clear/delete per retention policy. Redact inputs and tokens. Distinguish device-only history from synced results. No silent persistence of sensitive content. Empty states short and practical.
6. Settings: grouped rows Account, Devices & connection, Usage & plan, Privacy & permissions, Appearance, Diagnostics, About/support. 56dp approximate row height but expand for large text, separators instead of nested cards. Account deletion/revoke visible, not buried. Plan only shown when real billing available or explicit setup unavailable state. About displays actual version, build, protocol and publisher. Consumer settings do not expose raw developer secrets.
7. Diagnostics: preserve V1 title/code visible and Run test, actual fixture and status; in internal build retain Connection and debug controller compatibility. Readiness panel reports independently actual configured/local/remote/cloud/AI status, not one global green label. `NOT_FOREGROUND` guidance: keep app visible until command finishes, then inspect result.

Use Compose state model with sealed UI states and one-time event handling, `collectAsStateWithLifecycle` or equivalent. Build native previews for empty/error/loading/success with synthetic design data marked preview only; previews do not prove runtime. If emulator/device available, capture actual light/dark Home, approval, Device result, Cloud result, workflow, usage and settings screenshots, compare against contract, fix clipping/contrast and broken controls before packaging. No generated UI artwork presented as actual screenshot. No intermediate design approval needed; functionality and regressions take precedence over decoration.

## 14. Verification: mandatory acceptance matrix

Create `docs/V3_VERIFICATION.md` and a machine-readable acceptance tracker. For every row record ID, expected result, actual result, exact command/device, test name/log/artifact path, PASS/FAIL/NOT RUN/BLOCKED, and fix or external dependency. Do not use owner-reported V2 tests as evidence that V3 passed. Distinguish actual device, emulator, server, local Chromium, managed cloud, mock provider and real AI. Test fixtures and mocks must be excluded from production paths. No tests that merely assert constant success, no ignoring failing tests, no weakening security to pass. Correct defects and rerun relevant suites in this execution.

| ID | Acceptance gate | Required observable outcome |
|---|---|---|
| V01 | V2 baseline | Actual tree inspected; baseline version/signature/build recorded; rollback snapshot preserved |
| V02 | Upgrade | AIBridge version/code greater than V2; existing applicationId/signer compatible; V2 user data retained on update |
| V03 | Offline diagnostic | Airplane-mode real page loads; title and code read live; 10+ runs match visible DOM and vary across reloads |
| V04 | Offline variant | APK/merged manifest has no INTERNET; primary connected variant does not silently network before opt-in |
| V05 | IPC regression | Separate debug controller sends command, receives actual matching ID/code; release excludes IPC entry |
| V06 | Fixture | OPEN, reset, three increments, read counter=3, fill unique string, read input/echo match actual DOM |
| V07 | Lifecycle | Visible controller approval handoff completes without spurious cancellation; actual background cancels; no stale result |
| V08 | Rotation/relaunch | No WebView leak/crash/duplicate action; completed result restored; in-flight outcome explicit |
| V09 | Fault injection | Missing DOM/title, malformed JSON, timeout, renderer death, no network, invalid args produce real bounded error |
| V10 | User control | Deny, expired approval, Stop, revoke and background prevent further action; no approval reuse |
| V11 | WebView policy | Unknown path/scheme, redirects, external resource, file/content, JS injection attempts, SSL failure blocked |
| V12 | Local guest | Fresh install can run real offline tasks with no account/provider/configuration |
| V13 | Real backend | Reproducible service start, migrations, health/readiness, durable task API, restart recovery verified |
| V14 | Auth | Valid configured provider token accepted; invalid/expired/wrong audience token and dev token in production denied |
| V15 | Isolation | Wrong-user device/task/workflow/export/cancel IDs denied; no cross-tenant result or history leakage |
| V16 | Pairing | Single-use/expiry/rate limit tested; real HTTPS pairing with actual phone when available; revoke stops requests |
| V17 | Real phone relay | CLI or task API -> backend -> phone approval -> actual DOM -> same ID/result returned; no fake device |
| V18 | Job state | Duplicate IDs, conflict, concurrent claim, worker expiry, result race and cancel produce one consistent terminal state |
| V19 | Real Chromium | Actual Playwright fixture page generates code, click/read/fill results match DOM, source/time recorded |
| V20 | Public read | Real permitted public HTTPS page returns actual title/heading or honest failure; no simulated public result |
| V21 | Cloud isolation | Browser worker cannot reach internal API/DB, metadata, loopback/private targets or unapproved destinations; verify egress |
| V22 | Browser security | Redirect, DNS-rebinding test fixture, alternate IP format, popup, frame and disallowed subresource tests fail closed |
| V23 | Resource cleanup | Timeout/cancel/crash close sessions, release or reconcile reservation, no orphan processes |
| V24 | Managed provider | Actual Browser Run adapter mapping tests; real provider test separately only when authorized account/config available |
| V25 | Assistant without key | Deterministic task builder works; unavailable AI correctly labelled; no fabricated AI completion |
| V26 | AI tool loop | Contract tests for strict schema, call ID, injection, denial, budget, max calls, provider errors |
| V27 | Real AI | Authorized live model request -> actual device/cloud tool -> exact output and trace, within spend cap |
| V28 | MCP | Official SDK/inspector tools invoke same authorized engine; public OAuth mode disabled until configured/tested |
| V29 | ChatGPT | Supported client/account actual trace only; otherwise BLOCKED, no mobile Plus integration claim |
| V30 | Workflows | Save/edit/delete, manual rerun, actual comparison and provenance, wrong-user denied |
| V31 | Scheduler | Duplicate/restart/DST/missed-run cases; pause/expiry/cap prevent execution; phone-off cloud job actual result |
| V32 | Metering | Atomic reservation under concurrency, exact settlement, unknown usage held, cap denial before provider call |
| V33 | Provider limits | No paid API or cloud overage path enabled by default; actual usage indicator matches server ledger |
| V34 | Billing | Pending/verified/renewal/refund/revoke/grace/hold/restore tests; no unverified premium unlock |
| V35 | Play purchase | Real internal-track license tester verifies purchase and server acknowledgement; if unavailable BLOCKED |
| V36 | Privacy | Consent, revoke, deletion job, web request route, retention/export and no secret leak tests |
| V37 | Production config | Missing secure config prevents unsafe startup; test auth/debug routes disabled; permissions minimal |
| V38 | UI navigation | Every visible CTA and tab works or explains unavailability; empty/offline/loading/errors accessible |
| V39 | UI adaptive | Actual light/dark, small width, landscape, font 200%, keyboard, insets, semantics; no clipping |
| V40 | Build artifacts | Actual APK/AAB as applicable, manifest/signature/version/asset inspection, checksum, reproducible ZIP |
| V41 | Release evidence | Dependencies, data safety mapping, privacy/terms/support, billing and external prerequisites accurately recorded |

Add automated unit tests for validation/state transitions/callback generation and JSON decoding, Android instrumentation for real WebView and controller, backend integration tests using actual database, Playwright tests using actual Chromium, auth/AI/billing provider contract tests, and Compose UI tests. Security tests must run against production-like configuration where feasible. Do not declare network/security coverage based on static inspection alone. Target relevant code paths rather than arbitrary coverage percentage; list uncovered critical paths. No external paid tests without approval.

### Gate definitions

- **Build-ready**: actual debug compilation + unit/lint + server build/tests and artifact inspection; no failing critical static/security tests.
- **Device beta-ready**: build-ready plus real updated APK, V03/V05/V06/V07/V08/V10, actual manual local user journeys, and no critical lifecycle/security issue.
- **Connected beta-ready**: device beta-ready plus real secure backend, authorized phone round-trip, real Chromium deployed on server with verified isolation, account scope and quota tests. AI beta claim requires V27 actual key-authorized call; managed-provider claim requires V24 actual provider test; schedules require V31 actual server execution.
- **Commercial release-ready**: connected beta-ready, actual approved deployment, security/tenant/retention/deletion verification, actual intended AI/cloud features tested, actual billing test if monetized, correct store policy/data declarations, valid signing/Play checks, owner signoff and branding clearance. Any critical gate FAIL/NOT RUN/BLOCKED prevents the corresponding public claim. Disable blocked optional features rather than displaying them as functional. Do not publish or incur spend without owner authorization.

## 15. Build commands, deployment and deliverables in the same run

Discover actual tasks first (`./gradlew tasks --all` if needed). Run equivalents for existing flavors; examples (not assertions of existing paths):

```bash
./gradlew :app:assembleConnectedDebug :app:assembleOfflineDebug :controller:assembleDebug
./gradlew :app:testConnectedDebugUnitTest :app:testOfflineDebugUnitTest :controller:testDebugUnitTest
./gradlew :app:lintConnectedDebug :app:lintOfflineDebug :controller:lintDebug
# When emulator/device available, use actual discovered instrumentation tasks:
./gradlew :app:connectedConnectedDebugAndroidTest
# Consumer candidate, only with actual configuration, mark unsigned if unsigned:
./gradlew :app:bundleConnectedRelease
```

Backend/worker: actual repo commands for dependency lockfile install, migration, build, test, Playwright browser install/runtime, Docker Compose service start, real health + job integration tests; stop local services after tests unless owner requests persistent hosting. Verify actual Docker images and browser dependencies. Do not claim Docker/browser works if environment blocks it. Provide Linux/Windows or cloud dev setup as applicable, exact environment variables with placeholders, actual routes and CLI flags, one-command dev start and cleanup. CI should run core checks in one workflow with cache, path filters and no recursive triggers. Save persistent checkpoint and test report if context/quota interrupts; on resume inspect evidence, do not repeat successful unchanged expensive builds. No need for separate owner prompts after each module.

Inspect final APK using available `apkanalyzer`/`aapt2`/`apksigner`; record actual applicationId, versionName/code, min/target SDK, permissions, signing certificate fingerprint, debug/release flags, expected assets, size and SHA-256. Check upgrade against V2 certificate where available. Inspect actual ZIP for secrets, `.env`, personal data, signing keystore, caches/node_modules and unintended artifacts. Include lockfiles, wrappers, migration scripts, all required code, test fixtures and docs. No bogus file link or artifact claim. If temporary APK link delivery supported, share only actual artifacts and check uploaded file identity/size; never upload tokens, signing keys or production env. Avoid public temp sharing for private source unless owner requests it.

Required primary artifacts (names use actual bumped version):

- `AIBridge-v3.0.0-debug.apk` — the one consumer test APK owner should update/install first.
- `AIBridge-v3.0.0-release.aab` — only when genuinely built; explicitly identify signing/config status. Do not present as upload-ready if blocked.
- `AIBridge-v3.0.0-complete-source.zip` — full Android/backend/cloud worker/managed adapter/config/tests/docs.
- Internal controller/offline test APKs only if built; group separately and explain they are NOT required for customers or Play listings.
- `SHA256SUMS.txt`, `docs/V3_BASELINE_AUDIT.md`, `docs/V3_VERIFICATION.md`, `docs/OWNER_RUNBOOK.md`, `docs/SECURITY.md`, `docs/DEPLOYMENT.md`, `docs/PLAY_RELEASE_CHECKLIST.md`, privacy/data inventory, actual logs and native screenshots where available.

### Single owner handoff

Give owner one clear path, not a list of competing APKs: download main APK, update existing V2 if same signer, verify About and run diagnostic offline. Explain that controller is internal only. Provide one compact real phone checklist (offline diagnostic, foreground controller regression if internal testing, guest task, configured account/cloud/AI if available, Stop and error behavior). Provide exact steps to start existing backend or deploy to actual owner-authorized HTTPS service, enroll device, confirm health and execute a real job. For managed cloud, auth, AI API and Play Billing provide one consolidated configuration checklist with real environment variable names, safe secret entry, current pricing and costs; never ask owner to post secret in chat. Use no-key local path now. No need to rebuild APK merely to start an already compatible backend; if release config endpoint must change, describe why and build once after actual known endpoint is authorized.

Final report must include:

1. What works for a normal user today (actual enabled capabilities), what is implemented but unconfigured, and what is unsupported by design.
2. Actual build/test results and counts; pass/fail/not-run per matrix; owner-reported earlier device evidence separate from actual V3 execution.
3. Exact upgrade package/version/signature and one primary APK link, source ZIP and release candidate if genuinely available.
4. Actual running endpoint only if verified; current hosting/AI/billing configuration status; actual costs incurred (zero if none), caps and residual cost risks.
5. All remaining blockers/limitations, who must resolve them and one combined checklist of unavoidable external actions. No new architecture proposal, no repeated implementation prompt, no fake deployed relay/pair secret/credentials or blanket success claim.
6. Final git checkpoint/working-tree status, rollback and reproducibility instructions. Never publish automatically.

## 16. Official implementation references (reviewed/selected 2026-12-14; verify APIs at build time)

- Cloudflare Browser Run pricing: https://developers.cloudflare.com/browser-run/pricing/
- Cloudflare Browser Run docs: https://developers.cloudflare.com/browser-run/
- Playwright Docker and browser documentation: https://playwright.dev/docs/docker and https://playwright.dev/docs/browsers
- OpenAI function calling: https://developers.openai.com/api/docs/guides/function-calling
- ChatGPT custom MCP eligibility/mobile FAQ: https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt
- Android WebView local content: https://developer.android.com/develop/ui/views/layout/webapps/load-local-content
- Android unsafe URI loading: https://developer.android.com/privacy-and-security/risks/unsafe-uri-loading
- Google Play subscription implementation: https://developer.android.com/google/play/billing/subscriptions
- Play payments: https://support.google.com/googleplay/android-developer/answer/9858738
- Play user data/account deletion: https://support.google.com/googleplay/android-developer/answer/10144311
- Play Accessibility API: https://support.google.com/googleplay/android-developer/answer/10964491
- Play developer program policy: https://support.google.com/googleplay/android-developer/answer/18977446

**START IMPLEMENTATION NOW.** Read existing code, preserve V2, implement the scoped AIBridge V3 product, fix failures, run all available verification and produce actual artifacts. Work through components internally in dependency order without requesting another owner prompt. Finish all independent implementation even if external credentials or hosting are unavailable; explicitly mark blocked external tests and disable unsupported production features. Do not deliver only a plan, mock app, empty scaffold, fake logs, or a promise to complete later. Functional correctness, user control, privacy, affordable operation, and a single usable consumer app take precedence over extra features or decorative UI.
