# RevaBridge V2 Owner Runbook

## 1. Back Up & Install APKs on Physical Device

Your existing `RevaBrowser-PoC-v1.0.0-debug.apk` and `RevaBrowser-PoC-v1.0.0-source.zip` are untouched in the workspace root. All V2 debug APKs use the exact same signing key SHA-256 (`69:1F:52:E4:...`), so `connected` upgrades v1.0.0 in place.

- **Primary upgrade (supports offline diagnostics, local controller, AND opt-in relay):**
  Install `artifacts/RevaBridge-v2.0.0-connected-debug.apk`.
- **Strict no-network alternative (no `INTERNET` permission in manifest):**
  `artifacts/RevaBridge-v2.0.0-offline-debug.apk` (shares `com.revamine.revabrowser.poc` ID — install on a separate device or uninstall the other variant first; never downgrade).
- **Separate local test controller app:**
  Install `artifacts/RevaBridge-Controller-v2.0.0-debug.apk` (`com.revamine.revabridge.controller`, app label `RevaCtrl`).

### Quick Offline Verification on Phone
1. Enable Airplane Mode on the phone.
2. Open **RevaBridge**, tap **Run test**, and confirm `RevaBrowser Test` and a fresh 8-character `[A-Z0-9]` code appear in the native result card.
3. Open the **Automation** tab, tap **Open fixture**, **Increment**, **Fill input**, and **Reset** to verify DOM updates in both the WebView and native card.

## 2. Offline Two-App Controller Test (No Internet Required)

1. Open **RevaBridge** -> **Connection** tab and turn **External Session (15 min)** ON.
2. Open **RevaCtrl** (`RevaBridge Local Controller`).
3. Tap **RUN_TEST** (or **Open fixture**, **Increment**, **Fill fixture**, **Read**, **Reset**).
4. RevaBridge comes to the foreground and displays the native approval sheet showing `Source: Controller`, action, and request ID.
5. Tap **Allow once** -> verify **RevaCtrl** shows `Status: SUCCEEDED`, `ID Match`, and the exact live code/result JSON.
6. Repeat and tap **Deny** -> confirm **RevaCtrl** receives `DENIED` / `USER_DENIED` with zero DOM change.

## 3. Connected Relay Setup & CLI Verification

The relay listens on `127.0.0.1:8443` by default. For a real phone connection, terminate TLS in front of port `8443` with a trusted HTTPS certificate (e.g., Caddy or an owned domain with valid TLS).

```bash
cd relay
npm ci
npm run build

export RELAY_ADMIN_SECRET="$(node -e "console.log(require('crypto').randomBytes(32).toString('hex'))")"
export RELAY_CONTROLLER_SECRET="$(node -e "console.log(require('crypto').randomBytes(32).toString('hex'))")"
export SQLITE_PATH="./data/revabridge.sqlite"

# Terminal 1: Start relay
npm start

# Terminal 2: Mint one-time 5-minute pairing code
npm run cli -- pair-code --relay http://127.0.0.1:8443
```

On the phone (**RevaBridge** connected build):
1. Open **Connection**, enter your relay's **HTTPS** origin (e.g., `https://relay.yourdomain.example`), paste the one-time `pairingSecret`, tap **Pair with relay**, and confirm the origin dialog.
2. Toggle **External Session** ON and **Foreground Relay Polling** ON.
3. From Terminal 2, discover your `deviceId` and run a real command:
```bash
npm run cli -- devices --relay http://127.0.0.1:8443
npm run cli -- run-test --device <DEVICE_ID> --relay http://127.0.0.1:8443
```
4. Approve on the phone; compare the CLI output `requestId` and `code` with RevaBridge's **Activity** tab.
5. Tap **Stop & revoke credentials** on the phone (or run `npm run cli -- revoke --device <DEVICE_ID>`) and verify no further queued/remote jobs run.

## 4. Optional OpenAI API Test (Requires Paid API Key)

OpenAI API billing is separate from ChatGPT Plus; no API call runs automatically.

```bash
# Deterministic no-key orchestration check (does not call OpenAI):
REVABRIDGE_TARGET_DEVICE_ID=<DEVICE_ID> npm run ai-test -- --dry-run

# Real OpenAI Responses API test (developer machine only, key never in APK):
OPENAI_API_KEY="sk-..." OPENAI_MODEL="gpt-4o-mini" \
  REVABRIDGE_TARGET_DEVICE_ID=<DEVICE_ID> \
  REVABRIDGE_RELAY_URL="http://127.0.0.1:8443" \
  npm run ai-test
```

## 5. ChatGPT Custom MCP Connector Prerequisites & Current Limitations

- **Verified limitation (2026-12-14):** Custom remote MCP connectors with full authorization support require **ChatGPT web on Business, Enterprise, or Edu** workspaces. Consumer **ChatGPT Plus** and direct mobile app MCP server creation are not supported.
- To connect from a supported workspace, expose `/mcp` over HTTPS with a configured OAuth 2.1/OIDC provider (`MCP_PUBLIC_ENABLED=true`, `MCP_OIDC_ISSUER`, `MCP_OIDC_AUDIENCE`, `MCP_OIDC_JWKS_URI`, `MCP_REQUIRED_SCOPE`, `MCP_AUTHORIZED_SUBJECT`, `MCP_AUTHORIZED_DEVICE_ID`).
