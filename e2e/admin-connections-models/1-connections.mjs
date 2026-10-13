// Admin › Connections: the seeded OpenAI-compatible connection; add one (check, save), a failing check and form
// errors, edit, turn off/on, remove; Ollama (point the default connection at the mock, check, turn Ollama on);
// connection options. Every change shows up in the chat's model picker without a reload.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep } from '../lib.mjs';
import {
  SHOTS, tid, mockPort, deadPort, expectText, expectToast, fill, press, switchOn, flip, dialog, dialogClosed, confirm,
  openConnections, pickerIds, connRow, rowAttrs, apiModelIds,
} from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-connections', out: SHOTS });
const { page } = s;
const MOCK = `http://127.0.0.1:${mockPort(base)}`;
const SEEDED = `${MOCK}/v1`;
const ALT = `http://127.0.0.1:${mockPort(base)}/v1/`; // a trailing slash: stored without it
const ALT_STORED = `${MOCK}/v1`;

/** After a reload (shots() switches viewports), open the add dialog again, filled in and checked. */
async function altDialog() {
  if (await page.$(tid('conn-dialog'))) return;
  await page.waitForSelector(tid('add-openai'), { visible: true });
  await settledPage();
  await page.click(tid('add-openai'));
  await dialog(s, 'conn-dialog');
  await page.type('#admin-connections-models-conn-url', ALT);
  await page.type('#admin-connections-models-conn-key', 'alt-key');
  await page.type('#admin-connections-models-conn-prefix', 'alt');
  await page.type('#admin-connections-models-conn-tags', 'team, fast');
  await page.type('#admin-connections-models-conn-headers', '{"X-Team": "{{USER_EMAIL}}"}');
  await press(s, tid('conn-check'));
  await waitFor(async () => /Connected\./.test(await page.$eval(tid('conn-dialog'), (e) => e.innerText)), { what: 'check result again' });
  await sleep(300);
}

async function failedDialog() {
  if (await page.$(tid('conn-dialog'))) return;
  await page.waitForSelector(tid('add-openai'), { visible: true });
  await settledPage();
  await page.click(tid('add-openai'));
  await dialog(s, 'conn-dialog');
  await page.type('#admin-connections-models-conn-url', `http://127.0.0.1:${deadPort(base)}/v1`);
  await press(s, tid('conn-check'));
  await waitFor(async () => /Couldn't connect/.test(await page.$eval(tid('conn-dialog'), (e) => e.innerText)), { what: 'failure again' });
  await sleep(300);
}

async function removeConfirm() {
  if (await page.$('[data-testid="confirm-dialog-confirm"]')) return;
  const btn = `${tid('section-openai')} ${tid('conn-row')}:nth-child(2) ${tid('conn-row-remove')}`;
  await page.waitForSelector(btn, { visible: true });
  await settledPage();
  await page.click(btn);
  await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await sleep(300);
}

async function settledPage() {
  await waitFor(async () => !(await page.$('.ui-skeleton')), { what: 'page loaded' });
  await s.idle(300);
}

let err;
let token;
let openaiBefore;
let ollamaBefore;
let optionsBefore;
try {
  token = await apiToken(base);
  openaiBefore = await api(base, token, 'GET', '/openai/config');
  ollamaBefore = await api(base, token, 'GET', '/ollama/config');
  optionsBefore = await api(base, token, 'GET', '/api/v1/configs/connections');

  await s.step('sign in', () => signIn(s));

  await s.step('the page lists the seeded connection and its models', async () => {
    await openConnections(s);
    const urls = await rowAttrs(s, 'conn-row', 'data-url');
    if (urls[0] !== SEEDED) throw new Error(`rows ${urls}`);
    await waitFor(async () => /3 models/.test(await page.$eval(connRow(SEEDED), (e) => e.innerText)), { what: 'model count' });
    if (!(await switchOn(s, tid('openai-enabled')))) throw new Error('OpenAI shown as off');
    if (await switchOn(s, tid('ollama-enabled'))) throw new Error('Ollama shown as on');
    await expectText(s, /Turned off: models from these connections aren't offered/);
    await shots(s, SHOTS, 'connections');
    await axe(s, 'connections');
    await noSidewaysScroll(s, 'connections');
  });

  await s.step('check a connection from its row', async () => {
    await page.click(`${connRow(SEEDED)} ${tid('conn-row-check')}`);
    await waitFor(async () => /Connected\. 3 models\./.test(await page.$eval(connRow(SEEDED), (e) => e.innerText)), { what: 'row check result' });
    const listed = await page.$eval(connRow(SEEDED), (e) => e.innerText);
    for (const m of ['mock', 'mock-reasoner', 'mock-tools']) if (!listed.includes(m)) throw new Error(`${m} not listed`);
  });

  await s.step('add a connection: form errors, keyboard, check and save', async () => {
    await page.click(tid('add-openai'));
    await dialog(s, 'conn-dialog');
    // the address field has the focus; Escape closes the dialog
    if ((await page.evaluate(() => document.activeElement?.id)) !== 'admin-connections-models-conn-url') throw new Error('focus not on the address');
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'conn-dialog');
    await page.click(tid('add-openai'));
    await dialog(s, 'conn-dialog');
    await press(s, tid('conn-save'));
    await expectText(s, /Enter the server's address\./);
    await page.type('#admin-connections-models-conn-url', 'ftp://example.com');
    await page.type('#admin-connections-models-conn-prefix', 'a b');
    await page.type('#admin-connections-models-conn-headers', '[1]');
    await press(s, tid('conn-save'));
    await expectText(s, /starts with http:\/\/ or https:\/\//);
    await expectText(s, /No spaces or slashes\./);
    await expectText(s, /Headers must be a JSON object/);
    await fill(s, '#admin-connections-models-conn-url', ALT);
    await fill(s, '#admin-connections-models-conn-prefix', 'alt');
    await fill(s, '#admin-connections-models-conn-headers', '{"X-Team": "{{USER_EMAIL}}"}');
    await page.type('#admin-connections-models-conn-key', 'alt-key');
    await page.type('#admin-connections-models-conn-tags', 'team, fast');
    await press(s, tid('conn-check'));
    await waitFor(async () => /Connected\. 3 models\./.test(await page.$eval(tid('conn-dialog'), (e) => e.innerText)), { what: 'check result' });
    await shots(s, SHOTS, 'connection-dialog', { prepare: altDialog });
    await altDialog();
    await axe(s, 'connection-dialog');
    await press(s, tid('conn-save'));
    await dialogClosed(s, 'conn-dialog');
    await expectToast(s, /Connection added/);
    const cfg = await api(base, token, 'GET', '/openai/config');
    if (cfg.OPENAI_API_BASE_URLS.length !== 2 || cfg.OPENAI_API_BASE_URLS[1] !== ALT_STORED) throw new Error(`urls ${cfg.OPENAI_API_BASE_URLS}`);
    if (cfg.OPENAI_API_KEYS[1] !== 'alt-key') throw new Error(`keys ${cfg.OPENAI_API_KEYS}`);
    const c1 = cfg.OPENAI_API_CONFIGS['1'];
    if (c1.prefix_id !== 'alt' || c1.enable !== true || c1.tags.map((t) => t.name).join() !== 'team,fast' || c1.headers['X-Team'] !== '{{USER_EMAIL}}') throw new Error(`config ${JSON.stringify(c1)}`);
    const rows = await page.$$(`${tid('section-openai')} ${tid('conn-row')}`);
    if (rows.length !== 2) throw new Error(`${rows.length} rows`);
    await waitFor(async () => /prefix alt[\s\S]*3 models[\s\S]*tags: team, fast/.test(await page.$$eval(`${tid('section-openai')} ${tid('conn-row')}`, (els) => els[1]?.innerText || '')), { what: 'new row' });
  });

  await s.step("the new connection's models are in the model picker", async () => {
    const ids = await pickerIds(s);
    for (const id of ['mock', 'alt.mock', 'alt.mock-reasoner']) if (!ids.includes(id)) throw new Error(`picker ${ids}`);
  });

  await s.step('a failing check explains itself', async () => {
    await openConnections(s);
    s.expectHttp(500, /^\/openai\/verify$/, 'POST');
    await page.click(tid('add-openai'));
    await dialog(s, 'conn-dialog');
    await page.type('#admin-connections-models-conn-url', `http://127.0.0.1:${deadPort(base)}/v1`);
    await page.type('#admin-connections-models-conn-key', 'nope');
    await press(s, tid('conn-check'));
    await waitFor(async () => /Couldn't connect\. Couldn't reach a server at this address\./.test(await page.$eval(tid('conn-dialog'), (e) => e.innerText)), { what: 'failure' });
    await shots(s, SHOTS, 'connection-check-failed', { prepare: failedDialog });
    await failedDialog();
    await axe(s, 'connection-check-failed');
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'conn-dialog');
    if ((await api(base, token, 'GET', '/openai/config')).OPENAI_API_BASE_URLS.length !== 2) throw new Error('a cancelled dialog saved');
  });

  await s.step('edit a connection: the prefix changes the model ids', async () => {
    await page.click(`${tid('section-openai')} ${tid('conn-row')}:nth-child(2) ${tid('conn-row-edit')}`);
    await dialog(s, 'conn-dialog');
    if ((await page.$eval('#admin-connections-models-conn-prefix', (e) => e.value)) !== 'alt') throw new Error('stored prefix not shown');
    await fill(s, '#admin-connections-models-conn-prefix', 'team');
    await press(s, tid('conn-save'));
    await dialogClosed(s, 'conn-dialog');
    await expectToast(s, /Connection saved/);
    const c1 = (await api(base, token, 'GET', '/openai/config')).OPENAI_API_CONFIGS['1'];
    if (c1.prefix_id !== 'team' || c1.headers['X-Team'] !== '{{USER_EMAIL}}') throw new Error(`config ${JSON.stringify(c1)}`);
    const ids = await pickerIds(s);
    if (!ids.includes('team.mock') || ids.includes('alt.mock')) throw new Error(`picker ${ids}`);
  });

  await s.step('turn a connection off and on', async () => {
    await openConnections(s);
    const row = `${tid('section-openai')} ${tid('conn-row')}:nth-child(2)`;
    await flip(s, row);
    await expectToast(s, /turned off/);
    await waitFor(async () => /Off/.test(await page.$eval(row, (e) => e.innerText)), { what: 'Off tag' });
    if ((await api(base, token, 'GET', '/openai/config')).OPENAI_API_CONFIGS['1'].enable !== false) throw new Error('not stored as off');
    let ids = await pickerIds(s);
    if (ids.some((i) => i.startsWith('team.'))) throw new Error(`picker still offers ${ids}`);
    await openConnections(s);
    await flip(s, row);
    await waitFor(async () => /3 models/.test(await page.$eval(row, (e) => e.innerText)), { what: 'back on' });
    ids = await pickerIds(s);
    if (!ids.includes('team.mock')) throw new Error(`picker ${ids}`);
  });

  await s.step('turn every OpenAI-compatible connection off and on', async () => {
    await openConnections(s);
    await flip(s, tid('openai-enabled'));
    await expectToast(s, /OpenAI-compatible connections turned off/);
    if ((await api(base, token, 'GET', '/openai/config')).ENABLE_OPENAI_API !== false) throw new Error('still on');
    await expectText(s, /Paused/);
    if ((await apiModelIds(base, token)).includes('mock')) throw new Error('models still offered');
    await flip(s, tid('openai-enabled'));
    await waitFor(async () => (await api(base, token, 'GET', '/openai/config')).ENABLE_OPENAI_API === true, { what: 'back on' });
  });

  await s.step('remove a connection', async () => {
    await page.click(`${tid('section-openai')} ${tid('conn-row')}:nth-child(2) ${tid('conn-row-remove')}`);
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(300);
    await expectText(s, /Remove this connection\?/);
    await shots(s, SHOTS, 'connection-remove', { prepare: removeConfirm });
    await removeConfirm();
    await axe(s, 'connection-remove');
    await confirm(s);
    await expectToast(s, /Connection removed/);
    await waitFor(async () => (await page.$$(tid('conn-row'))).length === 2, { what: 'one OpenAI row left (+ Ollama)' });
    const cfg = await api(base, token, 'GET', '/openai/config');
    if (cfg.OPENAI_API_BASE_URLS.length !== 1 || cfg.OPENAI_API_BASE_URLS[0] !== SEEDED) throw new Error(`urls ${cfg.OPENAI_API_BASE_URLS}`);
    if (Object.keys(cfg.OPENAI_API_CONFIGS).some((k) => k !== '0')) throw new Error(`configs ${JSON.stringify(cfg.OPENAI_API_CONFIGS)}`);
  });

  await s.step('Ollama: point the connection at a server, check it, turn Ollama on', async () => {
    const section = tid('section-ollama');
    await page.click(`${section} ${tid('conn-row-edit')}`);
    await dialog(s, 'conn-dialog');
    if (await page.$('#admin-connections-models-conn-headers') === null) throw new Error('no headers field');
    await fill(s, '#admin-connections-models-conn-url', MOCK);
    await page.type('#admin-connections-models-conn-prefix', 'ol');
    await press(s, tid('conn-check'));
    await waitFor(async () => /Connected to Ollama 0\.12\.0\./.test(await page.$eval(tid('conn-dialog'), (e) => e.innerText)), { what: 'ollama check' });
    await press(s, tid('conn-save'));
    await dialogClosed(s, 'conn-dialog');
    await flip(s, tid('ollama-enabled'));
    await expectToast(s, /Ollama connections turned on/);
    await waitFor(async () => /prefix ol[\s\S]*3 models/.test(await page.$eval(`${section} ${tid('conn-row')}`, (e) => e.innerText)), { what: 'ollama models' });
    const cfg = await api(base, token, 'GET', '/ollama/config');
    if (cfg.ENABLE_OLLAMA_API !== true || cfg.OLLAMA_BASE_URLS[0] !== MOCK || cfg.OLLAMA_API_CONFIGS['0'].prefix_id !== 'ol') throw new Error(`ollama ${JSON.stringify(cfg)}`);
    await shots(s, SHOTS, 'connections-ollama');
    await axe(s, 'connections-ollama');
    const ids = await pickerIds(s);
    if (!ids.includes('ol.mock:latest')) throw new Error(`picker ${ids}`);
  });

  await s.step('add a second Ollama connection with a key, then remove it', async () => {
    await openConnections(s);
    await page.click(tid('add-ollama'));
    await dialog(s, 'conn-dialog');
    await page.type('#admin-connections-models-conn-url', `${MOCK}/`);
    await page.type('#admin-connections-models-conn-key', 'ollama-key');
    await page.type('#admin-connections-models-conn-models', 'mock:latest');
    await press(s, tid('conn-save'));
    await dialogClosed(s, 'conn-dialog');
    const cfg = await api(base, token, 'GET', '/ollama/config');
    if (cfg.OLLAMA_BASE_URLS.length !== 2 || cfg.OLLAMA_API_CONFIGS['1'].key !== 'ollama-key' || cfg.OLLAMA_API_CONFIGS['1'].model_ids[0] !== 'mock:latest') throw new Error(`ollama ${JSON.stringify(cfg)}`);
    await waitFor(async () => /key set[\s\S]*only 1 model/.test(await page.$$eval(`${tid('section-ollama')} ${tid('conn-row')}`, (els) => els[1]?.innerText || '')), { what: 'second row' });
    await page.click(`${tid('section-ollama')} ${tid('conn-row')}:nth-child(2) ${tid('conn-row-remove')}`);
    await confirm(s);
    await waitFor(async () => (await api(base, token, 'GET', '/ollama/config')).OLLAMA_BASE_URLS.length === 1, { what: 'removed' });
  });

  await s.step('connection options', async () => {
    await flip(s, tid('opt-direct'));
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/configs/connections')).ENABLE_DIRECT_CONNECTIONS === true, { what: 'direct on' });
    await flip(s, tid('opt-direct'));
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/configs/connections')).ENABLE_DIRECT_CONNECTIONS === false, { what: 'direct off' });
    await flip(s, tid('opt-cache'));
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/configs/connections')).ENABLE_BASE_MODELS_CACHE === true, { what: 'cache on' });
    await flip(s, tid('opt-cache'));
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/configs/connections')).ENABLE_BASE_MODELS_CACHE === false, { what: 'cache off' });
  });
} catch (e) {
  err = e;
} finally {
  // Leave the connections as we found them (suites may share one database).
  if (token) {
    await api(base, token, 'POST', '/openai/config/update', openaiBefore).catch(() => {});
    await api(base, token, 'POST', '/ollama/config/update', ollamaBefore).catch(() => {});
    await api(base, token, 'POST', '/api/v1/configs/connections', optionsBefore).catch(() => {});
  }
}
await finish(s, err);
