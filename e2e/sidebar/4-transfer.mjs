// E2E: export and import from the sidebar on Atrium API v1: export every chat as JSON Lines (CHAT-41), import that
// file into another account (CHAT-42), import a ChatGPT conversations.json (CHAT-44), and the problems of a file that
// is not JSON or not a known format (CHAT-45). Also the palette commands for both.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, signOut, shots, axe, finish, seeder, waitFor, waitStill, sleep } from '../lib.mjs';
import { helpers, record, importChats } from './shared.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'sidebar-transfer', out: SHOTS });
const { page } = s;
const h = helpers(s);
const { titles, choose } = h;

const seed = await seeder(s.BASE);
const bob = await seed.user({ name: 'Bob Import' });
const project = await seed.project({ name: 'Travel' });
await importChats(seed, [
  record('Lisbon trip', 5, { answer: 'Take the tram.', tags: ['Trips'], projectPath: ['Travel'] }),
  record('Pinned notes', 10, { pinned: true }),
  record('Old archive', 50, { archived: true }),
]);
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-transfer-'));
const write = (name, text) => {
  const f = path.join(tmp, name);
  fs.writeFileSync(f, text);
  return f;
};
const bobChats = async () => (await seed.call('GET', '/api/v1/chats?archived=any&limit=200', undefined, bob)).items;

async function openImport() {
  await page.click('[data-testid="sidebar-sort"]');
  await choose('sidebar-import-open');
  await page.waitForSelector('[data-testid="sidebar-import-dialog"]', { visible: true });
}
async function importFile(file) {
  const input = await page.$('[data-testid="sidebar-import-file"]');
  await input.uploadFile(file);
}

let exported;
try {
  await s.step('sign in', () => signIn(s));

  await s.step('CHAT-41: export every chat as JSON Lines', async () => {
    const dir = await h.downloadsTo();
    await page.click('[data-testid="sidebar-sort"]');
    await choose('sidebar-export-all');
    const { name, text } = await h.downloaded(dir, /\.jsonl$/);
    const lines = text.trim().split('\n').map((l) => JSON.parse(l));
    if (lines.length !== 3) throw new Error(`${lines.length} records in ${name}`);
    if (!lines.every((r) => r.format === 'atrium.chats.v1')) throw new Error('not atrium.chats.v1');
    const lisbon = lines.find((r) => r.chat.title === 'Lisbon trip');
    if (lisbon.chat.projectPath.join('/') !== 'Travel' || lisbon.messages.length !== 2) throw new Error(`record: ${JSON.stringify(lisbon.chat)}`);
    exported = write('export.jsonl', text);
  });

  await s.step('CHAT-42: import the export into another account', async () => {
    await signOut(s);
    await signIn(s, bob);
    await openImport();
    await sleep(400);
    await axe(s, 'import dialog');
    await importFile(exported);
    await page.waitForSelector('[data-testid="sidebar-import-result"]', { visible: true });
    const text = await page.$eval('[data-testid="sidebar-import-result"]', (e) => e.innerText);
    if (!/Imported 3 chats/.test(text)) throw new Error(`result: ${text}`);
    await shots(s, SHOTS, 'import-dialog', {
      prepare: async (size) => {
        if (await page.$('[data-testid="sidebar-import-result"]')) return;
        if (size === '390') await h.openDrawer();
        if (!(await page.$('[data-testid="sidebar-import-dialog"]'))) await openImport();
        await importFile(exported);
        await page.waitForSelector('[data-testid="sidebar-import-result"]', { visible: true });
        await waitStill(s, '[data-testid="sidebar-import-dialog"]');
      },
    });
    await waitFor(async () => (await bobChats()).length >= 3, { what: "Bob's chats" });
    const chats = await bobChats();
    const lisbon = chats.find((c) => c.title === 'Lisbon trip');
    if (!lisbon || lisbon.tags.join() !== 'Trips' || !lisbon.projectId) throw new Error(`Lisbon: ${JSON.stringify(lisbon)}`);
    if (!chats.find((c) => c.title === 'Pinned notes')?.pinned) throw new Error('pinned flag lost');
    if (!chats.find((c) => c.title === 'Old archive')?.archived) throw new Error('archived flag lost');
    if (chats.some((c) => c.id === project.id)) throw new Error('ids reused');
    // The dialog closes; the sidebar lists the new chats.
    if (await page.$('[data-testid="sidebar-import-dialog"]')) await page.keyboard.press('Escape');
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Pinned notes'), { what: 'imported pinned chat listed' });
  });

  await s.step('CHAT-44: import a ChatGPT conversations.json from the command palette', async () => {
    const t = Math.floor(Date.now() / 1000) - 3600;
    const conv = [
      {
        title: 'From the other product',
        create_time: t,
        update_time: t + 60,
        current_node: 'n3',
        mapping: {
          root: { id: 'root', message: null, parent: null, children: ['n0'] },
          n0: { id: 'n0', message: { author: { role: 'system' }, content: { content_type: 'text', parts: ['sys'] }, create_time: t }, parent: 'root', children: ['n1'] },
          n1: { id: 'n1', message: { author: { role: 'user' }, content: { content_type: 'text', parts: ['How tall is Everest?'] }, create_time: t + 1 }, parent: 'n0', children: ['n2'] },
          n2: { id: 'n2', message: { author: { role: 'assistant' }, content: { content_type: 'thoughts', thoughts: [] }, create_time: t + 2 }, parent: 'n1', children: ['n3'] },
          n3: {
            id: 'n3',
            message: { author: { role: 'assistant' }, content: { content_type: 'text', parts: ['About 8,849 m.'] }, create_time: t + 3, metadata: { model_slug: 'gpt-4o' } },
            parent: 'n2',
            children: [],
          },
        },
      },
    ];
    // Ctrl+/ palette: "Import chats".
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('Import chats');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="sidebar-import-dialog"]', { visible: true });
    await importFile(write('conversations.json', JSON.stringify(conv)));
    await waitFor(() => page.$eval('[data-testid="sidebar-import-result"]', (e) => /Imported 1 chat/.test(e.innerText)).catch(() => false), { what: 'imported 1 chat' });
    const chat = (await bobChats()).find((c) => c.title === 'From the other product');
    const thread = await seed.call('GET', `/api/v1/chats/${chat.id}/thread`, undefined, bob);
    const roles = thread.items.map((m) => m.role).join(',');
    if (roles !== 'user,assistant') throw new Error(`thread roles: ${roles}`);
    if (thread.items[1].model !== 'gpt-4o') throw new Error(`model kept: ${thread.items[1].model}`);
    await page.keyboard.press('Escape');
    await waitFor(async () => (await titles('sidebar-chats')).includes('From the other product'), { what: 'listed' });
  });

  await s.step('CHAT-45: a file that is not JSON, or in no known format, is refused in our words', async () => {
    s.expectHttp(422, /^\/api\/v1\/chats\/import$/, 'POST');
    await openImport();
    await importFile(write('notes.json', 'this is not json'));
    await waitFor(() => page.$eval('[data-testid="sidebar-import-dialog"]', (e) => /not JSON or JSON Lines/.test(e.innerText)), { what: 'unreadable' });
    await importFile(write('other.json', JSON.stringify([{ hello: 'world' }])));
    await waitFor(() => page.$eval('[data-testid="sidebar-import-dialog"]', (e) => /not a chat export Atrium knows/.test(e.innerText)), { what: 'unknown format' });
    await page.keyboard.press('Escape');
  });
} catch (err) {
  await finish(s, err);
}
fs.rmSync(tmp, { recursive: true, force: true });
await finish(s);
