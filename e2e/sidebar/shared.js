// Helpers shared by the sidebar suites (selectors, menus, drag and drop, seeding chats with times through import).
import fs from 'node:fs';
import path from 'node:path';
import { waitFor, waitStill, sleep } from '../lib.mjs';

export const PANEL = '[data-testid="sidebar-panel"]';

export function helpers(s) {
  const { page } = s;
  const h = {
    /** Titles of the chat rows in a section (`sidebar-chats`, `sidebar-pinned`, `sidebar-projects`). */
    titles: (section) =>
      page.$$eval(`${PANEL} [data-testid="${section}"] [data-testid="sidebar-chat"]`, (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent)),
    rowSel: (id, section = 'sidebar-chats') => `${PANEL} [data-testid="${section}"] a[data-chat-id="${id}"]`,
    anyRow: (id) => `${PANEL} a[data-chat-id="${id}"]`,
    folderSel: (name) => `${PANEL} [data-testid="sidebar-folder"][data-folder-name="${name}"]`,
    folderHead: (name) => `${h.folderSel(name)} > .sidebar-folder-head`,
    async openChatMenu(id, section = 'sidebar-chats') {
      const sel = h.rowSel(id, section);
      await page.waitForSelector(sel, { visible: true });
      await page.$eval(sel, (e) => e.scrollIntoView({ block: 'center' }));
      await page.hover(sel);
      const btn = await page.evaluateHandle((x) => document.querySelector(x).closest('li').querySelector('[data-testid="sidebar-chat-menu"]'), sel);
      await btn.click();
    },
    async openFolderMenu(name) {
      await page.$eval(h.folderHead(name), (e) => e.scrollIntoView({ block: 'center' }));
      await page.hover(h.folderHead(name));
      await page.click(`${h.folderHead(name)} [data-testid="sidebar-folder-menu"]`);
    },
    async choose(testId) {
      await page.waitForSelector(`[data-testid="${testId}"]`, { visible: true });
      await page.click(`[data-testid="${testId}"]`);
    },
    /** Type into the open inline name field (select all first) and press Enter. */
    async typeName(text) {
      await page.waitForSelector('[data-testid="sidebar-project-name"], [data-testid="sidebar-rename-input"], [data-testid="sidebar-tag-rename-input"]', { visible: true });
      await page.keyboard.down('Control');
      await page.keyboard.press('KeyA');
      await page.keyboard.up('Control');
      await page.keyboard.type(text);
      await page.keyboard.press('Enter');
    },
    /** HTML drag and drop with synthetic events (what a mouse drag fires). */
    async drag(srcSel, dstSel) {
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
    },
    async pickInDialog(label) {
      await page.waitForSelector('[data-testid="sidebar-pick-project"]', { visible: true });
      const btn = await waitFor(async () => {
        for (const el of await page.$$('[data-testid="sidebar-pick-project"] .sidebar-pick-item')) {
          if ((await el.evaluate((e) => e.innerText.trim())) === label) return el;
        }
        return null;
      }, { what: `"${label}" in the project picker` });
      await btn.click();
    },
    async openDrawer() {
      if (!(await page.$('.shell[data-drawer="open"]'))) await page.click('[data-testid="drawer-open"]');
      await page.waitForSelector('.shell[data-drawer="open"]');
      await page.mouse.move(380, 830);
      await waitStill(s, '[data-testid="user-menu"]');
    },
    /** Screenshot preparation: the panel's top in view, the drawer open on phones. */
    drawerOnPhone: async (size) => {
      await page.waitForSelector(PANEL);
      if (size === '390') await h.openDrawer();
      await page.$eval('.shell-panel', (e) => e.scrollTo(0, 0));
    },
    /** Downloads of the page go to a fresh directory; returns it. */
    async downloadsTo() {
      const dir = fs.mkdtempSync(path.join(process.env.TMPDIR || '/tmp', 'atrium-dl-'));
      const cdp = await page.createCDPSession();
      await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir, eventsEnabled: true });
      return dir;
    },
    /** The single finished download in `dir` (waits for it). */
    async downloaded(dir, re) {
      const name = await waitFor(() => fs.readdirSync(dir).find((f) => re.test(f) && !f.endsWith('.crdownload')), { what: `a download matching ${re}` });
      await sleep(200);
      return { name, text: fs.readFileSync(path.join(dir, name), 'utf8') };
    },
  };
  return h;
}

/** An `atrium.chats.v1` record for import: a chat with one question (and answer) at `hoursAgo`, so its times stick. */
export function record(title, hoursAgo, { createdHoursAgo, question = `Question about ${title}`, answer, pinned = false, archived = false, tags = [], projectPath = [] } = {}) {
  const t = Date.now() - hoursAgo * 3600_000;
  const created = new Date(Date.now() - (createdHoursAgo ?? hoursAgo) * 3600_000 - 1000).toISOString();
  const messages = [{ id: 'q', parentId: null, role: 'user', content: question, createdAt: new Date(t - 1000).toISOString() }];
  if (answer) messages.push({ id: 'a', parentId: 'q', role: 'assistant', content: answer, model: 'mock', modelName: 'Mock', status: 'completed', createdAt: new Date(t).toISOString() });
  return {
    format: 'atrium.chats.v1',
    exportedAt: new Date().toISOString(),
    chat: { title, pinned, archived, tags, projectPath, models: ['mock'], activeLeafId: messages[messages.length - 1].id, createdAt: created, updatedAt: new Date(t).toISOString() },
    messages,
  };
}

/** Import records as `as`; returns `{ title: chatId }`. */
export async function importChats(seed, records, as) {
  const r = await seed.call('POST', '/api/v1/chats/import', records, as);
  if (r.failed?.length) throw new Error(`seed import failed: ${JSON.stringify(r.failed).slice(0, 300)}`);
  return Object.fromEntries(r.created.map((c) => [c.title, c.chatId]));
}
