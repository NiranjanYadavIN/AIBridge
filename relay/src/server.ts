import { createRelayApp } from './app.js';
import { RelayStore } from './db.js';

function requireSecret(name: string): string {
  const val = process.env[name]?.trim() ?? '';
  if (val.length < 32) {
    throw new Error(
      `Missing or weak ${name} (must be >= 32 characters). Generate with: node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"`,
    );
  }
  return val;
}

const port = Number(process.env.PORT || '8443');
const host = process.env.HOST?.trim() || '127.0.0.1';
const sqlitePath = process.env.SQLITE_PATH?.trim() || './data/revabridge.sqlite';

const adminSecret = requireSecret('RELAY_ADMIN_SECRET');
const controllerSecret = requireSecret('RELAY_CONTROLLER_SECRET');

const store = new RelayStore(sqlitePath);

const { app } = createRelayApp({
  store,
  auth: {
    adminSecret,
    controllerSecret,
  },
  mcpConfig: {
    publicEnabled: process.env.MCP_PUBLIC_ENABLED === 'true',
    issuer: process.env.MCP_OIDC_ISSUER?.trim() ?? '',
    audience: process.env.MCP_OIDC_AUDIENCE?.trim() ?? '',
    jwksUri: process.env.MCP_OIDC_JWKS_URI?.trim() ?? '',
    requiredScope: process.env.MCP_REQUIRED_SCOPE?.trim() || 'revabridge:execute',
    authorizedSubject: process.env.MCP_AUTHORIZED_SUBJECT?.trim() ?? '',
    authorizedDeviceId: process.env.MCP_AUTHORIZED_DEVICE_ID?.trim() ?? '',
    localDevBearerEnabled: process.env.MCP_LOCAL_DEV_BEARER_ENABLED === 'true',
    localDevBearerToken: process.env.MCP_LOCAL_DEV_BEARER_TOKEN?.trim() ?? '',
    localDevDeviceId: process.env.MCP_LOCAL_DEV_DEVICE_ID?.trim() ?? '',
  },
});

const server = app.listen(port, host, () => {
  console.log(`RevaBridge Relay listening on http://${host}:${port} (place behind HTTPS TLS proxy for device pairing)`);
});

process.on('SIGTERM', () => {
  server.close(() => {
    store.close();
    process.exit(0);
  });
});

process.on('SIGINT', () => {
  server.close(() => {
    store.close();
    process.exit(0);
  });
});
