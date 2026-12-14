import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import http from 'node:http';
import test from 'node:test';
import { createRelayApp } from '../src/app.js';
import { RelayStore } from '../src/db.js';
import { CommandResponse } from '../src/protocol.js';

const ADMIN_SECRET = 'admin_secret_0123456789abcdef0123456789abcdef';
const CONTROLLER_SECRET = 'controller_secret_fedcba9876543210fedcba98765432';

async function startTestServer(nowFn?: () => number) {
  const store = new RelayStore(':memory:', nowFn);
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
    nowFn,
  });

  const server = http.createServer(app);
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', () => resolve()));
  const addr = server.address();
  assert.ok(addr && typeof addr !== 'string');
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  return {
    baseUrl,
    store,
    close: async () => {
      await new Promise<void>((resolve) => server.close(() => resolve()));
      store.close();
    },
  };
}

test('pairing secret is one-use, expires after 5 min, and rate limits brute force', async () => {
  let fakeNow = Date.parse('2026-12-14T04:00:00Z');
  const srv = await startTestServer(() => fakeNow);
  try {
    // Health endpoint exposes no sensitive fields
    const health = await fetch(`${srv.baseUrl}/healthz`).then((r) => r.json());
    assert.deepEqual(health, { ok: true, protocolVersion: 1 });

    // Create pairing code
    const codeRes = await fetch(`${srv.baseUrl}/v1/pairing-codes`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${ADMIN_SECRET}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    assert.equal(codeRes.status, 201);
    const { pairingSecret } = (await codeRes.json()) as { pairingSecret: string };

    // Pair first time succeeds
    const pair1 = await fetch(`${srv.baseUrl}/v1/devices/pair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairingSecret }),
    });
    assert.equal(pair1.status, 201);
    const paired = (await pair1.json()) as { deviceId: string; deviceToken: string };
    assert.ok(paired.deviceId.startsWith('dev_'));
    assert.ok(paired.deviceToken.length >= 40);

    // Reuse fails
    const pair2 = await fetch(`${srv.baseUrl}/v1/devices/pair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairingSecret }),
    });
    assert.equal(pair2.status, 401);

    // Expired pairing secret fails
    const codeRes2 = await fetch(`${srv.baseUrl}/v1/pairing-codes`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${ADMIN_SECRET}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    const { pairingSecret: secret2 } = (await codeRes2.json()) as { pairingSecret: string };
    fakeNow += 6 * 60 * 1000;
    const expiredPair = await fetch(`${srv.baseUrl}/v1/devices/pair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairingSecret: secret2 }),
    });
    assert.equal(expiredPair.status, 401);
    const expiredBody = (await expiredPair.json()) as { error: { code: string } };
    assert.equal(expiredBody.error.code, 'EXPIRED');

    // Rate limit (5/min per IP)
    fakeNow += 120 * 1000; // reset sliding window
    for (let i = 0; i < 5; i++) {
      const attempt = await fetch(`${srv.baseUrl}/v1/devices/pair`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ pairingSecret: `bad_secret_${i}_0123456789` }),
      });
      assert.equal(attempt.status, 401);
    }
    const sixth = await fetch(`${srv.baseUrl}/v1/devices/pair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairingSecret: 'bad_secret_6_0123456789' }),
    });
    assert.equal(sixth.status, 429);
  } finally {
    await srv.close();
  }
});

test('relay enforces queue cap, single lease, deduplication/conflict, expiry, cancel race, and fake-device completion', async () => {
  let fakeNow = Date.parse('2026-12-14T04:00:00Z');
  const srv = await startTestServer(() => fakeNow);
  try {
    // Pair device A and device B
    const pA = srv.store.createPairingCode();
    const dA = srv.store.pairDevice(pA.pairingSecret);
    assert.equal(dA.ok, true);
    if (!dA.ok) return;

    const pB = srv.store.createPairingCode();
    const dB = srv.store.pairDevice(pB.pairingSecret);
    assert.equal(dB.ok, true);
    if (!dB.ok) return;

    // Device B token cannot poll Device A
    const wrongDevRes = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/next`, {
      headers: { Authorization: `Bearer ${dB.deviceToken}` },
    });
    assert.equal(wrongDevRes.status, 401);

    // Enqueue deduplication vs conflict
    const reqId1 = crypto.randomUUID();
    const cmd1 = { protocolVersion: 1, requestId: reqId1, action: 'RUN_TEST', args: {} };
    const enq1 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${CONTROLLER_SECRET}`, 'Content-Type': 'application/json' },
      body: JSON.stringify(cmd1),
    });
    assert.equal(enq1.status, 202);

    const enqDup = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${CONTROLLER_SECRET}`, 'Content-Type': 'application/json' },
      body: JSON.stringify(cmd1),
    });
    assert.equal(enqDup.status, 200);
    assert.equal(((await enqDup.json()) as { deduplicated: boolean }).deduplicated, true);

    const enqConflict = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${CONTROLLER_SECRET}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...cmd1, action: 'OPEN_FIXTURE' }),
    });
    assert.equal(enqConflict.status, 409);
    assert.equal(((await enqConflict.json()) as { error: { code: string } }).error.code, 'CONFLICT');

    // Enqueue 9 more jobs (total 10), then 11th hits 429 BUSY
    const extraIds: string[] = [];
    for (let i = 0; i < 9; i++) {
      const id = crypto.randomUUID();
      extraIds.push(id);
      const r: Response = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${CONTROLLER_SECRET}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ protocolVersion: 1, requestId: id, action: 'OPEN_FIXTURE', args: {} }),
      });
      assert.equal(r.status, 202);
    }
    const overflow = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${CONTROLLER_SECRET}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ protocolVersion: 1, requestId: crypto.randomUUID(), action: 'RUN_TEST', args: {} }),
    });
    assert.equal(overflow.status, 429);

    // Device A leases first job; second poll while leased gets 204
    const next1 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/next`, {
      headers: { Authorization: `Bearer ${dA.deviceToken}` },
    });
    assert.equal(next1.status, 200);
    const leased1 = (await next1.json()) as { leaseId: string; job: { requestId: string } };
    assert.equal(leased1.job.requestId, reqId1);

    const nextWhileLeased = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/next`, {
      headers: { Authorization: `Bearer ${dA.deviceToken}` },
    });
    assert.equal(nextWhileLeased.status, 204);

    // Server protocol test with test-only fake device completing leased1
    const fakeResponse: CommandResponse = {
      protocolVersion: 1,
      requestId: reqId1,
      action: 'RUN_TEST',
      status: 'SUCCEEDED',
      startedAt: '2026-12-14T04:00:01Z',
      finishedAt: '2026-12-14T04:00:02Z',
      durationMs: 1000,
      result: { title: 'RevaBrowser Test', code: 'AB12CD34' },
      error: null,
    };
    const comp1 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/${reqId1}/complete`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${dA.deviceToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ leaseId: leased1.leaseId, response: fakeResponse }),
    });
    assert.equal(comp1.status, 200);

    // Idempotent duplicate completion succeeds
    const compDup = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/${reqId1}/complete`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${dA.deviceToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ leaseId: leased1.leaseId, response: fakeResponse }),
    });
    assert.equal(compDup.status, 200);
    assert.equal(((await compDup.json()) as { idempotent: boolean }).idempotent, true);

    // Verify resultOrigin tag
    const get1 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/${reqId1}`, {
      headers: { Authorization: `Bearer ${CONTROLLER_SECRET}` },
    });
    assert.equal(get1.status, 200);
    const got1 = (await get1.json()) as { status: string; resultOrigin: string; response: CommandResponse };
    assert.equal(got1.status, 'SUCCEEDED');
    assert.equal(got1.resultOrigin, 'device_returned');
    assert.equal(got1.response.result?.code, 'AB12CD34');

    // Lease next job, then cancel it before completion -> late complete must fail 409 CONFLICT
    const next2 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/next`, {
      headers: { Authorization: `Bearer ${dA.deviceToken}` },
    });
    assert.equal(next2.status, 200);
    const leased2 = (await next2.json()) as { leaseId: string; job: { requestId: string } };

    const cancelRes = await fetch(
      `${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/${leased2.job.requestId}/cancel`,
      {
        method: 'POST',
        headers: { Authorization: `Bearer ${CONTROLLER_SECRET}` },
      },
    );
    assert.equal(cancelRes.status, 200);
    assert.equal(((await cancelRes.json()) as { status: string }).status, 'CANCELLED');

    const lateComplete = await fetch(
      `${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/${leased2.job.requestId}/complete`,
      {
        method: 'POST',
        headers: { Authorization: `Bearer ${dA.deviceToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({
          leaseId: leased2.leaseId,
          response: {
            protocolVersion: 1,
            requestId: leased2.job.requestId,
            action: 'OPEN_FIXTURE',
            status: 'SUCCEEDED',
            startedAt: '2026-12-14T04:00:02Z',
            finishedAt: '2026-12-14T04:00:03Z',
            durationMs: 1000,
            result: { title: 'RevaBridge Automation Fixture', target: 'automation_fixture' },
            error: null,
          },
        }),
      },
    );
    assert.equal(lateComplete.status, 409);

    // Lease job 3, advance clock past 45s lease TTL -> must become EXPIRED and NEVER auto-requeue
    const next3 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/next`, {
      headers: { Authorization: `Bearer ${dA.deviceToken}` },
    });
    assert.equal(next3.status, 200);
    const leased3 = (await next3.json()) as { leaseId: string; job: { requestId: string } };

    fakeNow += 50 * 1000;
    const get3 = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/${leased3.job.requestId}`, {
      headers: { Authorization: `Bearer ${CONTROLLER_SECRET}` },
    });
    assert.equal(((await get3.json()) as { status: string }).status, 'EXPIRED');

    // Revoke device A cancels open queued jobs and rejects further device polls
    const revokeRes = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/revoke`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${ADMIN_SECRET}` },
    });
    assert.equal(revokeRes.status, 200);

    const postRevokePoll = await fetch(`${srv.baseUrl}/v1/devices/${dA.deviceId}/jobs/next`, {
      headers: { Authorization: `Bearer ${dA.deviceToken}` },
    });
    assert.equal(postRevokePoll.status, 401);
  } finally {
    await srv.close();
  }
});
