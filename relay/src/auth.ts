import { NextFunction, Request, Response } from 'express';
import { constantTimeEqual } from './crypto.js';
import { RelayStore } from './db.js';

export interface AuthConfig {
  adminSecret: string;
  controllerSecret: string;
}

export function extractBearerToken(req: Request): string | null {
  const header = req.header('authorization');
  if (!header) return null;
  const parts = header.split(' ');
  if (parts.length !== 2 || parts[0].toLowerCase() !== 'bearer') return null;
  const token = parts[1].trim();
  return token.length > 0 ? token : null;
}

export function requireAdmin(auth: AuthConfig) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const token = extractBearerToken(req);
    if (!token || !auth.adminSecret || !constantTimeEqual(token, auth.adminSecret)) {
      res.status(401).json({ error: { code: 'UNAUTHORIZED', message: 'Admin authentication required.' } });
      return;
    }
    next();
  };
}

export function requireController(auth: AuthConfig) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const token = extractBearerToken(req);
    const validController =
      !!token && !!auth.controllerSecret && constantTimeEqual(token, auth.controllerSecret);
    if (!validController) {
      res.status(401).json({
        error: { code: 'UNAUTHORIZED', message: 'Controller authentication required.' },
      });
      return;
    }
    next();
  };
}

export function requireDevice(store: RelayStore) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const token = extractBearerToken(req);
    const deviceId = String(req.params.id ?? '');
    if (!token || !deviceId) {
      res.status(401).json({ error: { code: 'UNAUTHORIZED', message: 'Device token required.' } });
      return;
    }
    const device = store.authenticateDevice(deviceId, token);
    if (!device) {
      res.status(401).json({
        error: { code: 'UNAUTHORIZED', message: 'Invalid, expired, or revoked device token.' },
      });
      return;
    }
    next();
  };
}

export function requireAdminOrMatchingDevice(auth: AuthConfig, store: RelayStore) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const token = extractBearerToken(req);
    const deviceId = String(req.params.id ?? '');
    if (!token) {
      res.status(401).json({ error: { code: 'UNAUTHORIZED', message: 'Authentication required.' } });
      return;
    }
    if (auth.adminSecret && constantTimeEqual(token, auth.adminSecret)) {
      next();
      return;
    }
    if (deviceId && store.authenticateDevice(deviceId, token)) {
      next();
      return;
    }
    res.status(401).json({ error: { code: 'UNAUTHORIZED', message: 'Invalid credentials for revoke.' } });
  };
}
