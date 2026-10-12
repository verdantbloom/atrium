// Tools e2e (admin): the harness's fake OpenAPI tool server (backend port + 2) and fake MCP servers (+ 3). Empty state,
// add an OpenAPI server (check its tools, save, "Ready"), a failing check, an MCP server with a bearer key (wrong key,
// right key) and a header shared with everyone, row check, off/on, edit keeps other settings, remove; a stored Python
// tool (seeded in the database: the API can't create one on this server) is shown as unsupported and deleted.
//
//   node e2e/prompts-tools/3-tools.mjs http://127.0.0.1:21330
import { spawn } from 'node:child_process';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, clickText, finish, launch, noSidewaysScroll, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  SHOTS,
  clearToasts,
  clickNamed,
  clickSwitch,
  confirm,
  count,
  expectNoText,
  expectText,
  expectToast,
  fill,
  selectByLabel,
  texts,
} from './helpers.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const base = process.argv[2];
const PORT = Number(new URL(base).port);
const TOOLS_PORT = PORT + 2;
const MCP_PORT = PORT + 3;
const DB = path.join(process.env.STATE_DIR || path.join(process.env.TMPDIR || '/tmp', `atrium-backend-${PORT}`), 'data', 'webui.db');

const fakes = [
  spawn(process.execPath, [path.resolve(HERE, '../../../harness/fakes/tools-upstream/server.mjs'), String(TOOLS_PORT)], { stdio: 'ignore' }),
  spawn(process.execPath, [path.resolve(HERE, '../../../harness/fakes/mcp/server.mjs'), String(MCP_PORT)], { stdio: 'ignore' }),
];
const stopFakes = () => {
  for (const f of fakes) {
    try {
      f.kill();
    } catch {}
  }
};
process.on('exit', stopFakes);

const s = await launch(base, { tag: 'tools', out: SHOTS });
const { page } = s;
const DIALOG = '[data-testid="tool-server-dialog"]';
const serverNames = () => texts(s, '[data-testid="tool-server-row"] .prompts-tools-row-name');
const rowText = (name) =>
  page.evaluate(
    (n) => [...document.querySelectorAll('[data-testid="tool-server-row"]')].find((r) => r.querySelector('.prompts-tools-row-name')?.textContent === n)?.innerText ?? '',
    name,
  );

let token;
const connections = async () => (await api(base, token, 'GET', '/api/v1/configs/tool_servers')).TOOL_SERVER_CONNECTIONS;
const byId = async (id) => (await connections()).find((c) => c.info?.id === id);

/** Open the add dialog and fill the OpenAPI weather server. */
async function fillWeather() {
  if (!(await page.$(DIALOG))) await page.click('[data-testid="tools-add"]');
  await page.waitForSelector('#tool-server-url', { visible: true });
  if (await page.$eval('#tool-server-url', (el) => el.value)) return;
  await page.type('#tool-server-url', `http://127.0.0.1:${TOOLS_PORT}/a`);
  await page.type('#tool-server-name', 'Weather API');
  await page.type('#tool-server-description', 'Forecasts and alerts');
}

async function checkInDialog() {
  await page.click('[data-testid="tool-server-check"]');
  await page.waitForSelector('[data-testid="tool-server-check-result"]', { visible: true, timeout: 20000 });
  return page.$eval('[data-testid="tool-server-check-result"]', (el) => el.innerText);
}

try {
  await s.step('seed: fake servers up, no tool servers, one stored Python tool', async () => {
    token = await apiToken(base);
    const me = await api(base, token, 'GET', '/api/v1/auths/');
    await waitFor(() => fetch(`http://127.0.0.1:${TOOLS_PORT}/health`).then((r) => r.ok, () => false), { what: 'the fake OpenAPI server' });
    await waitFor(() => fetch(`http://127.0.0.1:${MCP_PORT}/health`).then((r) => r.ok, () => false), { what: 'the fake MCP server' });
    await api(base, token, 'POST', '/api/v1/configs/tool_servers', { TOOL_SERVER_CONNECTIONS: [] });
    const db = new DatabaseSync(DB, { timeout: 5000 });
    try {
      const now = Math.floor(Date.now() / 1000);
      db.prepare('DELETE FROM tool WHERE id = ?').run('legacy_weather');
      db.prepare('INSERT INTO tool (id, user_id, name, content, specs, meta, valves, updated_at, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)').run(
        'legacy_weather',
        me.id,
        'Legacy weather',
        'class Tools:\n    def weather(self, city: str) -> str:\n        return city\n',
        '[]',
        JSON.stringify({ description: 'Saved before the server moved', manifest: {} }),
        null,
        now,
        now,
      );
    } finally {
      db.close();
    }
  });

  await s.step('open Tools: no servers yet, the Python tool is marked unsupported', async () => {
    await signIn(s);
    await clickText(s, '[role="tab"]', /^workspace$/i);
    await page.click('[data-testid="nav-tools"]');
    await waitPath(s, /^\/workspace\/tools$/);
    await expectText(s, /No tool servers yet/);
    await page.waitForSelector('[data-testid="python-tool-row"]', { visible: true });
    const py = await texts(s, '[data-testid="python-tool-row"]');
    if (!/Legacy weather/.test(py[0]) || !/Not supported/.test(py[0])) throw new Error(`python row ${JSON.stringify(py)}`);
    await expectText(s, /can't run Python tools/);
    await shots(s, SHOTS, 'tools-empty', { prepare: () => page.waitForSelector('[data-testid="python-tool-row"]', { visible: true }) });
    await axe(s, 'tools-empty');
  });

  await s.step('add an OpenAPI server: check lists its tools, save shows it ready', async () => {
    await fillWeather();
    const id = await page.$eval('#tool-server-id', (el) => el.value);
    if (id !== 'weather-api') throw new Error(`id ${id}`);
    const result = await checkInDialog();
    if (!/Connected to Weather API 1\.0\.0/.test(result) || !/get_forecast/.test(result) || !/create_alert/.test(result)) throw new Error(`check: ${result}`);
    await sleep(200);
    await shots(s, SHOTS, 'tool-server-dialog', {
      prepare: async () => {
        await fillWeather();
        if (!(await page.$('[data-testid="tool-server-check-result"]'))) await checkInDialog();
        await sleep(250);
      },
    });
    await fillWeather();
    if (!(await page.$('[data-testid="tool-server-check-result"]'))) await checkInDialog();
    await sleep(200);
    await axe(s, 'tool-server-dialog');
    await noSidewaysScroll(s, 'tool-server-dialog');
    await page.click('[data-testid="tool-server-save"]');
    await expectToast(s, /Tool server added/);
    await waitFor(async () => (await count(s, DIALOG)) === 0, { what: 'the dialog to close' });
    await waitFor(async () => /Ready/.test(await rowText('Weather API')), { what: 'the server to be ready' });
    const c = await byId('weather-api');
    if (c.url !== `http://127.0.0.1:${TOOLS_PORT}/a` || c.path !== 'openapi.json' || c.auth_type !== 'none' || c.type !== 'openapi') throw new Error(`saved ${JSON.stringify(c)}`);
    if (c.config.enable !== true || c.config.access_grants.length !== 0 || c.info.description !== 'Forecasts and alerts') throw new Error(`config ${JSON.stringify(c)}`);
    const tools = await api(base, token, 'GET', '/api/v1/tools/');
    if (!tools.some((t) => t.id === 'server:weather-api' && t.name === 'Weather API')) throw new Error(`tools ${JSON.stringify(tools)}`);
  });

  await s.step('a failing check shows why, and nothing is saved', async () => {
    s.expectHttp(400, /^\/api\/v1\/configs\/tool_servers\/verify$/, 'POST');
    await page.click('[data-testid="tools-add"]');
    await page.waitForSelector('#tool-server-url', { visible: true });
    await page.type('#tool-server-url', `http://127.0.0.1:${TOOLS_PORT}/broken`);
    await page.type('#tool-server-name', 'Broken');
    const result = await checkInDialog();
    if (!/Couldn't connect: Failed to connect to the tool server/.test(result)) throw new Error(`check: ${result}`);
    // a clash with an existing id is caught before saving
    await fill(s, '#tool-server-id', 'weather-api');
    await page.click('[data-testid="tool-server-save"]');
    await expectText(s, /Another server already uses this id\./);
    await clickNamed(s, 'Cancel', DIALOG);
    await waitFor(async () => (await count(s, DIALOG)) === 0, { what: 'the dialog to close' });
    if ((await connections()).length !== 1) throw new Error('something was saved');
  });

  await s.step('add an MCP server with a key and a header, shared with everyone', async () => {
    await page.click('[data-testid="tools-add"]');
    await page.waitForSelector('#tool-server-url', { visible: true });
    await selectByLabel(s, 'Kind', 'mcp', DIALOG);
    if (await page.$('#tool-server-path')) throw new Error('MCP servers have no spec path');
    await page.type('#tool-server-url', `http://127.0.0.1:${MCP_PORT}/auth/mcp`);
    await selectByLabel(s, 'Sign-in', 'bearer', DIALOG);
    await page.click('[data-testid="tool-server-save"]');
    await expectText(s, /Enter the API key\./);
    await page.type('#tool-server-key', 'bad-key');
    await page.type('#tool-server-headers', '{"X-Team": "{{USER_EMAIL}}"}');
    await page.type('#tool-server-name', 'Calculator');
    let result = await checkInDialog();
    if (!/Couldn't connect: Failed to create MCP client/.test(result)) throw new Error(`bad key: ${result}`);
    await fill(s, '#tool-server-key', 'good-key');
    result = await checkInDialog();
    if (!/Connected\. It offers \d+ tools\./.test(result) || !/\badd\b/.test(result) || !/Add two numbers/.test(result)) throw new Error(`check: ${result}`);
    await clickSwitch(s, 'Everyone can use it', DIALOG);
    await page.click('[data-testid="tool-server-save"]');
    await expectToast(s, /Tool server added/);
    await waitFor(async () => /Ready/.test(await rowText('Calculator')), { what: 'the MCP server to be ready' });
    const c = await byId('calculator');
    if (c.type !== 'mcp' || c.auth_type !== 'bearer' || c.key !== 'good-key' || c.path !== '') throw new Error(`saved ${JSON.stringify(c)}`);
    if (c.headers?.['X-Team'] !== '{{USER_EMAIL}}') throw new Error(`headers ${JSON.stringify(c.headers)}`);
    if (JSON.stringify(c.config.access_grants) !== JSON.stringify([{ principal_type: 'user', principal_id: '*', permission: 'read' }])) {
      throw new Error(`grants ${JSON.stringify(c.config.access_grants)}`);
    }
    const row = await rowText('Calculator');
    if (!/MCP/.test(row) || !/Everyone/.test(row) || !/API key/.test(row)) throw new Error(`row ${row}`);
  });

  await s.step('row actions: check the tools, turn a server off and on', async () => {
    await clickNamed(s, 'Check Weather API');
    await page.waitForSelector('[data-testid="tool-server-row-result"] .prompts-tools-specs', { visible: true, timeout: 20000 });
    const listed = await texts(s, '[data-testid="tool-server-row-result"] .prompts-tools-spec-name');
    if (!listed.includes('get_forecast')) throw new Error(`row check ${JSON.stringify(listed)}`);
    await clickSwitch(s, 'Turn Weather API on');
    await expectToast(s, /Weather API is off/);
    await waitFor(async () => (await byId('weather-api')).config.enable === false, { what: 'enable false' });
    await waitFor(async () => /\bOff\b/.test(await rowText('Weather API')), { what: 'the row to say Off' });
    const tools = await api(base, token, 'GET', '/api/v1/tools/');
    if (tools.some((t) => t.id === 'server:weather-api')) throw new Error('a server that is off is still offered');
    await clickSwitch(s, 'Turn Weather API on');
    await waitFor(async () => (await byId('weather-api')).config.enable === true, { what: 'enable true' });
    await waitFor(async () => /Ready/.test(await rowText('Weather API')), { what: 'ready again' });
  });

  await s.step('edit: change the description, other settings stay', async () => {
    // a setting this screen doesn't show
    const list = await connections();
    list[0].forward_cookies = true;
    await api(base, token, 'POST', '/api/v1/configs/tool_servers', { TOOL_SERVER_CONNECTIONS: list });
    await s.goto('/workspace/tools', { waitFor: '[data-testid="tool-server-row"]' });
    await clickNamed(s, 'Edit Weather API');
    await page.waitForSelector('#tool-server-description', { visible: true });
    if ((await page.$eval('#tool-server-url', (el) => el.value)) !== `http://127.0.0.1:${TOOLS_PORT}/a`) throw new Error('form not filled');
    await fill(s, '#tool-server-description', 'Weather for any city');
    await page.click('[data-testid="tool-server-save"]');
    await expectToast(s, /Tool server saved/);
    await waitFor(async () => (await byId('weather-api')).info.description === 'Weather for any city', { what: 'the description' });
    const c = await byId('weather-api');
    if (c.forward_cookies !== true || c.spec_type !== 'url' || c.info.name !== 'Weather API') throw new Error(`lost settings ${JSON.stringify(c)}`);
  });

  await s.step('list: screenshots, axe, no sideways scroll', async () => {
    await clearToasts(s);
    await shots(s, SHOTS, 'tools-list', { prepare: () => page.waitForSelector('[data-testid="tool-server-row"]', { visible: true }) });
    await axe(s, 'tools-list');
    await noSidewaysScroll(s, 'tools-list');
  });

  await s.step('remove a server and delete the Python tool', async () => {
    await clickNamed(s, 'Remove Weather API');
    await confirm(s);
    await expectToast(s, /Tool server removed/);
    await waitFor(async () => JSON.stringify(await serverNames()) === '["Calculator"]', { what: 'one server left' });
    if (await byId('weather-api')) throw new Error('still configured');
    await clickNamed(s, 'Delete Legacy weather');
    await confirm(s);
    await expectToast(s, /Python tool deleted/);
    await expectNoText(s, /Legacy weather/);
    const stored = await api(base, token, 'GET', '/api/v1/tools/export');
    if (stored.some((t) => t.id === 'legacy_weather')) throw new Error('the Python tool is still stored');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  stopFakes();
}
