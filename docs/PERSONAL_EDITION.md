# AIBridge Personal 3.1.0 — owner handoff

## Scope
This revision starts from the actual V3 partial source checkpoint and retains the V2 local WebView, fixture, controller and authenticated relay/MCP protocol. Cloud code is retained as an inactive development component; no cloud runtime, subscription, billing, publishing, or paid API service is enabled. The target is a private 10–15 person trial, not a public release. No shared relay credentials between testers.

## Build from GitHub
Use a private repository. Extract the ZIP at repository root (including hidden `.github` files); commit and push. In Actions select **AIBridge Personal Android**, Run workflow. It also triggers on relevant main/master changes. Wait for the actual successful workflow; download `AIBridge-Personal-APK` from Artifacts, extract the APK, and verify its SHA-256 against the enclosed file. `Android-verification` contains reports and the build log. The workflow is written but has NOT been run on GitHub in this session.

Application ID: `com.revamine.revabrowser.poc`, versionName 3.1.0, versionCode 4. It preserves existing Gradle AGP 9.1.1 / Gradle 9.3.1 / compile SDK 36.1 / target 36. JDK 17 on runner. Unused Firebase/google services/KSP/secrets plugins removed. One primary connected debug APK; controller and offline flavor remain internal.

Signing: provide the actual previous debug keystore (if accessible) as the private repository Actions secret `AIBRIDGE_DEBUG_KEYSTORE_B64`, base64 encoding its bytes, with the original alias `androiddebugkey` and passwords `android` as used by V2. Never commit the key or send it in chat. If absent, the runner's generated debug key is used and update compatibility is NOT guaranteed, including between CI runs. For repeated private builds use one stable dedicated debug key in the secret. Compare signature fingerprints against the prior APK before installing. If install reports signature mismatch, don't uninstall your working V2 until you have a backup and choose to migrate. A generated new key cannot match an old signing key. No release signing or Play upload is configured by this workflow.

## Use with ChatGPT (manual, no API key or relay required)
1. Install the actual CI-built APK. On Diagnostic press Run test first; confirm fresh matching codes offline.
2. Tap **Use with ChatGPT** to open Automation. Tap **Copy ChatGPT instructions** and paste into your ChatGPT conversation, then add `Run the local diagnostic and give me the command`.
3. Copy the one JSON object returned by the chat, paste into Command JSON, press Review & run. Check the source/action/target and tap Allow once. Stay in the app until the actual response arrives. The app does not silently run commands from the clipboard.
4. Tap Copy result and paste the actual JSON back into ChatGPT. Share result opens Android's chooser only on explicit tap. The app does not claim ChatGPT received it until you actually paste/share it. Inspect data before sending it. Keep secrets out of both commands and responses.
5. Supported actions: RUN_TEST, OPEN_FIXTURE, READ_FIXTURE, CLICK_FIXTURE, FILL_FIXTURE and connected-only OPEN_PUBLIC_DEMO (fixed example.com read). The fixture must be open before read/click/fill. Arbitrary sites, arbitrary JavaScript, device-wide controls, authenticated websites and hidden execution are unsupported. No paid API usage is needed for this manual workflow.

Example diagnostic command (generate a fresh UUID for each new run):
```json
{"protocolVersion":1,"requestId":"f79fecec-8ec3-4eb4-869c-c98fb4d221c1","action":"RUN_TEST","args":{}}
```

## Private relay/MCP (optional and not live)
Existing `relay/` is a single-owner service with role-separated secrets. Do not expose it to 15 testers as a shared multi-tenant service. Each owner would need an independently isolated relay and own credentials; the manual path above requires none. Read `relay/README.md` for npm ci, test, startup, pairing and CLI. The optional GitHub workflow runs relay tests without exposing a service. Public OAuth/MCP stays disabled until actual supported client, configuration and authorization are verified. No remote endpoint was provisioned. No direct mobile ChatGPT call has been proven. Personal Site-hosted plugins cannot currently be directly shared by invitation/link with other users according to OpenAI Help Center: https://help.openai.com/en/articles/20001547-hosting-a-plugin-with-chatgpt-sites . Direct custom MCP is web-only for eligible workspaces: https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt . A site-hosted personal plugin is an optional separate experiment, not the tested path.

## Required before distributing even a private APK
- CI actual green compilation, unit tests, lint, package/assets/signer verification.
- Actual phone: diagnostic 10 reloads, paste command + allow once + correct result; deny and expiry; background/Stop cancels, no stale results; fixture open/reset/increment/read/fill/read; invalid JSON, trailing data and unsupported action rejected; result copy/share; rotation/relaunch; public demo fails closed when unavailable. Retest V2 controller separately if used. Test on at least two Android devices. No real third-party automation beyond fixed demo.
- Android source changes have not been compiled in this environment; device, live relay, MCP and ChatGPT plugin tests NOT RUN. Do not call this a ready-to-install APK before CI and phone verification. No costs incurred.
