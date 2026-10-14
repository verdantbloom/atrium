// Admin › Settings › Code execution and Tools on Atrium API v1: Pyodide by default, a shared Jupyter server that
// must be acknowledged, the tool settings, and the tool servers of the whole server (check, off, remove).
//
//   node e2e/admin-settings/9-code-tools.mjs http://127.0.0.1:22460
import http from 'node:http';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, fill, formError, gone, openSection, save, setSwitch, valueOf } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-code-tools', out: SHOTS });
const { page } = s;

// A small OpenAPI tool service on an ephemeral local port.
const spec = {
  openapi: '3.1.0',
  info: { title: 'Tickets', version: '1.0.0' },
  paths: {
    '/tickets/{id}': {
      get: { operationId: 'getTicket', summary: 'Read a ticket', parameters: [{ name: 'id', in: 'path', required: true, schema: { type: 'string' } }], responses: { 200: { description: 'ok' } } },
    },
    '/tickets': { post: { operationId: 'createTicket', summary: 'Open a ticket', requestBody: { content: { 'application/json': { schema: { type: 'object', properties: { title: { type: 'string' } } } } } }, responses: { 201: { description: 'ok' } } } },
  },
};
const tools = http.createServer((req, res) => {
  res.writeHead(req.url.endsWith('openapi.json') ? 200 : 404, { 'Content-Type': 'application/json' });
  res.end(req.url.endsWith('openapi.json') ? JSON.stringify(spec) : '{}');
});
await new Promise((r) => tools.listen(0, '127.0.0.1', r));
const TOOLS = `http://127.0.0.1:${tools.address().port}`;
const serverRow = (name) => `[data-testid="as-tool-server"][data-name="${name}"]`;

try {
  const seed = await seeder(s.BASE);
  await signIn(s);

  await s.step('CODE-27 Pyodide by default; code execution on reaches every client', async () => {
    await openSection(s, 'code');
    if ((await valueOf(s, 'as-code-execution-engine')) !== 'pyodide' || (await valueOf(s, 'as-code-interpreter-engine')) !== 'pyodide') throw new Error('engines');
    await setSwitch(s, '[data-testid="as-code-execution"]', 'Code execution', true);
    await save(s, 'code');
    const features = (await (await fetch(`${s.BASE}/api/v1/instance`)).json()).features;
    if (!features.code_execution) throw new Error('code_execution off');
    await shots(s, SHOTS, 'admin-settings-code');
    await axe(s, 'code');
    await noSidewaysScroll(s, 'code');
  });

  await s.step('one shared Jupyter server for everyone has to be acknowledged', async () => {
    s.expectHttp(422, /^\/api\/v1\/admin\/settings\/code$/, 'PATCH');
    await choose(s, 'as-code-execution-engine', 'jupyter');
    await fill(s, 'as-code-execution-jupyter-url', 'http://127.0.0.1:8888');
    await choose(s, 'as-code-execution-jupyter-auth', 'token');
    await fill(s, 'as-code-execution-jupyter-token', 'jupyter-token');
    await page.waitForSelector('[data-testid="as-code-sessions"]');
    await click(s, '[data-testid="as-code-save"]');
    await formError(s, 'code', /shared Jupyter server/);
    await setSwitch(s, '[data-testid="as-code-sessions"]', 'I understand the server is shared', true);
    await fill(s, 'as-code-sessions-maxkernels', '5');
    await save(s, 'code');
    const c = await seed.call('GET', '/api/v1/admin/settings/code');
    if (c.execution.engine !== 'jupyter' || c.execution.jupyter.token !== '********' || !c.sessions.sharedServerAcknowledged || c.sessions.maxKernels !== 5) throw new Error(JSON.stringify(c));
  });

  await s.step('tool settings: people\'s own tool servers, limits', async () => {
    await openSection(s, 'tools');
    await setSwitch(s, '[data-testid="as-tools-settings"]', 'Personal tool servers', true);
    await fill(s, 'as-tools-maxserversperuser', '5');
    await fill(s, 'as-tools-defaulttimeoutseconds', '45');
    await save(s, 'tools');
    const t = await seed.call('GET', '/api/v1/admin/settings/tools');
    if (!t.personalServersEnabled || t.maxServersPerUser !== 5 || t.defaultTimeoutSeconds !== 45) throw new Error(JSON.stringify(t));
    if (!(await (await fetch(`${s.BASE}/api/v1/instance`)).json()).features.personal_tool_servers) throw new Error('feature off');
  });

  await s.step('TOOL-1 the tool servers of the server: check one, turn it off, remove it', async () => {
    await seed.call('POST', '/api/v1/tool-servers', { name: 'Tickets', kind: 'openapi', config: { baseUrl: TOOLS, local: true, openapi: { specUrl: 'openapi.json' }, auth: { type: 'none' } } });
    await openSection(s, 'tools');
    await page.waitForSelector(serverRow('Tickets'));
    await click(s, `${serverRow('Tickets')} button[aria-label="Check Tickets"]`);
    await waitFor(() => page.$eval(serverRow('Tickets'), (r) => /2 tools/.test(r.innerText)).catch(() => false), { what: 'checked: 2 tools' });
    await shots(s, SHOTS, 'admin-settings-tools');
    await axe(s, 'tools');
    await setSwitch(s, serverRow('Tickets'), 'Tickets on', false);
    await waitFor(() => page.$eval(serverRow('Tickets'), (r) => /\bOff\b/.test(r.innerText)), { what: 'off' });
    await click(s, `${serverRow('Tickets')} button[aria-label="Remove Tickets"]`);
    await confirm(s);
    await gone(s, serverRow('Tickets'));
    if ((await seed.call('GET', '/api/v1/tool-servers')).items.length) throw new Error('not removed');
  });
} catch (e) {
  tools.close();
  await finish(s, e);
}
tools.close();
await finish(s);
