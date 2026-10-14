// settings-account e2e, part 1: Settings › Account on atrium-server (features/auth.md rules 7–8, 21–22, 25).
//   - profile: name (trimmed, AUTH-21), language (`locale` on /me), picture upload and removal (AUTH-22, USER-17)
//   - sessions: this device and two scripts listed (AUTH-15); end one; sign out every other one (AUTH-16)
//   - password: a wrong current password lands on its field; a change keeps this session and ends others (AUTH-19)
//   - API keys: create with a name, expiry and allowed paths; the secret is shown once and works within its paths
//     (AUTH-29, AUTH-31); replace (AUTH-30); delete
//
//   node e2e/settings-account/1-account.mjs http://127.0.0.1:22450
import { api, apiToken, ApiError, axe, finish, launch, noSidewaysScroll, seeder, signIn, waitFor } from '../lib.mjs';
import { expectText, expectToast, fill, shotsKeep, choose } from '../auth-screens/lib/util.mjs';
import { confirm, openTab, pngFile } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'settings-account/account' });
const { page } = s;
const seed = await seeder(s.BASE);
const me = () => page.evaluate(async () => (await fetch('/api/v1/me')).json());
const status = async (token, p) => {
  try {
    await api(s.BASE, token, 'GET', p);
    return 200;
  } catch (e) {
    if (e instanceof ApiError) return e.status;
    throw e;
  }
};

try {
  const ann = await seed.user({ name: 'Ann Account' });
  await s.browser.defaultBrowserContext().overridePermissions(s.BASE, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);

  await s.step('the Account tab shows the profile, sessions and API keys', async () => {
    await signIn(s, ann);
    await openTab(s, 'account', '[data-testid="settings-profile"]');
    await expectText(page, new RegExp(ann.email.replace(/\./g, '\\.')));
    for (const id of ['settings-password', 'settings-sessions', 'settings-api-keys']) await page.waitForSelector(`[data-testid="${id}"]`, { visible: true });
    await page.waitForSelector('[data-testid="session"][data-current="true"]', { visible: true });
    await shotsKeep(s, 'settings-account');
    await axe(s, 'settings-account');
    await noSidewaysScroll(s, 'settings-account');
  });

  await s.step('AUTH-21: the name is saved trimmed and stays after a reload', async () => {
    await fill(page, '#settings-name', '  Ann Renamed ');
    await page.click('[data-testid="settings-profile-save"]');
    await expectToast(page, /Profile saved/);
    await waitFor(async () => (await me()).name === 'Ann Renamed', { what: 'name stored' });
    await openTab(s, 'account', '#settings-name');
    if ((await page.$eval('#settings-name', (e) => e.value)) !== 'Ann Renamed') throw new Error('name not kept');
  });

  await s.step('the language follows the account (locale on /me)', async () => {
    await choose(page, 'settings-locale', 'en-GB');
    await waitFor(async () => (await me()).locale === 'en-GB', { what: 'locale en-GB' });
    await choose(page, 'settings-locale', '');
    await waitFor(async () => (await me()).locale === null, { what: 'locale back to the browser' });
  });

  await s.step('AUTH-22 / USER-17: a picture is uploaded, served with ?v=, and removed', async () => {
    const input = await page.$('[data-testid="settings-picture-input"]');
    await input.uploadFile(pngFile(1200, 600));
    await expectToast(page, /Picture updated/);
    const url = await waitFor(async () => (await me()).avatarUrl, { what: 'avatarUrl' });
    if (!/\/api\/v1\/users\/[^/]+\/avatar\?v=/.test(url)) throw new Error(`avatarUrl ${url}`);
    await page.waitForSelector(`[data-testid="settings-profile"] img[src="${url}"]`, { visible: true });
    const type = await page.evaluate(async (u) => (await fetch(u)).headers.get('content-type'), url);
    if (!/^image\/(webp|png)/.test(type)) throw new Error(`avatar type ${type}`);
    await page.click('[data-testid="settings-picture-remove"]');
    await expectToast(page, /Picture removed/);
    await waitFor(async () => (await me()).avatarUrl === null, { what: 'avatar removed' });
  });

  let scriptA;
  let scriptB;
  await s.step('AUTH-15: this browser and two scripts are listed, this device first', async () => {
    scriptA = await apiToken(s.BASE, ann);
    scriptB = await apiToken(s.BASE, ann);
    await openTab(s, 'account', '[data-testid="sessions-list"]');
    await waitFor(async () => (await page.$$('[data-testid="session"]')).length === 3, { what: '3 sessions' });
    const first = await page.$eval('[data-testid="session"]', (e) => e.getAttribute('data-current'));
    if (first !== 'true') throw new Error('this device is not first');
    await expectText(page, /This device/);
    await page.$eval('[data-testid="settings-sessions"]', (e) => e.scrollIntoView());
    await shotsKeep(s, 'settings-sessions');
  });

  await s.step('ending one session signs that script out', async () => {
    await page.click('[data-testid="session"][data-current="false"] [data-testid="session-revoke"]');
    await waitFor(async () => (await page.$$('[data-testid="session"]')).length === 2, { what: '2 sessions' });
    const codes = [await status(scriptA, '/api/v1/me'), await status(scriptB, '/api/v1/me')].sort();
    if (codes.join() !== '200,401') throw new Error(`script sessions answer ${codes}`);
  });

  await s.step('AUTH-16: "Sign out other sessions" leaves only this one', async () => {
    await page.click('[data-testid="sessions-revoke-others"]');
    await confirm(s);
    await expectToast(page, /Signed out 1 other session/);
    await waitFor(async () => (await page.$$('[data-testid="session"]')).length === 1, { what: '1 session' });
    if ((await status(scriptA, '/api/v1/me')) !== 401 || (await status(scriptB, '/api/v1/me')) !== 401) throw new Error('a script still works');
    if ((await me()).email !== ann.email) throw new Error('this browser was signed out');
  });

  await s.step('AUTH-19: a wrong current password is marked on its field', async () => {
    s.expectHttp(422, /^\/api\/v1\/me\/password$/, 'PUT');
    await fill(page, '#settings-password-current', 'not-my-password');
    await fill(page, '#settings-password-new', 'brand-new-password');
    await fill(page, '#settings-password-confirm', 'brand-new-password');
    await page.click('[data-testid="settings-password-save"]');
    await expectText(page, /That isn't your current password/);
  });

  await s.step('AUTH-19: changing the password keeps this session and ends the others', async () => {
    const other = await apiToken(s.BASE, ann);
    await fill(page, '#settings-password-current', ann.password);
    await page.click('[data-testid="settings-password-save"]');
    await expectToast(page, /Password changed/);
    if ((await status(other, '/api/v1/me')) !== 401) throw new Error('the other session still works');
    if ((await me()).email !== ann.email) throw new Error('this browser was signed out');
    await apiToken(s.BASE, { email: ann.email, password: 'brand-new-password' });
    ann.password = 'brand-new-password';
  });

  await s.step('API keys are off until the admin turns them on', async () => {
    await expectText(page, /API keys are turned off on this server/);
    if (await page.$('[data-testid="api-key-create"]')) throw new Error('create offered while off');
    await seed.settings('auth', { apiKeysEnabled: true });
    // AUTH-28: the feature alone is not enough, the account needs `features.api_keys` too.
    await openTab(s, 'account', '[data-testid="settings-api-keys"]');
    await expectText(page, /isn't allowed to use API keys/);
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.api_keys': true } });
    await openTab(s, 'account', '[data-testid="api-key-create"]');
  });

  let secret;
  await s.step('AUTH-29: a new key with name, expiry and paths shows its secret once', async () => {
    await page.click('[data-testid="api-key-create"]');
    await page.waitForSelector('[data-testid="api-key-dialog"] #api-key-name', { visible: true });
    await page.type('#api-key-name', 'Backup script');
    await choose(page, 'api-key-expiry', '30');
    await page.type('#api-key-paths', '/api/v1/chats');
    await new Promise((r) => setTimeout(r, 400)); // the dialog's fade-in is over
    await axe(s, 'api-key-dialog');
    await page.click('[data-testid="api-key-dialog-create"]');
    await page.waitForSelector('[data-testid="api-key-secret-value"]', { visible: true });
    secret = await page.$eval('[data-testid="api-key-secret-value"]', (e) => e.textContent.trim());
    if (!/^atk_[A-Za-z0-9_-]{43}$/.test(secret)) throw new Error(`secret ${secret}`);
    await page.click('[data-testid="api-key-copy"]');
    await expectToast(page, /Copied to the clipboard/);
    const copied = await page.evaluate(() => navigator.clipboard.readText());
    if (copied !== secret) throw new Error('the clipboard does not hold the secret');
    await axe(s, 'api-key-secret');
    // At phone width the settings dialog becomes the /settings page: the secret must still be there.
    await shotsKeep(s, 'settings-api-key-secret');
    await page.waitForSelector('[data-testid="api-key-secret-value"]', { visible: true });
    await page.click('[data-testid="api-key-secret-done"]');
    await page.waitForSelector('[data-testid="api-key"]', { visible: true });
    const hint = await page.$eval('[data-testid="api-key-hint"]', (e) => e.textContent);
    if (!hint.endsWith(secret.slice(-4))) throw new Error(`hint ${hint}`);
    await expectText(page, /Backup script/);
    await expectText(page, /Only \/api\/v1\/chats/);
    await expectText(page, /Expires/);
    const list = await api(s.BASE, await apiToken(s.BASE, ann), 'GET', '/api/v1/me/api-keys');
    if (JSON.stringify(list).includes(secret)) throw new Error('the list contains the secret');
  });

  await s.step('AUTH-31: the key works on its paths only', async () => {
    if ((await status(secret, '/api/v1/chats')) !== 200) throw new Error('GET /chats with the key failed');
    if ((await status(secret, '/api/v1/prompts')) !== 403) throw new Error('GET /prompts with the key is not 403');
  });

  await s.step('AUTH-30: replacing the secret ends the old one', async () => {
    await page.click('[data-testid="api-key-rotate"]');
    await confirm(s);
    await page.waitForSelector('[data-testid="api-key-secret-value"]', { visible: true });
    const fresh = await page.$eval('[data-testid="api-key-secret-value"]', (e) => e.textContent.trim());
    if (fresh === secret) throw new Error('same secret');
    await page.click('[data-testid="api-key-secret-done"]');
    if ((await status(secret, '/api/v1/chats')) !== 401) throw new Error('the old secret still works');
    if ((await status(fresh, '/api/v1/chats')) !== 200) throw new Error('the new secret does not work');
    secret = fresh;
  });

  await s.step('deleting the key stops it', async () => {
    await page.click('[data-testid="api-key-delete"]');
    await confirm(s);
    await expectToast(page, /API key deleted/);
    await waitFor(async () => !(await page.$('[data-testid="api-key"]')), { what: 'key gone' });
    if ((await status(secret, '/api/v1/chats')) !== 401) throw new Error('the deleted key still works');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
