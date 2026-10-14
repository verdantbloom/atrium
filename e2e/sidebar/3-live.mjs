// E2E: the sidebar follows the server live over the realtime socket (a user, slower mock replies): chats created,
// renamed, pinned, tagged, archived and deleted on another device; the "writing" dot while a run is active (CHAT-49);
// unread replies and marking read when the chat is opened (CHAT-7); "archive all" elsewhere (chats.bulk_changed);
// a reconnect after a server restart reloads the lists.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, finish, seeder, waitFor, waitPath, sleep, restartServer, shots } from '../lib.mjs';
import { PANEL, helpers } from './shared.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'sidebar-live', out: SHOTS });
const { page } = s;
const h = helpers(s);
const { titles, rowSel, anyRow } = h;

const seed = await seeder(s.BASE);
await seed.shareModels();
const ann = await seed.user({ name: 'Ann Live' });
const as = (method, p, body) => seed.call(method, p, body, ann);
const dot = (id) => page.$eval(`${anyRow(id)} .sidebar-dot`, (e) => e.dataset.state).catch(() => null);

try {
  await s.step('sign in as a user', () => signIn(s, ann));

  let first;
  await s.step('a chat created on another device appears; a rename there follows', async () => {
    first = await as('POST', '/api/v1/chats', { models: ['mock'], title: 'From the phone' });
    await page.waitForSelector(rowSel(first.id), { visible: true, timeout: 5000 });
    await as('PATCH', `/api/v1/chats/${first.id}`, { title: 'Renamed on the phone' });
    await waitFor(async () => (await titles('sidebar-chats')).includes('Renamed on the phone'), { what: 'live rename', timeout: 5000 });
    await as('PATCH', `/api/v1/chats/${first.id}`, { pinned: true });
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Renamed on the phone'), { what: 'live pin', timeout: 5000 });
    await as('PATCH', `/api/v1/chats/${first.id}`, { pinned: false });
    await waitFor(async () => (await titles('sidebar-chats')).includes('Renamed on the phone'), { what: 'live unpin', timeout: 5000 });
  });

  await s.step('CHAT-49: a reply being written shows the writing dot; then unread (CHAT-7)', async () => {
    const chat = await as('POST', '/api/v1/chats', { models: ['mock'], title: 'Long answer' });
    await page.waitForSelector(rowSel(chat.id), { visible: true, timeout: 5000 });
    const res = await as('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: 'Tell me a long story', models: ['mock'] });
    await waitFor(async () => (await dot(chat.id)) === 'active', { what: 'writing dot', timeout: 8000 });
    await shots(s, SHOTS, 'sidebar-live', {
      sizes: [['1440', { width: 1440, height: 900 }]],
    });
    await seed.waitRun(res.run.id, ann);
    // The reply arrived while the chat was not open: unread.
    await waitFor(async () => (await dot(chat.id)) === 'unread', { what: 'unread dot', timeout: 8000 });
    const listed = (await as('GET', '/api/v1/chats?limit=60')).items.find((c) => c.id === chat.id);
    if (!listed.unread) throw new Error('the server does not list it unread');
    // Opening it marks it read (POST /chats/{id}/read) and the dot goes.
    await s.navigating(() => page.click(rowSel(chat.id)));
    await waitPath(s, new RegExp(`^/c/${chat.id}$`));
    await waitFor(async () => (await dot(chat.id)) === 'idle', { what: 'read', timeout: 8000 });
    await waitFor(async () => (await as('GET', `/api/v1/chats/${chat.id}`)).unread === false, { what: 'read on the server' });
    // Marked unread on another device (with the chat no longer open here): the dot comes back.
    await s.goto('/', { waitFor: rowSel(chat.id) });
    await as('PATCH', `/api/v1/chats/${chat.id}`, { lastReadAt: null });
    await waitFor(async () => (await dot(chat.id)) === 'unread', { what: 'marked unread elsewhere', timeout: 5000 });
    // CHAT-8 from here: open it (read), leave, and mark it unread from its menu.
    await s.navigating(() => page.click(rowSel(chat.id)));
    await waitFor(async () => (await dot(chat.id)) === 'idle', { what: 'read again', timeout: 8000 });
    await s.goto('/', { waitFor: rowSel(chat.id) });
    await h.openChatMenu(chat.id);
    await h.choose('sidebar-action-unread');
    await waitFor(async () => (await dot(chat.id)) === 'unread', { what: 'unread from the menu' });
    await waitFor(async () => (await as('GET', `/api/v1/chats/${chat.id}`)).unread === true, { what: 'unread on the server' });
  });

  await s.step('tags, archive and delete on another device', async () => {
    await as('PATCH', `/api/v1/chats/${first.id}`, { archived: true });
    await waitFor(async () => !(await page.$(anyRow(first.id))), { what: 'archived elsewhere: gone', timeout: 5000 });
    await waitFor(() => page.$eval('[data-testid="sidebar-archived"]', (e) => /1/.test(e.innerText)), { what: 'archived count', timeout: 5000 });
    await as('PATCH', `/api/v1/chats/${first.id}`, { archived: false });
    await page.waitForSelector(anyRow(first.id), { visible: true, timeout: 5000 });
    await as('DELETE', `/api/v1/chats/${first.id}`);
    await page.waitForSelector(anyRow(first.id), { hidden: true, timeout: 5000 });
  });

  await s.step('archive all elsewhere (chats.bulk_changed): the lists reload', async () => {
    const n = (await titles('sidebar-chats')).length;
    if (n === 0) throw new Error('nothing listed before');
    await as('POST', '/api/v1/chats/archive-all');
    await waitFor(async () => (await titles('sidebar-chats')).length === 0, { what: 'every chat archived', timeout: 5000 });
    await as('POST', '/api/v1/chats/unarchive-all');
    await waitFor(async () => (await titles('sidebar-chats')).length === n, { what: 'every chat back', timeout: 5000 });
  });

  await s.step('after a server restart the sidebar reconnects and catches up', async () => {
    s.expectReconnects();
    await restartServer(s.BASE);
    const made = await waitFor(async () => {
      try {
        return await as('POST', '/api/v1/chats', { models: ['mock'], title: 'Made during the outage' });
      } catch {
        return null;
      }
    }, { what: 'server back', timeout: 30000 });
    await page.waitForSelector(rowSel(made.id), { visible: true, timeout: 20000 });
    await sleep(300);
    if ((await page.$$(`${PANEL} a[data-chat-id="${made.id}"]`)).length !== 1) throw new Error('listed twice');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
