// E2E: the sidebar's Chats panel against the real backend (admin): time groups, infinite scroll, sort, pin
// (Shift-click and menu), rename, archive + archived page, delete, projects (create, nest, rename, collapse, drag
// chats in and out, move dialogs, delete), inline search, the Ctrl+K palette, live updates from another tab, the
// rail, the phone drawer and the user menu.
import path from 'node:path';
import {
  launch, signIn, shots, axe, noSidewaysScroll, finish, apiToken, api, waitFor, waitPath, pathOf, sleep, DESKTOP, PHONE, waitStill,
} from '../lib.mjs';

const base = process.argv[2];
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve('reports/atrium-sidebar');
const s = await launch(base, { tag: 'sidebar', out: SHOTS });
const { page } = s;
const PANEL = '[data-testid="sidebar-panel"]';

// ---- helpers ------------------------------------------------------------------------------------------------

/** Titles of the chat rows inside a section (`sidebar-chats`, `sidebar-pinned`, `sidebar-projects`). */
const titles = (section) =>
  page.$$eval(`[data-testid="${section}"] [data-testid="sidebar-chat"]`, (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent));
const rsel = (id) => `a[data-chat-id="${id}"]`;
const rowSel = (id) => `${PANEL} ${rsel(id)}`;
const fsel = (name) => `[data-testid="sidebar-folder"][data-folder-name="${name}"]`;
const folderSel = (name) => `${PANEL} ${fsel(name)}`;
const folderHead = (name) => `${folderSel(name)} > .sidebar-folder-head`;

async function openChatMenu(id) {
  await page.waitForSelector(rowSel(id), { visible: true });
  await page.$eval(rowSel(id), (e) => e.scrollIntoView({ block: 'center' }));
  await page.hover(rowSel(id));
  const btn = await page.evaluateHandle((sel) => document.querySelector(sel).closest('li').querySelector('[data-testid="sidebar-chat-menu"]'), rowSel(id));
  await btn.click();
}
async function openFolderMenu(name) {
  await page.hover(folderHead(name));
  await page.click(`${folderHead(name)} [data-testid="sidebar-folder-menu"]`);
}
async function choose(testId) {
  await page.waitForSelector(`[data-testid="${testId}"]`, { visible: true });
  await page.click(`[data-testid="${testId}"]`);
}
async function typeName(text) {
  await page.waitForSelector('[data-testid="sidebar-project-name"], [data-testid="sidebar-rename-input"]', { visible: true });
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.type(text);
  await page.keyboard.press('Enter');
}
/** HTML drag and drop with synthetic events (what a mouse drag fires). */
async function drag(srcSel, dstSel) {
  await page.evaluate((a, b) => {
    const src = document.querySelector(a);
    const dst = document.querySelector(b);
    if (!src || !dst) throw new Error(`drag: missing ${!src ? a : b}`);
    const dt = new DataTransfer();
    const fire = (el, type) => el.dispatchEvent(new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: dt }));
    fire(src, 'dragstart');
    fire(dst, 'dragenter');
    fire(dst, 'dragover');
    fire(dst, 'drop');
    fire(src, 'dragend');
  }, srcSel, dstSel);
}
/** Open the phone drawer (if it isn't already). */
async function openDrawer() {
  if (!(await page.$('.shell[data-drawer="open"]'))) await page.click('[data-testid="drawer-open"]');
  await page.waitForSelector('.shell[data-drawer="open"]');
  await page.mouse.move(380, 830); // off the menu button, so its tooltip doesn't cover the drawer
  await waitStill(s, '[data-testid="user-menu"]');
}
/** Screenshot preparation: the panel's top in view, the drawer open on phones. */
const drawerOnPhone = async (size) => {
  await page.waitForSelector(PANEL);
  if (size === '390') await openDrawer();
  await page.$eval('.shell-panel', (e) => e.scrollTo(0, 0));
};
async function pickInDialog(label) {
  await page.waitForSelector('[data-testid="sidebar-pick-project"]', { visible: true });
  const btn = await waitFor(async () => {
    for (const h of await page.$$('[data-testid="sidebar-pick-project"] .sidebar-pick-item')) {
      if ((await h.evaluate((e) => e.innerText.trim())) === label) return h;
    }
    return null;
  }, { what: `"${label}" in the project picker` });
  await btn.click();
}
const folderId = async (token, name) => (await api(base, token, 'GET', '/api/v1/folders/')).find((f) => f.name === name)?.id;
async function chatFolder(token, id) {
  return (await api(base, token, 'GET', `/api/v1/chats/${id}`)).folder_id;
}

// ---- seed: 130 chats spread over time, one with a message to search for --------------------------------------

const token = await apiToken(base);
// Other suites may have run on this server first: everything below is relative to what was there.
async function countChats() {
  for (let p = 1, n = 0; ; p++) {
    const rows = await api(base, token, 'GET', `/api/v1/chats/?page=${p}`);
    n += rows.length;
    if (rows.length < 60) return n;
  }
}
const before = {
  chats: await countChats(),
  pinned: (await api(base, token, 'GET', '/api/v1/chats/pinned')).length,
  folders: (await api(base, token, 'GET', '/api/v1/folders/')).length,
  archived: await api(base, token, 'GET', '/api/v1/chats/archived/count'),
};
const TOTAL = before.chats + 130;
const seeded = (list) => list.filter((t) => /^(Seed chat|Kitchen notes)/.test(t));
const now = Math.floor(Date.now() / 1000);
const HOURS = [0.05, 0.5, 2, 26, 30, 80, 100, 120, 300, 500, 700];
const seed = [];
for (let i = 0; i < 130; i++) {
  const h = i < HOURS.length ? HOURS[i] : 24 * (35 + i * 3);
  const t = now - Math.round(h * 3600);
  const n = String(i + 1).padStart(3, '0');
  const chat = { title: `Seed chat ${n}`, models: ['mock'], history: { messages: {}, currentId: null }, messages: [] };
  if (i === 9) {
    chat.title = 'Kitchen notes';
    chat.history = {
      currentId: 'm1',
      messages: { m1: { id: 'm1', parentId: null, childrenIds: [], role: 'user', content: 'a banana bread recipe please', timestamp: t } },
    };
  }
  seed.push({ chat, created_at: t - (i === 2 ? 50 * 86400 : 100), updated_at: t });
}
const imported = await api(base, token, 'POST', '/api/v1/chats/import', { chats: seed });
const ids = imported.map((c) => c.id);
const byTitle = Object.fromEntries(imported.map((c) => [c.title, c.id]));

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
    const mine = seeded(first);
    if (mine[0] !== 'Seed chat 001' || mine[3] !== 'Seed chat 004') throw new Error(`newest first expected: ${mine.slice(0, 4)}`);
    const hints = await page.$eval(PANEL, (e) => e.innerText);
    if (!before.pinned && !/Shift-click a chat to pin it/.test(hints)) throw new Error('pinned hint missing');
    if (!before.folders && !/Group related chats into projects/.test(hints)) throw new Error('projects hint missing');
    await s.idle();
    await shots(s, SHOTS, 'sidebar', { prepare: drawerOnPhone });
    await axe(s, 'sidebar');
  });

  await s.step('infinite scroll loads the next pages', async () => {
    await waitFor(async () => (await titles('sidebar-chats')).length === 60, { what: 'the first page' });
    for (let want = 120; ; want += 60) {
      const w = Math.min(want, TOTAL);
      await page.$eval('.shell-panel', (e) => e.scrollTo(0, e.scrollHeight));
      await waitFor(async () => (await titles('sidebar-chats')).length === w, { what: `${w} chat rows` });
      if (w === TOTAL) break;
    }
    await sleep(400);
    if ((await titles('sidebar-chats')).length !== TOTAL) throw new Error('more rows than chats');
    if (await page.$('[data-testid="sidebar-chats"] .sidebar-sentinel')) throw new Error('sentinel still there after the last page');
    await page.$eval('.shell-panel', (e) => e.scrollTo(0, 0));
  });

  await s.step('sort by title, by date created, back to last updated', async () => {
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-sort-title');
    await waitFor(async () => {
      const t = await titles('sidebar-chats');
      return seeded(t)[0] === 'Kitchen notes' && t.every((x, i) => i === 0 || t[i - 1] <= x);
    }, { what: 'title order' });
    if (await page.$('[data-testid="sidebar-chats"] .sidebar-bucket')) throw new Error('title order has no time groups');
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-sort-created');
    // Seed chat 003 was created 50 days ago, so it moves out of "Today".
    await waitFor(async () => {
      const all = await titles('sidebar-chats');
      const t = seeded(all);
      return all.length === TOTAL && t[0] === 'Seed chat 001' && t[2] === 'Seed chat 004' && t.indexOf('Seed chat 003') > t.indexOf('Seed chat 011');
    }, { what: 'created order (all pages)' });
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-sort-updated');
    await waitFor(async () => seeded(await titles('sidebar-chats'))[2] === 'Seed chat 003', { what: 'updated order' });
  });

  await s.step('Shift-click pins a chat; the menu unpins it', async () => {
    const id = byTitle['Seed chat 002'];
    await page.keyboard.down('Shift');
    await page.click(rowSel(id));
    await page.keyboard.up('Shift');
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Seed chat 002'), { what: 'pinned row' });
    if ((await titles('sidebar-chats')).includes('Seed chat 002')) throw new Error('pinned chat still in the chats list');
    if (pathOf(s) !== '/') throw new Error('Shift-click navigated');
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/chats/${id}/pinned`)) === true, { what: 'pinned on the server' });
    await openChatMenu(id);
    await choose('sidebar-action-pin');
    await waitFor(async () => (await titles('sidebar-chats')).includes('Seed chat 002'), { what: 'unpinned row back in chats' });
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/chats/${id}/pinned`)) === false, { what: 'unpinned on the server' });
    // Pin one for the rest of the run (and the screenshots).
    await openChatMenu(byTitle['Seed chat 004']);
    await choose('sidebar-action-pin');
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Seed chat 004'), { what: 'pinned row' });
  });

  await s.step('open a chat by clicking it; rename it from the menu and with F2', async () => {
    const id = byTitle['Seed chat 001'];
    await page.click(rowSel(id));
    await waitPath(s, new RegExp(`^/c/${id}$`));
    await page.waitForSelector(`${rowSel(id)}[aria-current="page"]`);
    await openChatMenu(id);
    await choose('sidebar-action-rename');
    await typeName('Renamed from the sidebar');
    await waitFor(async () => (await titles('sidebar-chats')).includes('Renamed from the sidebar'), { what: 'renamed row' });
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/chats/${id}`)).title === 'Renamed from the sidebar', { what: 'title on the server' });
    // Keyboard: F2 renames, Escape cancels.
    await page.focus(rowSel(id));
    await page.keyboard.press('F2');
    await page.waitForSelector('[data-testid="sidebar-rename-input"]', { visible: true });
    await page.keyboard.type(' nope');
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sidebar-rename-input"]', { hidden: true });
    if (!(await titles('sidebar-chats')).includes('Renamed from the sidebar')) throw new Error('Escape did not cancel');
  });

  let workId;
  let clientsId;
  await s.step('projects: create, add a subproject, rename it, collapse and expand', async () => {
    await page.click('[data-testid="sidebar-new-project"]');
    await typeName('Atlas');
    await page.waitForSelector(folderSel('Atlas'), { visible: true });
    workId = await waitFor(() => folderId(token, 'Atlas'), { what: 'Work on the server' });
    // A duplicate name is refused with our message, and the field stays open.
    s.expectHttp(400, /^\/api\/v1\/folders\/$/, 'POST');
    await page.click('[data-testid="sidebar-new-project"]');
    await typeName('Atlas');
    await waitFor(() => page.$eval(`${PANEL} .ui-field-error`, (e) => /already exists/.test(e.textContent)).catch(() => false), { what: 'duplicate error' });
    await page.keyboard.press('Escape');
    await openFolderMenu('Atlas');
    await choose('sidebar-action-subproject');
    await typeName('Clients');
    await page.waitForSelector(`${folderSel('Atlas')} ${fsel('Clients')}`, { visible: true });
    await openFolderMenu('Clients');
    await choose('sidebar-action-rename');
    await typeName('Clients A');
    await page.waitForSelector(folderSel('Clients A'), { visible: true });
    clientsId = await waitFor(() => folderId(token, 'Clients A'), { what: 'renamed subproject on the server' });
    const work = (await api(base, token, 'GET', '/api/v1/folders/')).find((f) => f.id === workId);
    if (!work.is_expanded) throw new Error('Work should be open after adding a subproject');
    await page.click(`${folderHead('Atlas')} [data-testid="sidebar-folder-toggle"]`);
    await page.waitForSelector(`${folderSel('Atlas')}[data-open="false"]`);
    if (await page.$(folderSel('Clients A'))) throw new Error('a closed project still shows its subprojects');
    await waitFor(async () => !(await api(base, token, 'GET', '/api/v1/folders/')).find((f) => f.id === workId).is_expanded, { what: 'closed on the server' });
    await page.click(`${folderHead('Atlas')} [data-testid="sidebar-folder-toggle"]`);
    await page.waitForSelector(`${folderSel('Atlas')}[data-open="true"] ${fsel('Clients A')}`, { visible: true });
  });

  await s.step('drag chats into a project and back out; move with the dialog', async () => {
    const a = byTitle['Seed chat 005'];
    await drag(rowSel(a), folderHead('Atlas'));
    await waitFor(async () => (await titles('sidebar-projects')).includes('Seed chat 005'), { what: 'chat inside Work' });
    if ((await titles('sidebar-chats')).includes('Seed chat 005')) throw new Error('moved chat still in the chats list');
    await waitFor(async () => (await chatFolder(token, a)) === workId, { what: 'folder_id on the server' });
    await drag(rowSel(a), `${PANEL} [data-testid="sidebar-chats"]`);
    await waitFor(async () => (await titles('sidebar-chats')).includes('Seed chat 005'), { what: 'chat back in chats' });
    await waitFor(async () => (await chatFolder(token, a)) === null, { what: 'folder_id cleared' });
    // Keyboard alternative: Move to project… → pick.
    const b = byTitle['Seed chat 006'];
    await openChatMenu(b);
    await choose('sidebar-action-move');
    await s.idle();
    await axe(s, 'move dialog');
    await pickInDialog('Atlas / Clients A');
    await waitFor(async () => (await chatFolder(token, b)) === clientsId, { what: 'moved into Clients A' });
    await page.waitForSelector(`${folderSel('Clients A')} ${rsel(b)}`, { visible: true });
    // And one more into Work for the screenshots.
    await drag(rowSel(byTitle['Seed chat 007']), folderHead('Atlas'));
    await waitFor(async () => (await chatFolder(token, byTitle['Seed chat 007'])) === workId, { what: 'Seed chat 007 in Work' });
  });

  await s.step('nest projects by dragging and with the dialog', async () => {
    await drag(`${folderHead('Clients A')} [data-testid="sidebar-folder-toggle"]`, '[data-testid="sidebar-projects-drop"]');
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/folders/${clientsId}`)).parent_id === null, { what: 'Clients A at the top level' });
    await page.waitForSelector(`[data-testid="sidebar-projects"] > ul > ${fsel('Clients A')}`);
    await openFolderMenu('Clients A');
    await choose('sidebar-action-move');
    await pickInDialog('Atlas');
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/folders/${clientsId}`)).parent_id === workId, { what: 'Clients A under Work' });
    await page.waitForSelector(`${folderSel('Atlas')} ${fsel('Clients A')}`, { visible: true });
    // A project can't be dropped into itself (no request is made).
    await drag(`${folderHead('Atlas')} [data-testid="sidebar-folder-toggle"]`, folderHead('Clients A'));
    await sleep(300);
    if ((await api(base, token, 'GET', `/api/v1/folders/${workId}`)).parent_id !== null) throw new Error('Work moved into its own subproject');
    await s.idle();
    await shots(s, SHOTS, 'projects', { prepare: drawerOnPhone });
    await axe(s, 'projects');
  });

  await s.step('archive from the menu; the archived page restores and deletes', async () => {
    for (const t of ['Seed chat 008', 'Seed chat 009']) {
      await openChatMenu(byTitle[t]);
      await choose('sidebar-action-archive');
      await waitFor(async () => !(await titles('sidebar-chats')).includes(t), { what: `${t} archived` });
    }
    const archivedNow = before.archived + 2;
    await waitFor(() => page.$eval('[data-testid="sidebar-archived"] .ui-list-row-meta', (e, n) => e.innerText.trim() === String(n), archivedNow).catch(() => false), {
      what: `archived count ${archivedNow}`,
    });
    await page.click('[data-testid="sidebar-archived"]');
    await waitPath(s, /^\/archived$/);
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 2, { what: 'two archived rows' });
    await s.idle();
    const twoRows = () => waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === archivedNow, { what: 'the archived rows' });
    await shots(s, SHOTS, 'archived', { prepare: twoRows });
    await twoRows();
    await axe(s, 'archived');
    await noSidewaysScroll(s, 'archived');
    // Search filters titles.
    await page.type('#archived-search', '009');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 1, { what: 'filtered archived rows' });
    await page.click('[data-testid="archived-restore"]');
    await waitFor(async () => (await titles('sidebar-chats')).includes('Seed chat 009'), { what: 'restored chat back in the sidebar' });
    await page.$eval('#archived-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === before.archived + 1, { what: 'one archived left' });
    await page.type('#archived-search', 'Seed chat 008');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 1, { what: 'Seed chat 008 alone' });
    await page.click('[data-testid="archived-delete"]');
    await choose('confirm-dialog-confirm');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === 0, { what: 'deleted from the archive' });
    const left = await api(base, token, 'GET', '/api/v1/chats/archived/count');
    if (left !== before.archived) throw new Error(`archived count ${left}`);
    if (!before.archived) {
      await waitFor(() => page.$eval('[data-testid="archived-page"]', (e) => /No archived chats match/.test(e.innerText)), { what: 'no match' });
      await page.$eval('#archived-search', (e) => e.select());
      await page.keyboard.press('Backspace');
      await waitFor(() => page.$eval('[data-testid="archived-page"]', (e) => /No archived chats/.test(e.innerText)), { what: 'empty archived page' });
      await shots(s, SHOTS, 'archived-empty', { prepare: () => page.waitForSelector('[data-testid="archived-page"] .ui-empty', { visible: true }) });
    }
  });

  await s.step('restore all archived chats', async () => {
    await s.goto('/', { waitFor: rowSel(byTitle['Seed chat 011']) });
    for (const t of ['Seed chat 011', 'Seed chat 012']) {
      await openChatMenu(byTitle[t]);
      await choose('sidebar-action-archive');
      await waitFor(async () => !(await titles('sidebar-chats')).includes(t), { what: `${t} archived` });
    }
    await page.click('[data-testid="sidebar-archived"]');
    await waitFor(async () => (await page.$$('[data-testid="archived-row"]')).length === before.archived + 2, { what: 'the archived rows' });
    await page.click('[data-testid="archived-restore-all"]');
    await choose('confirm-dialog-confirm');
    await waitFor(() => page.$eval('[data-testid="archived-page"]', (e) => /No archived chats/.test(e.innerText)), { what: 'everything restored' });
    await waitFor(async () => {
      const t = await titles('sidebar-chats');
      return t.includes('Seed chat 011') && t.includes('Seed chat 012');
    }, { what: 'restored chats in the sidebar' });
  });

  await s.step('delete a chat (the open one: back to a new chat)', async () => {
    const id = byTitle['Seed chat 005'];
    await page.click(rowSel(id));
    await waitPath(s, new RegExp(`^/c/${id}$`));
    await page.focus(rowSel(id));
    await page.keyboard.press('Delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await axe(s, 'delete dialog');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitPath(s, /^\/$/);
    await waitFor(async () => !(await titles('sidebar-chats')).includes('Seed chat 005'), { what: 'row gone' });
    const all = (await api(base, token, 'GET', '/api/v1/chats/?page=1&include_folders=true&include_pinned=true')).map((c) => c.id);
    if (all.includes(id)) throw new Error('chat still exists on the server');
  });

  await s.step('inline search finds titles and message text', async () => {
    await page.click('[data-testid="sidebar-search"]');
    await page.keyboard.type('banana');
    await page.waitForSelector('[data-testid="sidebar-results"] [data-testid="sidebar-result"]', { visible: true });
    const text = await page.$eval('[data-testid="sidebar-results"]', (e) => e.innerText);
    if (!/Kitchen notes/.test(text) || !/banana bread/.test(text)) throw new Error(`search result: ${text}`);
    // Switching to the phone viewport reloads the page (puppeteer), so the search is typed again there.
    const searchFor = async (size) => {
      await page.waitForSelector(PANEL);
      if (size === '390') await openDrawer();
      if (!(await page.$('[data-testid="sidebar-results"] [data-testid="sidebar-result"]'))) {
        await page.click('[data-testid="sidebar-search"]');
        await page.keyboard.type('banana');
        await page.waitForSelector('[data-testid="sidebar-results"] [data-testid="sidebar-result"]', { visible: true });
      }
    };
    await shots(s, SHOTS, 'search', { prepare: searchFor });
    await searchFor('1440');
    await page.click('[data-testid="sidebar-search"]');
    await page.keyboard.down('Control');
    await page.keyboard.press('KeyA');
    await page.keyboard.up('Control');
    await page.keyboard.type('zzz-nothing');
    await waitFor(() => page.$eval('[data-testid="sidebar-results"]', (e) => /No chats match/.test(e.innerText)).catch(() => false), { what: 'no results' });
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sidebar-chats"]', { visible: true });
  });

  await s.step('Ctrl+K palette: chats and features', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('KeyK');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="search-palette"]', { visible: true });
    const rows = await page.$$eval('[data-testid="search-palette-row"]', (els) => els.map((e) => e.dataset.rowId));
    if (!rows.some((r) => r.startsWith('chat:')) || !rows.some((r) => r.startsWith('cmd:'))) throw new Error(`palette rows: ${rows}`);
    await s.idle();
    const palette = async () => {
      await page.waitForSelector('[data-testid="sidebar"]');
      if (!(await page.$('[data-testid="search-palette"]'))) {
        await page.keyboard.down('Control');
        await page.keyboard.press('KeyK');
        await page.keyboard.up('Control');
      }
      await page.waitForSelector('[data-testid="search-palette-row"]', { visible: true });
      await sleep(400); // the dialog's fade-in, so axe and the screenshot see final colours
    };
    await shots(s, SHOTS, 'palette', { prepare: palette });
    await palette();
    await axe(s, 'palette');
    await page.keyboard.type('kitchen');
    await waitFor(async () => (await page.$$eval('[data-testid="search-palette-row"]', (els) => els.map((e) => e.dataset.rowId)))[0] === `chat:${byTitle['Kitchen notes']}`, {
      what: 'the chat as first result',
    });
    await page.keyboard.press('Enter');
    await waitPath(s, new RegExp(`^/c/${byTitle['Kitchen notes']}$`));
    await page.waitForSelector('[data-testid="search-palette"]', { hidden: true });
    // Features: the sidebar's own search box button opens it too.
    await page.click('[data-testid="sidebar-open-palette"]');
    await page.waitForSelector('[data-testid="search-palette-input"]', { visible: true });
    await page.keyboard.type('archived');
    await waitFor(async () => (await page.$$eval('[data-testid="search-palette-row"]', (els) => els.map((e) => e.innerText))).some((t) => /Archived chats/.test(t)), {
      what: 'the archived page as a feature',
    });
    let guard = 0;
    while (!(await page.$eval('[aria-selected="true"][data-testid="search-palette-row"]', (e) => /Archived chats/.test(e.innerText))) && guard++ < 20) {
      await page.keyboard.press('ArrowDown');
    }
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/archived$/);
  });

  await s.step('live: a chat started in another tab appears without a reload', async () => {
    await s.goto('/', { waitFor: PANEL });
    await page.waitForSelector('[data-testid="sidebar-chats"] [data-testid="sidebar-chat"]', { visible: true });
    const before = new Set(await page.$$eval(`${PANEL} [data-testid="sidebar-chat"]`, (els) => els.map((e) => e.dataset.chatId)));
    const other = await s.browser.newPage();
    await other.setViewport(DESKTOP);
    await other.goto(`${base}/`, { waitUntil: 'domcontentloaded' });
    await other.waitForSelector('#composer-input', { visible: true });
    await waitFor(() => other.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok').catch(() => false), { what: 'socket in tab 2' });
    await other.click('#composer-input');
    await other.keyboard.type('Hello from the second tab');
    await other.keyboard.press('Enter');
    await waitFor(() => /^\/c\//.test(new URL(other.url()).pathname), { timeout: 30000, what: 'tab 2 chat id' });
    const newId = new URL(other.url()).pathname.split('/')[2];
    await waitFor(async () => (await page.$$eval(`${PANEL} [data-testid="sidebar-chat"]`, (els) => els.map((e) => e.dataset.chatId))).includes(newId), {
      timeout: 30000,
      what: 'the new chat in tab 1',
    });
    if (before.has(newId)) throw new Error('the chat was there before');
    await waitFor(() => other.$$eval('[data-testid="message-assistant"]', (els) => els.length === 1 && !els[0].querySelector('.seam-caret')), {
      timeout: 30000,
      what: 'reply finished in tab 2',
    });
    await other.close();
    await s.idle();
  });

  await s.step('delete a project, keeping its chats', async () => {
    await openFolderMenu('Atlas');
    await choose('sidebar-action-delete');
    await page.waitForSelector('[data-testid="sidebar-delete-project"]', { visible: true });
    await axe(s, 'delete project dialog');
    await page.click('[data-testid="sidebar-delete-project"] [data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector(folderSel('Atlas'), { hidden: true });
    await waitFor(async () => {
      const t = await titles('sidebar-chats');
      return t.includes('Seed chat 006') && t.includes('Seed chat 007');
    }, { what: 'its chats back in the list' });
    const left = (await api(base, token, 'GET', '/api/v1/folders/')).filter((f) => f.id === workId || f.id === clientsId);
    if (left.length) throw new Error('the project or its subproject is still on the server');
  });

  await s.step('rail: collapse hides the panel, expand brings it back', async () => {
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector('.shell[data-collapsed="true"]');
    await sleep(300);
    if (await page.$(PANEL)) throw new Error('panel rendered in the rail');
    const w = await page.$eval('.shell-side', (e) => e.getBoundingClientRect().width);
    if (Math.round(w) !== 56) throw new Error(`rail width ${w}`);
    await page.screenshot({ path: path.join(SHOTS, 'rail-1440.png') });
    await axe(s, 'rail');
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector(PANEL, { visible: true });
  });

  await s.step('phone: the drawer opens, a chat opens and closes it', async () => {
    await page.setViewport(PHONE);
    await sleep(300);
    await openDrawer();
    const id = byTitle['Seed chat 003'];
    await page.waitForSelector(rowSel(id), { visible: true });
    const actionsVisible = await page.$eval(rowSel(id), (e) => getComputedStyle(e.closest('li').querySelector('.sidebar-row-actions')).opacity === '1');
    if (!actionsVisible) throw new Error('row actions hidden on touch screens');
    await axe(s, 'drawer');
    await page.click(rowSel(id));
    await waitPath(s, new RegExp(`^/c/${id}$`));
    await page.waitForSelector('.shell[data-drawer="closed"]');
    await noSidewaysScroll(s, 'chat with sidebar');
    await page.setViewport(DESKTOP);
    await sleep(300);
  });

  await s.step('user menu: settings, admin, sign out', async () => {
    await page.click('[data-testid="user-menu"]');
    await page.waitForSelector('[data-testid="sign-out"]', { visible: true });
    const items = await page.$$eval('[role="menu"] [role="menuitem"]', (els) => els.map((e) => e.innerText.trim()));
    for (const want of ['Settings', 'Admin', 'Sign out']) if (!items.includes(want)) throw new Error(`user menu: ${items}`);
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="sign-out"]', { hidden: true });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
