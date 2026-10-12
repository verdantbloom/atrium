// Settings › Chats: export every chat as JSON, import the file back, archive all, delete all (as the admin).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { launch, signIn, shots, axe, apiToken, api, finish, waitFor, pathOf } from '../lib.mjs';
import { SHOTS, expectText, expectToast, confirmDialog, reloadAt, activate } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'settings-account:chats', out: SHOTS });
const { page } = s;
const downloads = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-sa-dl-'));

const seedChat = (token, title, text) =>
  api(base, token, 'POST', '/api/v1/chats/new', {
    chat: {
      title,
      models: ['mock'],
      history: {
        currentId: 'm2',
        messages: {
          m1: { id: 'm1', parentId: null, childrenIds: ['m2'], role: 'user', content: text, timestamp: 1700000000, models: ['mock'] },
          m2: { id: 'm2', parentId: 'm1', childrenIds: [], role: 'assistant', content: `Reply to ${text}`, model: 'mock', done: true, timestamp: 1700000003 },
        },
      },
      messages: [],
    },
  });

let err;
try {
  const token = await apiToken(base);
  // what this file creates is all that counts: start from no chats
  await api(base, token, 'DELETE', '/api/v1/chats/');
  const first = await seedChat(token, 'Tide tables', 'When is high tide?');
  await seedChat(token, 'Harbour lights', 'Which lights mark the harbour?');
  await api(base, token, 'POST', `/api/v1/chats/${first.id}/pin`);

  await s.step('sign in', () => signIn(s));

  let exported;
  await s.step('export: every chat downloads as one JSON file', async () => {
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await reloadAt(s, '/#settings/chats', '[data-testid="settings-chats-export"]');
    await expectText(s, /Harbour lights/); // the sidebar lists the seeded chats behind the dialog
    await activate(s, '[data-testid="settings-chats-export"]');
    await expectToast(s, /Exported 2 chats/);
    const file = await waitFor(() => fs.readdirSync(downloads).find((f) => /^atrium-chats-\d{4}-\d{2}-\d{2}\.json$/.test(f)), { what: 'the downloaded file' });
    exported = path.join(downloads, file);
    await waitFor(() => fs.statSync(exported).size > 0, { what: 'the file is written' });
    const records = JSON.parse(fs.readFileSync(exported, 'utf8'));
    if (!Array.isArray(records) || records.length !== 2) throw new Error(`exported ${records.length} records`);
    const tide = records.find((r) => r.title === 'Tide tables');
    if (!tide?.pinned || tide.chat.history.messages.m1.content !== 'When is high tide?') throw new Error('the export lost data');
    await shots(s, SHOTS, 'chats');
    await axe(s, 'settings-chats');
  });

  await s.step('import: the exported file comes back as new chats', async () => {
    await reloadAt(s, '/#settings/chats', '[data-testid="settings-chats-import"]');
    const input = await page.$('[data-testid="settings-chats-import-file"]');
    await input.uploadFile(exported);
    await expectToast(s, /Imported 2 chats/);
    const all = await api(base, token, 'GET', '/api/v1/chats/?include_pinned=true');
    const titles = all.map((c) => c.title).sort();
    if (JSON.stringify(titles) !== JSON.stringify(['Harbour lights', 'Harbour lights', 'Tide tables', 'Tide tables'])) throw new Error(`chats now ${titles}`);
    // the sidebar reloads its list without a page reload
    await waitFor(() => page.$$eval('[data-testid="sidebar"] a[href^="/c/"]', (els) => els.filter((e) => /Harbour lights/.test(e.innerText)).length === 2), {
      what: 'both copies in the sidebar',
    });
  });

  await s.step('import: a file that has no chats is explained, nothing is sent', async () => {
    const bad = path.join(downloads, 'notes.json');
    fs.writeFileSync(bad, JSON.stringify({ hello: 'world' }));
    const input = await page.$('[data-testid="settings-chats-import-file"]');
    await input.uploadFile(bad);
    await expectText(s, /No chats found in this file\./);
  });

  await s.step('archive all (confirmed): the sidebar empties, the chats are archived', async () => {
    await activate(s, '[data-testid="settings-chats-archive-all"]');
    await expectText(s, /Archive all chats\?/);
    await confirmDialog(s);
    await expectToast(s, /All chats archived/);
    const count = await api(base, token, 'GET', '/api/v1/chats/archived/count');
    if (count !== 4) throw new Error(`archived count ${count}`);
    await waitFor(() => page.$$eval('[data-testid="sidebar"] a[href^="/c/"]', (els) => els.length === 0), { what: 'sidebar without chats' });
  });

  await s.step('delete all (confirmed) from a chat page: every chat is gone, the page leaves the chat', async () => {
    const live = await seedChat(token, 'Still open', 'Keep me?');
    await reloadAt(s, `/c/${live.id}`, '[data-testid="message-assistant"]');
    await page.evaluate(() => {
      location.hash = '#settings/chats';
    });
    await page.waitForSelector('[data-testid="settings-chats-delete-all"]', { visible: true });
    await activate(s, '[data-testid="settings-chats-delete-all"]');
    await expectText(s, /Delete all chats\?/);
    await shots(s, SHOTS, 'chats-delete-confirm', {
      prepare: async (size) => {
        if (size === '390') {
          await page.waitForSelector('[data-testid="settings-chats-delete-all"]', { visible: true });
          await activate(s, '[data-testid="settings-chats-delete-all"]');
          await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
        }
      },
    });
    await reloadAt(s, `/c/${live.id}#settings/chats`, '[data-testid="settings-chats-delete-all"]');
    await activate(s, '[data-testid="settings-chats-delete-all"]');
    await confirmDialog(s);
    await expectToast(s, /All chats deleted/);
    await waitFor(() => pathOf(s) === '/', { what: 'left the deleted chat' });
    if (!(await page.$('[data-testid="settings-dialog"]'))) throw new Error('the dialog should stay open');
    const left = await api(base, token, 'GET', '/api/v1/chats/?include_pinned=true');
    const archived = await api(base, token, 'GET', '/api/v1/chats/archived/count');
    if (left.length !== 0 || archived !== 0) throw new Error(`left ${left.length} chats, ${archived} archived`);
  });

  await s.step('export with no chats says so', async () => {
    await activate(s, '[data-testid="settings-chats-export"]');
    await expectToast(s, /no chats to export/);
  });
} catch (e) {
  err = e;
}
fs.rmSync(downloads, { recursive: true, force: true });
await finish(s, err);
