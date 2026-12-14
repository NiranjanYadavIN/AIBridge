import { NextFunction, Request, Response } from 'express';
import { createRemoteJWKSet, jwtVerify } from 'jose';
import { extractBearerToken } from './auth.js';
import { constantTimeEqual } from './crypto.js';

export interface McpOidcConfig {
  publicEnabled: boolean;
  issuer: string;
  audience: string;
  jwksUri: string;
  requiredScope: string;
  authorizedSubject: string;
  authorizedDeviceId: string;
  localDevBearerEnabled: boolean;
  localDevBearerToken: string;
  localDevDeviceId: string;
}

export interface AuthenticatedMcpContext {
  subject: string;
  deviceId: string;
  mode: 'oidc' | 'local_dev_bearer';
}

export type McpRequest = Request & { mcpAuth?: AuthenticatedMcpContext };

export function createMcpAuthMiddleware(config: McpOidcConfig) {
  const jwks =
    config.publicEnabled && config.jwksUri
      ? createRemoteJWKSet(new URL(config.jwksUri))
      : null;

  return async (req: McpRequest, res: Response, next: NextFunction): Promise<void> => {
    const token = extractBearerToken(req);

    if (config.publicEnabled) {
      if (!jwks || !config.issuer || !config.audience || !config.authorizedDeviceId ||
          !config.authorizedSubject || !config.requiredScope) {
        res.status(503).json({
          error: {
            code: 'UNAUTHORIZED',
            message: 'Public MCP OAuth 2.1/OIDC provider is not completely configured.',
          },
        });
        return;
      }
      if (!token) {
        res.setHeader(
          'WWW-Authenticate',
          `Bearer realm="revabridge-mcp", scope="${config.requiredScope}"`,
        );
        res.status(401).json({
          error: { code: 'UNAUTHORIZED', message: 'Bearer OAuth access token required.' },
        });
        return;
      }
      try {
        const { payload } = await jwtVerify(token, jwks, {
          issuer: config.issuer,
          audience: config.audience,
        });
        const sub = typeof payload.sub === 'string' ? payload.sub : '';
        if (config.authorizedSubject && sub !== config.authorizedSubject) {
          res.status(403).json({
            error: { code: 'UNAUTHORIZED', message: 'Token subject is not authorized for this device.' },
          });
          return;
        }
        const scopeClaim = typeof payload.scope === 'string' ? payload.scope.split(/\s+/) : [];
        const scpClaim = Array.isArray(payload.scp) ? payload.scp.map(String) : [];
        const scopes = new Set([...scopeClaim, ...scpClaim]);
        if (config.requiredScope && !scopes.has(config.requiredScope)) {
          res.status(403).json({
            error: { code: 'UNAUTHORIZED', message: `Missing required scope: ${config.requiredScope}` },
          });
          return;
        }
        req.mcpAuth = {
          subject: sub || 'oidc_subject',
          deviceId: config.authorizedDeviceId,
          mode: 'oidc',
        };
        next();
        return;
      } catch {
        res.status(401).json({
          error: { code: 'UNAUTHORIZED', message: 'Invalid, expired, or wrong-audience OAuth token.' },
        });
        return;
      }
    }

    // Local/private developer inspector bearer token (explicitly opted-in only)
    if (
      config.localDevBearerEnabled &&
      config.localDevBearerToken &&
      config.localDevDeviceId &&
      token &&
      constantTimeEqual(token, config.localDevBearerToken)
    ) {
      req.mcpAuth = {
        subject: 'local_dev_inspector',
        deviceId: config.localDevDeviceId,
        mode: 'local_dev_bearer',
      };
      next();
      return;
    }

    res.status(401).json({
      error: {
        code: 'UNAUTHORIZED',
        message: 'MCP endpoint is disabled or bearer authorization is invalid.',
      },
    });
  };
}
