import assert from 'node:assert/strict';
import http from 'node:http';
import test from 'node:test';
import { createRelayApp } from '../src/app.js';
import { parseCliArgs, runCliCommand } from '../src/cli.js';
import { RelayStore } from '../src/db.js';

const ADMIN_SECRET = 'admin_secret_0123456789abcdef0123456789abcdef';
const CONTROLLER_SECRET = 'controller_secret_fedcba9876543210fedcba98765432';

test('CLI refuses secrets on command line arguments', () => {
  assert.throws(
    () => parseCliArgs(['run-test', '--device', 'dev_1', '--secret', 'leaked']),
    /Refusing --secret on command line/,
  );
  assert.throws(
    () => parseCliArgs(['devices', '--token', 'leaked']),
    /Refusing --token on command line/,
  );
});

test('CLI executes pair-code, devices, run-test, and exits nonzero on denied command', async () => {
  const store = new RelayStore(':memory:');
  const { app } = createRelayApp({
    store,
    auth: { adminSecret: ADMIN_SECRET, controllerSecret: CONTROLLER_SECRET },
    mcpConfig: {
      publicEnabled: false,
      issuer: '',
      audience: '',
      jwksUri: '',
      requiredScope: 'revabridge:execute',
      authorizedSubject: '',
      authorizedDeviceId: '',
      localDevBearerEnabled: false,
      localDevBearerToken: '',
      localDevDeviceId: '',
    },
  });

  const server = http.createServer(app);
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', () => resolve()));
  const addr = server.address();
  assert.ok(addr && typeof addr !== 'string');
  const baseUrl = `http://127.0.0.1:${addr.port}`;

  const oldAdmin = process.env.RELAY_ADMIN_SECRET;
  const oldCtrl = process.env.RELAY_CONTROLLER_SECRET;
  process.env.RELAY_ADMIN_SECRET = ADMIN_SECRET;
  process.env.RELAY_CONTROLLER_SECRET = CONTROLLER_SECRET;

  const p = store.createPairingCode();
  const paired = store.pairDevice(p.pairingSecret);
  assert.equal(paired.ok, true);
  if (!paired.ok) return;

  let denyNext = false;
  let stop = false;
  const fakeDeviceLoop = (async () => {
    while (!stop) {
      try {
        const res = await fetch(`${baseUrl}/v1/devices/${paired.deviceId}/jobs/next`, {
          headers: { Authorization: `Bearer ${paired.deviceToken}` },
        });
        if (res.status === 200) {
          const payload = (await res.json()) as {
            leaseId: string;
            job: { requestId: string; action: string };
          };
          await fetch(
            `${baseUrl}/v1/devices/${paired.deviceId}/jobs/${payload.job.requestId}/complete`,
            {
              method: 'POST',
              headers: {
                Authorization: `Bearer ${paired.deviceToken}`,
                'Content-Type': 'application/json',
              },
              body: JSON.stringify({
                leaseId: payload.leaseId,
                response: denyNext
                  ? {
                      protocolVersion: 1,
                      requestId: payload.job.requestId,
                      action: payload.job.action,
                      status: 'DENIED',
                      startedAt: '2026-12-14T04:00:00Z',
                      finishedAt: '2026-12-14T04:00:01Z',
                      durationMs: 100,
                      result: null,
                      error: { code: 'USER_DENIED', message: 'Owner denied on device.' },
                    }
                  : {
                      protocolVersion: 1,
                      requestId: payload.job.requestId,
                      action: payload.job.action,
                      status: 'SUCCEEDED',
                      startedAt: '2026-12-14T04:00:00Z',
                      finishedAt: '2026-12-14T04:00:01Z',
                      durationMs: 100,
                      result: { title: 'RevaBrowser Test', code: 'CLI12345' },
                      error: null,
                    },
              }),
            },
          );
        }
      } catch {
        // ignore shutdown
      }
      await new Promise((r) => setTimeout(r, 30));
    }
  })();

  try {
    const codeExit = await runCliCommand(['pair-code', '--relay', baseUrl]);
    assert.equal(codeExit, 0);

    const devExit = await runCliCommand(['devices', '--relay', baseUrl]);
    assert.equal(devExit, 0);

    const runExit = await runCliCommand([
      'run-test',
      '--device',
      paired.deviceId,
      '--relay',
      baseUrl,
      '--poll-ms',
      '40',
    ]);
    assert.equal(runExit, 0);

    denyNext = true;
    const deniedExit = await runCliCommand([
      'open-public-demo',
      '--device',
      paired.deviceId,
      '--relay',
      baseUrl,
      '--poll-ms',
      '40',
    ]);
    assert.equal(deniedExit, 1);
  } finally {
    stop = true;
    await fakeDeviceLoop;
    if (oldAdmin === undefined) delete process.env.RELAY_ADMIN_SECRET;
    else process.env.RELAY_ADMIN_SECRET = oldAdmin;
    if (oldCtrl === undefined) delete process.env.RELAY_CONTROLLER_SECRET;
    else process.env.RELAY_CONTROLLER_SECRET = oldCtrl;
    await new Promise<void>((resolve) => server.close(() => resolve()));
    store.close();
  }
});
