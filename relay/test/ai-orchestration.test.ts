import assert from 'node:assert/strict';
import test from 'node:test';
import {
  MAX_TOOL_CALLS,
  mapToolCallToCommand,
  runDeterministicOrchestration,
} from '../scripts/ai-test.js';

test('mapToolCallToCommand enforces allowed tools and strict input schemas', () => {
  const disallowed = mapToolCallToCommand('execute_arbitrary_js', '{"code":"alert(1)"}');
  assert.equal(disallowed.ok, false);

  const oversizeFill = mapToolCallToCommand(
    'revabridge_fill_fixture',
    JSON.stringify({ text: 'a'.repeat(121) }),
  );
  assert.equal(oversizeFill.ok, false);

  const valid = mapToolCallToCommand('revabridge_click_fixture', '{"target":"increment"}');
  assert.equal(valid.ok, true);
  if (valid.ok) {
    assert.equal(valid.action, 'CLICK_FIXTURE');
    assert.deepEqual(valid.args, { target: 'increment' });
  }
});

test('deterministic orchestration enforces bounded tool-call cap and preserves raw outputs', async () => {
  const res = await runDeterministicOrchestration(
    async (action, _args, requestId) => ({
      requestId,
      status: 'SUCCEEDED',
      resultOrigin: 'device_returned',
      response: { action, result: { title: 'RevaBrowser Test', code: 'DRY12345' } },
    }),
    [
      { toolName: 'revabridge_open_fixture', rawArgsJson: '{}' },
      { toolName: 'revabridge_click_fixture', rawArgsJson: '{"target":"increment"}' },
    ],
  );
  assert.equal(res.traces.length, 2);
  assert.match(res.summary, /does NOT claim live OpenAI/);

  // Exceeding MAX_TOOL_CALLS throws
  const fiveSteps = Array.from({ length: MAX_TOOL_CALLS + 1 }, () => ({
    toolName: 'revabridge_run_test',
    rawArgsJson: '{}',
  }));
  await assert.rejects(
    runDeterministicOrchestration(async () => ({ status: 'SUCCEEDED' }), fiveSteps),
    /Tool-call cap exceeded/,
  );
});
