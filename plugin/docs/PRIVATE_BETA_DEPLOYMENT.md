# Private beta deployment gates

Current state: local source, Worker, browser fixture and security tests have passed in prior CI. Verify the latest commit before deploying. No hosted service or external authorization provider configured.

## 1. Production bundle
Run npm ci, npm run check and npm test in plugin/. CI also exercises the local Worker and Durable Object. The production Wrangler dry run validates bundling without publishing. Never deploy wrangler.test.jsonc.

## 2. Owner-approved hosting
Confirm Cloudflare Free plan and account-wide quotas. The first deployment must have execution, browser and admin disabled, with no browser binding, empty invites and empty source registry. Use an actual HTTPS Worker route only after owner authorization. Verify /health and preview pages. No payment or paid upgrade.

## 3. Identity provider
Select a standards-compatible authorization provider and register an OAuth client compatible with the current ChatGPT MCP authorization requirements. Verify discovery, authorization code with PKCE, redirect registration, short-lived signed JWT access tokens, audience bound to the actual MCP URL, issuer, JWKS, scope and revocation. Configure the existing resource server with these provider values and up to 15 invited subjects. Existing code is not an authorization server. Keep public registration disabled. Do not put credentials in GitHub source or chat.

## 4. Read-only pilot
Register one owner-controlled HTTPS page with documented authorization. Verify DNS, network boundaries and no redirects. After owner approval, enable execution and use MCP Inspector to check initialize, list tools, fetch_page and usage_status; check actual page content and quota changes. Test two invited users, expired and uninvited tokens, missing credentials and unauthorized sources. Connect the MCP endpoint to ChatGPT only through a supported account/client; record blockers if custom MCP connection is unavailable.

## 5. Browser and release
Do not enable the browser until provider API, all egress, session closure, wall time and actual billing are verified. Do not reset unresolved reservations. Interaction engine, user sign-in UX, final privacy/terms and support, deletion, operator MFA, abuse controls, actual provider reconciliation and paid credits/payment are still outstanding. No public submission or charging without owner approval.

Rollback: disable execution; preserve usage and reservations. Disable admin access. Revert deployment only if authorized. Never clear unresolved browser reservations as a substitute for provider confirmation.

## Production preflight
Run `node src/preflight.mjs` from plugin/. The checked-in configuration must remain inert. Use a separately reviewed deployment configuration for an owner-approved hosted pilot; do not commit live secrets or enable paid services. `inspectPilotEnv` only validates config shape and source registry; it cannot prove DNS safety, provider billing, real authentication or ChatGPT compatibility. Site sign-in and server-side session revocation are implemented locally; browser interactions remain fixture-only; billing remains sandbox-only.

## Hosted smoke test
After authorized deployment, set AIBRIDGE_BASE to the actual HTTPS origin and run `node scripts/deployment-smoke.mjs` for inert checks. For the read-only pilot set AIBRIDGE_SMOKE_MODE=read and inject an invited access token using a local secret environment variable AIBRIDGE_SMOKE_TOKEN, plus AIBRIDGE_FIXTURE_URL and AIBRIDGE_FIXTURE_TITLE for a known approved page. Never paste a token into chat or commit it. The probe checks denied anonymous/invalid tokens, exact resource metadata, MCP tools, denied targets and one read quota debit. It consumes one free read in read mode. Run separately as two invited users. Local CI exercises the actual production HTTP router and SDK transport with signed JWTs and injected test verifier/origin/storage; this is not live OAuth/JWKS/Cloudflare evidence. No deploy or paid activation is performed.
