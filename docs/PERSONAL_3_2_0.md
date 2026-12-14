# Personal 3.2.0 — consolidated device candidate

## Included in source
- Existing verified 3.1.1 local diagnostic, fixture and fixed public demo preserved; 3.1.2 share and clipboard import included.
- Separate local planVersion 1 envelope for 1–8 validated legacy commands, max five page loads, unique IDs, 32 KiB, 120s total deadline. Each step uses existing one-time approval. Stop at first error, denial, expiry or background. No automatic retries. Partial results explicitly reported.
- Built-in deterministic diagnostic, fixture read/check and fixed public read templates. Read-only templates can be saved/deleted locally and manually rerun with fresh IDs; compare last bounded actual value. No arbitrary URLs, JS, login, other-app control or background scheduler.
- ChatGPT instructions can generate plans; whole-plan result can be copied or shared. Android Sharesheet availability depends on sender/receiver; clipboard fallback. No claim of automatic direct ChatGPT communication.
- Package preserved; version 3.2.0/code 7. Dedicated stable signing key still owner-configured. No automatic migration across unmatched signing certificates.

## One consolidated phone acceptance run (after green CI)
1. Check version/code and signature before upgrade; don't delete existing data without backup.
2. Airplane mode diagnostic ten runs; native and WebView codes match; fixture reset, increment three times, fill and read back. Test on two phones.
3. Share valid single JSON from another app (cold/warm), clipboard import, invalid/trailing/oversize/unsupported input, confirm no execution on receipt.
4. Stage fixture check template; approve each step. Final counter is 1 after reset+increment. Verify result contains every actual request ID and output. Deny step 2; subsequent steps absent. Repeat with Stop, approval expiry, actual app background and rotation; no automatic resume or replay.
5. Save fixture heading/public read; run twice with fresh IDs; compare actual result; restart app, saved templates retained. Remove template and verify observation deleted. Mutating workflow cannot be saved.
6. Public read fixed example.com manually with internet, then offline honest error. Site availability is not guaranteed and example.com should not be used for monitoring.
7. Verify result copy/share, history export, dark/light, large fonts, keyboard and rotation. Try direct Android share into ChatGPT only if supported on installed client.
8. Verify no automatic network on local path; no arbitrary site, external JS, permissions or hidden execution. Check legacy controller/relay independently if desired.

## Not included / blocked
Direct ChatGPT Android integration cannot be delivered solely by an APK; requires a supported integration/client and endpoint or a separate model provider API. No paid service provisioned. Arbitrary public origins and third-party form automation are not enabled: existing security contract requires vetted sites and enforceable navigation/egress. Cloud, subscription, billing, publication and schedules explicitly out of scope. Device UI and live integration not verified by unit tests. Source commit is not proof of build/device success.
