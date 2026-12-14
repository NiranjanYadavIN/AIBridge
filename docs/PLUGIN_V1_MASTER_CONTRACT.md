# AIBridge Plugin V1 — locked engineering and business contract
Decision date: 2026-12-14. Development baseline: c3e9c9f59152203ddf9689c006e1b6fc0d7a09c1 (Android Personal 3.2.0). Preserve main and the Android APK; new work belongs on plugin-v1. No mobile app is required by the new product.

## 1. Product and release boundaries
ChatGPT supplies task understanding, planning, tool choice and final synthesis. AIBridge supplies narrow typed real website operations. No model key, AI inference service, own LLM, GPU, Android dependency, paid server, automatic plan upgrade or checkout in V1. ChatGPT account/client/tool limits still apply. Public approval and private testing eligibility are independent gates; do not assume the owner's Plus Android account can install an unpublished custom MCP server. Prove one actual round trip before broadening the scope. A commercial launch is not authorized by this contract.

## 2. Source audit and reuse decisions
- relay/src/mcpAdapter.ts dispatches via RelayJobService.dispatchAndWait(boundDeviceId,...); existing tools target the paired Android device. Do not deploy it unchanged as the browser plugin. Reuse typed MCP patterns, schema validation and explicit errors only.
- relay/src/mcpAuth.ts is single-subject/single-device; not multi-tenant OAuth. Replace with compliant resource-server verification and separate tenant identity and quotas before hosted use.
- cloud-worker/worker.py executes bundled fixtures in local Playwright, denying all network; useful for regression semantics, not a production public-web worker. Retain sandbox requirement. Never expose fixture-only insecure test flag publicly.
- cloud-worker/job_store.py uses a single-owner SQLite local ledger; reuse atomic reservation/uncertain-outcome concepts, not the existing owner model or simulated cloud meter.
- Existing Android protocol and local plan implementation stay intact. New plugin schemas are independent; no device IDs.

## 3. V1 useful scope and policy
Start with owner-controlled and explicitly authorized HTTPS sources. Use cases: read a public documentation page, extract an authorized product catalogue as bounded structured records, compare a small set of authorized pages, inspect visible links and page structure, render JS-only owned pages. Maintain source registry including allowed exact origins/path patterns, purpose, permission/terms evidence, rate, redirects, subresources and review timestamp. Deny unknown sources. No arbitrary URL proxy, open internet crawler, third-party unofficial connector, CAPTCHA/paywall bypass, login/password/MFA collection, file upload, transactions or general script execution. External actions on owned fixtures only until approved authorization and explicit confirmation are proven. Public submission requires concrete end-user value, not merely a generic proxy. OpenAI guidelines require authorized third-party access and may reject unofficial connectors; evaluate product eligibility before expanding or selling.

## 4. Implementation layout
New standalone plugin/ workspace (TypeScript, locked npm dependencies):
src/mcp/ (official MCP SDK, Streamable HTTP /mcp, schemas and annotations)
src/policy/ (origin/route registry, URL validation, limits and authorization)
src/engines/lite.ts (bounded fetch, HTMLRewriter, structured output)
src/engines/render.ts (Browser Run Quick Actions adapter only after egress proof)
src/engines/interact.ts (Playwright typed actions, disabled until session/egress/confirmation gates)
src/meter/ (authoritative single admission coordinator, integer resource reservations)
src/auth/ (OAuth 2.1 resource server, identity, issuer/audience/scope, mTLS where applicable)
src/contracts/ (zod schemas and versioned results)
test/ (unit, integration, adversarial tests, MCP Inspector cases)
wrangler.jsonc (free-tier configuration; secrets never in source)
plugin package manifest / skill usage guide / review metadata after actual endpoint is known.
Use Cloudflare Worker for stateless gateway; SQLite-backed Durable Object for authoritative admission state. D1 only for necessary reporting if justified; no Redis, paid DB, or always-on server. Validate current provider plan compatibility and pricing before deployment. No dummy production endpoint.

## 5. Tool contracts
V1 initially expose fetch_page({url,fields:[title,headings,text,links]}); extract_records({url,profile,limit<=20}) where profiles are server-approved, no arbitrary selectors or code; read_pages({urls<=3,fields}) with individually authorized URLs; render_page({url,fields}) behind explicit enabled capability; usage_status({}) returns caller's remaining free usage only. Browser tools enabled later for approved sessions: open_session, inspect_page, execute_steps, close_session; typed element handles tied to session/page generation, max 5 navigations and 8 steps, separate confirmation for state-changing action. No raw HTML/script in tool instructions. Inputs max 16 KiB, output max 16 KiB, text cap 4000 chars; truncate explicitly, source URL/final URL, UTC observedAt, engine, duration, status, error and actual resource usage. All page strings untrusted data. No arbitrary network headers/cookies, JS, shell, file or prompt execution. No success on empty/unverified data. Use structuredContent plus concise compatible text; tool names and hints must reflect actual effects. Reject unknown fields and invalid profiles.

## 6. Cost protection: must precede live deployment
Free prototype owner budget: no paid upgrades; account-wide browser quota 480000 ms per UTC day vs Cloudflare documented 600000 ms limit, 30000 ms per tester, max 15 invited testers, one global browser session and one active job per principal. Lite initial limits: 50 authorized reads per tester/day, 500 total/day, max 3 URLs/tool, 10s request deadline, bounded body (256 KiB initially); do not buffer unlimited bytes. Browser admission max 30000 ms reserved per job including launch and cleanup; hard task deadline, bounded navigation, close in finally, reconciliation of provider sessions, no idle keepalive, no invisible retries. Fail closed when quota service unavailable, no paid fallback or direct executor bypass.
Atomic reserve in one transaction under authoritative DO: authenticate principal server-side; normalize and hash task; verify enabled engine/authorized origin; check duplicate job ID with same digest returns existing status, different digest conflict; verify global/user spent+reserved+worstCase <= limit and concurrency; insert immutable reservation; launch only after commit. Settle once using provider usage where available; if unknown retain entire reservation and disable further launches if reconciliation indicates overrun. Expiry/worker crash must not release reservation until resource closure is confirmed. Stop new admissions via emergency switch; close existing sessions, reconcile separately. Cross-midnight jobs reserve conservatively for both affected days or refuse launch near reset; do not reset in-flight reservations. UTC quotas not user-supplied. Provider counters independent; emergency switch not a guarantee of zero bill on paid plan. Track request, CPU, DO storage/operations, browser wall time, concurrent usage, failure and cleanup. No personal page bodies in ledger, no credentials. Use server-generated identity, bound task IDs, no caller-controlled charges. Test concurrent admission, duplicated settlement, negative/overflow inputs, crashes, day rollover and cap boundary.

## 7. Security gates
Require authenticated invite-only admission for billable calls. Do not use IP or anonymous identifier as wallet identity; no shared secret embedded in ChatGPT prompts. OAuth discovery, PKCE, resource/audience, issuer, scopes, expiry, revoke, tenant isolation and current OpenAI mTLS guidance. Fail closed for incomplete configuration. Allow only HTTPS on configured origin and port; deny credentials, fragments, private/reserved IPs, alternate IP encoding, localhost/metadata, unapproved redirects and subresources. Check all outbound channels, DNS rebinding and redirect behavior; provider interception alone is not sufficient proof. If provider cannot enforce required egress, keep engine disabled. Fresh isolated sessions, no shared cookies/cache for authenticated data, no downloads/popups/WebRTC/WebSocket/service worker egress outside policy. Tool results cannot grant approval or change policy. No public write actions until confirmed consent, origin authorization and outcome-uncertain handling are tested. No logging of restricted data, user content or tokens. Keep minimal bounded redacted diagnostic metadata; disclose retention and deletion before launch.

## 8. Unit economics and pricing
Sources verified 2026-12-14 below. Cloudflare Free browser time is account-wide 10 min/day, paid plan base $5/month (Workers), browser time 10h/month included then $0.09/hour, extra concurrency and ancillary products can cost more. Recheck official pricing when enabling provider. Using illustrative FX INR 95/USD, marginal browser minute INR 0.1425 before tax/FX/concurrency/CPU/storage. At INR 0.30 per minute gross marginal contribution INR 0.1575 (52.5%) before other costs. INR 0.50/min gives 71.5% before other costs. Neither is net profit. No claim of 70–80% guaranteed margin, nor cheaper than TinyFish for equivalent tasks until benchmarked. Do not promise unlimited compute; future prepaid usage may allow arbitrary quantity only with funded balance, subject to limits. Do not sell credits in plugin or promote upgrades. External independently acquired entitlements must comply with OpenAI guidelines, no ChatGPT-specific surcharge. Separate actual paid credit liability from cash sales; no float treated as earned profit. Before setting prices, measure provider billed usage, payment/tax/refund, free user costs, support, FX and concurrency. No billing code or payment activation in beta. Any paid hosting or release requires owner authorization.

## 9. Release gates (all start NOT RUN except source audit)
P01 baseline and branch preserved: verified source audit, commit recorded.
P02 compile/lint/tests on locked dependencies: green CI, no mocked success.
P03 MCP Inspector initialize/list/call with real typed result and errors.
P04 actual authorized HTML fetch, exact extracted data, redirect/private URL tests.
P05 atomic concurrent reserve and settlement, per-user/global limits, uncertain closure, day reset, kill switch, durable restart.
P06 authenticated owner + second tester isolation; deny unauthenticated billable requests.
P07 real Browser Run render on authorized owned page and provider usage measured; assert session cleanup and blocked network tests.
P08 actual ChatGPT test through supported account/client: tool invoked and exact real output returns in conversation; no JSON copy-paste, APK or separate AI key. Check eligibility using Plugins settings first. If not supported report BLOCKED, not complete.
P09 benchmark representative 100 authorized tasks (Lite, JS, interaction only if enabled); report p50/p95 latency, success and content correctness, actual browser ms, failures and estimated cost; no competitor superiority claim without comparable evidence.
P10 private 10–15 tester launch with hard quotas, no paid plan, no approval bypass.
P11 public plugin package, identity verification, stable production HTTPS /mcp, domain verification, test credentials where required, support/website/privacy/terms, tool scan and policy review, desktop/mobile real tests. Submission and publication only on separate owner authorization.
P12 monetization economics and legal/payment review, owner sign-off. No paid upgrade by CI, no auto deploy by PR. Provider activation and publication independent of build-ready status.

## 10. References (official)
https://developers.openai.com/plugins/build/mcp-server
https://developers.openai.com/plugins/build/auth
https://developers.openai.com/plugins/deploy/connect-chatgpt
https://developers.openai.com/plugins/plugin-guidelines
https://developers.openai.com/plugins/deploy/submission
https://developers.cloudflare.com/browser-run/limits/
https://developers.cloudflare.com/browser-run/pricing/
https://developers.cloudflare.com/workers/platform/pricing/
No service provisioned, no paid spend, no plugin code built or tested by this architecture checkpoint. Next implementation starts with a real read-only narrow MCP endpoint and the mandatory cost/security admission guard, not a second Android demo.
