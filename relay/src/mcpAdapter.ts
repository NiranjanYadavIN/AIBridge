import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { StreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/streamableHttp.js';
import { Request, Response } from 'express';
import { z } from 'zod';
import { RelayJobService } from './jobService.js';
import { McpRequest } from './mcpAuth.js';
import { CommandAction, FIXTURE_FIELDS, FIXTURE_TARGETS, MAX_FILL_CODE_POINTS } from './protocol.js';

function createConfiguredMcpServer(jobService: RelayJobService, boundDeviceId: string): McpServer {
  const server = new McpServer({
    name: 'revabridge-mcp',
    version: '2.0.0',
  });

  const runTool = async (action: CommandAction, args: Record<string, unknown>) => {
    const outcome = await jobService.dispatchAndWait(boundDeviceId, action, args);
    if (!outcome.ok) {
      return {
        isError: true,
        content: [
          {
            type: 'text' as const,
            text: JSON.stringify({
              status: 'FAILED',
              error: { code: outcome.code, message: outcome.message },
            }),
          },
        ],
      };
    }

    const resp = outcome.response;
    const isError = resp.status !== 'SUCCEEDED';
    return {
      isError,
      content: [
        {
          type: 'text' as const,
          text: JSON.stringify({
            source: 'device_returned',
            ...resp,
          }),
        },
      ],
    };
  };

  server.registerTool(
    'revabridge_run_test',
    {
      title: 'Run Local Diagnostic Test',
      description:
        'Reloads the bundled local test page on the paired RevaBridge phone (after owner approval) and returns the live page title and 8-character code.',
      inputSchema: z.object({}).strict(),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: false,
        openWorldHint: false,
      },
    },
    async () => runTool('RUN_TEST', {}),
  );

  server.registerTool(
    'revabridge_open_fixture',
    {
      title: 'Open Bundled Automation Fixture',
      description:
        'Loads the bundled local automation_fixture.html page on the paired RevaBridge phone (after owner approval).',
      inputSchema: z.object({}).strict(),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async () => runTool('OPEN_FIXTURE', {}),
  );

  server.registerTool(
    'revabridge_read_fixture',
    {
      title: 'Read Mapped Fixture Field',
      description:
        'Reads one predeclared DOM element (heading, message, counter, or input) from the loaded automation fixture.',
      inputSchema: z
        .object({
          field: z.enum(FIXTURE_FIELDS),
        })
        .strict(),
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async ({ field }) => runTool('READ_FIXTURE', { field }),
  );

  server.registerTool(
    'revabridge_click_fixture',
    {
      title: 'Click Mapped Fixture Button',
      description:
        'Clicks the increment or reset button on the loaded automation fixture after explicit owner approval.',
      inputSchema: z
        .object({
          target: z.enum(FIXTURE_TARGETS),
        })
        .strict(),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: false,
        openWorldHint: false,
      },
    },
    async ({ target }) => runTool('CLICK_FIXTURE', { target }),
  );

  server.registerTool(
    'revabridge_fill_fixture',
    {
      title: 'Fill Mapped Fixture Input',
      description:
        'Enters bounded text (max 120 characters, no control chars) into the fixture input without submitting.',
      inputSchema: z
        .object({
          text: z.string().max(MAX_FILL_CODE_POINTS * 4),
        })
        .strict(),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: false,
        openWorldHint: false,
      },
    },
    async ({ text }) => runTool('FILL_FIXTURE', { text }),
  );

  server.registerTool(
    'revabridge_open_public_demo',
    {
      title: 'Open Read-Only Public Demo',
      description:
        'Opens https://example.com/ in a separate read-only WebView on the connected phone after explicit owner approval.',
      inputSchema: z.object({}).strict(),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: true,
      },
    },
    async () => runTool('OPEN_PUBLIC_DEMO', {}),
  );

  return server;
}

export function createMcpRouteHandler(jobService: RelayJobService) {
  return async (req: McpRequest, res: Response): Promise<void> => {
    const auth = req.mcpAuth;
    if (!auth) {
      res.status(401).json({ error: { code: 'UNAUTHORIZED', message: 'Missing MCP auth context.' } });
      return;
    }

    if (req.method === 'GET' || req.method === 'DELETE') {
      res.status(405).json({
        error: {
          code: 'INVALID_REQUEST',
          message: 'Stateless Streamable HTTP MCP endpoint accepts POST requests only.',
        },
      });
      return;
    }

    const server = createConfiguredMcpServer(jobService, auth.deviceId);
    const transport = new StreamableHTTPServerTransport({
      sessionIdGenerator: undefined,
    });

    res.on('close', () => {
      void transport.close();
      void server.close();
    });

    try {
      await server.connect(transport);
      await transport.handleRequest(req, res, req.body);
    } catch {
      if (!res.headersSent) {
        res.status(500).json({
          jsonrpc: '2.0',
          error: { code: -32603, message: 'Internal MCP adapter error' },
          id: null,
        });
      }
    }
  };
}
