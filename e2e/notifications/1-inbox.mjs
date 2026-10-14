// Notifications on Atrium API v1: the bell's unread count (live over realtime), the panel, opening a target, the
// /notifications page (filters, paging, mark read/unread, mark all, clear) and the keyboard. Notifications come
// from real server events: a prompt shared with Ann, a reply that finished while she had no tab open, a channel
// shared with her and mentions in it.
//
//   node e2e/notifications/1-inbox.mjs http://127.0.0.1:22570
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, badge, bellLabel, openPanel, rows } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'notifications-inbox', out: SHOTS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock']);
  const ann = await seed.user({ name: 'Ann Lee' });
  const asAnn = (method, p, body) => seed.call(method, p, body, ann);
  const grant = (id, level = 'read') => ({ everyone: 'none', grants: [{ principalType: 'user', principalId: id, level }] });

  let offlineChat;
  await s.step('NOTIF-28, NOTIF-13: a share and a reply finished while Ann was away wait under the bell', async () => {
    const prompt = await seed.prompt({ name: 'Weekly summary' });
    await seed.call('PATCH', `/api/v1/prompts/${prompt.id}`, { access: grant(ann.id) });
    // Ann has no tab open: her reply's end is a notification (onlyIfOffline).
    offlineChat = await seed.chat({ title: 'Offline reply', message: 'Write a haiku' }, ann);
    await waitFor(async () => (await asAnn('GET', '/api/v1/notifications')).unreadCount === 2, { what: 'two notifications' });
    await signIn(s, ann);
    await waitFor(async () => (await badge(s)) === '2', { what: 'badge 2' });
    if (!/2 unread/.test(await bellLabel(s))) throw new Error(`bell label: ${await bellLabel(s)}`);
    const list = await asAnn('GET', '/api/v1/notifications');
    const share = list.items.find((n) => n.kind === 'share');
    if (share.resource.type !== 'prompt' || share.resource.id !== prompt.id || share.actor?.name !== 'Admin') throw new Error(JSON.stringify(share));
    const reply = list.items.find((n) => n.kind === 'reply_completed');
    if (reply.link !== `/c/${offlineChat.id}`) throw new Error(JSON.stringify(reply));
  });

  let channel;
  await s.step('NOTIF-1, NOTIF-10: a channel share and three mentions arrive live; the mentions fold into one', async () => {
    const since = Date.now();
    channel = await seed.call('POST', '/api/v1/channels', { name: 'ops', access: grant(ann.id, 'write') });
    for (let i = 1; i <= 3; i++) await seed.call('POST', `/api/v1/channels/${channel.id}/messages`, { content: `Deploy check ${i}, <@user:${ann.id}>?` });
    await waitFor(async () => (await badge(s)) === '4', { what: 'badge 4 (share + one folded mention)' });
    await s.frame((f) => f.event === 'notification.created' && f.data?.kind === 'mention' && f.data?.count === 3, { since, what: 'the third fold' });
    await openPanel(s);
    const r = await rows(s);
    if (r[0].kind !== 'mention' || r[0].count !== '×3' || !/Admin mentioned you in #ops/.test(r[0].text)) throw new Error(JSON.stringify(r[0]));
    if (r.length !== 4 || r.some((x) => x.unread !== 'true')) throw new Error(JSON.stringify(r));
    const m = (await asAnn('GET', '/api/v1/notifications?kind=mention')).items[0];
    if (m.count !== 3 || !/Deploy check 3/.test(m.body) || !(Date.parse(m.updatedAt) > Date.parse(m.createdAt))) throw new Error(JSON.stringify(m));
    await axe(s, 'panel');
    await shots(s, SHOTS, 'notifications-panel', {
      prepare: async () => {
        if (!(await page.$('[data-testid="notifications-panel"]'))) await openPanel(s);
      },
    });
  });

  await s.step('the panel\'s Unread view; a row opens its target and is read (NOTIF-5)', async () => {
    if (!(await page.$('[data-testid="notifications-panel"]'))) await openPanel(s);
    await page.click('[data-testid="notifications-panel-unread"]');
    await waitFor(async () => (await rows(s)).length === 4, { what: 'unread rows' });
    await s.navigating(async () => {
      await page.click('[data-testid="notification"][data-kind="reply_completed"] [data-testid="notification-open"]');
      await waitPath(s, new RegExp(`^/c/${offlineChat.id}$`));
    });
    if (await page.$('[data-testid="notifications-panel"]')) throw new Error('the panel stayed open');
    await waitFor(async () => (await badge(s)) === '3', { what: 'badge 3' });
    const n = (await asAnn('GET', '/api/v1/notifications?kind=reply_completed')).items[0];
    if (!n.readAt) throw new Error('not read on the server');
    await s.idle();
  });

  await s.step('a second tab marks one read: the first tab follows (notification.changed)', async () => {
    const p2 = await s.newPage();
    await p2.goto(`${s.BASE}/notifications`, { waitUntil: 'domcontentloaded' });
    await p2.waitForSelector('[data-testid="notification"][data-kind="share"][data-unread="true"]');
    const id = await p2.$eval('[data-testid="notification"][data-kind="share"][data-unread="true"]', (el) => el.dataset.id);
    await p2.click(`[data-testid="notification"][data-id="${id}"] [data-testid="notification-mark-read"]`);
    await waitFor(async () => (await badge(s)) === '2', { what: 'badge 2 in the first tab' });
    await waitFor(() => p2.$eval(`[data-testid="notification"][data-id="${id}"]`, (el) => el.dataset.unread === 'false').catch(() => false), { what: 'read in tab 2' });
    await p2.close();
  });

  await s.step('NOTIF-2, NOTIF-3: the page filters by unread and by kind; mark unread again', async () => {
    await s.goto('/notifications', { waitFor: '[data-testid="notification"]' });
    await s.idle();
    if ((await rows(s)).length !== 4) throw new Error(`rows: ${(await rows(s)).length}`);
    await page.click('[data-testid="notifications-filter-unread"]');
    await waitFor(async () => (await rows(s)).length === 2 && (await rows(s)).every((r) => r.unread === 'true'), { what: 'two unread' });
    await page.click('[data-testid="notifications-filter-all"]');
    await page.select('[data-testid="notifications-filter-kind"] select', 'share');
    await waitFor(async () => {
      const r = await rows(s);
      return r.length === 2 && r.every((x) => x.kind === 'share');
    }, { what: 'shares only' });
    await page.select('[data-testid="notifications-filter-kind"] select', '');
    await waitFor(async () => (await rows(s)).length === 4, { what: 'all again' });
    // Mark the opened reply unread again.
    await page.click('[data-testid="notification"][data-kind="reply_completed"] [data-testid="notification-mark-unread"]');
    await waitFor(async () => (await badge(s)) === '3', { what: 'badge 3 after unread' });
    const n = (await asAnn('GET', '/api/v1/notifications?kind=reply_completed')).items[0];
    if (n.readAt !== null) throw new Error('still read');
    await axe(s, 'page');
    await shots(s, SHOTS, 'notifications-page');
    await noSidewaysScroll(s, 'page');
  });

  await s.step('NOTIF-12, NOTIF-4: with folding off every mention is its own notification; the page loads them page by page', async () => {
    await seed.settings('notifications', { coalesceMinutes: 0 });
    for (let i = 1; i <= 22; i++) await seed.call('POST', `/api/v1/channels/${channel.id}/messages`, { content: `Ping ${i} <@user:${ann.id}>` });
    await waitFor(async () => (await asAnn('GET', '/api/v1/notifications?limit=1')).unreadCount === 25, { what: '25 unread' });
    await waitFor(async () => (await badge(s)) === '25', { what: 'badge 25' });
    await s.goto('/notifications', { waitFor: '[data-testid="notification"]' });
    await waitFor(async () => (await rows(s)).length === 20, { what: 'first page of 20' });
    await page.click('[data-testid="notifications-load-more"]');
    await waitFor(async () => (await rows(s)).length === 26, { what: 'all 26' });
    const ids = (await rows(s)).map((r) => r.id);
    if (new Set(ids).size !== ids.length) throw new Error('a notification shows twice');
    const api = [];
    let cursor = null;
    do {
      const pg = await asAnn('GET', `/api/v1/notifications?limit=2${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`);
      api.push(...pg.items.map((n) => n.id));
      cursor = pg.nextCursor;
    } while (cursor);
    if (JSON.stringify(api) !== JSON.stringify(ids)) throw new Error('page order differs from the API order');
    if (await page.$('[data-testid="notifications-load-more"]')) throw new Error('load more still offered');
  });

  await s.step('NOTIF-6: mark all read on the page; the bell clears', async () => {
    await page.click('[data-testid="notifications-page-mark-all"]');
    await waitFor(async () => (await badge(s)) === null, { what: 'no badge' });
    await waitFor(async () => (await rows(s)).every((r) => r.unread === 'false'), { what: 'all read' });
    if ((await asAnn('GET', '/api/v1/notifications?limit=1')).unreadCount !== 0) throw new Error('unread left');
    if (!/^Notifications$/.test(await bellLabel(s))) throw new Error(`bell label: ${await bellLabel(s)}`);
  });

  await s.step('NOTIF-7: clear read deletes them; a new one arrives into the empty page', async () => {
    await page.click('[data-testid="notifications-clear-read"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="notifications-empty"]', { visible: true });
    if ((await asAnn('GET', '/api/v1/notifications')).items.length !== 0) throw new Error('not cleared');
    await seed.call('POST', `/api/v1/channels/${channel.id}/messages`, { content: `Last one <@user:${ann.id}>` });
    await waitFor(async () => (await rows(s)).length === 1, { what: 'the new mention on the page' });
    await waitFor(async () => (await badge(s)) === '1', { what: 'badge 1' });
    await shots(s, SHOTS, 'notifications-page-one');
  });

  await s.step('keyboard: Enter opens the panel with the focus inside, Escape closes it and returns the focus', async () => {
    await page.focus('[data-testid="notifications-bell"]');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="notifications-panel"]', { visible: true });
    await waitFor(() => page.evaluate(() => !!document.activeElement?.closest('[data-testid="notifications-panel"]')), { what: 'focus in the panel' });
    await page.keyboard.press('Tab');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="notifications-panel"]')), { what: 'panel closed' });
    const focused = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focused !== 'notifications-bell') throw new Error(`focus on ${focused}`);
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
