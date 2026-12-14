import assert from 'node:assert/strict';
import http from 'node:http';
import test from 'node:test';
import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js';
import { exportJWK, generateKeyPair, SignJWT } from 'jose';
import { createRelayApp } from '../src/app.js';
import { RelayStore } from '../src/db.js';
import { McpOidcConfig } from '../src/mcpAuth.js';

const ADMIN_SECRET = 'admin_secret_0123456789abcdef0123456789abcdef';
const CONTROLLER_SECRET = 'controller_secret_fedcba9876543210fedcba98765432';
const LOCAL_DEV_MCP_TOKEN = 'mcp_local_dev_token_9876543210abcdef9876543210';

function startFakeDeviceLoop(baseUrl: string, deviceId: string, deviceToken: string) {
  let stopped = false;
  const loopPromise = (async () => {
    while (!stopped) {
      try {
        const res = await fetch(`${baseUrl}/v1/devices/${deviceId}/jobs/next`, {
          headers: { Authorization: `Bearer ${deviceToken}` },
        });
        if (res.status === 200) {
          const payload = (await res.json()) as {
            leaseId: string;
            job: { requestId: string; action: string };
          };
          await fetch(
            `${baseUrl}/v1/devices/${deviceId}/jobs/${payload.job.requestId}/complete`,
            {
              method: 'POST',
              headers: {
                Authorization: `Bearer ${deviceToken}`,
                'Content-Type': 'application/json',
              },
              body: JSON.stringify({
                leaseId: payload.leaseId,
                response: {
                  protocolVersion: 1,
                  requestId: payload.job.requestId,
                  action: payload.job.action,
                  status: 'SUCCEEDED',
                  startedAt: '2026-12-14T04:00:00Z',
                  finishedAt: '2026-12-14T04:00:01Z',
                  durationMs: 250,
                  result:
                    payload.job.action === 'RUN_TEST'
                      ? { title: 'RevaBrowser Test', code: 'MCP7890Z' }
                      : { field: 'counter', value: '0' },
                  error: null,
                },
              }),
            },
          );
        }
      } catch {
        // ignore transient shutdown errors
      }
      await new Promise((r) => setTimeout(r, 40));
    }
  })();

  return async () => {
    stopped = true;
    await loopPromise;
  };
}

test('MCP Streamable HTTP discovers tools, enforces annotations, rejects unauthed/wrong token, and executes via fake device', async () => {
  const store = new RelayStore(':memory:');
  const code = store.createPairingCode();
  const paired = store.pairDevice(code.pairingSecret);
  assert.equal(paired.ok, true);
  if (!paired.ok) return;

  const mcpConfig: McpOidcConfig = {
    publicEnabled: false,
    issuer: '',
    audience: '',
    jwksUri: '',
    requiredScope: 'revabridge:execute',
    authorizedSubject: '',
    authorizedDeviceId: '',
    localDevBearerEnabled: true,
    localDevBearerToken: LOCAL_DEV_MCP_TOKEN,
    localDevDeviceId: paired.deviceId,
  };

  const { app } = createRelayApp({
    store,
    auth: { adminSecret: ADMIN_SECRET, controllerSecret: CONTROLLER_SECRET },
    mcpConfig,
  });

  const server = http.createServer(app);
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', () => resolve()));
  const addr = server.address();
  assert.ok(addr && typeof addr !== 'string');
  const baseUrl = `http://127.0.0.1:${addr.port}`;

  const stopFakeDevice = startFakeDeviceLoop(baseUrl, paired.deviceId, paired.deviceToken);
  try {
    // Unauthenticated & wrong token rejected 401
    const unauthed = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: '{}',
    });
    assert.equal(unauthed.status, 401);

    const wrongToken = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: {
        Authorization: 'Bearer wrong_token_value',
        'Content-Type': 'application/json',
      },
      body: '{}',
    });
    assert.equal(wrongToken.status, 401);

    // Authorized MCP SDK client discovers and invokes tools
    const client = new Client({ name: 'revabridge-test-mcp-client', version: '2.0.0' });
    const transport = new StreamableHTTPClientTransport(new URL(`${baseUrl}/mcp`), {
      requestInit: {
        headers: {
          Authorization: `Bearer ${LOCAL_DEV_MCP_TOKEN}`,
        },
      },
    });
    await client.connect(transport);

    const toolsRes = await client.listTools();
    const names = toolsRes.tools.map((t) => t.name);
    assert.deepEqual(
      names.sort(),
      [
        'revabridge_click_fixture',
        'revabridge_fill_fixture',
        'revabridge_open_fixture',
        'revabridge_open_public_demo',
        'revabridge_read_fixture',
        'revabridge_run_test',
      ].sort(),
    );

    const runTestTool = toolsRes.tools.find((t) => t.name === 'revabridge_run_test');
    const readFixtureTool = toolsRes.tools.find((t) => t.name === 'revabridge_read_fixture');
    assert.equal(runTestTool?.annotations?.readOnlyHint, false);
    assert.equal(readFixtureTool?.annotations?.readOnlyHint, true);

    const callRes = await client.callTool({ name: 'revabridge_run_test', arguments: {} });
    assert.equal(callRes.isError, false);
    const contentArr = callRes.content as Array<{ type: string; text: string }>;
    const textPart = contentArr[0];
    const parsed = JSON.parse(textPart.text) as { source: string; result: { code: string } };
    assert.equal(parsed.source, 'device_returned');
    assert.equal(parsed.result.code, 'MCP7890Z');

    await client.close();
  } finally {
    await stopFakeDevice();
    await new Promise<void>((resolve) => server.close(() => resolve()));
    store.close();
  }
});

test('MCP OIDC mode validates JWT issuer, audience, expiry, scope, and subject via local JWKS', async () => {
  const { publicKey, privateKey } = await generateKeyPair('RS256');
  const publicJwk = await exportJWK(publicKey);
  publicJwk.kid = 'test-key-1';
  publicJwk.use = 'sig';
  publicJwk.alg = 'RS256';

  const jwksServer = http.createServer((req, res) => {
    if (req.url === '/.well-known/jwks.json') {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ keys: [publicJwk] }));
      return;
    }
    res.writeHead(404).end();
  });
  await new Promise<void>((resolve) => jwksServer.listen(0, '127.0.0.1', () => resolve()));
  const jwksAddr = jwksServer.address();
  assert.ok(jwksAddr && typeof jwksAddr !== 'string');
  const issuer = `http://127.0.0.1:${jwksAddr.port}`;

  const store = new RelayStore(':memory:');
  const p = store.createPairingCode();
  const paired = store.pairDevice(p.pairingSecret);
  assert.equal(paired.ok, true);
  if (!paired.ok) return;

  const audience = 'https://mcp.revabridge.example/mcp';
  const { app } = createRelayApp({
    store,
    auth: { adminSecret: ADMIN_SECRET, controllerSecret: CONTROLLER_SECRET },
    mcpConfig: {
      publicEnabled: true,
      issuer,
      audience,
      jwksUri: `${issuer}/.well-known/jwks.json`,
      requiredScope: 'revabridge:execute',
      authorizedSubject: 'owner-user-123',
      authorizedDeviceId: paired.deviceId,
      localDevBearerEnabled: false,
      localDevBearerToken: '',
      localDevDeviceId: '',
    },
  });

  const relayServer = http.createServer(app);
  await new Promise<void>((resolve) => relayServer.listen(0, '127.0.0.1', () => resolve()));
  const relayAddr = relayServer.address();
  assert.ok(relayAddr && typeof relayAddr !== 'string');
  const baseUrl = `http://127.0.0.1:${relayAddr.port}`;

  try {
    // Expired JWT -> 401
    const expiredJwt = await new SignJWT({ scope: 'revabridge:execute' })
      .setProtectedHeader({ alg: 'RS256', kid: 'test-key-1' })
      .setIssuer(issuer)
      .setAudience(audience)
      .setSubject('owner-user-123')
      .setExpirationTime(Math.floor(Date.now() / 1000) - 60)
      .sign(privateKey);

    const r1 = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${expiredJwt}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    assert.equal(r1.status, 401);

    // Wrong audience -> 401
    const wrongAudJwt = await new SignJWT({ scope: 'revabridge:execute' })
      .setProtectedHeader({ alg: 'RS256', kid: 'test-key-1' })
      .setIssuer(issuer)
      .setAudience('https://wrong.example')
      .setSubject('owner-user-123')
      .setExpirationTime('2h')
      .sign(privateKey);

    const r2 = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${wrongAudJwt}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    assert.equal(r2.status, 401);

    // Missing scope -> 403
    const noScopeJwt = await new SignJWT({ scope: 'openid profile' })
      .setProtectedHeader({ alg: 'RS256', kid: 'test-key-1' })
      .setIssuer(issuer)
      .setAudience(audience)
      .setSubject('owner-user-123')
      .setExpirationTime('2h')
      .sign(privateKey);

    const r3 = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${noScopeJwt}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    assert.equal(r3.status, 403);

    // Wrong subject -> 403
    const wrongSubJwt = await new SignJWT({ scope: 'revabridge:execute' })
      .setProtectedHeader({ alg: 'RS256', kid: 'test-key-1' })
      .setIssuer(issuer)
      .setAudience(audience)
      .setSubject('other-user-999')
      .setExpirationTime('2h')
      .sign(privateKey);

    const r4 = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${wrongSubJwt}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    assert.equal(r4.status, 403);

    // Valid OIDC JWT works with MCP SDK client
    const validJwt = await new SignJWT({ scope: 'revabridge:execute' })
      .setProtectedHeader({ alg: 'RS256', kid: 'test-key-1' })
      .setIssuer(issuer)
      .setAudience(audience)
      .setSubject('owner-user-123')
      .setExpirationTime('2h')
      .sign(privateKey);

    const client = new Client({ name: 'oidc-test-client', version: '2.0.0' });
    const transport = new StreamableHTTPClientTransport(new URL(`${baseUrl}/mcp`), {
      requestInit: { headers: { Authorization: `Bearer ${validJwt}` } },
    });
    await client.connect(transport);
    const listed = await client.listTools();
    assert.equal(listed.tools.length, 6);
    await client.close();
  } finally {
    await new Promise<void>((resolve) => relayServer.close(() => resolve()));
    await new Promise<void>((resolve) => jwksServer.close(() => resolve()));
    store.close();
  }
});
