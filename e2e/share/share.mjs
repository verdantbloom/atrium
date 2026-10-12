// Share e2e: the share dialog (create, copy, audience, people, update, delete), Settings → Shared links (search,
// open, delete, delete all), the public page /s/<id> signed in and signed out (continue = clone), the sign-in,
// no-access and deleted-link (404) states, and a user without the share permission.
//
//   node e2e/share/share.mjs http://127.0.0.1:21270
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-share).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { ADMIN, api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, shots, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-share');
const base = process.argv[2];
const s = await launch(base, { tag: 'share', out: SHOTS });
const { page } = s;
const BASE = s.BASE;

const RITA = { email: 'rita@atrium.test', password: 'rita-pass-1', name: 'Rita Reader' };
const SAM = { email: 'sam@atrium.test', password: 'sam-pass-1', name: 'Sam Stranger' };

const mainText = () => page.evaluate(() => document.querySelector('#main')?.innerText || '');
const expectText = (re, what = String(re)) => waitFor(async () => re.test(await mainText()), { what });
const dialogText = () => page.evaluate(() => document.querySelector('[data-testid="share-dialog"]')?.innerText || '');
const toastText = (re) => waitFor(() => page.evaluate((src) => [...document.querySelectorAll('.ui-toast')].some((t) => new RegExp(src).test(t.innerText)), re.source), { what: `toast ${re}` });
const linkValue = () => page.$eval('[data-testid="share-link"]', (e) => e.value).catch(() => null);
const shareIdOf = (link) => new URL(link).pathname.replace(/^\/s\//, '');

/** A saved chat with a two-turn conversation (seeded through the API). */
async function seedChat(token, title, reply = 'Here is **bold** text.\n\n- one\n- two\n\n```kotlin\nval x = 1\n```') {
  const now = Math.floor(Date.now() / 1000);
  const messages = {
    u1: { id: 'u1', parentId: null, childrenIds: ['a1'], role: 'user', content: `Question about ${title}`, timestamp: now, models: ['mock'] },
    a1: { id: 'a1', parentId: 'u1', childrenIds: ['u2'], role: 'assistant', content: reply, model: 'mock', modelName: 'mock', done: true, timestamp: now + 1 },
    u2: { id: 'u2', parentId: 'a1', childrenIds: ['a2'], role: 'user', content: 'And a follow-up?', timestamp: now + 2, models: ['mock'] },
    a2: { id: 'a2', parentId: 'u2', childrenIds: [], role: 'assistant', content: 'A short answer.', model: 'mock', modelName: 'mock', done: true, timestamp: now + 3 },
  };
  const chat = await api(BASE, token, 'POST', '/api/v1/chats/new', {
    chat: { title, models: ['mock'], params: {}, history: { currentId: 'a2', messages }, messages: Object.values(messages), tags: [], files: [], timestamp: now * 1000 },
  });
  return chat.id;
}

async function openDialog(chatId) {
  await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="share-open"]' });
  await s.idle();
  await page.click('[data-testid="share-open"]');
  await page.waitForSelector('[data-testid="share-dialog-body"]', { visible: true });
  await s.idle();
}

/** Make sure the share dialog is open and loaded (after a reload). */
async function reopenDialog() {
  await page.waitForSelector('[data-testid="share-open"]', { visible: true });
  if (!(await page.$('[data-testid="share-dialog"]'))) await page.click('[data-testid="share-open"]');
  await page.waitForSelector('[data-testid="share-dialog-body"]', { visible: true });
  await s.idle();
}

/** Screenshots with the dialog open (puppeteer reloads the page when it toggles mobile emulation: reopen it). */
async function dialogShots(name) {
  await s.navigating(() => shots(s, SHOTS, name, { prepare: reopenDialog }));
  await s.navigating(reopenDialog);
}

async function closeDialog() {
  await page.keyboard.press('Escape');
  await waitFor(async () => !(await page.$('[data-testid="share-dialog"]')), { what: 'dialog closed' });
}

let admin;
let rita;
let ritaToken;
let chatA; // admin's chat: link open to anyone, Rita added by name
let chatB; // admin's chat: link for named people only (Rita via API)
let ritaChat;
let sidA;
let sidB;

try {
  await s.step('seed: users and chats', async () => {
    admin = await apiToken(BASE);
    rita = await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...RITA, role: 'user' });
    await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...SAM, role: 'user' });
    ritaToken = await apiToken(BASE, RITA);
    chatA = await seedChat(admin, 'Tide tables for the harbour');
    chatB = await seedChat(admin, 'Private planning notes');
    ritaChat = await seedChat(ritaToken, 'Rita on lighthouses');
  });

  await s.step('sign in', async () => {
    await signIn(s);
    await s.browser.defaultBrowserContext().overridePermissions(BASE, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
  });

  await s.step('dialog: a chat without a link offers to create one', async () => {
    await openDialog(chatA);
    const text = await dialogText();
    if (!/Tide tables for the harbour/.test(text) || !/read-only link/.test(text)) throw new Error(`dialog text: ${text}`);
    if (!(await page.$('[data-testid="share-create"]'))) throw new Error('no create button');
    await dialogShots('dialog-new');
    await axe(s, 'dialog-new');
  });

  await s.step('dialog: create the link', async () => {
    await page.click('[data-testid="share-create"]');
    await page.waitForSelector('[data-testid="share-link"]', { visible: true });
    const link = await linkValue();
    if (!link.startsWith(`${BASE}/s/`)) throw new Error(`link ${link}`);
    sidA = shareIdOf(link);
    const list = await api(BASE, admin, 'GET', '/api/v1/chats/shared');
    if (!list.some((r) => r.share_id === sidA && r.chat_id === chatA)) throw new Error(`shared list: ${JSON.stringify(list)}`);
    await waitFor(async () => /Snapshot from/.test(await dialogText()), { what: 'snapshot time' });
    await toastText(/Link created/);
  });

  await s.step('dialog: copy the link', async () => {
    await page.bringToFront();
    await page.click('[data-testid="share-copy"]');
    await toastText(/Link copied/);
    const copied = await page.evaluate(() => navigator.clipboard.readText());
    if (copied !== `${BASE}/s/${sidA}`) throw new Error(`clipboard has ${copied}`);
  });

  await s.step('dialog: open the link to anyone', async () => {
    await page.click('[data-testid="share-audience-anyone"]');
    await waitFor(async () => {
      const grants = await api(BASE, admin, 'GET', `/api/v1/chats/shared/${chatA}/access`);
      return grants.some((g) => g.principal_type === 'anyone' && g.principal_id === '*');
    }, { what: 'anyone grant saved' });
    await waitFor(() => page.$eval('[data-testid="share-audience-anyone"]', (e) => e.checked && !e.disabled), { what: 'radio checked' });
  });

  await s.step('dialog: add a person by name', async () => {
    await page.type('#share-people-search', 'Rita');
    await page.waitForSelector('[data-testid="share-add-person"]', { visible: true });
    await page.click('[data-testid="share-add-person"]');
    await waitFor(async () => /Rita Reader/.test(await page.$eval('[data-testid="share-people"]', (e) => e.innerText).catch(() => '')), { what: 'Rita chip' });
    const grants = await api(BASE, admin, 'GET', `/api/v1/chats/shared/${chatA}/access`);
    if (!grants.some((g) => g.principal_type === 'user' && g.principal_id === rita.id)) throw new Error(`grants ${JSON.stringify(grants)}`);
    if (!grants.some((g) => g.principal_type === 'anyone')) throw new Error('the audience was lost when adding a person');
    await s.idle();
    await dialogShots('dialog-shared');
    await axe(s, 'dialog-shared');
    await noSidewaysScroll(s, 'dialog-shared');
  });

  await s.step('dialog: update the link with a newer snapshot', async () => {
    await api(BASE, admin, 'POST', `/api/v1/chats/${chatA}`, { chat: { title: 'Tide tables, revised' } });
    const before = await api(BASE, admin, 'GET', `/api/v1/chats/share/${sidA}`);
    if (before.title !== 'Tide tables for the harbour') throw new Error(`snapshot title before: ${before.title}`);
    await page.click('[data-testid="share-update"]');
    await toastText(/Link updated/);
    const after = await api(BASE, admin, 'GET', `/api/v1/chats/share/${sidA}`);
    if (after.title !== 'Tide tables, revised') throw new Error(`snapshot title after: ${after.title}`);
    if ((await linkValue()) !== `${BASE}/s/${sidA}`) throw new Error('the link changed on update');
    await closeDialog();
  });

  await s.step('command palette opens the dialog', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[role="dialog"] input', { visible: true });
    await page.keyboard.type('Share this chat');
    await sleep(200);
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="share-dialog-body"]', { visible: true });
    await page.waitForSelector('[data-testid="share-link"]', { visible: true });
    await closeDialog();
  });

  await s.step('a second link for named people only', async () => {
    const shared = await api(BASE, admin, 'POST', `/api/v1/chats/${chatB}/share`);
    sidB = shared.share_id;
    await api(BASE, admin, 'POST', `/api/v1/chats/shared/${chatB}/access/update`, {
      access_grants: [{ principal_type: 'user', principal_id: rita.id, permission: 'read' }],
    });
    await openDialog(chatB);
    await waitFor(() => page.$eval('[data-testid="share-audience-people"]', (e) => e.checked), { what: 'people audience' });
    await waitFor(async () => /Rita Reader/.test(await dialogText()), { what: 'Rita listed' });
    await closeDialog();
  });

  await s.step('settings: shared links list', async () => {
    await s.goto('/settings/shared', { waitFor: '[data-testid="shared-row"]' });
    await s.idle();
    const rows = await page.$$eval('[data-testid="shared-row"]', (els) => els.map((e) => e.innerText));
    if (rows.length !== 2 || !rows.some((r) => /Tide tables, revised/.test(r)) || !rows.some((r) => /Private planning notes/.test(r))) {
      throw new Error(`rows: ${JSON.stringify(rows)}`);
    }
    await shots(s, SHOTS, 'links');
    await axe(s, 'links');
    await noSidewaysScroll(s, 'links');
  });

  await s.step('settings: search and sort', async () => {
    await page.type('#shared-search', 'planning');
    await waitFor(async () => (await page.$$('[data-testid="shared-row"]')).length === 1, { what: 'filtered to one row' });
    await page.$eval('#shared-search', (e) => e.select());
    await page.keyboard.type('nothing like this');
    await expectText(/No links match/);
    await page.$eval('#shared-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await page.$$('[data-testid="shared-row"]')).length === 2, { what: 'both rows back' });
    await page.select('[data-testid="shared-links"] select', 'Title');
    await waitFor(async () => {
      const titles = await page.$$eval('[data-testid="shared-row"] .share-row-title', (els) => els.map((e) => e.textContent));
      return titles[0] === 'Private planning notes';
    }, { what: 'sorted by title' });
  });

  await s.step('shared page, signed in: read and continue', async () => {
    await s.navigating(async () => {
      await page.click(`[data-testid="shared-row"] a[href="/s/${sidA}"]`);
      await page.waitForSelector('[data-testid="share-title"]', { visible: true });
    });
    await waitPath(s, new RegExp(`^/s/${sidA}$`));
    await expectText(/Tide tables, revised/);
    await expectText(/Question about Tide tables for the harbour/);
    await expectText(/A short answer\./);
    const n = await page.$$eval('[data-testid^="share-message-"]', (els) => els.length);
    if (n !== 4) throw new Error(`${n} messages`);
    await s.idle();
    await shots(s, SHOTS, 'page-signed-in');
    await axe(s, 'page-signed-in');
    await page.click('[data-testid="share-continue"]');
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    const cloneId = pathOf(s).slice(3);
    if (cloneId === chatA) throw new Error('continued the original instead of a copy');
    const clone = await api(BASE, admin, 'GET', `/api/v1/chats/${cloneId}`);
    if (clone.title !== 'Clone of Tide tables, revised') throw new Error(`clone title ${clone.title}`);
    await toastText(/Copied to your chats/);
    await s.idle();
  });

  await s.step('shared page, signed out: an open link', async () => {
    await signOut(s);
    await s.goto(`/s/${sidA}`, { waitFor: '[data-testid="share-title"]' });
    await expectText(/Tide tables, revised/);
    await expectText(/General|bold/);
    if (!(await page.$('[data-testid="share-sign-in-continue"]'))) throw new Error('no sign-in-to-continue link');
    if (await page.$('[data-testid="sidebar"]')) throw new Error('the public page shows the app shell');
    await s.idle();
    await shots(s, SHOTS, 'page-public');
    await axe(s, 'page-public');
    await noSidewaysScroll(s, 'page-public');
  });

  await s.step('shared page, signed out: a closed link asks to sign in', async () => {
    s.expectHttp(401, new RegExp(`^/api/v1/chats/share/${sidB}$`), 'GET');
    await s.goto(`/s/${sidB}`, { waitFor: '[data-testid="share-problem"]' });
    const kind = await page.$eval('[data-testid="share-problem"]', (e) => e.dataset.problem);
    if (kind !== 'SignInNeeded') throw new Error(`problem ${kind}`);
    await shots(s, SHOTS, 'page-sign-in');
    await axe(s, 'page-sign-in');
    await noSidewaysScroll(s, 'page-sign-in');
  });

  await s.step('sign in from the shared page comes back to it (named reader)', async () => {
    await s.navigating(async () => {
      await page.click('[data-testid="share-problem-sign-in"]');
      await page.waitForSelector('#email', { visible: true });
    });
    const url = new URL(page.url());
    if (url.searchParams.get('redirect') !== `/s/${sidB}`) throw new Error(`redirect ${page.url()}`);
    await page.type('#email', RITA.email);
    await page.type('#password', RITA.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="share-title"]', { visible: true, timeout: 20000 });
    });
    await waitPath(s, new RegExp(`^/s/${sidB}$`));
    await expectText(/Private planning notes/);
    await page.click('[data-testid="share-continue-head"]');
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    const clone = await api(BASE, ritaToken, 'GET', `/api/v1/chats/${pathOf(s).slice(3)}`);
    if (clone.user_id !== rita.id || clone.title !== 'Clone of Private planning notes') throw new Error(`clone ${clone.user_id} ${clone.title}`);
    await s.idle();
  });

  await s.step('a user without the wide-sharing permissions', async () => {
    await openDialog(ritaChat);
    await page.click('[data-testid="share-create"]');
    await page.waitForSelector('[data-testid="share-audience"]', { visible: true });
    const state = await page.$$eval('[data-testid^="share-audience-"]', (els) => els.filter((e) => e.type === 'radio').map((e) => [e.value, e.disabled, e.checked]));
    const want = JSON.stringify([['People', false, true], ['SignedIn', true, false], ['Anyone', true, false]]);
    if (JSON.stringify(state) !== want) throw new Error(`radios ${JSON.stringify(state)}`);
    if (!/Not allowed for your account/.test(await dialogText())) throw new Error('no explanation on disabled options');
    await s.idle();
    await dialogShots('dialog-user');
    await axe(s, 'dialog-user');
    await closeDialog();
  });

  await s.step('a user with sharing turned off', async () => {
    const perms = await api(BASE, admin, 'GET', '/api/v1/users/default/permissions');
    await api(BASE, admin, 'POST', '/api/v1/users/default/permissions', { ...perms, chat: { ...perms.chat, share: false } });
    try {
      const other = await seedChat(ritaToken, 'Rita, unshared');
      await openDialog(other);
      await waitFor(async () => /Sharing is turned off/.test(await dialogText()), { what: 'sharing off notice' });
      if (!(await page.$eval('[data-testid="share-create"]', (e) => e.disabled))) throw new Error('create is enabled');
      await dialogShots('dialog-no-permission');
      await closeDialog();
    } finally {
      await api(BASE, admin, 'POST', '/api/v1/users/default/permissions', perms);
    }
  });

  await s.step('a signed-in reader without access', async () => {
    await signOut(s);
    await signIn(s, SAM);
    s.expectHttp(401, new RegExp(`^/api/v1/chats/share/${sidB}$`), 'GET');
    await s.goto(`/s/${sidB}`, { waitFor: '[data-testid="share-problem"]' });
    const kind = await page.$eval('[data-testid="share-problem"]', (e) => e.dataset.problem);
    if (kind !== 'NoAccess') throw new Error(`problem ${kind}`);
    await sleep(300);
    if (!(await page.evaluate(() => !!localStorage.getItem('atrium.token')))) throw new Error('a 401 on the share signed the reader out');
    await shots(s, SHOTS, 'page-no-access');
    await axe(s, 'page-no-access');
    await signOut(s).catch(async () => {
      await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
      await signOut(s);
    });
  });

  await s.step('delete a link from the dialog', async () => {
    await signIn(s);
    await openDialog(chatB);
    await page.click('[data-testid="share-delete"]');
    await page.waitForSelector('[data-testid="share-delete-confirm"]', { visible: true });
    await page.click('[data-testid="share-delete-confirm"]');
    await page.waitForSelector('[data-testid="share-create"]', { visible: true });
    await toastText(/Link deleted/);
    const chat = await api(BASE, admin, 'GET', `/api/v1/chats/${chatB}`);
    if (chat.share_id) throw new Error(`share_id still ${chat.share_id}`);
    await closeDialog();
  });

  await s.step('delete a link from settings; the page shows "not found"', async () => {
    await s.goto('/settings/shared', { waitFor: '[data-testid="shared-row"]' });
    await page.click('[data-testid="shared-delete"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await expectText(/No shared links yet/);
    s.expectHttp(401, new RegExp(`^/api/v1/chats/share/${sidA}$`), 'GET');
    await s.goto(`/s/${sidA}`, { waitFor: '[data-testid="share-problem"]' });
    const kind = await page.$eval('[data-testid="share-problem"]', (e) => e.dataset.problem);
    if (kind !== 'NotFound') throw new Error(`problem ${kind}`);
    await expectText(/This link doesn't work/);
    await shots(s, SHOTS, 'page-not-found');
    await axe(s, 'page-not-found');
    await noSidewaysScroll(s, 'page-not-found');
  });

  await s.step('delete all links', async () => {
    for (const id of [chatA, chatB]) await api(BASE, admin, 'POST', `/api/v1/chats/${id}/share`);
    await s.goto('/settings/shared', { waitFor: '[data-testid="shared-row"]' });
    await waitFor(async () => (await page.$$('[data-testid="shared-row"]')).length === 2, { what: 'two rows' });
    await page.click('[data-testid="shared-delete-all"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await expectText(/No shared links yet/);
    const list = await api(BASE, admin, 'GET', '/api/v1/chats/shared');
    if (list.length !== 0) throw new Error(`still shared: ${JSON.stringify(list)}`);
    await s.idle();
    await shots(s, SHOTS, 'links-empty');
    await axe(s, 'links-empty');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
