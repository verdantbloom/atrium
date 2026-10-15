// Tools e2e (3/4), as the admin: Workspace › Tools on Atrium API v1 (features/tools.md). Empty state; add an OpenAPI
// service (check before saving: tools named from the document, skipped operations; stored with a masked key);
// a Swagger 2.0 document fails the check and the row says why; a changed address needs the key again; an MCP server
// with OAuth 2.1 sign-in (dynamic registration, PKCE): "Sign-in needed", sign in through the authorization server and
// back, check with the token, the tools list, a declined sign-in, disconnect (revoked); turn off and on; export and
// import (no secrets, new ids, servers that need a key come in off); remove.
//
//   node e2e/prompts-tools/3-tools.mjs http://127.0.0.1:22442
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { authorizationServer, mcpServer, openApiService } from './fakes.js';
import { SHOTS, captureDownloads, choose, clearToasts, clickNamed, confirm, expectText, expectToast, fill, rowSel, toTop, uploadFile } from './helpers.js';

const FAILS = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../build/e2e-fail/prompts-tools');
const s = await launch(process.argv[2], { tag: 'prompts-tools/tools', out: FAILS });
const { page } = s;
const ROW = (name) => rowSel('tool-server-row', 'name', name);
const rowText = (name) => page.$eval(ROW(name), (e) => e.innerText).catch(() => '');
const svc = await openApiService();
const as = await authorizationServer();
const mcp = await mcpServer({ as });
let seed;
let err;

/** Open the tools page and wait for the list (or the empty state). */
async function openTools() {
  await s.goto('/workspace/tools', { waitFor: '[data-testid="tools-page"]' });
  await waitFor(async () => !(await page.$('[data-testid="tools-page"] .ui-skeleton')), { what: 'list loaded' });
  await s.idle();
}

try {
  seed = await seeder(s.BASE);
  const servers = async () => (await seed.call('GET', '/api/v1/tool-servers?limit=100')).items;
  const byName = async (name) => (await servers()).find((x) => x.name === name);

  await s.step('empty state: the admin may add a server', async () => {
    await signIn(s);
    await openTools();
    await expectText(s, /No tool servers yet/);
    await expectText(s, /Add an OpenAPI or MCP server/);
    await shots(s, SHOTS, 'prompts-tools-tools-empty');
    await axe(s, 'tools empty');
  });

  await s.step('TOOL-9 / TOOL-11 add an OpenAPI service: the check names its tools and what it skips', async () => {
    await page.click('[data-testid="tools-add"]');
    await waitPath(s, /^\/workspace\/tools\/new$/);
    await page.waitForSelector('#tool-name', { visible: true });
    await choose(s, '#tool-kind', 'openapi');
    await page.type('#tool-name', 'Tickets');
    await page.type('#tool-description', 'Our support tickets.');
    await page.type('#tool-base-url', `${svc.url}/keyed`);
    // the document address defaults to openapi.json, relative to the base address
    if ((await page.$eval('#tool-spec-url', (e) => e.value)) !== 'openapi.json') throw new Error('the document address has no default');
    await clickNamed(s, /^Local server/);
    // TOOL-20: the key goes in X-Api-Key
    await choose(s, '#tool-auth-type', 'api_key');
    await page.type('#tool-api-key', svc.key);
    await page.type('#tool-header-name', 'X-Api-Key');
    await page.click('[data-testid="tool-check"]');
    await page.waitForSelector('[data-testid="tool-check-result"][data-ok="true"]', { visible: true, timeout: 20000 });
    const check = await page.$eval('[data-testid="tool-check-result"]', (e) => e.innerText);
    if (!/Ticket service/.test(check) || !/2\.4\.0/.test(check)) throw new Error(`check headline: ${check}`);
    const skipped = await page.$eval('[data-testid="tool-check-skipped"]', (e) => e.textContent);
    if (!/POST \/upload/.test(skipped) || !/not JSON/.test(skipped)) throw new Error(`skipped: ${skipped}`);
    await page.$eval('[data-testid="tool-check-result"] details', (d) => (d.open = true));
    const names = await page.$$eval('[data-testid="tool-check-result"] [data-testid="tool-item"]', (els) => els.map((e) => e.innerText.split('\n')[0].trim()));
    for (const n of ['listTickets', 'get_tickets_id', 'updateTicket', 'listTickets_2']) {
      if (!names.some((x) => x.startsWith(n))) throw new Error(`tool ${n} missing from ${JSON.stringify(names)}`);
    }
    const keyed = svc.requests.filter((r) => r.path === '/keyed/openapi.json');
    if (!keyed.length || keyed.some((r) => r.headers['x-api-key'] !== svc.key || r.headers.authorization)) throw new Error('the key was not sent as X-Api-Key');
    await shots(s, SHOTS, 'prompts-tools-tool-new', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await noSidewaysScroll(s, 'tool editor (new)');
    await axe(s, 'tool editor (new)');
    await page.click('[data-testid="tool-save"]');
    await waitPath(s, /^\/workspace\/tools\/[0-9a-f-]{36}$/);
    await expectToast(s, /Tickets added/);
    // TOOL-1: stored with the default document address and a masked key
    const t = await byName('Tickets');
    const full = await seed.call('GET', `/api/v1/tool-servers/${t.id}`);
    if (full.config.openapi.specUrl !== 'openapi.json' || full.config.auth.apiKey !== '********' || full.myAccess !== 'owner' || full.access.everyone !== 'none') {
      throw new Error(`stored ${JSON.stringify(full).slice(0, 400)}`);
    }
  });

  await s.step('the editor of a saved server; TOOL-29 a new address needs the key again', async () => {
    await page.waitForSelector('#tool-base-url', { visible: true });
    await s.idle();
    await shots(s, SHOTS, 'prompts-tools-tool-editor', { prepare: () => page.waitForSelector('#tool-base-url', { visible: true }) });
    const t = await byName('Tickets');
    await fill(s, '#tool-base-url', `${svc.url}/api`);
    s.expectHttp(422, new RegExp(`^/api/v1/tool-servers/${t.id}$`), 'PATCH');
    // Wait for the refusal itself (the page also says "Not for secrets" under the extra headers).
    const [refused] = await Promise.all([
      page.waitForResponse((r) => r.request().method() === 'PATCH' && r.url().endsWith(`/api/v1/tool-servers/${t.id}`)),
      page.click('[data-testid="tool-save"]'),
    ]);
    if (refused.status() !== 422) throw new Error(`a new address without the key: ${refused.status()}`);
    await expectText(s, /The address changed: enter the key again/);
    if ((await seed.call('GET', `/api/v1/tool-servers/${t.id}`)).config.baseUrl !== `${svc.url}/keyed`) throw new Error('the address changed without the key');
    // with the key typed again the change is saved
    await fill(s, '#tool-api-key', svc.key);
    const [res] = await Promise.all([
      page.waitForResponse((r) => r.request().method() === 'PATCH' && r.url().endsWith(`/api/v1/tool-servers/${t.id}`)),
      page.$eval('[data-testid="tool-save"]', (b) => b.click()),
    ]);
    if (res.status() !== 200) throw new Error(`saving with the key: ${res.status()} ${await res.text()} sent ${res.request().postData()}`);
    await expectToast(s, /Saved/);
    if ((await seed.call('GET', `/api/v1/tool-servers/${t.id}`)).config.baseUrl !== `${svc.url}/api`) throw new Error('not saved');
  });

  await s.step('TOOL-10 a Swagger 2.0 document: the check fails and the row says why', async () => {
    await seed.call('POST', '/api/v1/tool-servers', { name: 'Old service', kind: 'openapi', config: { baseUrl: `${svc.url}/swagger`, local: true, auth: { type: 'none' } } });
    await openTools();
    await page.waitForSelector(ROW('Old service'), { visible: true });
    await page.click(`${ROW('Old service')} [data-testid="tool-server-check"]`);
    await page.waitForSelector(`${ROW('Old service')} [data-testid="tool-check-result"][data-ok="false"]`, { visible: true, timeout: 20000 });
    const text = await rowText('Old service');
    if (!/invalid_spec/.test(text)) throw new Error(`check result: ${text}`);
    await waitFor(async () => /Not loading/.test(await rowText('Old service')) && /Last check failed/.test(await rowText('Old service')), { what: 'status not loading' });
    // the OpenAPI server checks from its row too, and lists its tools
    await page.click(`${ROW('Tickets')} [data-testid="tool-server-check"]`);
    await page.waitForSelector(`${ROW('Tickets')} [data-testid="tool-check-result"][data-ok="true"]`, { visible: true, timeout: 20000 });
    await waitFor(async () => /Ready/.test(await rowText('Tickets')) && /4 tools/.test(await rowText('Tickets')), { what: 'ready with 4 tools' });
  });

  await s.step('MCP-6 add an MCP server with OAuth sign-in: each person must sign in', async () => {
    await page.click('[data-testid="tools-add"]');
    await page.waitForSelector('#tool-name', { visible: true });
    await choose(s, '#tool-kind', 'mcp');
    await page.type('#tool-name', 'Ticket desk');
    await page.type('#tool-base-url', mcp.endpoint);
    await clickNamed(s, /^Local server/);
    await choose(s, '#tool-auth-type', 'oauth2');
    await page.waitForSelector('#tool-oauth-registration', { visible: true });
    await choose(s, '#tool-oauth-registration', 'dynamic');
    await page.type('#tool-scopes', 'tickets.read');
    // without a token the check finds the server and how to sign in
    await page.click('[data-testid="tool-check"]');
    await page.waitForSelector('[data-testid="tool-check-result"]', { visible: true, timeout: 20000 });
    await expectText(s, /Sign-in needed|sign in/i);
    await page.click('[data-testid="tool-save"]');
    await waitPath(s, /^\/workspace\/tools\/[0-9a-f-]{36}$/);
    await openTools();
    await waitFor(async () => /Sign-in needed/.test(await rowText('Ticket desk')), { what: 'Sign-in needed' });
    const desk = await byName('Ticket desk');
    if (!desk.needsSignIn || desk.signIn !== 'needed') throw new Error(`sign-in state ${desk.signIn}`);
    await toTop(s);
    await shots(s, SHOTS, 'prompts-tools-tools-list', { prepare: () => page.waitForSelector(ROW('Ticket desk'), { visible: true }) });
    await noSidewaysScroll(s, 'tools list');
    await axe(s, 'tools list');
  });

  await s.step('MCP-9 sign in through the authorization server and come back signed in', async () => {
    const desk = await byName('Ticket desk');
    await s.navigating(async () => {
      await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-signin-button"]`);
      await page.waitForSelector('#allow', { visible: true, timeout: 20000 });
    });
    // the authorization request (MCP-6): PKCE S256, the resource, the configured scope
    const auth = as.log.authorizations.at(-1);
    if (auth.code_challenge_method !== 'S256' || auth.resource !== mcp.endpoint || auth.scope !== 'tickets.read' || !auth.state) {
      throw new Error(`authorization request ${JSON.stringify(auth)}`);
    }
    if (as.log.registrations.length !== 1) throw new Error(`${as.log.registrations.length} registrations`);
    await s.navigating(async () => {
      await page.click('#allow');
      await page.waitForSelector('[data-testid="tools-oauth-result"]', { visible: true, timeout: 20000 });
    });
    if ((await page.$eval('[data-testid="tools-oauth-result"]', (e) => e.dataset.connected)) !== 'true') throw new Error('not connected');
    await expectText(s, /Signed in to Ticket desk/);
    // the query is cleared
    await waitFor(() => new URL(page.url()).search === '', { what: 'query cleared' });
    await waitFor(async () => /Signed in/.test(await rowText('Ticket desk')), { what: 'Signed in tag' });
    const o = await seed.call('GET', `/api/v1/tool-servers/${desk.id}/oauth`);
    if (!o.connected) throw new Error('the server holds no token');
    // the check now runs with the token and loads the tools
    await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-check"]`);
    await page.waitForSelector(`${ROW('Ticket desk')} [data-testid="tool-check-result"][data-ok="true"]`, { visible: true, timeout: 20000 });
    await waitFor(async () => /Ready/.test(await rowText('Ticket desk')) && /3 tools/.test(await rowText('Ticket desk')), { what: 'ready with 3 tools' });
    if (!mcp.log.some((m) => m.method === 'tools/list' && m.auth.startsWith('Bearer at-'))) throw new Error('tools/list without the token');
    await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-tools"]`);
    await page.waitForSelector(`${ROW('Ticket desk')} [data-testid="tool-server-tools-panel"] [data-testid="tool-item"]`, { visible: true });
    const tools = await page.$$eval(`${ROW('Ticket desk')} [data-testid="tool-server-tools-panel"] [data-testid="tool-item"]`, (els) => els.map((e) => e.innerText));
    if (tools.length !== 3 || !/find_ticket/.test(tools.join())) throw new Error(`tools ${JSON.stringify(tools)}`);
    await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-tools"]`);
    await page.click('[data-testid="tools-oauth-result"] button');
  });

  await s.step('MCP-12 disconnect: the token is revoked and sign-in is needed again', async () => {
    const desk = await byName('Ticket desk');
    await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-disconnect"]`);
    await expectToast(s, /Signed out of Ticket desk/);
    await waitFor(async () => /Sign-in needed/.test(await rowText('Ticket desk')), { what: 'Sign-in needed again' });
    if ((await seed.call('GET', `/api/v1/tool-servers/${desk.id}/oauth`)).connected) throw new Error('still connected');
    await waitFor(() => as.log.revocations.length === 1, { what: 'revocation at the authorization server' });
  });

  await s.step('a declined sign-in says so', async () => {
    await clearToasts(s);
    await s.navigating(async () => {
      await page.click(`${ROW('Ticket desk')} [data-testid="tool-server-signin-button"]`);
      await page.waitForSelector('#deny', { visible: true, timeout: 20000 });
    });
    // MCP-8: the registration is reused
    if (as.log.registrations.length !== 1) throw new Error('registered again');
    await s.navigating(async () => {
      await page.click('#deny');
      await page.waitForSelector('[data-testid="tools-oauth-result"]', { visible: true, timeout: 20000 });
    });
    if ((await page.$eval('[data-testid="tools-oauth-result"]', (e) => e.dataset.connected)) !== 'false') throw new Error('shown as connected');
    await expectText(s, /Couldn't sign in to Ticket desk: the sign-in was declined/);
    await page.click('[data-testid="tools-oauth-result"] button');
  });

  await s.step('TOOL-6 turn a server off and on from its row', async () => {
    await clickNamed(s, 'Turn Old service on');
    await expectToast(s, /Old service is off/);
    await waitFor(async () => /\bOff\b/.test(await rowText('Old service')), { what: 'Off' });
    if ((await byName('Old service')).enabled) throw new Error('still on');
    await clickNamed(s, 'Turn Old service on');
    await expectToast(s, /Old service is on/);
    if (!(await byName('Old service')).enabled) throw new Error('still off');
  });

  await s.step('search and filters', async () => {
    await page.type('#tools-search', 'desk');
    await waitFor(async () => JSON.stringify(await page.$$eval('[data-testid="tool-server-row"]', (els) => els.map((e) => e.dataset.name))) === '["Ticket desk"]', { what: 'search' });
    await fill(s, '#tools-search', '');
    await choose(s, '#tools-kind', 'OpenApi');
    await waitFor(async () => (await page.$$eval('[data-testid="tool-server-row"]', (els) => els.map((e) => e.dataset.name).sort().join())) === 'Old service,Tickets', { what: 'OpenAPI only' });
    await choose(s, '#tools-kind', 'Any');
    await choose(s, '#tools-ownership', 'Shared');
    await expectText(s, /No tool servers match/);
    await choose(s, '#tools-ownership', 'All');
    await waitFor(async () => (await page.$$eval('[data-testid="tool-server-row"]', (els) => els.length)) === 3, { what: 'all three' });
  });

  let exported;
  await s.step('TOOL-27 export: no secrets', async () => {
    const download = await captureDownloads(s);
    await page.click('[data-testid="tools-export"]');
    const file = await download(/^atrium-tool-servers.*\.json$/);
    exported = JSON.parse(file.text);
    if (exported.format !== 'atrium.tool_servers.v1' || exported.items.length !== 3) throw new Error(`export ${exported.format} ${exported.items?.length}`);
    const tickets = exported.items.find((i) => i.name === 'Tickets');
    if (tickets.config.auth.apiKey !== null) throw new Error('the key was exported');
    if ('access' in tickets) throw new Error('access exported');
  });

  await s.step('TOOL-27 import: new ids, a server that needs its key comes in off', async () => {
    const before = new Set((await servers()).map((x) => x.id));
    const file = JSON.stringify({ format: 'atrium.tool_servers.v1', items: exported.items.filter((i) => i.name === 'Tickets') });
    await uploadFile(s, '[data-testid="tools-import-file"]', 'tools.json', file);
    await page.waitForSelector('[data-testid="tools-import-result"]', { visible: true });
    await expectText(s, /Imported 1/);
    const after = await servers();
    const added = after.filter((x) => !before.has(x.id));
    if (added.length !== 1 || added[0].name !== 'Tickets' || added[0].enabled) throw new Error(`imported ${JSON.stringify(added.map((x) => [x.name, x.enabled]))}`);
    if (exported.items.some((i) => i.id === added[0].id)) throw new Error('an exported id was reused');
    await waitFor(async () => (await page.$$eval('[data-testid="tool-server-row"]', (els) => els.length)) === 4, { what: 'four rows' });
    await page.click('[data-testid="tools-import-result"] button');
    // a file of another kind is refused before anything is sent
    await uploadFile(s, '[data-testid="tools-import-file"]', 'wrong.json', '{"format":"atrium.prompts.v1","items":[]}');
    await page.waitForSelector('[data-testid="tools-import-result"]', { visible: true });
    await expectText(s, /atrium\.tool_servers\.v1/);
    await page.click('[data-testid="tools-import-result"] button');
  });

  await s.step('TOOL-28 remove a server from its row and from its editor', async () => {
    const imported = (await servers()).filter((x) => x.name === 'Tickets' && !x.enabled)[0];
    await page.click(`${rowSel('tool-server-row', 'name', 'Old service')} [data-testid="tool-server-delete"]`);
    await confirm(s);
    await expectToast(s, /Old service removed/);
    await waitFor(async () => !(await page.$(ROW('Old service'))), { what: 'row gone' });
    s.expectHttp(404, /^\/api\/v1\/tool-servers\/[0-9a-f-]+$/, 'GET');
    if (await byName('Old service')) throw new Error('still stored');
    await s.goto(`/workspace/tools/${imported.id}`, { waitFor: '#tool-name' });
    await s.idle();
    await page.click('[data-testid="tool-delete"]');
    await confirm(s);
    await waitPath(s, /^\/workspace\/tools$/);
    if ((await servers()).some((x) => x.id === imported.id)) throw new Error('the imported server is still stored');
    // a removed server's address now says so
    await s.goto(`/workspace/tools/${imported.id}`, { waitFor: '#main' });
    await expectText(s, /Tool server not found/);
  });

} catch (e) {
  err = e;
}
await Promise.all([svc.close(), as.close(), mcp.close()]).catch(() => {});
await finish(s, err);
