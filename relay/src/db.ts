import fs from 'node:fs';
import path from 'node:path';
import Database from 'better-sqlite3';
import { generateDeviceId, generateLeaseId, generateRandomSecret, sha256Hex } from './crypto.js';
import { CommandAction, CommandRequest, CommandResponse, ErrorCode } from './protocol.js';

export const PAIRING_TTL_MS = 5 * 60 * 1000;
export const DEVICE_TOKEN_TTL_MS = 24 * 60 * 60 * 1000;
export const JOB_TTL_MS = 90 * 1000;
export const LEASE_TTL_MS = 45 * 1000;
export const MAX_ACTIVE_JOBS_PER_DEVICE = 10;
export const DIAGNOSTIC_RETENTION_MS = 24 * 60 * 60 * 1000;

export interface DeviceRow {
  id: string;
  token_hash: string;
  token_expires_at: string;
  paired_at: string;
  last_seen_at: string | null;
  revoked_at: string | null;
}

export interface JobRow {
  request_id: string;
  device_id: string;
  action: CommandAction;
  args_json: string;
  payload_hash: string;
  status: 'QUEUED' | 'LEASED' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'EXPIRED' | 'DENIED';
  lease_id: string | null;
  leased_at: string | null;
  lease_expires_at: string | null;
  ttl_expires_at: string;
  created_at: string;
  updated_at: string;
  response_json: string | null;
}

export class RelayStore {
  private readonly db: Database.Database;
  private readonly nowFn: () => number;

  constructor(sqlitePath: string, nowFn: () => number = () => Date.now()) {
    if (sqlitePath !== ':memory:') {
      fs.mkdirSync(path.dirname(path.resolve(sqlitePath)), { recursive: true });
    }
    this.db = new Database(sqlitePath);
    this.nowFn = nowFn;
    this.db.pragma('journal_mode = WAL');
    this.db.pragma('foreign_keys = ON');
    this.migrate();
  }

  close(): void {
    this.db.close();
  }

  private migrate(): void {
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS schema_migrations (
        version INTEGER PRIMARY KEY,
        applied_at TEXT NOT NULL
      );
    `);

    const applied = this.db
      .prepare('SELECT version FROM schema_migrations WHERE version = 1')
      .get();
    if (!applied) {
      this.db.exec(`
        CREATE TABLE IF NOT EXISTS pairing_codes (
          id TEXT PRIMARY KEY,
          secret_hash TEXT NOT NULL UNIQUE,
          created_at TEXT NOT NULL,
          expires_at TEXT NOT NULL,
          consumed_at TEXT
        );

        CREATE TABLE IF NOT EXISTS devices (
          id TEXT PRIMARY KEY,
          token_hash TEXT NOT NULL,
          token_expires_at TEXT NOT NULL,
          paired_at TEXT NOT NULL,
          last_seen_at TEXT,
          revoked_at TEXT
        );

        CREATE TABLE IF NOT EXISTS jobs (
          request_id TEXT PRIMARY KEY,
          device_id TEXT NOT NULL,
          action TEXT NOT NULL,
          args_json TEXT NOT NULL,
          payload_hash TEXT NOT NULL,
          status TEXT NOT NULL,
          lease_id TEXT,
          leased_at TEXT,
          lease_expires_at TEXT,
          ttl_expires_at TEXT NOT NULL,
          created_at TEXT NOT NULL,
          updated_at TEXT NOT NULL,
          response_json TEXT,
          FOREIGN KEY(device_id) REFERENCES devices(id)
        );

        CREATE INDEX IF NOT EXISTS idx_jobs_device_status ON jobs(device_id, status, created_at);
      `);
      this.db
        .prepare('INSERT INTO schema_migrations (version, applied_at) VALUES (1, ?)')
        .run(this.nowIso());
    }
  }

  private nowIso(offsetMs = 0): string {
    return new Date(this.nowFn() + offsetMs).toISOString();
  }

  purgeExpiredDiagnostics(): number {
    const cutoff = this.nowIso(-DIAGNOSTIC_RETENTION_MS);
    const info = this.db
      .prepare(
        "DELETE FROM jobs WHERE updated_at < ? AND status IN ('SUCCEEDED','FAILED','CANCELLED','EXPIRED','DENIED')",
      )
      .run(cutoff);
    return info.changes;
  }

  createPairingCode(): { pairingId: string; pairingSecret: string; expiresAt: string } {
    const pairingId = `pair_${generateRandomSecret(8)}`;
    const pairingSecret = generateRandomSecret(18); // 144 bits > 128-bit minimum
    const createdAt = this.nowIso();
    const expiresAt = this.nowIso(PAIRING_TTL_MS);
    this.db
      .prepare(
        'INSERT INTO pairing_codes (id, secret_hash, created_at, expires_at, consumed_at) VALUES (?, ?, ?, ?, NULL)',
      )
      .run(pairingId, sha256Hex(pairingSecret), createdAt, expiresAt);
    return { pairingId, pairingSecret, expiresAt };
  }

  pairDevice(pairingSecret: string):
    | { ok: true; deviceId: string; deviceToken: string; expiresAt: string }
    | { ok: false; code: ErrorCode; message: string; statusCode: number } {
    const secretHash = sha256Hex(pairingSecret);
    const nowIso = this.nowIso();

    const tx = this.db.transaction(() => {
      const row = this.db
        .prepare('SELECT id, expires_at, consumed_at FROM pairing_codes WHERE secret_hash = ?')
        .get(secretHash) as { id: string; expires_at: string; consumed_at: string | null } | undefined;

      if (!row) {
        return {
          ok: false as const,
          code: 'UNAUTHORIZED' as const,
          message: 'Invalid pairing secret.',
          statusCode: 401,
        };
      }
      if (row.consumed_at !== null) {
        return {
          ok: false as const,
          code: 'UNAUTHORIZED' as const,
          message: 'Pairing secret has already been used.',
          statusCode: 401,
        };
      }
      if (Date.parse(row.expires_at) <= Date.parse(nowIso)) {
        return {
          ok: false as const,
          code: 'EXPIRED' as const,
          message: 'Pairing secret has expired.',
          statusCode: 401,
        };
      }

      const updated = this.db
        .prepare('UPDATE pairing_codes SET consumed_at = ? WHERE id = ? AND consumed_at IS NULL')
        .run(nowIso, row.id);
      if (updated.changes !== 1) {
        return {
          ok: false as const,
          code: 'CONFLICT' as const,
          message: 'Pairing secret was concurrently consumed.',
          statusCode: 409,
        };
      }

      const deviceId = generateDeviceId();
      const deviceToken = generateRandomSecret(32); // 256 bits
      const expiresAt = this.nowIso(DEVICE_TOKEN_TTL_MS);
      this.db
        .prepare(
          'INSERT INTO devices (id, token_hash, token_expires_at, paired_at, last_seen_at, revoked_at) VALUES (?, ?, ?, ?, NULL, NULL)',
        )
        .run(deviceId, sha256Hex(deviceToken), expiresAt, nowIso);

      return { ok: true as const, deviceId, deviceToken, expiresAt };
    });

    return tx();
  }

  authenticateDevice(deviceId: string, token: string): DeviceRow | null {
    const row = this.db
      .prepare('SELECT * FROM devices WHERE id = ?')
      .get(deviceId) as DeviceRow | undefined;
    if (!row) return null;
    if (row.revoked_at !== null) return null;
    const nowIso = this.nowIso();
    if (Date.parse(row.token_expires_at) <= Date.parse(nowIso)) return null;
    if (sha256Hex(token) !== row.token_hash) return null;

    this.db.prepare('UPDATE devices SET last_seen_at = ? WHERE id = ?').run(nowIso, deviceId);
    return { ...row, last_seen_at: nowIso };
  }

  getDevice(deviceId: string): Omit<DeviceRow, 'token_hash'> | null {
    const row = this.db
      .prepare(
        'SELECT id, token_expires_at, paired_at, last_seen_at, revoked_at FROM devices WHERE id = ?',
      )
      .get(deviceId) as Omit<DeviceRow, 'token_hash'> | undefined;
    return row ?? null;
  }

  listDevices(): Array<Omit<DeviceRow, 'token_hash'>> {
    return this.db
      .prepare(
        'SELECT id, token_expires_at, paired_at, last_seen_at, revoked_at FROM devices ORDER BY paired_at DESC',
      )
      .all() as Array<Omit<DeviceRow, 'token_hash'>>;
  }

  expireStaleJobs(): void {
    const nowIso = this.nowIso();
    const expiredJobs = this.db
      .prepare(
        "SELECT request_id, action, created_at FROM jobs WHERE (status = 'QUEUED' AND ttl_expires_at <= ?) OR (status = 'LEASED' AND (ttl_expires_at <= ? OR lease_expires_at <= ?))",
      )
      .all(nowIso, nowIso, nowIso) as Array<{
      request_id: string;
      action: CommandAction;
      created_at: string;
    }>;

    const updateStmt = this.db.prepare(
      "UPDATE jobs SET status = 'EXPIRED', updated_at = ?, response_json = ? WHERE request_id = ? AND status IN ('QUEUED', 'LEASED')",
    );

    for (const job of expiredJobs) {
      const durationMs = Math.max(0, Date.parse(nowIso) - Date.parse(job.created_at));
      const response: CommandResponse = {
        protocolVersion: 1,
        requestId: job.request_id,
        action: job.action,
        status: 'EXPIRED',
        startedAt: job.created_at,
        finishedAt: nowIso,
        durationMs,
        result: null,
        error: { code: 'EXPIRED', message: 'Job expired before completion.' },
      };
      updateStmt.run(nowIso, JSON.stringify(response), job.request_id);
    }
  }

  enqueueJob(
    deviceId: string,
    request: CommandRequest,
    payloadHash: string,
  ):
    | { ok: true; job: JobRow; deduplicated: boolean }
    | { ok: false; code: ErrorCode; message: string; statusCode: number } {
    const tx = this.db.transaction(() => {
      this.expireStaleJobs();

      const device = this.db
        .prepare('SELECT id, revoked_at, token_expires_at FROM devices WHERE id = ?')
        .get(deviceId) as { id: string; revoked_at: string | null; token_expires_at: string } | undefined;

      if (!device) {
        return {
          ok: false as const,
          code: 'UNAUTHORIZED' as const,
          message: 'Unknown device ID.',
          statusCode: 404,
        };
      }
      const nowIso = this.nowIso();
      if (device.revoked_at !== null || Date.parse(device.token_expires_at) <= Date.parse(nowIso)) {
        return {
          ok: false as const,
          code: 'SESSION_REVOKED' as const,
          message: 'Device credentials are revoked or expired.',
          statusCode: 409,
        };
      }

      const existing = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ?')
        .get(request.requestId) as JobRow | undefined;

      if (existing) {
        if (existing.device_id === deviceId && existing.payload_hash === payloadHash) {
          return { ok: true as const, job: existing, deduplicated: true };
        }
        return {
          ok: false as const,
          code: 'CONFLICT' as const,
          message: 'requestId already exists with a different payload or device.',
          statusCode: 409,
        };
      }

      const activeCount = this.db
        .prepare(
          "SELECT COUNT(*) as cnt FROM jobs WHERE device_id = ? AND status IN ('QUEUED', 'LEASED')",
        )
        .get(deviceId) as { cnt: number };

      if (activeCount.cnt >= MAX_ACTIVE_JOBS_PER_DEVICE) {
        return {
          ok: false as const,
          code: 'BUSY' as const,
          message: `Device job queue full (max ${MAX_ACTIVE_JOBS_PER_DEVICE}).`,
          statusCode: 429,
        };
      }

      const ttlExpiresAt = this.nowIso(JOB_TTL_MS);
      this.db
        .prepare(
          `INSERT INTO jobs (
            request_id, device_id, action, args_json, payload_hash, status,
            lease_id, leased_at, lease_expires_at, ttl_expires_at, created_at, updated_at, response_json
          ) VALUES (?, ?, ?, ?, ?, 'QUEUED', NULL, NULL, NULL, ?, ?, ?, NULL)`,
        )
        .run(
          request.requestId,
          deviceId,
          request.action,
          JSON.stringify(request.args),
          payloadHash,
          ttlExpiresAt,
          nowIso,
          nowIso,
        );

      const inserted = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ?')
        .get(request.requestId) as JobRow;
      return { ok: true as const, job: inserted, deduplicated: false };
    });

    return tx();
  }

  leaseNextJob(deviceId: string): JobRow | null {
    const tx = this.db.transaction(() => {
      this.expireStaleJobs();

      const alreadyLeased = this.db
        .prepare("SELECT * FROM jobs WHERE device_id = ? AND status = 'LEASED' LIMIT 1")
        .get(deviceId) as JobRow | undefined;
      if (alreadyLeased) {
        return null; // At most one leased job at a time
      }

      const next = this.db
        .prepare(
          "SELECT * FROM jobs WHERE device_id = ? AND status = 'QUEUED' ORDER BY created_at ASC LIMIT 1",
        )
        .get(deviceId) as JobRow | undefined;
      if (!next) return null;

      const nowMs = this.nowFn();
      const nowIso = new Date(nowMs).toISOString();
      const leaseExpiryMs = Math.min(nowMs + LEASE_TTL_MS, Date.parse(next.ttl_expires_at));
      const leaseExpiresAt = new Date(leaseExpiryMs).toISOString();
      const leaseId = generateLeaseId();

      const updated = this.db
        .prepare(
          "UPDATE jobs SET status = 'LEASED', lease_id = ?, leased_at = ?, lease_expires_at = ?, updated_at = ? WHERE request_id = ? AND status = 'QUEUED'",
        )
        .run(leaseId, nowIso, leaseExpiresAt, nowIso, next.request_id);

      if (updated.changes !== 1) return null;
      return this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ?')
        .get(next.request_id) as JobRow;
    });

    return tx();
  }

  completeJob(
    deviceId: string,
    requestId: string,
    leaseId: string,
    response: CommandResponse,
  ):
    | { ok: true; job: JobRow; idempotent: boolean }
    | { ok: false; code: ErrorCode; message: string; statusCode: number } {
    const tx = this.db.transaction(() => {
      this.expireStaleJobs();

      const job = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ? AND device_id = ?')
        .get(requestId, deviceId) as JobRow | undefined;

      if (!job) {
        return {
          ok: false as const,
          code: 'INVALID_REQUEST' as const,
          message: 'Job not found for device.',
          statusCode: 404,
        };
      }

      const serialized = JSON.stringify(response);
      if (job.status !== 'LEASED' && job.status !== 'QUEUED') {
        if (job.lease_id === leaseId && job.response_json === serialized) {
          return { ok: true as const, job, idempotent: true };
        }
        return {
          ok: false as const,
          code: 'CONFLICT' as const,
          message: `Job is already in terminal state ${job.status}.`,
          statusCode: 409,
        };
      }

      if (job.status !== 'LEASED' || job.lease_id !== leaseId) {
        return {
          ok: false as const,
          code: 'UNAUTHORIZED' as const,
          message: 'Invalid or mismatched leaseId.',
          statusCode: 403,
        };
      }

      const nowIso = this.nowIso();
      this.db
        .prepare(
          "UPDATE jobs SET status = ?, updated_at = ?, response_json = ? WHERE request_id = ? AND status = 'LEASED' AND lease_id = ?",
        )
        .run(response.status, nowIso, serialized, requestId, leaseId);

      const updated = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ?')
        .get(requestId) as JobRow;
      return { ok: true as const, job: updated, idempotent: false };
    });

    return tx();
  }

  getJob(deviceId: string, requestId: string): JobRow | null {
    const tx = this.db.transaction(() => {
      this.expireStaleJobs();
      const row = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ? AND device_id = ?')
        .get(requestId, deviceId) as JobRow | undefined;
      return row ?? null;
    });
    return tx();
  }

  cancelJob(
    deviceId: string,
    requestId: string,
  ):
    | { ok: true; job: JobRow }
    | { ok: false; code: ErrorCode; message: string; statusCode: number } {
    const tx = this.db.transaction(() => {
      this.expireStaleJobs();
      const job = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ? AND device_id = ?')
        .get(requestId, deviceId) as JobRow | undefined;
      if (!job) {
        return {
          ok: false as const,
          code: 'INVALID_REQUEST' as const,
          message: 'Job not found.',
          statusCode: 404,
        };
      }

      if (job.status === 'QUEUED' || job.status === 'LEASED') {
        const nowIso = this.nowIso();
        const durationMs = Math.max(0, Date.parse(nowIso) - Date.parse(job.created_at));
        const cancelResp: CommandResponse = {
          protocolVersion: 1,
          requestId: job.request_id,
          action: job.action,
          status: 'CANCELLED',
          startedAt: job.created_at,
          finishedAt: nowIso,
          durationMs,
          result: null,
          error: { code: 'CANCELLED', message: 'Job cancelled by controller.' },
        };
        this.db
          .prepare(
            "UPDATE jobs SET status = 'CANCELLED', updated_at = ?, response_json = ? WHERE request_id = ? AND status IN ('QUEUED', 'LEASED')",
          )
          .run(nowIso, JSON.stringify(cancelResp), requestId);
      }

      const updated = this.db
        .prepare('SELECT * FROM jobs WHERE request_id = ?')
        .get(requestId) as JobRow;
      return { ok: true as const, job: updated };
    });

    return tx();
  }

  revokeDevice(deviceId: string): boolean {
    const tx = this.db.transaction(() => {
      const existing = this.db
        .prepare('SELECT id FROM devices WHERE id = ?')
        .get(deviceId) as { id: string } | undefined;
      if (!existing) return false;

      const nowIso = this.nowIso();
      this.db.prepare('UPDATE devices SET revoked_at = ? WHERE id = ?').run(nowIso, deviceId);

      const openJobs = this.db
        .prepare(
          "SELECT request_id, action, created_at FROM jobs WHERE device_id = ? AND status IN ('QUEUED', 'LEASED')",
        )
        .all(deviceId) as Array<{ request_id: string; action: CommandAction; created_at: string }>;

      const cancelStmt = this.db.prepare(
        "UPDATE jobs SET status = 'CANCELLED', updated_at = ?, response_json = ? WHERE request_id = ?",
      );
      for (const job of openJobs) {
        const durationMs = Math.max(0, Date.parse(nowIso) - Date.parse(job.created_at));
        const resp: CommandResponse = {
          protocolVersion: 1,
          requestId: job.request_id,
          action: job.action,
          status: 'CANCELLED',
          startedAt: job.created_at,
          finishedAt: nowIso,
          durationMs,
          result: null,
          error: { code: 'SESSION_REVOKED', message: 'Device credentials revoked.' },
        };
        cancelStmt.run(nowIso, JSON.stringify(resp), job.request_id);
      }
      return true;
    });

    return tx();
  }
}
