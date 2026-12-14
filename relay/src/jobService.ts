import crypto from 'node:crypto';
import { RelayStore } from './db.js';
import {
  CommandAction,
  CommandRequest,
  CommandResponse,
  computeCanonicalHash,
  validateCommandRequest,
} from './protocol.js';

export class RelayJobService {
  constructor(private readonly store: RelayStore) {}

  enqueueValidated(deviceId: string, rawRequest: unknown) {
    const validated = validateCommandRequest(rawRequest);
    if (!validated.ok) {
      return {
        ok: false as const,
        statusCode: 400,
        code: validated.code,
        message: validated.message,
      };
    }
    const res = this.store.enqueueJob(deviceId, validated.request, validated.canonicalHash);
    if (!res.ok) {
      return {
        ok: false as const,
        statusCode: res.statusCode,
        code: res.code,
        message: res.message,
      };
    }
    return { ok: true as const, job: res.job, deduplicated: res.deduplicated };
  }

  async dispatchAndWait(
    deviceId: string,
    action: CommandAction,
    args: Record<string, unknown>,
    waitTimeoutMs = 92_000,
    pollIntervalMs = 250,
  ): Promise<
    | { ok: true; response: CommandResponse }
    | { ok: false; statusCode: number; code: string; message: string }
  > {
    const request: CommandRequest = {
      protocolVersion: 1,
      requestId: crypto.randomUUID(),
      action,
      args,
    };
    const enqueueRes = this.store.enqueueJob(deviceId, request, computeCanonicalHash(request));
    if (!enqueueRes.ok) {
      return {
        ok: false,
        statusCode: enqueueRes.statusCode,
        code: enqueueRes.code,
        message: enqueueRes.message,
      };
    }

    const deadline = Date.now() + waitTimeoutMs;
    while (Date.now() < deadline) {
      const job = this.store.getJob(deviceId, request.requestId);
      if (!job) {
        return {
          ok: false,
          statusCode: 404,
          code: 'INTERNAL_ERROR',
          message: 'Job disappeared while waiting.',
        };
      }
      if (job.status !== 'QUEUED' && job.status !== 'LEASED' && job.response_json) {
        const response = JSON.parse(job.response_json) as CommandResponse;
        return { ok: true, response };
      }
      await new Promise((resolve) => setTimeout(resolve, pollIntervalMs));
    }

    const cancelled = this.store.cancelJob(deviceId, request.requestId);
    if (cancelled.ok && cancelled.job.response_json) {
      return { ok: true, response: JSON.parse(cancelled.job.response_json) as CommandResponse };
    }
    return {
      ok: false,
      statusCode: 504,
      code: 'TIMEOUT',
      message: 'Timed out waiting for device terminal result.',
    };
  }
}
