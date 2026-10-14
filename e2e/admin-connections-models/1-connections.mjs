// Admin › Connections on Atrium API v1: the list with status and model counts, adding Ollama, Anthropic and
// OpenAI Responses connections (check before saving, local addresses, prefixes, allow-lists), the stored key and a
// new address, order, kind switches, refresh, connection options, removal.
//
//   node e2e/admin-connections-models/1-connections.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, expectText, expectToast, fill, gone, setSwitch, switchState } from '../admin-users-groups/helpers.js';
import { startStub } from './stub.js';

const P = 'admin-connections-models';
const s = await launch(process.argv[2], { tag: 'admin-connections', out: SHOTS });
const { page } = s;
const mockBase = `http://127.0.0.1:${Number(new URL(s.BASE).port) + 1}`;
const stub = await startStub();
const row = (name) => `[data-testid="${P}-conn-row"][data-name="${name}"]`;
const status = (name) => page.$eval(`${row(name)} [data-testid="${P}-conn-status"]`, (e) => ({ status: e.dataset.status, text: e.innerText.trim() }));
const dialog = `[data-testid="${P}-conn-dialog"]`;

/** Open "Add connection" and fill the common fields. */
async function addDialog({ kind, name, url, auth, key, locality, prefix, models }) {
  await click(s, `[data-testid="${P}-add-connection"]`);
  await page.waitForSelector(dialog, { visible: true });
  await choose(s, `${P}-conn-kind`, kind);
  await fill(s, `${P}-conn-name`, name);
  await fill(s, `${P}-conn-url`, url);
  if (locality) await choose(s, `${P}-conn-locality`, locality);
  if (auth) await choose(s, `${P}-conn-auth`, auth);
  if (key !== undefined) await fill(s, `${P}-conn-key`, key);
  if (prefix) await fill(s, `${P}-conn-prefix`, prefix);
  if (models) await fill(s, `${P}-conn-models`, models);
}

const checkText = () => page.$eval(`${dialog} [data-testid="${P}-check-result"]`, (e) => e.innerText);
const conns = async (seed) => (await seed.call('GET', '/api/v1/connections')).items;

try {
  const seed = await seeder(s.BASE);
  await signIn(s);

  await s.step('the list: the backend\'s connection, ready with 3 models', async () => {
    await s.goto('/admin/connections', { waitFor: row('Mock LLM') });
    await waitFor(async () => (await status('Mock LLM')).text === '3 models', { what: 'Mock LLM ready' });
    await shots(s, SHOTS, `${P}-connections`);
    await axe(s, 'connections');
    await noSidewaysScroll(s, 'connections');
  });

  await s.step('CONN-5 / CONN-6 add Ollama with a prefix: check first, then its models join the catalog', async () => {
    await addDialog({ kind: 'ollama', name: 'Local Ollama', url: mockBase, prefix: 'local' });
    await click(s, `[data-testid="${P}-conn-check"]`);
    await waitFor(async () => /Connected to Ollama/.test(await checkText().catch(() => '')), { what: 'Ollama check' });
    await page.screenshot({ path: `${SHOTS}/${P}-connection-dialog-1440.png` });
    await axe(s, 'connection dialog');
    await click(s, `[data-testid="${P}-conn-save"]`);
    await gone(s, dialog);
    await waitFor(async () => (await status('Local Ollama')).status === 'ready', { what: 'Ollama ready' });
    const ids = (await seed.call('GET', '/api/v1/models?kind=base&limit=100')).items.map((m) => m.id);
    if (!ids.some((id) => id.startsWith('local.'))) throw new Error(`no local.* model in ${ids}`);
  });

  await s.step('CONN-12 an external connection may not reach a local address', async () => {
    s.expectHttp(422, /^\/api\/v1\/connections$/, 'POST');
    await addDialog({ kind: 'anthropic', name: 'Claude', url: `${stub.base}/anthropic`, locality: 'external', auth: 'api_key', key: 'sk-ant-good' });
    await click(s, `[data-testid="${P}-conn-save"]`);
    await waitFor(() => page.$eval(dialog, (d) => /address is not allowed/.test(d.innerText)), { what: 'address not allowed' });
  });

  await s.step('CONN-4 a check with a wrong key says the provider refused it; the right key works', async () => {
    await choose(s, `${P}-conn-locality`, 'local');
    await fill(s, `${P}-conn-key`, 'sk-ant-wrong');
    await click(s, `[data-testid="${P}-conn-check"]`);
    await waitFor(async () => /refused the credentials \(HTTP 401\)/.test(await checkText().catch(() => '')), { what: 'refused' });
    await fill(s, `${P}-conn-key`, 'sk-ant-good');
    await click(s, `[data-testid="${P}-conn-check"]`);
    await waitFor(async () => /Connected\. 1 model/.test(await checkText().catch(() => '')), { what: 'connected' });
    const sent = stub.requests.filter((r) => r.url.startsWith('/anthropic/v1/models'));
    if (!sent.some((r) => r.headers['anthropic-version'] === '2023-06-01')) throw new Error('no anthropic-version header');
    await click(s, `[data-testid="${P}-conn-save"]`);
    await gone(s, dialog);
    await waitFor(async () => (await status('Claude')).text === '1 model', { what: 'Claude ready' });
  });

  await s.step('CONN-20 a new address needs the key again', async () => {
    s.expectHttp(422, /^\/api\/v1\/connections\/[^/]+$/, 'PATCH');
    await click(s, `${row('Claude')} [data-testid="${P}-conn-row-edit"]`);
    await page.waitForSelector(dialog, { visible: true });
    const key = await page.$eval(`#${P}-conn-key`, (e) => e.value);
    if (key !== '********') throw new Error(`stored key shown as ${key}`);
    await fill(s, `${P}-conn-url`, `${stub.base}/anthropic-moved`);
    await click(s, `[data-testid="${P}-conn-save"]`);
    await waitFor(() => page.$eval(dialog, (d) => /Enter the key again/.test(d.innerText)), { what: 'key again' });
    await page.keyboard.press('Escape');
    await gone(s, dialog);
    const c = (await conns(seed)).find((x) => x.name === 'Claude');
    if (c.baseUrl !== `${stub.base}/anthropic`) throw new Error(`moved anyway: ${c.baseUrl}`);
  });

  await s.step('CONN-7 OpenAI Responses with an allow-list offers exactly those models', async () => {
    await addDialog({ kind: 'openai_responses', name: 'Responses', url: stub.base + '/responses', locality: 'local', auth: 'none', models: 'resp-1, resp-later' });
    await click(s, `[data-testid="${P}-conn-save"]`);
    await gone(s, dialog);
    await waitFor(async () => (await status('Responses')).text === '2 models', { what: 'Responses: 2 models' });
    const ids = (await seed.call('GET', '/api/v1/models?kind=base&limit=100')).items.map((m) => m.id);
    if (!ids.includes('resp-1') || !ids.includes('resp-later')) throw new Error(`allow-list: ${ids}`);
  });

  await s.step('CONN-8 the order: move a connection up', async () => {
    const before = (await conns(seed)).map((c) => c.name);
    await click(s, `${row('Responses')} [data-testid="${P}-conn-row-up"]`);
    await expectToast(s, /Responses moved/);
    const after = (await conns(seed)).map((c) => c.name);
    const i = before.indexOf('Responses');
    if (after.indexOf('Responses') !== i - 1) throw new Error(`order ${before} -> ${after}`);
  });

  await s.step('CONN-9 turning a kind off pauses its connections', async () => {
    await setSwitch(s, `[data-testid="${P}-kind-ollama"]`, 'Ollama', false);
    await waitFor(async () => (await status('Local Ollama')).status === 'paused', { what: 'paused' });
    const ids = (await seed.call('GET', '/api/v1/models?kind=base&limit=100')).items.map((m) => m.id);
    if (ids.some((id) => id.startsWith('local.'))) throw new Error('paused models still listed');
    await setSwitch(s, `[data-testid="${P}-kind-ollama"]`, 'Ollama', true);
    await waitFor(async () => (await status('Local Ollama')).status === 'ready', { what: 'ready again' });
  });

  await s.step('a connection off and on, and its model list read again', async () => {
    await setSwitch(s, row('Responses'), 'Use Responses', false);
    await waitFor(async () => (await status('Responses')).status === 'off', { what: 'off' });
    await setSwitch(s, row('Responses'), 'Use Responses', true);
    await waitFor(async () => (await status('Responses')).status === 'ready', { what: 'on' });
    const before = (await conns(seed)).find((c) => c.name === 'Mock LLM').lastRefreshedAt;
    await click(s, `${row('Mock LLM')} [data-testid="${P}-conn-row-refresh"]`);
    await waitFor(async () => (await conns(seed)).find((c) => c.name === 'Mock LLM').lastRefreshedAt !== before, { what: 'refreshed' });
  });

  await s.step('connection options: people\'s own connections, list caching, time limits', async () => {
    await setSwitch(s, `[data-testid="${P}-opt-personal"]`, 'People can add their own connections', true);
    await setSwitch(s, `[data-testid="${P}-opt-cache"]`, 'Keep model lists until refreshed', true);
    await fill(s, `${P}-limit-listTimeoutMs`, '15');
    await click(s, `[data-testid="${P}-limits-save"]`);
    await waitFor(async () => {
      const st = await seed.call('GET', '/api/v1/admin/settings/models');
      return st.personalConnectionsEnabled && st.cacheModelLists && st.listTimeoutMs === 15000;
    }, { what: 'options saved' });
    if (!(await switchState(s, `[data-testid="${P}-opt-cache"]`, 'Keep model lists until refreshed'))) throw new Error('cache switch');
  });

  await s.step('CONN-14 remove a connection: its models leave the catalog', async () => {
    await click(s, `${row('Responses')} [data-testid="${P}-conn-row-remove"]`);
    await confirm(s);
    await gone(s, row('Responses'));
    const ids = (await seed.call('GET', '/api/v1/models?kind=base&limit=100')).items.map((m) => m.id);
    if (ids.includes('resp-1')) throw new Error('model still listed');
    await expectText(s, /Local Ollama/);
  });
} catch (e) {
  await stub.close();
  await finish(s, e);
}
await stub.close();
await finish(s);
