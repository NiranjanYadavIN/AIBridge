# Private beta source security review
Scope: production Worker, identity/session routes, static fetch, quota ledger, and production configuration. Source review plus regression tests; not an independent penetration test or deployed audit.

## Implemented in this revision
- SEC-01: authenticated MCP requests previously had read quotas but no protocol-level request admission. Atomic fixed UTC-minute cap: 30 per invited principal, 120 global; 429 with Retry-After 60. A fixed window is not a sliding rate limiter. Unauthenticated traffic must still be controlled at the hosting edge.
- SEC-02: require canonical /mcp resource, issuer-origin JWKS, unique invitations and bounded scope token. This intentionally constrains provider choice to same-origin JWKS; validate provider compatibility before deployment.
- SEC-03: bind website login state and encrypted session to current issuer and client so configuration changes invalidate old sessions.
- SEC-04: enforce configured resource origin on production routes and no-store, frame denial and referrer protection on JSON responses.
- SEC-05: reject unexpectedly redirected/final URL fetch responses before extraction.
- SEC-06: static pages use own-property lookup; no inherited object fallback.

## Outstanding release gates
- P0: no Cloudflare account/route or live OAuth client; real provider, authorization-code exchange, ChatGPT custom MCP eligibility and two-user remote isolation not verified.
- P0: source URL allowlist is not full network egress enforcement; validate DNS resolution/rebinding, redirects, all browser traffic channels, provider time and actual closure before enabling external execution.
- P0: browser interactions are fixture-only; no production action tool, confirmation protocol or approved arbitrary third-party actions.
- P0: admin bearer token is a private development control, not MFA/operator identity. Protect admin routes with owner authentication, edge rate limiting and audit before exposure.
- P0: no payment gateway, actual settlement, paid-task authorization or refund reconciliation. Local billing sandbox has no production binding.
- P1: encrypted website state relies on the provider's single-use authorization code; local cookie logout does not revoke stolen sessions or provider SSO. Add server-side session revocation and replay protection before public use.
- P1: real edge limits, retention/deletion, dependency scanning, incident recovery, actual cost reconciliation and independent security verification.
- No automatic deployment, payment activation, public submission or enabling execution in this commit.

## Session hardening follow-up
Website login consumes encrypted OAuth state once in the Durable Object before token exchange; duplicate callbacks fail. One current website session per invited principal, at most 15 active sessions; login rotates the session, logout revokes it server-side, and expired records are pruned on mutation. Existing older session cookies require sign-in. This does not revoke provider SSO or MCP bearer tokens. Edge rate limiting and actual provider verification remain necessary.
