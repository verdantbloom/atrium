// E2E: the sidebar's Chats panel on Atrium API v1 (admin): sections and time groups, cursor paging (infinite scroll),
// sort, pin (Shift-click and menu), rename (menu and F2), tags (edit, manage: rename/merge, delete, filter), archive
// and the archived page (search, restore, restore all, delete, delete all), delete, copy, download, inline search
// with snippets and operators, the Ctrl+K palette, the rail and the phone drawer.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath, pathOf, sleep, retype, waitStill } from '../lib.mjs';
import { PANEL, helpers, record, importChats } from './shared.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'sidebar-chats', out: SHOTS });
const { page } = s;
const h = helpers(s);
const { titles, rowSel, choose, typeName, openChatMenu } = h;

const seed = await seeder(s.BASE);
const get = (id) => seed.call('GET', `/api/v1/chats/${id}`);
const seeded = (list) => list.filter((t) => /^(Seed chat|Kitchen notes|Q3 Budget)/.test(t));

// 70 chats spread over time (two pages of 60), one with "banana bread" in a message, one with a budget reply.
const HOURS = [0.05, 0.5, 2, 26, 30, 80, 100, 120, 300, 500, 700];
const records = [];
for (let i = 0; i < 70; i++) {
  const hours = i < HOURS.length ? HOURS[i] : 24 * (35 + i * 3);
  const n = String(i + 1).padStart(3, '0');
  let title = `Seed chat ${n}`;
  let opts = { createdHoursAgo: i === 2 ? 50 * 24 : undefined };
  if (i === 9) {
    title = 'Kitchen notes';
    opts = { question: 'a banana bread recipe please', answer: 'Mash three bananas.' };
  }
  if (i === 10) {
    title = 'Planning';
    opts = { question: 'What next?', answer: 'Start budgeting for the trip.' };
  }
  records.push(record(title, hours, opts));
}
records.push(record('Q3 Budget review', 900 * 24));
const ids = await importChats(seed, records);
const TOTAL = records.length;

try {
  await s.step('sign in', () => signIn(s));

  await s.step('chats are grouped by time; pinned and projects show their hints', async () => {
    await page.waitForSelector(`${PANEL} [data-testid="sidebar-chats"] [data-testid="sidebar-chat"]`, { visible: true });
    const buckets = await page.$$eval('[data-testid="sidebar-chats"] .sidebar-bucket', (els) => els.map((e) => e.textContent));
    for (const b of ['Today', 'Yesterday', 'Previous 7 days', 'Previous 30 days']) {
      if (!buckets.includes(b)) throw new Error(`missing time group ${b}: ${buckets.join(', ')}`);
    }
    if (buckets.length < 6) throw new Error(`expected month/year groups too: ${buckets.join(', ')}`);
    const first = await titles('sidebar-chats');
    if (first.length !== 60) throw new Error(`first page should list 60 chats, got ${first.length}`);
    if (first[0] !== 'Seed chat 001' || first[3] !== 'Seed chat 004') throw new Error(`newest first expected: ${first.slice(0, 4)}`);
    const text = await page.$eval(PANEL, (e) => e.innerText);
    if (!/Shift-click a chat to pin it/.test(text)) throw new Error('pinned hint missing');
    if (!/Group related chats into projects/.test(text)) throw new Error('projects hint missing');
    await s.idle();
    await shots(s, SHOTS, 'sidebar', { prepare: h.drawerOnPhone });
    await sleep(400);
    await axe(s, 'sidebar');
  });

  await s.step('CHAT-10: infinite scroll reads the next page by cursor', async () => {
    const since = Date.now();
    await page.$eval('.shell-panel', (e) => e.scrollTo(0, e.scrollHeight));
    await waitFor(async () => (await titles('sidebar-chats')).length === TOTAL, { what: `${TOTAL} chat rows` });
    await sleep(400);
    const all = await titles('sidebar-chats');
    if (new Set(all).size !== TOTAL) throw new Error('a chat is listed twice');
    if (await page.$('[data-testid="sidebar-chats"] .sidebar-sentinel')) throw new Error('sentinel still there after the last page');
    if (since && all[all.length - 1] !== 'Q3 Budget review') throw new Error(`oldest last expected, got ${all[all.length - 1]}`);
    await page.$eval('.shell-panel', (e) => e.scrollTo(0, 0));
  });

  await s.step('CHAT-11: sort by title, by date created, back to last updated', async () => {
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-sort-title');
    await waitFor(async () => {
      const t = await titles('sidebar-chats');
      return t[0] === 'Kitchen notes' && t.every((x, i) => i === 0 || t[i - 1].toLowerCase() <= x.toLowerCase());
    }, { what: 'title order' });
    if (await page.$('[data-testid="sidebar-chats"] .sidebar-bucket')) throw new Error('title order has no time groups');
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-sort-created');
    // Seed chat 003 was created 50 days ago, so it moves down.
    await waitFor(async () => {
      const t = await titles('sidebar-chats');
      return t[0] === 'Seed chat 001' && t[2] === 'Seed chat 004' && t.indexOf('Seed chat 003') > t.indexOf('Seed chat 011');
    }, { what: 'created order' });
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-sort-updated');
    await waitFor(async () => (await titles('sidebar-chats'))[2] === 'Seed chat 003', { what: 'updated order' });
  });

  await s.step('CHAT-12: Shift-click pins a chat; the menu unpins it', async () => {
    const id = ids['Seed chat 002'];
    await page.keyboard.down('Shift');
    await page.click(rowSel(id));
    await page.keyboard.up('Shift');
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Seed chat 002'), { what: 'pinned row' });
    if ((await titles('sidebar-chats')).includes('Seed chat 002')) throw new Error('pinned chat still in the chats list');
    if (pathOf(s) !== '/') throw new Error('Shift-click navigated');
    await waitFor(async () => (await get(id)).pinned === true, { what: 'pinned on the server' });
    await openChatMenu(id, 'sidebar-pinned');
    await choose('sidebar-action-pin');
    await waitFor(async () => (await titles('sidebar-chats')).includes('Seed chat 002'), { what: 'unpinned row back in chats' });
    await waitFor(async () => (await get(id)).pinned === false, { what: 'unpinned on the server' });
    // Pin one for the rest of the run (and the screenshots).
    await openChatMenu(ids['Seed chat 004']);
    await choose('sidebar-action-pin');
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Seed chat 004'), { what: 'pinned row' });
  });

  await s.step('CHAT-5: open a chat by clicking it; rename it from the menu and with F2', async () => {
    const id = ids['Seed chat 001'];
    const before = (await get(id)).updatedAt;
    await page.click(rowSel(id));
    await waitPath(s, new RegExp(`^/c/${id}$`));
    await page.waitForSelector(`${rowSel(id)}[aria-current="page"]`);
    await openChatMenu(id);
    await choose('sidebar-action-rename');
    await typeName('  Renamed from the sidebar  ');
    await waitFor(async () => (await titles('sidebar-chats')).includes('Renamed from the sidebar'), { what: 'renamed row' });
    const after = await waitFor(async () => {
      const c = await get(id);
      return c.title === 'Renamed from the sidebar' ? c : null;
    }, { what: 'title on the server (trimmed)' });
    if (after.updatedAt !== before) throw new Error('a rename moved updatedAt');
    // Keyboard: F2 renames, Escape cancels.
    await page.focus(rowSel(id));
    await page.keyboard.press('F2');
    await page.waitForSelector('[data-testid="sidebar-rename-input"]', { visible: true });
    await page.keyboard.type(' nope');
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sidebar-rename-input"]', { hidden: true });
    if (!(await titles('sidebar-chats')).includes('Renamed from the sidebar')) throw new Error('Escape did not cancel');
  });

  await s.step('CHAT-20: tags are added from the row menu, normalised and suggested', async () => {
    const id = ids['Seed chat 005'];
    await openChatMenu(id);
    await choose('sidebar-action-tags');
    await page.waitForSelector('[data-testid="sidebar-tags-dialog"]', { visible: true });
    for (const t of ['Work', ' work ', 'Home   Office']) {
      await page.type('[data-testid="sidebar-tag-input"]', t);
      await page.keyboard.press('Enter');
    }
    const chips = await page.$$eval('[data-testid="sidebar-tags-current"] .ui-chip', (els) => els.map((e) => e.innerText.trim()));
    if (chips.join('|') !== 'Work|Home Office') throw new Error(`chips: ${chips.join('|')}`);
    await sleep(400);
    await axe(s, 'tags dialog');
    await page.click('[data-testid="sidebar-tags-save"]');
    await page.waitForSelector('[data-testid="sidebar-tags-dialog"]', { hidden: true });
    await waitFor(async () => (await get(id)).tags.join('|') === 'Work|Home Office', { what: 'tags on the server' });
    // Screenshots of the dialog with the saved tags (the phone size reloads the page: open it again there).
    await shots(s, SHOTS, 'sidebar-tags', {
      prepare: async (size) => {
        if (await page.$('[data-testid="sidebar-tags-dialog"]')) return;
        if (size === '390') await h.openDrawer();
        await openChatMenu(id);
        await choose('sidebar-action-tags');
        await page.waitForSelector('[data-testid="sidebar-tag-suggestion"], [data-testid="sidebar-tags-current"]', { visible: true });
        await waitStill(s, '[data-testid="sidebar-tags-dialog"]');
      },
    });
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sidebar-tags-dialog"]', { hidden: true });
    // A second chat: "WORK" maps to the stored spelling; the suggestion list offers the user's tags.
    const id2 = ids['Seed chat 006'];
    await openChatMenu(id2);
    await choose('sidebar-action-tags');
    await page.waitForSelector('[data-testid="sidebar-tag-suggestion"]', { visible: true });
    await page.type('[data-testid="sidebar-tag-input"]', 'WORK');
    await page.click('[data-testid="sidebar-tags-save"]');
    await page.waitForSelector('[data-testid="sidebar-tags-dialog"]', { hidden: true });
    await waitFor(async () => (await get(id2)).tags.join('|') === 'Work', { what: 'stored spelling' });
  });

  await s.step('CHAT-16/21/22: manage tags: filter by tag, rename (merge), delete', async () => {
    await seed.call('PATCH', `/api/v1/chats/${ids['Seed chat 007']}`, { tags: ['Job'] });
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-manage-tags-open');
    await page.waitForSelector('[data-testid="sidebar-manage-tags"] [data-testid="sidebar-tag-row"]', { visible: true });
    const rows = () => page.$$eval('[data-testid="sidebar-tag-row"]', (els) => els.map((e) => e.innerText.replace(/\s+/g, ' ').trim()));
    await waitFor(async () => (await rows()).some((r) => /^Work 2 chats/.test(r)), { what: 'Work with 2 chats' });
    await sleep(400);
    await axe(s, 'manage tags');
    const openManager = async (size) => {
      if (await page.$('[data-testid="sidebar-manage-tags"]')) return;
      if (size === '390') await h.openDrawer();
      await page.click('[data-testid="sidebar-sort"]');
      await choose('sidebar-manage-tags-open');
      await page.waitForSelector('[data-testid="sidebar-tag-row"]', { visible: true });
      await waitStill(s, '[data-testid="sidebar-manage-tags"]');
    };
    await shots(s, SHOTS, 'sidebar-manage-tags', { prepare: openManager });
    await openManager('1440');
    // Show the chats of a tag: the search box gets the tag: operator.
    await page.click('[data-testid="sidebar-tag-row"][data-tag="Work"] [data-testid="sidebar-tag-open"]');
    await waitFor(async () => (await page.$eval('[data-testid="sidebar-search"]', (e) => e.value)) === 'tag:Work', { what: 'tag filter in search' });
    await waitFor(async () => {
      const r = await page.$$eval('[data-testid="sidebar-result"]', (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent).sort());
      return r.join('|') === 'Seed chat 005|Seed chat 006';
    }, { what: 'the two tagged chats' });
    await page.click('[data-testid="sidebar-search-clear"]');
    // Rename "Work" to "job": merges with Job (one tag, 3 chats).
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-manage-tags-open');
    await page.waitForSelector('[data-testid="sidebar-tag-row"][data-tag="Work"] [data-testid="sidebar-tag-rename"]', { visible: true });
    await page.click('[data-testid="sidebar-tag-row"][data-tag="Work"] [data-testid="sidebar-tag-rename"]');
    await typeName('job');
    await waitFor(async () => {
      const r = await rows();
      return r.some((x) => /^job 3 chats/i.test(x)) && !r.some((x) => /^Work /.test(x));
    }, { what: 'merged tag' });
    // Delete "Home Office".
    await page.click('[data-testid="sidebar-tag-row"][data-tag="Home Office"] [data-testid="sidebar-tag-delete"]');
    await choose('confirm-dialog-confirm');
    await waitFor(async () => !(await rows()).some((x) => /^Home Office/.test(x)), { what: 'deleted tag' });
    await waitFor(async () => (await get(ids['Seed chat 005'])).tags.join('|').toLowerCase() === 'job', { what: 'tags after merge and delete' });
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sidebar-manage-tags"]', { hidden: true });
  });

  await s.step('CHAT-9: archive from the menu; the archived page restores and deletes', async () => {
    const a = ids['Seed chat 008'];
    const b = ids['Seed chat 009'];
    for (const id of [a, b]) {
      await openChatMenu(id);
      await choose('sidebar-action-archive');
      await waitFor(async () => !(await page.$(rowSel(id))), { what: 'archived row gone' });
    }
    await waitFor(async () => (await get(a)).archived === true, { what: 'archived on the server' });
    await waitFor(() => page.$eval('[data-testid="sidebar-archived"]', (e) => /2/.test(e.innerText)), { what: 'archived count 2' });
    await s.navigating(() => page.click('[data-testid="sidebar-archived"]'));
    await waitPath(s, /^\/archived$/);
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 2, { what: '2 archived rows' });
    await shots(s, SHOTS, 'archived');
    await sleep(400);
    await axe(s, 'archived page');
    await noSidewaysScroll(s, 'archived page');
    // Search finds the message text of archived chats (archived=true).
    await retype(s, '#archived-search', 'Seed chat 009');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 1, { what: 'search result' });
    await retype(s, '#archived-search', 'x');
    await sleep(400);
    await page.$eval('#archived-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 2, { what: 'both again' });
    // Restore one: back in its section, pinned flag and place kept.
    await page.click(`[data-testid="archived-row"]:has(a[href="/c/${a}"]) [data-testid="archived-restore"]`);
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 1, { what: 'restored row gone' });
    await waitFor(async () => (await titles('sidebar-chats')).includes('Seed chat 008'), { what: 'restored chat back in the sidebar' });
    // Delete the other one.
    await page.click('[data-testid="archived-delete"]');
    await choose('confirm-dialog-confirm');
    await waitFor(async () => (await page.$('[data-testid="archived-row"]')) === null, { what: 'deleted row gone' });
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${b}$`), 'GET');
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${b}`).then(() => false, (e) => e.status === 404)), { what: 'deleted on the server' });
  });

  await s.step('CHAT-39/38: restore all, then delete all archived', async () => {
    await seed.call('PATCH', `/api/v1/chats/${ids['Seed chat 012']}`, { archived: true });
    await seed.call('PATCH', `/api/v1/chats/${ids['Seed chat 013']}`, { archived: true });
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 2, { what: 'live: archived elsewhere' });
    await page.click('[data-testid="archived-restore-all"]');
    await choose('confirm-dialog-confirm');
    await waitFor(async () => (await page.$('[data-testid="archived-row"]')) === null, { what: 'everything restored' });
    await waitFor(async () => (await titles('sidebar-chats')).includes('Seed chat 013'), { what: 'restored chats listed' });
    await seed.call('PATCH', `/api/v1/chats/${ids['Seed chat 012']}`, { archived: true });
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 1, { what: 'one archived' });
    await page.click('[data-testid="archived-delete-all"]');
    await choose('confirm-dialog-confirm');
    await waitFor(async () => (await page.$('[data-testid="archived-row"]')) === null, { what: 'archived deleted' });
    const stats = await seed.call('GET', '/api/v1/chats/stats');
    if (stats.archived !== 0) throw new Error(`archived left: ${stats.archived}`);
    if (!(await get(ids['Seed chat 013'])).id) throw new Error('a chat that was not archived was deleted');
  });

  await s.step('CHAT-40: make a copy of a chat; it opens', async () => {
    await s.navigating(() => page.click(rowSel(ids['Kitchen notes'])));
    await waitPath(s, new RegExp(`^/c/${ids['Kitchen notes']}$`));
    await openChatMenu(ids['Kitchen notes']);
    await choose('sidebar-action-copy');
    await waitFor(() => pathOf(s) !== `/c/${ids['Kitchen notes']}` && /^\/c\//.test(pathOf(s)), { what: 'the copy opened' });
    const copyId = pathOf(s).slice(3);
    await waitFor(async () => (await titles('sidebar-chats')).includes('Copy of Kitchen notes'), { what: 'copy listed' });
    const copy = await get(copyId);
    if (copy.title !== 'Copy of Kitchen notes' || copy.messageCount !== 2) throw new Error(`copy: ${copy.title} ${copy.messageCount}`);
  });

  await s.step('CHAT-47: download a chat as Markdown', async () => {
    const dir = await h.downloadsTo();
    await openChatMenu(ids['Kitchen notes']);
    await choose('sidebar-action-export-md');
    const { text } = await h.downloaded(dir, /\.md$/);
    if (!text.startsWith('# Kitchen notes') || !/### You/.test(text) || !/banana bread/.test(text)) throw new Error(`markdown: ${text.slice(0, 200)}`);
  });

  await s.step('CHAT-37: delete a chat (the open one: back to a new chat)', async () => {
    const id = ids['Kitchen notes'];
    await s.navigating(() => page.click(rowSel(id)));
    await waitPath(s, new RegExp(`^/c/${id}$`));
    await page.focus(rowSel(id));
    await page.keyboard.press('Delete');
    await choose('confirm-dialog-confirm');
    await waitPath(s, /^\/$/);
    await waitFor(async () => !(await page.$(rowSel(id))), { what: 'row gone' });
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${id}$`), 'GET');
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${id}`).then(() => false, (e) => e.status === 404)), { what: 'deleted on the server' });
  });

  await s.step('CHAT-15/18: inline search finds titles and message text, with snippets', async () => {
    await page.click('[data-testid="sidebar-search"]');
    await page.keyboard.type('b');
    await page.waitForSelector('[data-testid="sidebar-results"]', { visible: true });
    await waitFor(() => page.$eval('[data-testid="sidebar-results"]', (e) => /at least 2 characters/.test(e.innerText)), { what: 'short query hint' });
    await page.keyboard.type('udget');
    await waitFor(async () => {
      const r = await page.$$eval('[data-testid="sidebar-result"]', (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent).sort());
      return r.join('|') === 'Planning|Q3 Budget review';
    }, { what: 'title and message matches' });
    const marked = await page.$$eval('[data-testid="sidebar-result"] .sidebar-snippet mark', (els) => els.map((e) => e.textContent.toLowerCase()));
    if (!marked.includes('budget')) throw new Error(`no highlighted match: ${marked}`);
    await shots(s, SHOTS, 'sidebar-search', {
      prepare: async (size) => {
        await h.drawerOnPhone(size);
        if ((await page.$eval('[data-testid="sidebar-search"]', (e) => e.value)) === '') await page.type('[data-testid="sidebar-search"]', 'budget');
        await page.waitForSelector('[data-testid="sidebar-result"] .sidebar-snippet', { visible: true });
      },
    });
    await sleep(400);
    await axe(s, 'search results');
    // Operators: pinned:true.
    await retype(s, '[data-testid="sidebar-search"]', 'pinned:true');
    await waitFor(async () => {
      const r = await page.$$eval('[data-testid="sidebar-result"]', (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent));
      return r.join('|') === 'Seed chat 004';
    }, { what: 'pinned:true' });
    await retype(s, '[data-testid="sidebar-search"]', 'zzzzzz');
    await waitFor(() => page.$eval('[data-testid="sidebar-results"]', (e) => /No chats match/.test(e.innerText)), { what: 'no results' });
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sidebar-results"]', { hidden: true });
  });

  await s.step('Ctrl+K palette: recent chats, server search, features', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('KeyK');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="search-palette"]', { visible: true });
    await waitFor(async () => (await page.$$('[data-testid="search-palette-row"][data-row-id^="chat:"]')).length > 0, { what: 'recent chats' });
    await sleep(400);
    await axe(s, 'palette');
    const openPalette = async () => {
      if (await page.$('[data-testid="search-palette"]')) return;
      await page.keyboard.down('Control');
      await page.keyboard.press('KeyK');
      await page.keyboard.up('Control');
      await page.waitForSelector('[data-testid="search-palette-row"][data-row-id^="chat:"]', { visible: true });
    };
    await shots(s, SHOTS, 'palette', { prepare: openPalette });
    await openPalette();
    await page.keyboard.type('banana');
    await waitFor(async () => (await page.$$('[data-testid="search-palette-row"][data-row-id^="chat:"]')).length === 1, { what: 'one hit' });
    // The deleted chat's copy matches (its messages were copied).
    const label = await page.$eval('[data-testid="search-palette-row"][data-row-id^="chat:"]', (e) => e.innerText);
    if (!/Copy of Kitchen notes/.test(label)) throw new Error(`palette hit: ${label}`);
    await s.navigating(() => page.keyboard.press('Enter'));
    await waitFor(() => /^\/c\//.test(pathOf(s)), { what: 'chat opened from the palette' });
    await page.waitForSelector('[data-testid="search-palette"]', { hidden: true });
  });

  await s.step('rail: collapse hides the panel, expand brings it back', async () => {
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector(PANEL, { hidden: true });
    await shots(s, SHOTS, 'sidebar-collapsed', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector(PANEL, { visible: true });
  });

  await s.step('phone: the drawer opens, a chat opens and closes it', async () => {
    await page.setViewport({ width: 390, height: 844, isMobile: true, hasTouch: true, deviceScaleFactor: 2 });
    await sleep(300);
    await h.openDrawer();
    const id = ids['Seed chat 003'];
    await s.navigating(() => page.click(rowSel(id)));
    await waitPath(s, new RegExp(`^/c/${id}$`));
    await page.waitForSelector('.shell[data-drawer="open"]', { hidden: true });
    await page.setViewport({ width: 1440, height: 900 });
    await sleep(300);
    await noSidewaysScroll(s, 'chat with sidebar');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
