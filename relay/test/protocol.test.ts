import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import { validateCommandRequest, validateCommandResponse } from '../src/protocol.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const GOLDEN_DIR = path.resolve(__dirname, '../../../protocol/golden');

interface GoldenRequest {
  name: string;
  expectedErrorCode?: string;
  payload: Record<string, unknown>;
}

interface GoldenResponse {
  name: string;
  payload: {
    requestId: string;
    action: 'RUN_TEST' | 'OPEN_FIXTURE' | 'READ_FIXTURE' | 'CLICK_FIXTURE' | 'FILL_FIXTURE' | 'OPEN_PUBLIC_DEMO';
    [key: string]: unknown;
  };
}

test('all golden valid requests pass validation', () => {
  const valid = JSON.parse(
    fs.readFileSync(path.join(GOLDEN_DIR, 'valid-requests.json'), 'utf8'),
  ) as GoldenRequest[];
  assert.ok(valid.length >= 6);
  for (const item of valid) {
    const res = validateCommandRequest(item.payload);
    assert.equal(res.ok, true, `Expected valid request ${item.name} to pass, got ${JSON.stringify(res)}`);
  }
});

test('all golden invalid requests fail with expected error code', () => {
  const invalid = JSON.parse(
    fs.readFileSync(path.join(GOLDEN_DIR, 'invalid-requests.json'), 'utf8'),
  ) as GoldenRequest[];
  assert.ok(invalid.length >= 9);
  for (const item of invalid) {
    const res = validateCommandRequest(item.payload);
    assert.equal(res.ok, false, `Expected invalid request ${item.name} to fail`);
    if (!res.ok) {
      assert.equal(res.code, item.expectedErrorCode, `Wrong error code for ${item.name}`);
    }
  }
});

test('all golden valid responses pass schema validation', () => {
  const valid = JSON.parse(
    fs.readFileSync(path.join(GOLDEN_DIR, 'valid-responses.json'), 'utf8'),
  ) as GoldenResponse[];
  for (const item of valid) {
    const res = validateCommandResponse(
      item.payload,
      item.payload.requestId,
      item.payload.action,
    );
    assert.equal(res.ok, true, `Expected valid response ${item.name} to pass`);
  }
});

test('rejects oversize payload (>16 KiB) and bad RUN_TEST code format', () => {
  const huge = {
    protocolVersion: 1,
    requestId: 'ec5cf30e-4e74-487f-88ae-a86216f1b124',
    action: 'RUN_TEST',
    args: { padding: 'x'.repeat(17 * 1024) },
  };
  const reqRes = validateCommandRequest(huge);
  assert.equal(reqRes.ok, false);

  const badCodeResp = validateCommandResponse(
    {
      protocolVersion: 1,
      requestId: 'ec5cf30e-4e74-487f-88ae-a86216f1b124',
      action: 'RUN_TEST',
      status: 'SUCCEEDED',
      startedAt: '2026-12-14T04:00:00Z',
      finishedAt: '2026-12-14T04:00:01Z',
      durationMs: 1000,
      result: { title: 'RevaBrowser Test', code: 'lowercase' },
      error: null,
    },
    'ec5cf30e-4e74-487f-88ae-a86216f1b124',
    'RUN_TEST',
  );
  assert.equal(badCodeResp.ok, false);
});

test('public demo accepts bounded paragraph fallback but rejects missing or oversize content', () => {
  const requestId = 'ec5cf30e-4e74-487f-88ae-a86216f1b124';
  const validate = (paragraph: string) => validateCommandResponse({
    protocolVersion: 1, requestId, action: 'OPEN_PUBLIC_DEMO', status: 'SUCCEEDED',
    startedAt: '2026-12-14T04:00:00Z', finishedAt: '2026-12-14T04:00:01Z', durationMs: 1000,
    result: { url: 'https://example.com/', title: 'Example Domain', heading: '', paragraph },
    error: null,
  }, requestId, 'OPEN_PUBLIC_DEMO');
  assert.equal(validate('Actual paragraph').ok, true);
  assert.equal(validate('').ok, false);
  assert.equal(validate('X'.repeat(513)).ok, false);
});
