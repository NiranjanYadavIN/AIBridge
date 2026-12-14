#!/usr/bin/env node
import crypto from 'node:crypto';
import readline from 'node:readline';
import { CommandAction, FIXTURE_FIELDS, FIXTURE_TARGETS } from './protocol.js';

export interface CliOptions {
  relayUrl: string;
  deviceId?: string;
  field?: string;
  target?: string;
  text?: string;
  requestId?: string;
  timeoutSec: number;
  pollMs: number;
}

export function parseCliArgs(argv: string[]): { command: string; opts: CliOptions } {
  const args = [...argv];
  const command = args.shift() ?? '';
  const opts: CliOptions = {
    relayUrl: process.env.REVABRIDGE_RELAY_URL?.trim() || 'http://127.0.0.1:8443',
    deviceId: process.env.REVABRIDGE_TARGET_DEVICE_ID?.trim() || undefined,
    timeoutSec: 95,
    pollMs: 500,
  };

  while (args.length > 0) {
    const flag = args.shift()!;
    const nextVal = () => {
      const v = args.shift();
      if (v === undefined) throw new Error(`Missing value for ${flag}`);
      return v;
    };
    switch (flag) {
      case '--relay':
        opts.relayUrl = nextVal();
        break;
      case '--device':
        opts.deviceId = nextVal();
        break;
      case '--field':
        opts.field = nextVal();
        break;
      case '--target':
        opts.target = nextVal();
        break;
      case '--text':
        opts.text = nextVal();
        break;
      case '--request-id':
        opts.requestId = nextVal();
        break;
      case '--timeout':
        opts.timeoutSec = Number(nextVal());
        if (!Number.isFinite(opts.timeoutSec) || opts.timeoutSec <= 0) {
          throw new Error('--timeout must be a positive number of seconds.');
        }
        break;
      case '--poll-ms':
        opts.pollMs = Number(nextVal());
        break;
      case '--secret':
      case '--token':
        throw new Error(
          `Refusing ${flag} on command line (secrets must come from environment variables or interactive prompt).`,
        );
      default:
        throw new Error(`Unknown flag: ${flag}`);
    }
  }
  return { command, opts };
}

async function promptHiddenSecret(promptLabel: string): Promise<string> {
  if (!process.stdin.isTTY) {
    throw new Error(`Missing secret environment variable for ${promptLabel} in non-interactive mode.`);
  }
  const rl = readline.createInterface({ input: process.stdin, output: process.stderr });
  try {
    const answer = await new Promise<string>((resolve) => {
      rl.question(`${promptLabel}: `, (val) => resolve(val.trim()));
    });
    if (!answer) throw new Error(`Empty secret for ${promptLabel}.`);
    return answer;
  } finally {
    rl.close();
  }
}

async function resolveSecret(envVar: 'RELAY_ADMIN_SECRET' | 'RELAY_CONTROLLER_SECRET'): Promise<string> {
  const existing = process.env[envVar]?.trim();
  if (existing) return existing;
  return promptHiddenSecret(`Enter ${envVar}`);
}

function normalizeBaseUrl(raw: string): string {
  const parsed = new URL(raw);
  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
    throw new Error(`Unsupported protocol in relay URL: ${parsed.protocol}`);
  }
  if (parsed.protocol === 'http:' && !['127.0.0.1', 'localhost', '::1', '[::1]'].includes(parsed.hostname)) {
    throw new Error('Plain HTTP relay CLI connections are restricted to loopback; use HTTPS for remote hosts.');
  }
  return parsed.origin;
}

async function apiJson(
  url: string,
  method: 'GET' | 'POST',
  token: string,
  body?: unknown,
): Promise<{ status: number; data: Record<string, unknown> }> {
  const res = await fetch(url, {
    method,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
    redirect: 'error',
  });
  const text = await res.text();
  let parsed: Record<string, unknown> = {};
  if (text) {
    try {
      parsed = JSON.parse(text) as Record<string, unknown>;
    } catch {
      parsed = { rawText: text };
    }
  }
  return { status: res.status, data: parsed };
}

export async function runCliCommand(argv: string[]): Promise<number> {
  const { command, opts } = parseCliArgs(argv);
  if (!command || command === '--help' || command === '-h') {
    printUsage();
    return command ? 0 : 2;
  }

  const baseUrl = normalizeBaseUrl(opts.relayUrl);

  if (command === 'pair-code') {
    const adminSecret = await resolveSecret('RELAY_ADMIN_SECRET');
    const res = await apiJson(`${baseUrl}/v1/pairing-codes`, 'POST', adminSecret, {});
    console.log(JSON.stringify(res.data, null, 2));
    return res.status >= 200 && res.status < 300 ? 0 : 1;
  }

  if (command === 'devices') {
    const ctrlSecret = await resolveSecret('RELAY_CONTROLLER_SECRET');
    const res = await apiJson(`${baseUrl}/v1/devices`, 'GET', ctrlSecret);
    console.log(JSON.stringify(res.data, null, 2));
    return res.status >= 200 && res.status < 300 ? 0 : 1;
  }

  const deviceId = opts.deviceId?.trim();
  if (!deviceId) {
    throw new Error('--device <deviceId> (or REVABRIDGE_TARGET_DEVICE_ID) is required.');
  }

  if (command === 'revoke') {
    const adminSecret = await resolveSecret('RELAY_ADMIN_SECRET');
    const res = await apiJson(`${baseUrl}/v1/devices/${encodeURIComponent(deviceId)}/revoke`, 'POST', adminSecret, {});
    console.log(JSON.stringify(res.data, null, 2));
    return res.status >= 200 && res.status < 300 ? 0 : 1;
  }

  if (command === 'cancel') {
    if (!opts.requestId) throw new Error('--request-id <uuid> is required for cancel.');
    const ctrlSecret = await resolveSecret('RELAY_CONTROLLER_SECRET');
    const res = await apiJson(
      `${baseUrl}/v1/devices/${encodeURIComponent(deviceId)}/jobs/${encodeURIComponent(opts.requestId)}/cancel`,
      'POST',
      ctrlSecret,
      {},
    );
    console.log(JSON.stringify(res.data, null, 2));
    return res.status >= 200 && res.status < 300 ? 0 : 1;
  }

  let action: CommandAction;
  let cmdArgs: Record<string, unknown> = {};
  switch (command) {
    case 'run-test':
      action = 'RUN_TEST';
      break;
    case 'open-fixture':
      action = 'OPEN_FIXTURE';
      break;
    case 'read-fixture': {
      const field = opts.field?.trim();
      if (!field || !(FIXTURE_FIELDS as readonly string[]).includes(field)) {
        throw new Error(`--field must be one of: ${FIXTURE_FIELDS.join(', ')}`);
      }
      action = 'READ_FIXTURE';
      cmdArgs = { field };
      break;
    }
    case 'click-fixture': {
      const target = opts.target?.trim();
      if (!target || !(FIXTURE_TARGETS as readonly string[]).includes(target)) {
        throw new Error(`--target must be one of: ${FIXTURE_TARGETS.join(', ')}`);
      }
      action = 'CLICK_FIXTURE';
      cmdArgs = { target };
      break;
    }
    case 'fill-fixture': {
      if (opts.text === undefined) {
        throw new Error('--text <value> is required for fill-fixture.');
      }
      action = 'FILL_FIXTURE';
      cmdArgs = { text: opts.text };
      break;
    }
    case 'open-public-demo':
      action = 'OPEN_PUBLIC_DEMO';
      break;
    default:
      throw new Error(`Unknown command: ${command}`);
  }

  const ctrlSecret = await resolveSecret('RELAY_CONTROLLER_SECRET');
  const requestId = opts.requestId?.trim() || crypto.randomUUID();
  const payload = {
    protocolVersion: 1,
    requestId,
    action,
    args: cmdArgs,
  };

  const enqueue = await apiJson(
    `${baseUrl}/v1/devices/${encodeURIComponent(deviceId)}/jobs`,
    'POST',
    ctrlSecret,
    payload,
  );
  if (enqueue.status < 200 || enqueue.status >= 300) {
    console.error(JSON.stringify({ requestId, state: 'REJECTED', error: enqueue.data }, null, 2));
    return 1;
  }

  const deadline = Date.now() + opts.timeoutSec * 1000;
  while (Date.now() < deadline) {
    const jobRes = await apiJson(
      `${baseUrl}/v1/devices/${encodeURIComponent(deviceId)}/jobs/${encodeURIComponent(requestId)}`,
      'GET',
      ctrlSecret,
    );
    if (jobRes.status < 200 || jobRes.status >= 300) {
      console.error(JSON.stringify({ requestId, state: 'ERROR', error: jobRes.data }, null, 2));
      return 1;
    }
    const status = String(jobRes.data.status ?? '');
    if (status !== 'QUEUED' && status !== 'LEASED') {
      console.log(
        JSON.stringify(
          {
            requestId,
            state: status,
            resultOrigin: jobRes.data.resultOrigin ?? 'device_returned',
            response: jobRes.data.response ?? null,
          },
          null,
          2,
        ),
      );
      return status === 'SUCCEEDED' ? 0 : 1;
    }
    await new Promise((resolve) => setTimeout(resolve, opts.pollMs));
  }

  console.error(
    JSON.stringify(
      {
        requestId,
        state: 'TIMEOUT',
        error: { code: 'TIMEOUT', message: `CLI poll timed out after ${opts.timeoutSec}s.` },
      },
      null,
      2,
    ),
  );
  return 1;
}

function printUsage(): void {
  console.log(`RevaBridge Relay CLI
Usage:
  revabridge-cli pair-code [--relay URL]
  revabridge-cli devices [--relay URL]
  revabridge-cli run-test --device ID [--relay URL] [--timeout SEC]
  revabridge-cli open-fixture --device ID [--relay URL]
  revabridge-cli read-fixture --device ID --field heading|message|counter|input [--relay URL]
  revabridge-cli click-fixture --device ID --target increment|reset [--relay URL]
  revabridge-cli fill-fixture --device ID --text "..." [--relay URL]
  revabridge-cli open-public-demo --device ID [--relay URL]
  revabridge-cli cancel --device ID --request-id UUID [--relay URL]
  revabridge-cli revoke --device ID [--relay URL]

Secrets:
  Set RELAY_ADMIN_SECRET and RELAY_CONTROLLER_SECRET in environment (never CLI flags).`);
}

if (import.meta.url === `file://${process.argv[1]}`) {
  runCliCommand(process.argv.slice(2))
    .then((code) => process.exit(code))
    .catch((err: unknown) => {
      console.error(err instanceof Error ? err.message : String(err));
      process.exit(1);
    });
}
