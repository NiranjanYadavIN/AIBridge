import express, { Express, NextFunction, Request, Response } from 'express';
import {
  AuthConfig,
  requireAdmin,
  requireAdminOrMatchingDevice,
  requireController,
  requireDevice,
} from './auth.js';
import { constantTimeEqual } from './crypto.js';
import { RelayStore } from './db.js';
import { RelayJobService } from './jobService.js';
import { createMcpRouteHandler } from './mcpAdapter.js';
import { createMcpAuthMiddleware, McpOidcConfig } from './mcpAuth.js';
import { CommandRequest, validateCommandResponse } from './protocol.js';
import { SlidingWindowLimiter } from './rateLimit.js';

export interface RelayAppOptions {
  store: RelayStore;
  auth: AuthConfig;
  mcpConfig: McpOidcConfig;
  nowFn?: () => number;
}

export function createRelayApp(options: RelayAppOptions): {
  app: Express;
  jobService: RelayJobService;
} {
  const { store, auth, mcpConfig } = options;
  const nowFn = options.nowFn ?? (() => Date.now());
  const jobService = new RelayJobService(store);

  const app = express();
  app.disable('x-powered-by');
  app.use(express.json({ limit: '16kb', strict: true }));

  // Handle JSON parse & payload-too-large errors cleanly without leaking stack traces
  app.use((err: unknown, _req: Request, res: Response, next: NextFunction) => {
    if (err && typeof err === 'object' && 'status' in err) {
      const status = Number((err as { status?: number }).status);
      if (status === 413) {
        res.status(413).json({
          error: { code: 'INVALID_REQUEST', message: 'Payload exceeds 16 KiB limit.' },
        });
        return;
      }
      if (status === 400) {
        res.status(400).json({
          error: { code: 'INVALID_REQUEST', message: 'Malformed JSON body.' },
        });
        return;
      }
    }
    next(err);
  });

  const pairIpLimiter = new SlidingWindowLimiter(5, 60_000, nowFn);
  const pairGlobalLimiter = new SlidingWindowLimiter(20, 60_000, nowFn);
  const controllerLimiter = new SlidingWindowLimiter(60, 60_000, nowFn);
  const devicePollLimiter = new SlidingWindowLimiter(120, 60_000, nowFn);

  // Minimal liveness — exposes no device or user data
  app.get('/healthz', (_req: Request, res: Response) => {
    res.status(200).json({ ok: true, protocolVersion: 1 });
  });

  // Protected Resource Metadata for OAuth 2.1/OIDC discovery when configured
  app.get('/.well-known/oauth-protected-resource', (req: Request, res: Response) => {
    if (!mcpConfig.publicEnabled || !mcpConfig.issuer) {
      res.status(404).json({ error: { code: 'NOT_READY', message: 'Public MCP OAuth not configured.' } });
      return;
    }
    const baseUrl = `${req.protocol}://${req.get('host') ?? 'localhost'}`;
    res.status(200).json({
      resource: mcpConfig.audience || `${baseUrl}/mcp`,
      authorization_servers: [mcpConfig.issuer],
      scopes_supported: mcpConfig.requiredScope ? [mcpConfig.requiredScope] : [],
      bearer_methods_supported: ['header'],
    });
  });

  // Admin: generate one-time pairing secret
  app.post('/v1/pairing-codes', requireAdmin(auth), (_req: Request, res: Response) => {
    store.purgeExpiredDiagnostics();
    const created = store.createPairingCode();
    res.status(201).json(created);
  });

  // Device: consume one-time pairing secret and receive scoped device token
  app.post('/v1/devices/pair', (req: Request, res: Response) => {
    const clientIp = req.ip || 'unknown';
    if (!pairGlobalLimiter.allow('global') || !pairIpLimiter.allow(clientIp)) {
      res.status(429).json({
        error: { code: 'BUSY', message: 'Too many pairing attempts. Try again later.' },
      });
      return;
    }
    const body = req.body as Record<string, unknown> | undefined;
    if (!body || typeof body !== 'object' || Array.isArray(body)) {
      res.status(400).json({
        error: { code: 'INVALID_REQUEST', message: 'Expected JSON object with pairingSecret.' },
      });
      return;
    }
    const keys = Object.keys(body);
    if (keys.length !== 1 || keys[0] !== 'pairingSecret' || typeof body.pairingSecret !== 'string') {
      res.status(400).json({
        error: { code: 'INVALID_REQUEST', message: 'Expected exactly {pairingSecret}.' },
      });
      return;
    }
    const pairingSecret = body.pairingSecret.trim();
    if (pairingSecret.length < 12 || pairingSecret.length > 256) {
      res.status(400).json({
        error: { code: 'INVALID_REQUEST', message: 'Invalid pairingSecret format.' },
      });
      return;
    }

    const result = store.pairDevice(pairingSecret);
    if (!result.ok) {
      res.status(result.statusCode).json({
        error: { code: result.code, message: result.message },
      });
      return;
    }
    res.status(201).json({
      deviceId: result.deviceId,
      deviceToken: result.deviceToken,
      expiresAt: result.expiresAt,
    });
  });

  // Controller: list paired devices (no token hashes exposed)
  app.get('/v1/devices', requireController(auth), (_req: Request, res: Response) => {
    res.status(200).json({ devices: store.listDevices() });
  });

  // Controller: validate & enqueue command job
  app.post('/v1/devices/:id/jobs', requireController(auth), (req: Request, res: Response) => {
    if (!controllerLimiter.allow(req.ip || 'ctrl')) {
      res.status(429).json({ error: { code: 'BUSY', message: 'Controller rate limit exceeded.' } });
      return;
    }
    const deviceId = String(req.params.id ?? '');
    const outcome = jobService.enqueueValidated(deviceId, req.body);
    if (!outcome.ok) {
      res.status(outcome.statusCode).json({
        error: { code: outcome.code, message: outcome.message },
      });
      return;
    }
    res.status(outcome.deduplicated ? 200 : 202).json({
      requestId: outcome.job.request_id,
      deviceId: outcome.job.device_id,
      action: outcome.job.action,
      status: outcome.job.status,
      ttlExpiresAt: outcome.job.ttl_expires_at,
      deduplicated: outcome.deduplicated,
    });
  });

  // Device: atomically lease at most one pending job, or 204
  app.get(
    '/v1/devices/:id/jobs/next',
    requireDevice(store),
    (req: Request, res: Response) => {
      const deviceId = String(req.params.id ?? '');
      if (!devicePollLimiter.allow(deviceId)) {
        res.status(429).json({ error: { code: 'BUSY', message: 'Polling too fast.' } });
        return;
      }
      const leased = store.leaseNextJob(deviceId);
      if (!leased) {
        res.status(204).end();
        return;
      }
      const jobPayload: CommandRequest = {
        protocolVersion: 1,
        requestId: leased.request_id,
        action: leased.action,
        args: JSON.parse(leased.args_json) as Record<string, unknown>,
      };
      res.status(200).json({
        leaseId: leased.lease_id,
        expiresAt: leased.lease_expires_at,
        job: jobPayload,
      });
    },
  );

  // Device: submit real terminal result with lease ID
  app.post(
    '/v1/devices/:id/jobs/:requestId/complete',
    requireDevice(store),
    (req: Request, res: Response) => {
      const deviceId = String(req.params.id ?? '');
      const requestId = String(req.params.requestId ?? '');
      const body = req.body as Record<string, unknown> | undefined;
      if (!body || typeof body !== 'object' || Array.isArray(body)) {
        res.status(400).json({ error: { code: 'INVALID_REQUEST', message: 'Invalid body.' } });
        return;
      }
      const keys = Object.keys(body);
      if (keys.length !== 2 || typeof body.leaseId !== 'string' || !body.response) {
        res.status(400).json({
          error: { code: 'INVALID_REQUEST', message: 'Expected {leaseId, response}.' },
        });
        return;
      }

      const existing = store.getJob(deviceId, requestId);
      if (!existing) {
        res.status(404).json({ error: { code: 'INVALID_REQUEST', message: 'Job not found.' } });
        return;
      }

      const validatedResp = validateCommandResponse(
        body.response,
        existing.request_id,
        existing.action,
      );
      if (!validatedResp.ok) {
        res.status(400).json({
          error: { code: 'INVALID_REQUEST', message: validatedResp.message },
        });
        return;
      }

      const completed = store.completeJob(
        deviceId,
        existing.request_id,
        body.leaseId,
        validatedResp.response,
      );
      if (!completed.ok) {
        res.status(completed.statusCode).json({
          error: { code: completed.code, message: completed.message },
        });
        return;
      }

      res.status(200).json({
        requestId: completed.job.request_id,
        status: completed.job.status,
        idempotent: completed.idempotent,
      });
    },
  );

  // Controller OR matching Device: read job status/result
  app.get('/v1/devices/:id/jobs/:requestId', (req: Request, res: Response) => {
    const deviceId = String(req.params.id ?? '');
    const requestId = String(req.params.requestId ?? '');
    const authHeader = req.header('authorization') ?? '';
    const token = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';

    const isCtrl =
      !!token && !!auth.controllerSecret && constantTimeEqual(token, auth.controllerSecret);
    const isDev = !!token && !!store.authenticateDevice(deviceId, token);
    if (!isCtrl && !isDev) {
      res.status(401).json({ error: { code: 'UNAUTHORIZED', message: 'Authentication required.' } });
      return;
    }

    const job = store.getJob(deviceId, requestId);
    if (!job) {
      res.status(404).json({ error: { code: 'INVALID_REQUEST', message: 'Job not found.' } });
      return;
    }

    res.status(200).json({
      requestId: job.request_id,
      deviceId: job.device_id,
      action: job.action,
      status: job.status,
      createdAt: job.created_at,
      updatedAt: job.updated_at,
      ttlExpiresAt: job.ttl_expires_at,
      response: job.response_json ? JSON.parse(job.response_json) : null,
      resultOrigin: job.response_json ? 'device_returned' : null,
    });
  });

  // Controller: cancel pending or active job
  app.post(
    '/v1/devices/:id/jobs/:requestId/cancel',
    requireController(auth),
    (req: Request, res: Response) => {
      const deviceId = String(req.params.id ?? '');
      const requestId = String(req.params.requestId ?? '');
      const outcome = store.cancelJob(deviceId, requestId);
      if (!outcome.ok) {
        res.status(outcome.statusCode).json({
          error: { code: outcome.code, message: outcome.message },
        });
        return;
      }
      res.status(200).json({
        requestId: outcome.job.request_id,
        status: outcome.job.status,
        response: outcome.job.response_json ? JSON.parse(outcome.job.response_json) : null,
      });
    },
  );

  // Admin or matching Device: revoke device credentials and cancel open jobs
  app.post(
    '/v1/devices/:id/revoke',
    requireAdminOrMatchingDevice(auth, store),
    (req: Request, res: Response) => {
      const deviceId = String(req.params.id ?? '');
      const revoked = store.revokeDevice(deviceId);
      if (!revoked) {
        res.status(404).json({ error: { code: 'INVALID_REQUEST', message: 'Device not found.' } });
        return;
      }
      res.status(200).json({ deviceId, revoked: true });
    },
  );

  // Streamable HTTP MCP Adapter
  const mcpAuth = createMcpAuthMiddleware(mcpConfig);
  const mcpHandler = createMcpRouteHandler(jobService);
  app.post('/mcp', mcpAuth, mcpHandler);
  app.get('/mcp', mcpAuth, mcpHandler);
  app.delete('/mcp', mcpAuth, mcpHandler);

  return { app, jobService };
}
