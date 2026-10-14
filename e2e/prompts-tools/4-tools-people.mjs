// Tools e2e (4/4), people other than the admin (features/tools.md rules 3–5, Sign-in, OAuth): the admin shares a
// server with a group ("can use" only: TOOL-4); a member sees it without its settings and can't change it (TOOL-5),
// doesn't see a turned-off one (TOOL-6), and signs in to an OAuth server for themselves (MCP-9: sign-ins are per
// person); a stranger gets "not found"; adding servers needs the permissions and the personal servers feature
// (TOOL-2), and a personal server may only reach public addresses (TOOL-31).
//
//   node e2e/prompts-tools/4-tools-people.mjs http://127.0.0.1:22442
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, waitFor, waitPath } from '../lib.mjs';
import { authorizationServer, mcpServer, openApiService } from './fakes.js';
import { SHOTS, choose, expectText, rowSel } from './helpers.js';

const FAILS = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../build/e2e-fail/prompts-tools');
const s = await launch(process.argv[2], { tag: 'prompts-tools/tools-people', out: FAILS });
const { page } = s;
const ROW = (name) => rowSel('tool-server-row', 'name', name);
const rowText = (name) => page.$eval(ROW(name), (e) => e.innerText).catch(() => '');
const rowNames = () => page.$$eval('[data-testid="tool-server-row"]', (els) => els.map((e) => e.dataset.name).sort());
const svc = await openApiService();
const as = await authorizationServer();
const mcp = await mcpServer({ as });
let err;

async function openTools() {
  await s.goto('/workspace/tools', { waitFor: '[data-testid="tools-page"]' });
  await waitFor(async () => !(await page.$('[data-testid="tools-page"] .ui-skeleton')), { what: 'list loaded' });
  await s.idle();
}

try {
  const seed = await seeder(s.BASE);
  const mia = await seed.user({ name: 'Mia Member' });
  const ned = await seed.user({ name: 'Ned Stranger' });
  const pat = await seed.user({ name: 'Pat Builder' });
  const me = await seed.call('GET', '/api/v1/me');
  const support = await seed.group({ name: 'Support', memberIds: [mia.id, me.id] });
  await seed.group({ name: 'Builders', memberIds: [pat.id], permissions: { 'workspace.tools': true, 'features.personal_tool_servers': true } });
  const tickets = await seed.call('POST', '/api/v1/tool-servers', { name: 'Tickets', kind: 'openapi', config: { baseUrl: `${svc.url}/api`, local: true, auth: { type: 'none' } } });
  await seed.call('POST', `/api/v1/tool-servers/${tickets.id}/check`);
  const desk = await seed.call('POST', '/api/v1/tool-servers', {
    name: 'Ticket desk',
    kind: 'mcp',
    config: { baseUrl: mcp.endpoint, local: true, auth: { type: 'oauth2', clientRegistration: 'dynamic', scopes: ['tickets.read'] } },
    access: { everyone: 'none', grants: [{ principalType: 'group', principalId: support.id, level: 'read' }] },
  });
  await seed.call('POST', '/api/v1/tool-servers', {
    name: 'Paused',
    kind: 'openapi',
    enabled: false,
    config: { baseUrl: `${svc.url}/api`, local: true, auth: { type: 'none' } },
    access: { everyone: 'none', grants: [{ principalType: 'group', principalId: support.id, level: 'read' }] },
  });

  await s.step('TOOL-4 the owner shares a server with a group: "can use" is the only level', async () => {
    await signIn(s);
    await s.goto(`/workspace/tools/${tickets.id}`, { waitFor: '[data-testid="access-editor"]' });
    await waitFor(() => page.$$eval('#access-add-group option', (o) => o.some((x) => x.textContent === 'Support')), { what: 'groups listed' });
    const value = await page.$$eval('#access-add-group option', (o) => o.find((x) => x.textContent === 'Support').value);
    await choose(s, '#access-add-group', value);
    await waitFor(() => page.$$eval('[data-testid="access-row"]', (els) => els.length === 1), { what: 'the group listed' });
    const levels = await page.$$eval('[data-testid="access-row"] select option', (o) => o.map((x) => x.value));
    if (levels.includes('write')) throw new Error('tool servers offer "can edit"');
    await page.$eval('[data-testid="tool-save"]', (b) => b.click());
    await waitFor(async () => (await seed.call('GET', `/api/v1/tool-servers/${tickets.id}`)).access.grants.length === 1, { what: 'the grant stored' });
    const t = await seed.call('GET', `/api/v1/tool-servers/${tickets.id}`);
    if (t.access.grants[0].principalId !== support.id || t.access.grants[0].level !== 'read') throw new Error(`access ${JSON.stringify(t.access)}`);
    // the server refuses a write grant even when asked directly
    const refused = await seed
      .call('PATCH', `/api/v1/tool-servers/${tickets.id}`, { access: { everyone: 'none', grants: [{ principalType: 'group', principalId: support.id, level: 'write' }] } })
      .then(() => null, (e) => e);
    if (refused?.status !== 422) throw new Error(`a write grant: ${refused?.status ?? 'accepted'}`);
    await signOut(s);
  });

  await s.step('TOOL-5 / TOOL-6 a member uses shared servers: no settings, no changes, no turned-off servers', async () => {
    await signIn(s, mia);
    await openTools();
    await waitFor(async () => JSON.stringify(await rowNames()) === JSON.stringify(['Ticket desk', 'Tickets']), { what: 'the two servers in use' });
    const text = await rowText('Tickets');
    if (!/You can use it/.test(text) || !/by Admin/.test(text)) throw new Error(`row: ${text}`);
    for (const t of ['tool-server-edit', 'tool-server-check', 'tool-server-delete']) {
      if (await page.$(`${ROW('Tickets')} [data-testid="${t}"]`)) throw new Error(`${t} offered to a reader`);
    }
    if (await page.$('[data-testid="tools-add"]')) throw new Error('"Add tool server" offered without the permission');
    await expectText(s, /Adding your own needs an administrator's permission/);
    // its tools (as loaded by the owner's check) are listed for the reader
    await page.click(`${ROW('Tickets')} [data-testid="tool-server-tools"]`);
    await page.waitForSelector(`${ROW('Tickets')} [data-testid="tool-item"]`, { visible: true });
    await page.click(`${ROW('Tickets')} [data-testid="tool-server-tools"]`);
    const asMia = await seed.call('GET', `/api/v1/tool-servers/${tickets.id}`, undefined, mia);
    if (asMia.config !== null || asMia.access !== null) throw new Error('a reader got the settings');
    await shots(s, SHOTS, 'prompts-tools-tools-reader', { prepare: () => page.waitForSelector(ROW('Tickets'), { visible: true }) });
    await axe(s, 'tools (reader)');
    await noSidewaysScroll(s, 'tools (reader)');
    // the server's own page is a read-only view
    await s.goto(`/workspace/tools/${tickets.id}`, { waitFor: '#main' });
    await expectText(s, /shared with you to use\. Only its owner can change it/);
    if (await page.$('#tool-base-url')) throw new Error('a reader sees the address');
  });

  await s.step('MCP-9 a member signs in to the OAuth server for themselves', async () => {
    await openTools();
    await waitFor(async () => /Sign-in needed/.test(await rowText('Ticket desk')), { what: 'Sign-in needed' });
    await s.navigating(async () => {
      await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-signin-button"]`);
      await page.waitForSelector('#allow', { visible: true, timeout: 20000 });
    });
    await s.navigating(async () => {
      await page.click('#allow');
      await page.waitForSelector('[data-testid="tools-oauth-result"][data-connected="true"]', { visible: true, timeout: 20000 });
    });
    await expectText(s, /Signed in to Ticket desk/);
    await waitFor(async () => /Signed in/.test(await rowText('Ticket desk')), { what: 'Signed in' });
    if (!(await seed.call('GET', `/api/v1/tool-servers/${desk.id}/oauth`, undefined, mia)).connected) throw new Error('mia has no token');
    // sign-ins are per person: the admin is still not signed in
    if ((await seed.call('GET', `/api/v1/tool-servers/${desk.id}/oauth`)).connected) throw new Error("the admin got mia's sign-in");
    await signOut(s);
  });

  await s.step('a stranger gets "not found"', async () => {
    await signIn(s, ned);
    await openTools();
    await expectText(s, /Tool servers shared with you show up here/);
    s.expectHttp(404, new RegExp(`^/api/v1/tool-servers/${tickets.id}$`), 'GET');
    await s.goto(`/workspace/tools/${tickets.id}`, { waitFor: '#main' });
    await expectText(s, /Tool server not found/);
    await s.goto('/workspace/tools/new', { waitFor: '#main' });
    await expectText(s, /You can't add tool servers/);
    await signOut(s);
  });

  await s.step('TOOL-2 with the permissions but personal servers off: no way to add one', async () => {
    await signIn(s, pat);
    await openTools();
    if (await page.$('[data-testid="tools-add"]')) throw new Error('"Add tool server" offered while personal servers are off');
    await s.goto('/workspace/tools/new', { waitFor: '#main' });
    await expectText(s, /You can't add tool servers/);
  });

  await s.step('TOOL-31 personal servers on: a person adds their own, which may only reach public addresses', async () => {
    await seed.settings('tools', { personalServersEnabled: true });
    await openTools();
    await page.waitForSelector('[data-testid="tools-add"]', { visible: true });
    await page.click('[data-testid="tools-add"]');
    await waitPath(s, /^\/workspace\/tools\/new$/);
    await page.waitForSelector('#tool-name', { visible: true });
    if (await page.evaluate(() => /Local server/.test(document.querySelector('#main').innerText))) throw new Error('a person may mark a server local');
    await choose(s, '#tool-kind', 'mcp');
    await page.type('#tool-name', 'My desk');
    await page.type('#tool-base-url', mcp.endpoint);
    await page.click('[data-testid="tool-check"]');
    await page.waitForSelector('[data-testid="tool-check-result"][data-ok="false"]', { visible: true, timeout: 20000 });
    await expectText(s, /address_not_allowed/);
    await page.click('[data-testid="tool-save"]');
    await waitPath(s, /^\/workspace\/tools\/[0-9a-f-]{36}$/);
    const mine = (await seed.call('GET', '/api/v1/tool-servers?ownership=mine', undefined, pat)).items;
    if (mine.length !== 1 || mine[0].name !== 'My desk' || mine[0].config.local) throw new Error(`personal servers ${JSON.stringify(mine)}`);
    await openTools();
    await choose(s, '#tools-ownership', 'Mine');
    await waitFor(async () => JSON.stringify(await rowNames()) === JSON.stringify(['My desk']), { what: 'only mine' });
    await signOut(s);
  });
} catch (e) {
  err = e;
}
await Promise.all([svc.close(), as.close(), mcp.close()]).catch(() => {});
await finish(s, err);
