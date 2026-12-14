import crypto from 'node:crypto';

export const PROTOCOL_VERSION = 1;
export const MAX_PAYLOAD_BYTES = 16 * 1024;
export const MAX_FILL_CODE_POINTS = 120;
export const MAX_EXTRACTED_TEXT_LENGTH = 512;

export const ALLOWED_ACTIONS = [
  'RUN_TEST',
  'OPEN_FIXTURE',
  'READ_FIXTURE',
  'CLICK_FIXTURE',
  'FILL_FIXTURE',
  'OPEN_PUBLIC_DEMO',
] as const;

export type CommandAction = (typeof ALLOWED_ACTIONS)[number];

export const FIXTURE_FIELDS = ['heading', 'message', 'counter', 'input'] as const;
export type FixtureField = (typeof FIXTURE_FIELDS)[number];

export const FIXTURE_TARGETS = ['increment', 'reset'] as const;
export type FixtureTarget = (typeof FIXTURE_TARGETS)[number];

export const TERMINAL_STATUSES = [
  'SUCCEEDED',
  'FAILED',
  'CANCELLED',
  'EXPIRED',
  'DENIED',
] as const;
export type TerminalStatus = (typeof TERMINAL_STATUSES)[number];

export const ERROR_CODES = [
  'INVALID_REQUEST',
  'UNSUPPORTED_ACTION',
  'FORBIDDEN_TARGET',
  'UNAUTHORIZED',
  'BUSY',
  'NOT_READY',
  'NOT_FOREGROUND',
  'USER_DENIED',
  'TIMEOUT',
  'CANCELLED',
  'PAGE_LOAD_FAILED',
  'BLOCKED_NAVIGATION',
  'DOM_MISSING',
  'INVALID_DOM_VALUE',
  'JS_FAILED',
  'RENDERER_GONE',
  'NETWORK_UNAVAILABLE',
  'DEVICE_OFFLINE',
  'SESSION_REVOKED',
  'EXPIRED',
  'CONFLICT',
  'INTERNAL_ERROR',
] as const;
export type ErrorCode = (typeof ERROR_CODES)[number];

export interface CommandRequest {
  protocolVersion: 1;
  requestId: string;
  action: CommandAction;
  args: Record<string, unknown>;
}

export interface CommandResponse {
  protocolVersion: 1;
  requestId: string;
  action: CommandAction;
  status: TerminalStatus;
  startedAt: string;
  finishedAt: string;
  durationMs: number;
  result: Record<string, unknown> | null;
  error: { code: ErrorCode; message: string } | null;
}

const UUID_REGEX =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;
const TOP_LEVEL_REQUEST_KEYS = new Set(['protocolVersion', 'requestId', 'action', 'args']);
const TOP_LEVEL_RESPONSE_KEYS = new Set([
  'protocolVersion',
  'requestId',
  'action',
  'status',
  'startedAt',
  'finishedAt',
  'durationMs',
  'result',
  'error',
]);

function hasControlChars(str: string): boolean {
  for (const ch of str) {
    const code = ch.codePointAt(0) ?? 0;
    if (code <= 0x1f || (code >= 0x7f && code <= 0x9f)) {
      return true;
    }
  }
  return false;
}

export type ValidationOutcome =
  | { ok: true; request: CommandRequest; canonicalHash: string }
  | { ok: false; code: ErrorCode; message: string; requestId?: string };

export function validateCommandRequest(input: unknown): ValidationOutcome {
  if (!input || typeof input !== 'object' || Array.isArray(input)) {
    return { ok: false, code: 'INVALID_REQUEST', message: 'Request body must be a JSON object.' };
  }

  const rawBytes = Buffer.byteLength(JSON.stringify(input), 'utf8');
  if (rawBytes > MAX_PAYLOAD_BYTES) {
    return { ok: false, code: 'INVALID_REQUEST', message: 'Request exceeds 16 KiB limit.' };
  }

  const obj = input as Record<string, unknown>;
  const keys = Object.keys(obj);
  if (keys.length !== TOP_LEVEL_REQUEST_KEYS.size || !keys.every((k) => TOP_LEVEL_REQUEST_KEYS.has(k))) {
    return {
      ok: false,
      code: 'INVALID_REQUEST',
      message: 'Unexpected or missing top-level fields.',
      requestId: typeof obj.requestId === 'string' ? obj.requestId : undefined,
    };
  }

  if (obj.protocolVersion !== PROTOCOL_VERSION) {
    return {
      ok: false,
      code: 'INVALID_REQUEST',
      message: 'protocolVersion must equal 1.',
      requestId: typeof obj.requestId === 'string' ? obj.requestId : undefined,
    };
  }

  if (typeof obj.requestId !== 'string' || !UUID_REGEX.test(obj.requestId)) {
    return { ok: false, code: 'INVALID_REQUEST', message: 'requestId must be a valid UUID.' };
  }
  const requestId = obj.requestId.toLowerCase();

  if (typeof obj.action !== 'string') {
    return { ok: false, code: 'INVALID_REQUEST', message: 'action must be a string.', requestId };
  }
  if (!(ALLOWED_ACTIONS as readonly string[]).includes(obj.action)) {
    return {
      ok: false,
      code: 'UNSUPPORTED_ACTION',
      message: `Unsupported action: ${obj.action}`,
      requestId,
    };
  }
  const action = obj.action as CommandAction;

  if (!obj.args || typeof obj.args !== 'object' || Array.isArray(obj.args)) {
    return { ok: false, code: 'INVALID_REQUEST', message: 'args must be an object.', requestId };
  }
  const args = obj.args as Record<string, unknown>;
  const argKeys = Object.keys(args);

  switch (action) {
    case 'RUN_TEST':
    case 'OPEN_FIXTURE':
    case 'OPEN_PUBLIC_DEMO': {
      if (argKeys.length !== 0) {
        return {
          ok: false,
          code: 'INVALID_REQUEST',
          message: `${action} does not accept arguments.`,
          requestId,
        };
      }
      break;
    }
    case 'READ_FIXTURE': {
      if (argKeys.length !== 1 || argKeys[0] !== 'field') {
        return {
          ok: false,
          code: 'INVALID_REQUEST',
          message: 'READ_FIXTURE requires exactly {field}.',
          requestId,
        };
      }
      if (typeof args.field !== 'string') {
        return { ok: false, code: 'INVALID_REQUEST', message: 'field must be a string.', requestId };
      }
      if (!(FIXTURE_FIELDS as readonly string[]).includes(args.field)) {
        return {
          ok: false,
          code: 'FORBIDDEN_TARGET',
          message: `Forbidden fixture field: ${args.field}`,
          requestId,
        };
      }
      break;
    }
    case 'CLICK_FIXTURE': {
      if (argKeys.length !== 1 || argKeys[0] !== 'target') {
        return {
          ok: false,
          code: 'INVALID_REQUEST',
          message: 'CLICK_FIXTURE requires exactly {target}.',
          requestId,
        };
      }
      if (typeof args.target !== 'string') {
        return { ok: false, code: 'INVALID_REQUEST', message: 'target must be a string.', requestId };
      }
      if (!(FIXTURE_TARGETS as readonly string[]).includes(args.target)) {
        return {
          ok: false,
          code: 'FORBIDDEN_TARGET',
          message: `Forbidden fixture target: ${args.target}`,
          requestId,
        };
      }
      break;
    }
    case 'FILL_FIXTURE': {
      if (argKeys.length !== 1 || argKeys[0] !== 'text') {
        return {
          ok: false,
          code: 'INVALID_REQUEST',
          message: 'FILL_FIXTURE requires exactly {text}.',
          requestId,
        };
      }
      if (typeof args.text !== 'string') {
        return { ok: false, code: 'INVALID_REQUEST', message: 'text must be a string.', requestId };
      }
      const codePoints = Array.from(args.text).length;
      if (codePoints > MAX_FILL_CODE_POINTS) {
        return {
          ok: false,
          code: 'INVALID_REQUEST',
          message: `FILL_FIXTURE text exceeds ${MAX_FILL_CODE_POINTS} characters.`,
          requestId,
        };
      }
      if (hasControlChars(args.text)) {
        return {
          ok: false,
          code: 'INVALID_REQUEST',
          message: 'FILL_FIXTURE text cannot contain control characters.',
          requestId,
        };
      }
      break;
    }
  }

  const request: CommandRequest = { protocolVersion: 1, requestId, action, args };
  return { ok: true, request, canonicalHash: computeCanonicalHash(request) };
}

export function computeCanonicalHash(req: CommandRequest): string {
  let canonical = `${req.action}:{}`;
  if (req.action === 'READ_FIXTURE') {
    canonical = `${req.action}:field=${String(req.args.field)}`;
  } else if (req.action === 'CLICK_FIXTURE') {
    canonical = `${req.action}:target=${String(req.args.target)}`;
  } else if (req.action === 'FILL_FIXTURE') {
    canonical = `${req.action}:text=${JSON.stringify(req.args.text)}`;
  }
  return crypto.createHash('sha256').update(canonical, 'utf8').digest('hex');
}

export function validateCommandResponse(
  input: unknown,
  expectedRequestId: string,
  expectedAction: CommandAction,
): { ok: true; response: CommandResponse } | { ok: false; message: string } {
  if (!input || typeof input !== 'object' || Array.isArray(input)) {
    return { ok: false, message: 'Response must be a JSON object.' };
  }
  if (Buffer.byteLength(JSON.stringify(input), 'utf8') > MAX_PAYLOAD_BYTES) {
    return { ok: false, message: 'Response exceeds 16 KiB limit.' };
  }
  const obj = input as Record<string, unknown>;
  const keys = Object.keys(obj);
  if (keys.length !== TOP_LEVEL_RESPONSE_KEYS.size || !keys.every((k) => TOP_LEVEL_RESPONSE_KEYS.has(k))) {
    return { ok: false, message: 'Response has missing or unexpected fields.' };
  }
  if (obj.protocolVersion !== PROTOCOL_VERSION) {
    return { ok: false, message: 'Invalid response protocolVersion.' };
  }
  if (typeof obj.requestId !== 'string' || obj.requestId.toLowerCase() !== expectedRequestId.toLowerCase()) {
    return { ok: false, message: 'Response requestId mismatch.' };
  }
  if (obj.action !== expectedAction) {
    return { ok: false, message: 'Response action mismatch.' };
  }
  if (typeof obj.status !== 'string' || !(TERMINAL_STATUSES as readonly string[]).includes(obj.status)) {
    return { ok: false, message: 'Invalid response terminal status.' };
  }
  if (typeof obj.startedAt !== 'string' || typeof obj.finishedAt !== 'string') {
    return { ok: false, message: 'Invalid timestamps in response.' };
  }
  if (typeof obj.durationMs !== 'number' || !Number.isInteger(obj.durationMs) || obj.durationMs < 0) {
    return { ok: false, message: 'Invalid durationMs in response.' };
  }

  if (obj.status === 'SUCCEEDED') {
    if (!obj.result || typeof obj.result !== 'object' || Array.isArray(obj.result)) {
      return { ok: false, message: 'SUCCEEDED response requires a result object.' };
    }
    if (obj.error !== null) {
      return { ok: false, message: 'SUCCEEDED response must have error = null.' };
    }
    const res = obj.result as Record<string, unknown>;
    if (!validateActionResult(expectedAction, res)) {
      return { ok: false, message: `Invalid result schema for ${expectedAction}.` };
    }
  } else {
    if (obj.result !== null) {
      return { ok: false, message: 'Non-succeeded response must have result = null.' };
    }
    if (!obj.error || typeof obj.error !== 'object' || Array.isArray(obj.error)) {
      return { ok: false, message: 'Non-succeeded response requires an error object.' };
    }
    const err = obj.error as Record<string, unknown>;
    if (typeof err.code !== 'string' || !(ERROR_CODES as readonly string[]).includes(err.code)) {
      return { ok: false, message: 'Invalid error code.' };
    }
    if (typeof err.message !== 'string' || err.message.length === 0 || err.message.length > MAX_EXTRACTED_TEXT_LENGTH) {
      return { ok: false, message: 'Invalid error message.' };
    }
  }

  return { ok: true, response: obj as unknown as CommandResponse };
}

function validateActionResult(action: CommandAction, res: Record<string, unknown>): boolean {
  const isBoundedStr = (v: unknown, nonEmpty = true) =>
    typeof v === 'string' && v.length <= MAX_EXTRACTED_TEXT_LENGTH && (!nonEmpty || v.trim().length > 0);
  switch (action) {
    case 'RUN_TEST':
      return isBoundedStr(res.title) && typeof res.code === 'string' && /^[A-Z0-9]{8}$/.test(res.code);
    case 'OPEN_FIXTURE':
      return isBoundedStr(res.title) && res.target === 'automation_fixture';
    case 'READ_FIXTURE':
      return (
        typeof res.field === 'string' &&
        (FIXTURE_FIELDS as readonly string[]).includes(res.field) &&
        isBoundedStr(res.value, false)
      );
    case 'CLICK_FIXTURE':
      return (
        typeof res.target === 'string' &&
        (FIXTURE_TARGETS as readonly string[]).includes(res.target) &&
        typeof res.counter === 'number' &&
        Number.isInteger(res.counter) &&
        isBoundedStr(res.message)
      );
    case 'FILL_FIXTURE':
      return isBoundedStr(res.value, false) && isBoundedStr(res.echo, false);
    case 'OPEN_PUBLIC_DEMO':
      return res.url === 'https://example.com/' && isBoundedStr(res.title) && (
        isBoundedStr(res.heading) || (res.heading === '' && isBoundedStr(res.paragraph))
      );
  }
}
