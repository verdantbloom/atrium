// Test doubles for the tools e2e, written from atrium-server's spec (features/tools.md): an OpenAPI web service, an
// MCP server over streamable HTTP (JSON-RPC 2.0) that may require OAuth, and an OAuth 2.1 authorization server
// (RFC 8414 metadata, RFC 7591 dynamic registration, PKCE S256, RFC 7009 revocation, RFC 9207 `iss`). Each binds an
// ephemeral port on 127.0.0.1 (port 0) inside the test process, so stopping the test stops them.
//
// A .js module: scripts/e2e.sh runs only *.mjs files, so this is not run as a test.
import crypto from 'node:crypto';
import http from 'node:http';

const json = (res, status, body, headers = {}) => {
  res.writeHead(status, { 'Content-Type': 'application/json', ...headers });
  res.end(JSON.stringify(body));
};

const readBody = (req) =>
  new Promise((resolve) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
  });

async function listen(handler) {
  const server = http.createServer((req, res) => {
    // the browser asks pages it shows (the consent page) for an icon
    if (req.url === '/favicon.ico') {
      res.writeHead(204);
      return res.end();
    }
    Promise.resolve(handler(req, res)).catch((err) => {
      try {
        json(res, 500, { error: String(err) });
      } catch {}
    });
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const { port } = server.address();
  return { server, port, url: `http://127.0.0.1:${port}`, close: () => new Promise((r) => server.close(() => r())) };
}

const b64url = (buf) => Buffer.from(buf).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

/** The OpenAPI 3.1 document of the ticket service (TOOL-9, TOOL-11). */
export function ticketSpec() {
  return {
    openapi: '3.1.0',
    info: { title: 'Ticket service', version: '2.4.0' },
    servers: [{ url: 'https://elsewhere.example' }],
    paths: {
      '/tickets': {
        get: { operationId: 'listTickets', summary: 'List tickets', parameters: [{ name: 'status', in: 'query', schema: { type: 'array', items: { type: 'string' } } }], responses: { 200: { description: 'ok' } } },
      },
      '/tickets/{id}': {
        get: { summary: 'Get one ticket', parameters: [{ name: 'id', in: 'path', required: true, schema: { type: 'string' } }], responses: { 200: { description: 'ok' } } },
        post: {
          operationId: 'updateTicket',
          summary: 'Update a ticket',
          parameters: [{ name: 'id', in: 'path', required: true, schema: { type: 'string' } }],
          requestBody: { required: true, content: { 'application/json': { schema: { type: 'object', properties: { title: { type: 'string' }, priority: { type: 'integer' } } } } } },
          responses: { 200: { description: 'ok' } },
        },
        delete: { operationId: 'listTickets', summary: 'Close a ticket (a duplicate operationId)', parameters: [{ name: 'id', in: 'path', required: true, schema: { type: 'string' } }], responses: { 204: { description: 'gone' } } },
      },
      '/upload': {
        post: {
          operationId: 'uploadAttachment',
          requestBody: { required: true, content: { 'multipart/form-data': { schema: { type: 'object', properties: { file: { type: 'string', format: 'binary' } } } } } },
          responses: { 200: { description: 'ok' } },
        },
      },
    },
  };
}

/**
 * The ticket service: `GET <prefix>/openapi.json` (the spec above), `GET /swagger/openapi.json` (Swagger 2.0, refused),
 * `GET /keyed/openapi.json` (needs `X-Api-Key: <key>`), the operations. `requests` records every request.
 */
export async function openApiService({ key = 'tk-secret-1' } = {}) {
  const requests = [];
  const svc = await listen(async (req, res) => {
    const u = new URL(req.url, 'http://x');
    requests.push({ method: req.method, path: u.pathname, headers: req.headers });
    if (u.pathname === '/api/openapi.json') return json(res, 200, ticketSpec());
    if (u.pathname === '/swagger/openapi.json') return json(res, 200, { swagger: '2.0', info: { title: 'Old', version: '1' }, paths: {} });
    if (u.pathname === '/keyed/openapi.json') {
      if (req.headers['x-api-key'] !== key) return json(res, 401, { error: 'bad key' });
      return json(res, 200, ticketSpec());
    }
    if (u.pathname.startsWith('/api/tickets')) return json(res, 200, { ok: true });
    return json(res, 404, { error: 'not found' });
  });
  return { ...svc, requests, key };
}

/**
 * An authorization server. Dynamic registration; `/authorize` shows a consent page whose "Allow" button redirects
 * back with a code (and `iss`); `/token` checks PKCE, `redirect_uri` and `resource`; `/revoke` records revocations.
 */
export async function authorizationServer({ scopes = ['tickets.read', 'tickets.write'] } = {}) {
  const clients = new Map();
  const codes = new Map();
  const tokens = new Map();
  const log = { registrations: [], authorizations: [], tokenRequests: [], revocations: [] };
  let issuer = '';
  const as = await listen(async (req, res) => {
    const u = new URL(req.url, issuer || 'http://x');
    if (u.pathname === '/.well-known/oauth-authorization-server' || u.pathname === '/.well-known/openid-configuration') {
      return json(res, 200, {
        issuer,
        authorization_endpoint: `${issuer}/authorize`,
        token_endpoint: `${issuer}/token`,
        registration_endpoint: `${issuer}/register`,
        revocation_endpoint: `${issuer}/revoke`,
        response_types_supported: ['code'],
        grant_types_supported: ['authorization_code', 'refresh_token'],
        code_challenge_methods_supported: ['S256'],
        token_endpoint_auth_methods_supported: ['none', 'client_secret_basic'],
        scopes_supported: scopes,
        authorization_response_iss_parameter_supported: true,
      });
    }
    if (u.pathname === '/register' && req.method === 'POST') {
      const body = JSON.parse((await readBody(req)) || '{}');
      const id = `client-${crypto.randomUUID()}`;
      clients.set(id, body);
      log.registrations.push({ clientId: id, ...body });
      return json(res, 201, { client_id: id, client_id_issued_at: Math.floor(Date.now() / 1000), ...body });
    }
    if (u.pathname === '/authorize' && req.method === 'GET') {
      const q = Object.fromEntries(u.searchParams);
      log.authorizations.push(q);
      const client = clients.get(q.client_id);
      const okRedirect = client && (client.redirect_uris || []).includes(q.redirect_uri);
      if (!okRedirect || q.response_type !== 'code' || q.code_challenge_method !== 'S256' || !q.code_challenge || !q.state) {
        res.writeHead(400, { 'Content-Type': 'text/plain' });
        return res.end('invalid authorization request');
      }
      const approve = new URL(`${issuer}/authorize/decide`);
      for (const [k, v] of Object.entries(q)) approve.searchParams.set(k, v);
      const deny = new URL(approve);
      deny.searchParams.set('deny', '1');
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      return res.end(
        `<!doctype html><html lang="en"><head><meta charset="utf-8"><title>Sign in to Ticket desk</title></head><body>` +
          `<main><h1>Ticket desk sign-in</h1><p>Atrium asks for: ${(q.scope || '').replace(/[<>&"]/g, '')}</p>` +
          `<a id="allow" href="${approve.href.replace(/&/g, '&amp;')}">Allow</a> <a id="deny" href="${deny.href.replace(/&/g, '&amp;')}">Deny</a></main></body></html>`,
      );
    }
    if (u.pathname === '/authorize/decide') {
      const q = Object.fromEntries(u.searchParams);
      const back = new URL(q.redirect_uri);
      back.searchParams.set('state', q.state);
      back.searchParams.set('iss', issuer);
      if (q.deny) {
        back.searchParams.set('error', 'access_denied');
      } else {
        const code = b64url(crypto.randomBytes(24));
        codes.set(code, { ...q, used: false });
        back.searchParams.set('code', code);
      }
      res.writeHead(302, { Location: back.href });
      return res.end();
    }
    if (u.pathname === '/token' && req.method === 'POST') {
      const form = Object.fromEntries(new URLSearchParams(await readBody(req)));
      log.tokenRequests.push(form);
      if (form.grant_type === 'authorization_code') {
        const c = codes.get(form.code);
        const challenge = form.code_verifier ? b64url(crypto.createHash('sha256').update(form.code_verifier).digest()) : null;
        if (!c || c.used || c.redirect_uri !== form.redirect_uri || challenge !== c.code_challenge || c.resource !== form.resource) {
          return json(res, 400, { error: 'invalid_grant' });
        }
        c.used = true;
        const access = `at-${b64url(crypto.randomBytes(16))}`;
        const refresh = `rt-${b64url(crypto.randomBytes(16))}`;
        tokens.set(access, { scope: c.scope, resource: c.resource });
        return json(res, 200, { access_token: access, refresh_token: refresh, token_type: 'Bearer', expires_in: 3600, scope: c.scope });
      }
      return json(res, 400, { error: 'unsupported_grant_type' });
    }
    if (u.pathname === '/revoke' && req.method === 'POST') {
      log.revocations.push(Object.fromEntries(new URLSearchParams(await readBody(req))));
      res.writeHead(200);
      return res.end();
    }
    return json(res, 404, { error: 'not found' });
  });
  issuer = as.url;
  return { ...as, issuer, log, tokens, isValid: (t) => tokens.has(t) };
}

/**
 * An MCP server (streamable HTTP, protocol 2025-06-18) at `<url>/mcp`, offering `tools`. With `as` (an
 * authorizationServer), every request needs a bearer token that server issued; without one it answers 401 with
 * `WWW-Authenticate: Bearer resource_metadata=…`, and serves the protected resource metadata (RFC 9728).
 */
export async function mcpServer({ name = 'Ticket desk', tools = defaultMcpTools(), as = null } = {}) {
  const log = [];
  let base = '';
  const sessions = new Set();
  const srv = await listen(async (req, res) => {
    const u = new URL(req.url, 'http://x');
    if (u.pathname === '/.well-known/oauth-protected-resource/mcp' || u.pathname === '/.well-known/oauth-protected-resource') {
      if (!as) return json(res, 404, { error: 'not found' });
      return json(res, 200, { resource: `${base}/mcp`, authorization_servers: [as.issuer], scopes_supported: ['tickets.read', 'tickets.write'], bearer_methods_supported: ['header'] });
    }
    if (u.pathname !== '/mcp') return json(res, 404, { error: 'not found' });
    if (req.method === 'DELETE') {
      sessions.delete(req.headers['mcp-session-id']);
      res.writeHead(200);
      return res.end();
    }
    if (req.method !== 'POST') {
      res.writeHead(405);
      return res.end();
    }
    const raw = await readBody(req);
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch {
      return json(res, 400, { jsonrpc: '2.0', id: null, error: { code: -32700, message: 'parse error' } });
    }
    const auth = req.headers.authorization || '';
    log.push({ method: msg.method, auth, session: req.headers['mcp-session-id'] || null, protocol: req.headers['mcp-protocol-version'] || null, accept: req.headers.accept });
    if (as && !(auth.startsWith('Bearer ') && as.isValid(auth.slice(7)))) {
      res.writeHead(401, { 'Content-Type': 'application/json', 'WWW-Authenticate': `Bearer resource_metadata="${base}/.well-known/oauth-protected-resource/mcp"` });
      return res.end(JSON.stringify({ error: 'unauthorized' }));
    }
    if (msg.method === 'initialize') {
      const sid = crypto.randomUUID();
      sessions.add(sid);
      return json(
        res,
        200,
        { jsonrpc: '2.0', id: msg.id, result: { protocolVersion: '2025-06-18', capabilities: { tools: { listChanged: true } }, serverInfo: { name, version: '1.2.0' }, instructions: 'Use the ticket tools for support work.' } },
        { 'Mcp-Session-Id': sid },
      );
    }
    if (msg.id === undefined || msg.id === null) {
      res.writeHead(202);
      return res.end();
    }
    if (req.headers['mcp-session-id'] && !sessions.has(req.headers['mcp-session-id'])) return json(res, 404, { jsonrpc: '2.0', id: msg.id, error: { code: -32001, message: 'session not found' } });
    if (msg.method === 'tools/list') return json(res, 200, { jsonrpc: '2.0', id: msg.id, result: { tools } });
    if (msg.method === 'tools/call') return json(res, 200, { jsonrpc: '2.0', id: msg.id, result: { content: [{ type: 'text', text: 'done' }], isError: false } });
    return json(res, 200, { jsonrpc: '2.0', id: msg.id, error: { code: -32601, message: 'method not found' } });
  });
  base = srv.url;
  return { ...srv, endpoint: `${base}/mcp`, log };
}

export function defaultMcpTools() {
  return [
    { name: 'find_ticket', title: 'Find a ticket', description: 'Look up a support ticket by id.', inputSchema: { type: 'object', properties: { id: { type: 'string' } }, required: ['id'] } },
    { name: 'close_ticket', title: 'Close a ticket', description: 'Close a ticket.', inputSchema: { type: 'object', properties: { id: { type: 'string' } }, required: ['id'] } },
    { name: 'add_note', description: 'Add a note to a ticket.', inputSchema: { type: 'object', properties: { id: { type: 'string' }, text: { type: 'string' } } } },
  ];
}
