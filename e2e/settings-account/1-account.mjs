// Settings dialog, Account (profile, picture, API key), General, System prompt, About, as the seeded admin.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep, pathOf } from '../lib.mjs';
import { SHOTS, expectText, expectToast, openSettings, fill, flipToggle, toggleState, confirmDialog, reloadAt, activate } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'settings-account', out: SHOTS });
const { page } = s;
const PICTURE = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../design/shot-empty.png');

const settingsOf = async (token) => (await api(base, token, 'GET', '/api/v1/users/user/settings'))?.ui ?? {};
const hashOf = () => new URL(page.url()).hash;

let err;
try {
  const token = await apiToken(base);

  await s.step('sign in', () => signIn(s));

  await s.step('the account menu opens settings as a dialog over the page; Escape closes it', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await openSettings(s);
    if (pathOf(s) !== '/' || hashOf() !== '#settings/account') throw new Error(`dialog location ${page.url()}`);
    // focus starts on the selected tab; arrow keys move between tabs
    await waitFor(() => page.evaluate(() => document.activeElement?.getAttribute('data-testid') === 'settings-tab-account'), { what: 'focus on the Account tab' });
    await page.keyboard.press('ArrowDown');
    await page.waitForSelector('[data-testid="settings-panel-general"]', { visible: true });
    if (hashOf() !== '#settings/general') throw new Error(`tab not in the URL: ${hashOf()}`);
    await waitFor(() => page.evaluate(() => document.activeElement?.getAttribute('data-testid') === 'settings-tab-general'), { what: 'focus follows the tab' });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="settings-dialog"]')), { what: 'dialog closed' });
    if (hashOf() !== '') throw new Error(`hash left behind: ${hashOf()}`);
    await waitFor(() => page.evaluate(() => document.activeElement?.getAttribute('data-testid') === 'user-menu'), { what: 'focus back on the account menu' });
  });

  await s.step('Back closes the dialog; a deep link opens it; the sidebar button and the palette open it too', async () => {
    await openSettings(s, 'about');
    await s.navigating(() => page.goBack());
    await waitFor(async () => !(await page.$('[data-testid="settings-dialog"]')), { what: 'dialog closed by Back' });
    if (pathOf(s) !== '/') throw new Error(`Back left the page: ${page.url()}`);
    await s.goto('/#settings/chats', { waitFor: '[data-testid="settings-panel-chats"]' });
    await page.click('[data-testid="settings-dialog"] button[aria-label="Close"]');
    await waitFor(async () => !(await page.$('[data-testid="settings-dialog"]')), { what: 'dialog closed by its button' });
    await page.click('.shell-foot-extra');
    await page.waitForSelector('[data-testid="settings-panel-account"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="settings-dialog"]')) && hashOf() === '', { what: 'dialog closed' });
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[role="dialog"] input', { visible: true });
    await waitFor(() => page.evaluate(() => document.activeElement?.tagName === 'INPUT'), { what: 'palette search focused' });
    await page.keyboard.type('Settings: System prompt');
    await waitFor(() => page.evaluate(() => document.querySelector('[role="option"][aria-selected="true"]')?.innerText.trim() === 'Settings: System prompt'), { what: 'palette match' });
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="settings-panel-prompt"]', { visible: true });
    // the dialog keeps the focus as the palette closes
    await waitFor(() => page.evaluate(() => document.activeElement?.getAttribute('data-testid') === 'settings-tab-prompt'), { what: 'focus in the dialog' });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="settings-dialog"]')), { what: 'dialog closed' });
  });

  await s.step('account: change the name; the sidebar and the server follow', async () => {
    await openSettings(s);
    await page.waitForSelector('#settings-name', { visible: true });
    await fill(s, '#settings-name', 'Ada Admin');
    await page.click('[data-testid="settings-profile-save"]');
    await expectToast(s, /Profile saved/);
    await waitFor(() => page.$eval('[data-testid="user-menu"]', (e) => e.innerText.includes('Ada Admin')), { what: 'new name in the sidebar' });
    const me = await api(base, token, 'GET', '/api/v1/auths/');
    if (me.name !== 'Ada Admin') throw new Error(`server name ${me.name}`);
    if ((await page.$eval('[data-testid="settings-email"]', (e) => e.innerText)) !== 'admin@atrium.test') throw new Error('email not shown');
  });

  await s.step('account: an empty name is refused before the server sees it', async () => {
    await fill(s, '#settings-name', '');
    await page.click('[data-testid="settings-profile-save"]');
    await expectText(s, /Enter a name\./);
    await fill(s, '#settings-name', 'Ada Admin');
  });

  await s.step('account: upload a picture, then remove it', async () => {
    const input = await page.$('#settings-account-picture-input');
    await input.uploadFile(PICTURE);
    await expectToast(s, /Picture updated/);
    await page.waitForSelector('[data-testid="user-menu"] .ui-avatar img', { visible: true });
    let me = await api(base, token, 'GET', '/api/v1/auths/');
    if (!/^data:image\/(webp|png);base64,/.test(me.profile_image_url)) throw new Error(`stored picture ${me.profile_image_url.slice(0, 40)}`);
    // the server serves it as an image of the size we made
    const size = await page.evaluate(async (id) => {
      const img = new Image();
      img.src = `/api/v1/users/${id}/profile/image`;
      await img.decode();
      return [img.naturalWidth, img.naturalHeight];
    }, me.id);
    if (size[0] !== 256 || size[1] !== 256) throw new Error(`picture is ${size}`);
    await shots(s, SHOTS, 'account');
    await s.goto('/#settings/account', { waitFor: '[data-testid="settings-picture-remove"]' });
    await page.click('[data-testid="settings-picture-remove"]');
    await expectToast(s, /Picture removed/);
    await waitFor(async () => !(await page.$('[data-testid="user-menu"] .ui-avatar img')), { what: 'initials again' });
    me = await api(base, token, 'GET', '/api/v1/auths/');
    if (me.profile_image_url !== '/user.png') throw new Error(`picture not removed: ${me.profile_image_url.slice(0, 40)}`);
  });

  await s.step('account: API keys are off on a fresh server', async () => {
    await page.waitForSelector('[data-testid="settings-api-key"]', { visible: true });
    await expectText(s, /API keys are turned off on this server/);
    await axe(s, 'settings-account');
  });

  let key;
  await s.step('account: with API keys on, create, show, copy and use a key', async () => {
    const cfg = await api(base, token, 'GET', '/api/v1/auths/admin/config');
    await api(base, token, 'POST', '/api/v1/auths/admin/config', { ...cfg, ENABLE_API_KEYS: true });
    s.expectHttp(404, /^\/api\/v1\/auths\/api_key$/, 'GET');
    await s.browser.defaultBrowserContext().overridePermissions(new URL(base).origin, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
    await reloadAt(s, '/#settings/account', '[data-testid="settings-key-create"]');
    await expectText(s, /You don't have an API key yet/);
    await activate(s, '[data-testid="settings-key-create"]');
    await expectToast(s, /API key created/);
    key = await page.$eval('[data-testid="settings-key-value"]', (e) => e.innerText.trim());
    if (!/^sk-[0-9a-f]{32}$/.test(key)) throw new Error(`new key shown as ${key}`);
    await activate(s, '[data-testid="settings-key-reveal"]');
    const masked = await page.$eval('[data-testid="settings-key-value"]', (e) => e.innerText.trim());
    if (masked.includes(key.slice(3, 20)) || !masked.endsWith(key.slice(-4))) throw new Error(`hidden key shown as ${masked}`);
    await activate(s, '[data-testid="settings-key-copy"]');
    await expectToast(s, /Copied/);
    const copied = await page.evaluate(() => navigator.clipboard.readText());
    if (copied !== key) throw new Error('clipboard does not hold the key');
    const viaKey = await api(base, key, 'GET', '/api/v1/auths/');
    if (viaKey.email !== 'admin@atrium.test') throw new Error('the key does not authenticate');
    // reload: the key is read back from the server, masked
    await reloadAt(s, '/#settings/account', '[data-testid="settings-key-value"]');
    const again = await page.$eval('[data-testid="settings-key-value"]', (e) => e.innerText.trim());
    if (!again.endsWith(key.slice(-4)) || again.includes(key.slice(3, 20))) throw new Error(`stored key shown as ${again}`);
    await shots(s, SHOTS, 'account-api-key', {
      prepare: () => page.$eval('[data-testid="settings-api-key"]', (e) => e.scrollIntoView({ block: 'center' })),
    });
  });

  await s.step('account: replace and delete the key (with confirmation)', async () => {
    await reloadAt(s, '/#settings/account', '[data-testid="settings-key-replace"]');
    await activate(s, '[data-testid="settings-key-replace"]');
    await confirmDialog(s);
    await waitFor(() => page.$eval('[data-testid="settings-key-value"]', (e) => /^sk-[0-9a-f]{32}$/.test(e.innerText.trim())), { what: 'the new key, shown' });
    const next = await page.$eval('[data-testid="settings-key-value"]', (e) => e.innerText.trim());
    if (next === key || !/^sk-/.test(next)) throw new Error('the key was not replaced');
    const old = await fetch(`${base}/api/v1/auths/`, { headers: { Authorization: `Bearer ${key}` } });
    if (old.status !== 401) throw new Error(`the old key still works (${old.status})`);
    await activate(s, '[data-testid="settings-key-delete"]');
    await expectText(s, /Delete your API key\?/);
    await confirmDialog(s);
    await expectToast(s, /API key deleted/);
    await expectText(s, /You don't have an API key yet/);
    // Escape in the confirm only closes the confirm
    await activate(s, '[data-testid="settings-key-create"]');
    await activate(s, '[data-testid="settings-key-delete"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'confirm closed' });
    if (!(await page.$('[data-testid="settings-dialog"]'))) throw new Error('Escape in the confirm closed the settings too');
  });

  await s.step('general: default model applies to a new chat and persists', async () => {
    await s.goto('/#settings/general', { waitFor: '[data-testid="settings-panel-general"]' });
    const select = await page.waitForSelector('[data-testid="settings-general-chat"] select');
    await select.select('mock-reasoner');
    await expectToast(s, /Saved/);
    const ui = await settingsOf(token);
    if (JSON.stringify(ui.models) !== '["mock-reasoner"]') throw new Error(`stored models ${JSON.stringify(ui.models)}`);
    await shots(s, SHOTS, 'general');
    await axe(s, 'settings-general');
    await s.goto('/#settings/general', { waitFor: '[data-testid="settings-panel-general"]' });
    await page.keyboard.press('Escape');
    // a new chat now starts with the default model
    await page.click('#composer-input');
    await page.keyboard.type('Which model is this?');
    await page.keyboard.press('Enter');
    await waitFor(() => /^\/c\/[0-9a-f-]{36}$/.test(pathOf(s)), { timeout: 30000, what: 'the chat is created' });
    const chat = await api(base, token, 'GET', `/api/v1/chats/${pathOf(s).split('/')[2]}`);
    if (JSON.stringify(chat.chat.models) !== '["mock-reasoner"]') throw new Error(`chat models ${JSON.stringify(chat.chat.models)}`);
    await s.idle(800);
  });

  await s.step('general: send with Ctrl+Enter applies to the composer at once', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await openSettings(s, 'general');
    if (!(await toggleState(s, 'Send with Enter'))) throw new Error('Enter should send by default');
    await flipToggle(s, 'Send with Enter');
    await expectToast(s, /Saved/);
    // The hint names the platform's key (Ctrl here; ⌘ on macOS).
    await expectText(s, /Off: Ctrl\+Enter sends, Enter starts a new line/);
    if ((await settingsOf(token)).ctrlEnterToSend !== true) throw new Error('ctrlEnterToSend not stored');
    await page.keyboard.press('Escape');
    await page.click('#composer-input');
    await page.keyboard.type('first line');
    await page.keyboard.press('Enter');
    await page.keyboard.type('second line');
    await sleep(300);
    if (pathOf(s) !== '/' || (await page.$('[data-testid="message-user"]'))) throw new Error('Enter sent the message');
    const draft = await page.$eval('#composer-input', (e) => e.value);
    if (draft !== 'first line\nsecond line') throw new Error(`draft is ${JSON.stringify(draft)}`);
    await page.keyboard.down('Control');
    await page.keyboard.press('Enter');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await waitFor(() => /^\/c\//.test(pathOf(s)), { timeout: 30000, what: 'sent with Ctrl+Enter' });
    await s.idle(800);
    // back to Enter, and the notification sound off
    await reloadAt(s, '/#settings/general', '[data-testid="settings-panel-general"]');
    if (await toggleState(s, 'Send with Enter')) throw new Error('setting not kept after reload');
    await flipToggle(s, 'Send with Enter');
    await expectToast(s, /Saved/);
    await flipToggle(s, 'Notification sound');
    await waitFor(async () => (await settingsOf(token)).notificationSound === false, { what: 'sound off stored' });
    if ((await settingsOf(token)).ctrlEnterToSend !== false) throw new Error('ctrlEnterToSend not reset');
  });

  await s.step('system prompt: saved, sent with every chat, cleared', async () => {
    await s.goto('/#settings/prompt', { waitFor: '#settings-system-prompt' });
    await page.type('#settings-system-prompt', 'Answer in one short sentence.');
    await page.click('[data-testid="settings-prompt-save"]');
    await expectToast(s, /Saved/);
    if ((await settingsOf(token)).system !== 'Answer in one short sentence.') throw new Error('system prompt not stored');
    await shots(s, SHOTS, 'prompt');
    await axe(s, 'settings-prompt');
    await reloadAt(s, '/#settings/prompt', '#settings-system-prompt');
    if ((await page.$eval('#settings-system-prompt', (e) => e.value)) !== 'Answer in one short sentence.') throw new Error('prompt not shown after reload');
    await page.keyboard.press('Escape');
    const bodies = [];
    const onRequest = (r) => {
      if (r.url().endsWith('/api/chat/completions') && r.method() === 'POST') bodies.push(JSON.parse(r.postData()));
    };
    page.on('request', onRequest);
    await page.click('#composer-input');
    await page.keyboard.type('Hello with a system prompt');
    await page.keyboard.press('Enter');
    await waitFor(() => bodies.length > 0, { timeout: 20000, what: 'a completion request' });
    page.off('request', onRequest);
    const first = bodies[0].messages?.[0];
    if (first?.role !== 'system' || first.content !== 'Answer in one short sentence.') throw new Error(`messages: ${JSON.stringify(bodies[0].messages)}`);
    await waitFor(() => /^\/c\//.test(pathOf(s)), { timeout: 30000, what: 'chat created' });
    await s.idle(800);
    await s.goto('/#settings/prompt', { waitFor: '[data-testid="settings-prompt-clear"]' });
    await page.click('[data-testid="settings-prompt-clear"]');
    await expectToast(s, /Saved/);
    await waitFor(async () => !('system' in (await settingsOf(token))), { what: 'system prompt removed' });
  });

  await s.step('about: versions and licences', async () => {
    await s.goto('/#settings/about', { waitFor: '[data-testid="settings-about-version"]' });
    if ((await page.$eval('[data-testid="settings-about-version"]', (e) => e.innerText)) !== '0.1.0') throw new Error('Atrium version');
    const server = await page.$eval('[data-testid="settings-about-server"]', (e) => e.innerText);
    const version = (await (await fetch(`${base}/api/version`)).json()).version;
    if (server !== version) throw new Error(`server version ${server} != ${version}`);
    await expectText(s, /JetBrains Mono/);
    await shots(s, SHOTS, 'about');
    await axe(s, 'settings-about');
    await s.goto('/#settings/about', { waitFor: '[data-testid="settings-licences-page"]' });
    await page.click('[data-testid="settings-licences-page"]');
    await waitFor(() => pathOf(s) === '/licences', { what: 'licences page' });
    await waitFor(async () => !(await page.$('[data-testid="settings-dialog"]')), { what: 'dialog closed' });
    await expectText(s, /Full licence texts/);
  });

  await s.step('every tab: axe and no sideways scroll', async () => {
    for (const tab of ['account', 'general', 'prompt', 'chats', 'about']) {
      await s.goto(`/#settings/${tab}`, { waitFor: `[data-testid="settings-panel-${tab}"]` });
      await axe(s, `dialog-${tab}`);
    }
    await s.goto('/#settings/account', { waitFor: '[data-testid="settings-panel-account"]' });
    await noSidewaysScroll(s, 'settings-account', [800, 1024, 1440]);
    // phones get the page: the dialog becomes /settings/<tab>
    await noSidewaysScroll(s, 'settings-account-page', [320, 390, 760]);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
