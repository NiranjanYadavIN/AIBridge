import crypto from 'node:crypto';
import OpenAI from 'openai';
import {
  CommandAction,
  validateCommandRequest,
} from '../src/protocol.js';

export const MAX_TOOL_CALLS = 4;

export interface ToolCallTrace {
  toolName: string;
  requestId: string;
  action: CommandAction;
  rawRelayOutput: Record<string, unknown>;
}

export type ToolDispatcher = (
  action: CommandAction,
  args: Record<string, unknown>,
  requestId: string,
) => Promise<Record<string, unknown>>;

export const AI_TOOL_DEFINITIONS: OpenAI.Responses.FunctionTool[] = [
  {
    type: 'function',
    name: 'revabridge_run_test',
    description: 'Reload the bundled test.html on the single paired RevaBridge phone and extract document.title and #test-code.',
    strict: true,
    parameters: {
      type: 'object',
      properties: {},
      additionalProperties: false,
      required: [],
    },
  },
  {
    type: 'function',
    name: 'revabridge_open_fixture',
    description: 'Open bundled automation_fixture.html on the paired RevaBridge phone.',
    strict: true,
    parameters: {
      type: 'object',
      properties: {},
      additionalProperties: false,
      required: [],
    },
  },
  {
    type: 'function',
    name: 'revabridge_read_fixture',
    description: 'Read one predeclared field from the loaded automation fixture.',
    strict: true,
    parameters: {
      type: 'object',
      properties: {
        field: { type: 'string', enum: ['heading', 'message', 'counter', 'input'] },
      },
      additionalProperties: false,
      required: ['field'],
    },
  },
  {
    type: 'function',
    name: 'revabridge_click_fixture',
    description: 'Click increment or reset on the loaded automation fixture.',
    strict: true,
    parameters: {
      type: 'object',
      properties: {
        target: { type: 'string', enum: ['increment', 'reset'] },
      },
      additionalProperties: false,
      required: ['target'],
    },
  },
  {
    type: 'function',
    name: 'revabridge_fill_fixture',
    description: 'Enter bounded text (<= 120 chars, no control chars) into the fixture input without submitting.',
    strict: true,
    parameters: {
      type: 'object',
      properties: {
        text: { type: 'string', maxLength: 120 },
      },
      additionalProperties: false,
      required: ['text'],
    },
  },
  {
    type: 'function',
    name: 'revabridge_open_public_demo',
    description: 'Open fixed read-only https://example.com/ demo WebView on the connected phone.',
    strict: true,
    parameters: {
      type: 'object',
      properties: {},
      additionalProperties: false,
      required: [],
    },
  },
];

export function mapToolCallToCommand(
  toolName: string,
  rawArgsJson: string,
): { ok: true; requestId: string; action: CommandAction; args: Record<string, unknown> } | { ok: false; message: string } {
  let parsedArgs: unknown;
  try {
    parsedArgs = rawArgsJson ? JSON.parse(rawArgsJson) : {};
  } catch {
    return { ok: false, message: 'Tool arguments were not valid JSON.' };
  }
  const actionMap: Record<string, CommandAction> = {
    revabridge_run_test: 'RUN_TEST',
    revabridge_open_fixture: 'OPEN_FIXTURE',
    revabridge_read_fixture: 'READ_FIXTURE',
    revabridge_click_fixture: 'CLICK_FIXTURE',
    revabridge_fill_fixture: 'FILL_FIXTURE',
    revabridge_open_public_demo: 'OPEN_PUBLIC_DEMO',
  };
  const action = actionMap[toolName];
  if (!action) {
    return { ok: false, message: `Disallowed tool: ${toolName}` };
  }
  const requestId = crypto.randomUUID();
  const validated = validateCommandRequest({
    protocolVersion: 1,
    requestId,
    action,
    args: parsedArgs,
  });
  if (!validated.ok) {
    return { ok: false, message: validated.message };
  }
  return {
    ok: true,
    requestId: validated.request.requestId,
    action: validated.request.action,
    args: validated.request.args,
  };
}

export function createRelayHttpDispatcher(
  relayUrl: string,
  deviceId: string,
  controllerSecret: string,
  timeoutSec = 95,
): ToolDispatcher {
  const origin = new URL(relayUrl).origin;
  return async (action, args, requestId) => {
    const enqueueRes = await fetch(
      `${origin}/v1/devices/${encodeURIComponent(deviceId)}/jobs`,
      {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${controllerSecret}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ protocolVersion: 1, requestId, action, args }),
        redirect: 'error',
      },
    );
    const enqueueJson = (await enqueueRes.json()) as Record<string, unknown>;
    if (!enqueueRes.ok) {
      return { status: 'FAILED', error: enqueueJson.error ?? enqueueJson };
    }
    const deadline = Date.now() + timeoutSec * 1000;
    while (Date.now() < deadline) {
      const pollRes = await fetch(
        `${origin}/v1/devices/${encodeURIComponent(deviceId)}/jobs/${encodeURIComponent(requestId)}`,
        {
          headers: { Authorization: `Bearer ${controllerSecret}` },
          redirect: 'error',
        },
      );
      const job = (await pollRes.json()) as Record<string, unknown>;
      if (!pollRes.ok) return { status: 'FAILED', error: job };
      const status = String(job.status ?? '');
      if (status !== 'QUEUED' && status !== 'LEASED') {
        return {
          requestId,
          status,
          resultOrigin: job.resultOrigin ?? 'device_returned',
          response: job.response ?? null,
        };
      }
      await new Promise((resolve) => setTimeout(resolve, 400));
    }
    return {
      requestId,
      status: 'TIMEOUT',
      error: { code: 'TIMEOUT', message: 'Timed out waiting for relay device response.' },
    };
  };
}

/**
 * Deterministic no-API-key orchestration verification.
 * Exercises schema mapping, bounded tool-call cap (<= 4), fixed device dispatch,
 * and strict separation of raw relay output from summary text.
 */
export async function runDeterministicOrchestration(
  dispatcher: ToolDispatcher,
  steps: Array<{ toolName: string; rawArgsJson: string }> = [
    { toolName: 'revabridge_run_test', rawArgsJson: '{}' },
  ],
): Promise<{ traces: ToolCallTrace[]; summary: string }> {
  const traces: ToolCallTrace[] = [];
  for (const step of steps) {
    if (traces.length >= MAX_TOOL_CALLS) {
      throw new Error(`Tool-call cap exceeded (max ${MAX_TOOL_CALLS}).`);
    }
    const mapped = mapToolCallToCommand(step.toolName, step.rawArgsJson);
    if (!mapped.ok) {
      throw new Error(`Schema validation rejected tool call ${step.toolName}: ${mapped.message}`);
    }
    const rawRelayOutput = await dispatcher(mapped.action, mapped.args, mapped.requestId);
    traces.push({
      toolName: step.toolName,
      requestId: mapped.requestId,
      action: mapped.action,
      rawRelayOutput,
    });
  }
  const summary =
    `Deterministic dry-run executed ${traces.length} validated tool call(s). ` +
    'This dry-run does NOT claim live OpenAI model inference.';
  return { traces, summary };
}

export async function runOpenAiResponsesLoop(
  apiKey: string,
  model: string,
  prompt: string,
  dispatcher: ToolDispatcher,
): Promise<{ traces: ToolCallTrace[]; modelSummary: string }> {
  const client = new OpenAI({ apiKey });
  const traces: ToolCallTrace[] = [];

  let response = await client.responses.create({
    model,
    input: prompt,
    tools: AI_TOOL_DEFINITIONS,
    parallel_tool_calls: false,
  });

  while (true) {
    const functionCalls = response.output.filter(
      (item): item is OpenAI.Responses.ResponseFunctionToolCall => item.type === 'function_call',
    );
    if (functionCalls.length === 0) {
      break;
    }

    const toolOutputs: OpenAI.Responses.ResponseInputItem.FunctionCallOutput[] = [];
    for (const call of functionCalls) {
      if (traces.length >= MAX_TOOL_CALLS) {
        toolOutputs.push({
          type: 'function_call_output',
          call_id: call.call_id,
          output: JSON.stringify({
            status: 'FAILED',
            error: { code: 'BUSY', message: `Bounded tool-call cap (${MAX_TOOL_CALLS}) reached.` },
          }),
        });
        continue;
      }

      const mapped = mapToolCallToCommand(call.name, call.arguments);
      if (!mapped.ok) {
        toolOutputs.push({
          type: 'function_call_output',
          call_id: call.call_id,
          output: JSON.stringify({
            status: 'FAILED',
            error: { code: 'INVALID_REQUEST', message: mapped.message },
          }),
        });
        continue;
      }

      const rawRelayOutput = await dispatcher(mapped.action, mapped.args, mapped.requestId);
      traces.push({
        toolName: call.name,
        requestId: mapped.requestId,
        action: mapped.action,
        rawRelayOutput,
      });
      toolOutputs.push({
        type: 'function_call_output',
        call_id: call.call_id,
        output: JSON.stringify(rawRelayOutput),
      });
    }

    response = await client.responses.create({
      model,
      previous_response_id: response.id,
      input: toolOutputs,
      tools: AI_TOOL_DEFINITIONS,
      parallel_tool_calls: false,
    });

    if (traces.length >= MAX_TOOL_CALLS) {
      const moreCalls = response.output.some((item) => item.type === 'function_call');
      if (moreCalls) break;
    }
  }

  return {
    traces,
    modelSummary: response.output_text || '(No text output from model)',
  };
}

async function main() {
  const args = process.argv.slice(2);
  const dryRun = args.includes('--dry-run');
  const promptIdx = args.indexOf('--prompt');
  const prompt =
    promptIdx >= 0 && args[promptIdx + 1]
      ? args[promptIdx + 1]
      : 'Run the diagnostic on my paired RevaBridge device and report the exact returned code and request ID. Do not invent values.';

  const relayUrl = process.env.REVABRIDGE_RELAY_URL?.trim() || 'http://127.0.0.1:8443';
  const deviceId = process.env.REVABRIDGE_TARGET_DEVICE_ID?.trim() || '';
  const controllerSecret = process.env.RELAY_CONTROLLER_SECRET?.trim() || '';
  const model = process.env.OPENAI_MODEL?.trim() || 'gpt-4o-mini';

  if (!deviceId || !controllerSecret) {
    throw new Error('Set REVABRIDGE_TARGET_DEVICE_ID and RELAY_CONTROLLER_SECRET before running ai-test.');
  }

  const dispatcher = createRelayHttpDispatcher(relayUrl, deviceId, controllerSecret);

  if (dryRun) {
    const res = await runDeterministicOrchestration(dispatcher);
    console.log('=== RAW RELAY TOOL OUTPUTS (UNTRUSTED DEVICE-RETURNED DATA) ===');
    console.log(JSON.stringify(res.traces, null, 2));
    console.log('=== ORCHESTRATION SUMMARY ===');
    console.log(res.summary);
    return;
  }

  const apiKey = process.env.OPENAI_API_KEY?.trim() || '';
  if (!apiKey) {
    throw new Error(
      'OPENAI_API_KEY is required for live OpenAI API calls (pass --dry-run for deterministic no-key orchestration check).',
    );
  }

  const res = await runOpenAiResponsesLoop(apiKey, model, prompt, dispatcher);
  console.log('=== RAW RELAY TOOL OUTPUTS (DEVICE-RETURNED) ===');
  console.log(JSON.stringify(res.traces, null, 2));
  console.log('=== MODEL SUMMARY (COMPARE AGAINST RAW OUTPUT ABOVE) ===');
  console.log(res.modelSummary);
}

if (import.meta.url === `file://${process.argv[1]}`) {
  main().catch((err: unknown) => {
    console.error(err instanceof Error ? err.message : String(err));
    process.exit(1);
  });
}
