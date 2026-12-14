# RevaBridge V2 Relay, CLI, AI Client & MCP Adapter

Single-owner authenticated relay and protocol v1 adapters for RevaBridge V2.

## Architecture & Trust Model

- Outbound-only phone connectivity: the Android app (`connected` flavor) polls the relay over HTTPS only while opted in and in the foreground.
- Role-separated Bearer credentials:
  - `RELAY_ADMIN_SECRET`: generates one-time pairing codes (`POST /v1/pairing-codes`) and revokes devices (`POST /v1/devices/:id/revoke`).
  - `RELAY_CONTROLLER_SECRET`: lists devices, enqueues jobs, reads job status, and cancels jobs.
  - Device token: issued once at pairing (`>= 256` bits entropy), stored SHA-256 hashed on the server and encrypted in Android Keystore (`AES/GCM`) on the phone, scoped to a single `deviceId`, expiring in 24h.
- At-most-once execution lease: `QUEUED -> LEASED -> SUCCEEDED | FAILED | DENIED | CANCELLED | EXPIRED`. Expired leases never auto-requeue.
- All completed job payloads are explicitly tagged `resultOrigin: "device_returned"` and are bounded (`16 KiB` payload cap, `512` char extracted string cap).

## Setup

```bash
cd relay
npm ci
cp .env.example .env
```

Generate strong secrets (>= 32 bytes) and export them (never commit `.env`):

```bash
export RELAY_ADMIN_SECRET="$(node -e "console.log(require('crypto').randomBytes(32).toString('hex'))")"
export RELAY_CONTROLLER_SECRET="$(node -e "console.log(require('crypto').randomBytes(32).toString('hex'))")"
export SQLITE_PATH="./data/revabridge.sqlite"
npm run build
npm start
```

By default, the relay binds to `127.0.0.1:8443` without TLS. **Place a trusted TLS reverse proxy (e.g., Caddy, nginx, or a locally trusted mkcert certificate proxy) in front of the relay before connecting a physical Android device.** The Android app rejects cleartext HTTP and untrusted TLS certificates.

## CLI Controller

```bash
# 1. Mint one-time 5-minute pairing code
npm run cli -- pair-code

# 2. After pairing the phone, list devices to obtain deviceId
npm run cli -- devices

# 3. Run the bundled diagnostic test (requires phone foreground + Session ON + Allow once)
npm run cli -- run-test --device <DEVICE_ID>

# 4. Fixture commands
npm run cli -- open-fixture --device <DEVICE_ID>
npm run cli -- click-fixture --device <DEVICE_ID> --target increment
npm run cli -- fill-fixture --device <DEVICE_ID> --text "hello revabridge"
npm run cli -- read-fixture --device <DEVICE_ID> --field counter
npm run cli -- open-public-demo --device <DEVICE_ID>

# 5. Revoke device token & cancel queued/leased jobs
npm run cli -- revoke --device <DEVICE_ID>
```

## Optional OpenAI API Client (`ai-test`)

- OpenAI API keys belong **only** on your computer/server (`OPENAI_API_KEY`), never in the Android APK.
- API usage bills separately from ChatGPT Plus; no API call runs without explicit invocation.

Deterministic no-key orchestration check:
```bash
REVABRIDGE_TARGET_DEVICE_ID=<DEVICE_ID> npm run ai-test -- --dry-run
```

Live OpenAI API test (requires `OPENAI_API_KEY` and paired foreground phone):
```bash
OPENAI_API_KEY=... OPENAI_MODEL=gpt-4o-mini REVABRIDGE_TARGET_DEVICE_ID=<DEVICE_ID> npm run ai-test
```

## MCP Adapter (`/mcp`) & ChatGPT Compatibility

The Streamable HTTP `/mcp` endpoint wraps `RelayJobService` directly (`revabridge_run_test`, `revabridge_open_fixture`, `revabridge_read_fixture`, `revabridge_click_fixture`, `revabridge_fill_fixture`, `revabridge_open_public_demo`).

- **Local developer MCP testing:** Set `MCP_LOCAL_DEV_BEARER_ENABLED=true`, `MCP_LOCAL_DEV_BEARER_TOKEN=<secret>`, and `MCP_LOCAL_DEV_DEVICE_ID=<id>` for local SDK/Inspector tests only. This is NOT OAuth interoperability evidence.
- **Remote OAuth 2.1 / OIDC mode:** Keep `MCP_PUBLIC_ENABLED=false` until configured with `MCP_OIDC_ISSUER`, `MCP_OIDC_AUDIENCE`, `MCP_OIDC_JWKS_URI`, `MCP_REQUIRED_SCOPE`, `MCP_AUTHORIZED_SUBJECT`, and `MCP_AUTHORIZED_DEVICE_ID`, plus a remote HTTPS endpoint.
- **ChatGPT Plan & Mobile Limitation (verified 2026-12-14):** Custom remote MCP connectors with full support require ChatGPT web on Business, Enterprise, or Edu workspaces. Consumer ChatGPT Plus and direct mobile app MCP connector creation are not supported for arbitrary custom servers.
