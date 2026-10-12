// A regular user: with the default permissions (memories and voice work), without the permissions (each part says
// why it's unavailable, nothing is requested), and with memories turned off on the server.
import { launch, signIn, shots, axe, apiToken, api, finish, waitFor, sleep } from '../lib.mjs';
import { SHOTS, sel, expectText, openTab, load, toggleState, makeUser, seedChat } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'memories-voice:restricted', out: SHOTS });
const { page } = s;
const USE = 'Use memories in chats';

// Any request to the memories endpoints (none should go out when the user can't use them).
const memoryCalls = [];
page.on('request', (r) => {
  if (new URL(r.url()).pathname.startsWith('/api/v1/memories')) memoryCalls.push(r.url());
});

let err;
let admin;
let defaults;
let adminConfig;
try {
  admin = await apiToken(base);
  defaults = await api(base, admin, 'GET', '/api/v1/users/default/permissions');
  adminConfig = await api(base, admin, 'GET', '/api/v1/auths/admin/config');
  const robin = await makeUser(base, admin, 'Robin');
  const robinToken = await apiToken(base, robin);
  const chatId = await seedChat(base, robinToken, { title: 'Robin asks', question: 'Hi?', answer: 'Hello Robin, nice to meet you today.' });

  await s.step('a user with the default permissions: memories and voice are there', async () => {
    await signIn(s, robin);
    await load(s, `/c/${chatId}`, `${sel.ai} [data-testid="read-aloud"]`);
    await page.waitForSelector('[data-testid="dictation-start"]', { visible: true });
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await expectText(s, /No memories yet/);
    const sw = await toggleState(s, USE);
    if (sw.disabled) throw new Error('switch should be usable');
  });

  await s.step('without the permissions each part says why, and nothing is requested', async () => {
    const cut = structuredClone(defaults);
    cut.chat = { ...cut.chat, stt: false, tts: false };
    cut.features = { ...cut.features, memories: false };
    await api(base, admin, 'POST', '/api/v1/users/default/permissions', cut);
    memoryCalls.splice(0);
    // The page load re-reads the session, permissions included.
    await load(s, `/c/${chatId}`, `${sel.ai} [data-testid="message-model"]`);
    await sleep(300);
    if (await page.$('[data-testid="dictation"]')) throw new Error('microphone shown without chat.stt');
    if (await page.$(`${sel.ai} [data-testid="read-aloud"]`)) throw new Error('read aloud shown without chat.tts');

    await openTab(s, 'personalization', '[data-testid="memories"]');
    await expectText(s, /Your administrator hasn't enabled memories for your account\./);
    const sw = await toggleState(s, USE);
    if (!sw.disabled) throw new Error('switch should be locked');
    if (await page.$('[data-testid="memories-add"]')) throw new Error('add offered');
    await axe(s, 'memories-denied');
    await shots(s, SHOTS, 'memories-denied', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="memories"]', { visible: true });
        await sleep(250);
      },
    });

    await openTab(s, 'voice', '[data-testid="voice-settings"]');
    await expectText(s, /hasn't enabled read-aloud for your account/);
    await expectText(s, /hasn't enabled dictation for your account/);
    await axe(s, 'voice-denied');
    await shots(s, SHOTS, 'voice-denied', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="voice-settings"]', { visible: true });
        await sleep(250);
      },
    });
    if (memoryCalls.length) throw new Error(`memories requested: ${memoryCalls}`);
  });

  await s.step('memories turned off on the server', async () => {
    await api(base, admin, 'POST', '/api/v1/users/default/permissions', defaults);
    await api(base, admin, 'POST', '/api/v1/auths/admin/config', { ...adminConfig, ENABLE_MEMORIES: false });
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await expectText(s, /Memories are turned off on this server\./);
    if (!(await toggleState(s, USE)).disabled) throw new Error('switch should be locked');
    // Voice is unaffected.
    await load(s, `/c/${chatId}`, `${sel.ai} [data-testid="read-aloud"]`);
  });

  await s.step('memories turned off after the page loaded: the server\'s 404 is explained', async () => {
    await api(base, admin, 'POST', '/api/v1/auths/admin/config', { ...adminConfig, ENABLE_MEMORIES: true });
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await expectText(s, /No memories yet/);
    s.expectHttp(404, /^\/api\/v1\/memories\/$/, 'GET');
    await api(base, admin, 'POST', '/api/v1/auths/admin/config', { ...adminConfig, ENABLE_MEMORIES: false });
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await expectText(s, /Memories are turned off on this server\./);
  });
} catch (e) {
  err = e;
}
// Suites share the database: put the permissions and the server config back.
if (defaults) await api(base, admin, 'POST', '/api/v1/users/default/permissions', defaults).catch(() => {});
if (adminConfig) await api(base, admin, 'POST', '/api/v1/auths/admin/config', adminConfig).catch(() => {});
await finish(s, err);
