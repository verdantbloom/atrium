// Journey: two people co-edit one note live, in two separate browsers.
//
//   1. Seed (API): a second, regular user ("Bea").
//   2. Admin (browser A) opens Notes from the sidebar, creates a note, names it and types a first line; the note is
//      saved (server copy checked) and survives a reload.                                     shots notes-editor
//   3. Admin shares it with Bea through the note's share dialog (people search, "can edit"); the server stores
//      read+write grants for her and the access summary says "Shared with 1".                 shots notes-share
//   4. Bea (browser B) signs in and opens the note's deep link: she sees the admin's text.
//   5. Both see each other in the presence list.
//   6. Admin types: the line appears in Bea's editor live. Bea types: her line appears in the admin's editor live.
//                                                                            shots notes-live-admin, notes-live-bea
//   7. Both reload: the merged text (and the title) is there in both browsers, and the server's stored note has it.
// Each key screen also gets axe and the no-sideways-scroll check. Both sessions' problems fail the run.
//
//   node e2e/journeys/notes.mjs http://127.0.0.1:21446
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, SIZES_3, waitFor, waitPath } from '../lib.mjs';
import { editorText, noteIdFromPath, openNote, typeInEditor, waitSaved, waitText } from '../notes/support/helpers.mjs';
import { finishAll } from './lib/notes.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-journeys');
const base = process.argv[2];
const stamp = Date.now().toString(36).slice(-5);
const BEA = { name: `Bea ${stamp}`, email: `bea-${stamp}@atrium.test`, password: 'bea-password-1' };
const TITLE = `Harbour trip ${stamp}`;
const LINE_A1 = 'Day one: harbour walk';
const LINE_A2 = '\nDay two: lighthouse';
const LINE_B = '\nBea: bring the ferry tickets';
const MERGED = `${LINE_A1}${LINE_A2}${LINE_B}`;

const a = await launch(base, { tag: 'notes-admin', out: SHOTS });
let b = null;
const page = a.page;
let token;
let bea;
let noteId;

const peers = (p) => p.$$eval('[data-testid="notes-peer"]', (els) => els.map((e) => e.getAttribute('title')));
const summary = () => page.$eval('[data-testid="notes-access-summary"]', (e) => e.textContent.trim());
const stored = () => api(base, token, 'GET', `/api/v1/notes/${noteId}`);

/** Open the share dialog and wait until it has faded in and loaded its people list. */
async function openShare() {
  await page.waitForSelector('[data-testid="notes-access-summary"]', { visible: true });
  await page.click('[data-testid="notes-access-summary"]');
  await page.waitForSelector('[data-testid="notes-access-dialog"]', { visible: true });
  await sleep(300);
}

/** Wait until a session's editor is joined and shows `expected`. */
async function ready(s, expected) {
  await s.page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
  await waitText(s.page, expected, `${s.tag} text`);
}

/** Both sessions list each other as present. */
async function bothPresent() {
  await waitFor(async () => (await peers(page)).includes(BEA.name), { what: 'Bea in the admin presence list' });
  await waitFor(async () => (await peers(b.page)).includes('Admin'), { what: 'Admin in Bea presence list' });
}

let err;
try {
  await a.step('seed: a second user', async () => {
    token = await apiToken(base);
    bea = await api(base, token, 'POST', '/api/v1/auths/add', { ...BEA, role: 'user' });
  });

  await a.step('admin creates a note and writes in it', async () => {
    await signIn(a);
    await page.click('[data-testid="sidebar"] a[href="/notes"]');
    await waitPath(a, /^\/notes$/);
    await page.waitForSelector('[data-testid="notes-new"]', { visible: true });
    await page.click('[data-testid="notes-new"]');
    await waitPath(a, /^\/notes\/[0-9a-f-]{36}$/);
    noteId = noteIdFromPath(pathOf(a));
    await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
    await waitSaved(page);
    // The title of a new note is focused; Enter moves on to the text.
    await waitFor(() => page.evaluate(() => document.activeElement?.dataset?.testid === 'notes-title'), { what: 'title focused' });
    await page.keyboard.type(TITLE);
    await page.keyboard.press('Enter');
    await typeInEditor(page, LINE_A1, { focus: false });
    await waitText(page, LINE_A1, 'typed text');
    await waitSaved(page);
    await waitFor(async () => {
      const n = await stored();
      return n.title === TITLE && n.data?.content?.md === LINE_A1;
    }, { what: 'note saved on the server' });
  });

  await a.step('the note survives a reload', async () => {
    await a.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await ready(a, LINE_A1);
    const title = await page.$eval('[data-testid="notes-title"]', (e) => e.value);
    if (title !== TITLE) throw new Error(`title after reload: ${title}`);
    if ((await summary()) !== 'Private') throw new Error(`a new note should be private, got ${await summary()}`);
    await shots(a, SHOTS, 'notes-editor', { sizes: SIZES_3, prepare: () => ready(a, LINE_A1) });
    await ready(a, LINE_A1);
    await axe(a, 'notes-editor');
    await noSidewaysScroll(a, 'notes-editor');
  });

  await a.step('admin shares the note with Bea, who can edit', async () => {
    await openShare();
    await page.type('#notes-access-search', BEA.name);
    await page.waitForSelector('[data-testid="notes-access-result"]', { visible: true });
    await page.click('[data-testid="notes-access-result"]');
    await page.waitForSelector('[data-testid="notes-access-row"] select', { visible: true });
    await page.select('[data-testid="notes-access-row"] select', 'Write');
    await page.waitForSelector('[data-testid="notes-access-save"]:not([disabled])', { visible: true });
    await page.click('[data-testid="notes-access-save"]');
    await waitFor(async () => !(await page.$('[data-testid="notes-access-dialog"]')), { what: 'share dialog closed' });
    await waitFor(async () => (await summary()) === 'Shared with 1', { what: 'access summary' });
    const grants = (await stored()).access_grants.filter((g) => g.principal_id === bea.id).map((g) => g.permission).sort();
    if (grants.join(',') !== 'read,write') throw new Error(`grants for Bea: ${grants}`);
  });

  await a.step('the share survives a reload', async () => {
    await a.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await ready(a, LINE_A1);
    await waitFor(async () => (await summary()) === 'Shared with 1', { what: 'access summary after reload' });
    const sharedDialog = async () => {
      if (!(await page.$('[data-testid="notes-access-dialog"]'))) await openShare();
      await page.waitForSelector('[data-testid="notes-access-row"] select', { visible: true });
      const level = await page.$eval('[data-testid="notes-access-row"] select', (e) => e.value);
      if (level !== 'Write') throw new Error(`Bea's level in the dialog: ${level}`);
      const row = await page.$eval('[data-testid="notes-access-row"]', (e) => e.innerText);
      if (!row.includes(BEA.name)) throw new Error(`share row: ${row}`);
    };
    await shots(a, SHOTS, 'notes-share', { sizes: SIZES_3, prepare: sharedDialog });
    await sharedDialog();
    await axe(a, 'notes-share');
    await noSidewaysScroll(a, 'notes-share');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="notes-access-dialog"]')), { what: 'share dialog closed' });
  });

  await a.step('Bea opens the deep link and sees the admin text', async () => {
    b = await launch(base, { tag: 'notes-bea', out: SHOTS });
    await b.step('sign in', () => signIn(b, BEA));
    await b.step('open the note by its link', async () => {
      await openNote(b, noteId);
      await ready(b, LINE_A1);
      const title = await b.page.$eval('[data-testid="notes-title"]', (e) => e.value);
      if (title !== TITLE) throw new Error(`title at Bea: ${title}`);
      if (await b.page.$('[data-testid="notes-readonly"]')) throw new Error('Bea can edit: the note should not be read-only');
    });
  });

  await a.step('both see who else is here', bothPresent);

  await a.step('admin types: Bea sees it live', async () => {
    await typeInEditor(page, LINE_A2);
    await waitText(page, `${LINE_A1}${LINE_A2}`, 'admin text');
    await waitText(b.page, `${LINE_A1}${LINE_A2}`, 'admin edit in Bea editor');
  });

  await a.step('Bea types: the admin sees it live', async () => {
    await b.step('type a line', () => typeInEditor(b.page, LINE_B));
    await waitText(b.page, MERGED, 'Bea text');
    await waitText(page, MERGED, 'Bea edit in the admin editor');
    // Bea's caret carries her name in the admin's editor.
    await waitFor(async () => (await page.$$eval('.cm-ySelectionInfo', (els) => els.map((e) => e.textContent))).includes(BEA.name), {
      what: 'Bea caret label at the admin',
    });
    await waitSaved(page);
    await waitSaved(b.page);
  });

  await a.step('live editing screens', async () => {
    await shots(a, SHOTS, 'notes-live-admin', {
      sizes: SIZES_3,
      prepare: async () => {
        await ready(a, MERGED);
        await waitFor(async () => (await peers(page)).includes(BEA.name), { what: 'Bea present' });
      },
    });
    await ready(a, MERGED);
    await bothPresent();
    await axe(a, 'notes-live-admin');
    await noSidewaysScroll(a, 'notes-live-admin');
    await shots(b, SHOTS, 'notes-live-bea', {
      sizes: SIZES_3,
      prepare: async () => {
        await ready(b, MERGED);
        await waitFor(async () => (await peers(b.page)).includes('Admin'), { what: 'Admin present' });
      },
    });
    await ready(b, MERGED);
    await bothPresent();
    await axe(b, 'notes-live-bea');
    await noSidewaysScroll(b, 'notes-live-bea');
  });

  await a.step('both reload: the merged text was kept', async () => {
    await waitFor(async () => (await stored()).data?.content?.md === MERGED, { what: 'merged text stored on the server' });
    await Promise.all([a.navigating(() => page.reload({ waitUntil: 'domcontentloaded' })), b.navigating(() => b.page.reload({ waitUntil: 'domcontentloaded' }))]);
    await ready(a, MERGED);
    await ready(b, MERGED);
    for (const s of [a, b]) {
      const title = await s.page.$eval('[data-testid="notes-title"]', (e) => e.value);
      if (title !== TITLE) throw new Error(`${s.tag} title after reload: ${title}`);
    }
    await bothPresent();
    const n = await stored();
    if (n.title !== TITLE || n.data?.content?.md !== MERGED) throw new Error(`server note: ${JSON.stringify({ title: n.title, md: n.data?.content?.md })}`);
    // Nothing was lost or doubled by the reloads.
    await sleep(1000);
    if ((await editorText(page)) !== MERGED || (await editorText(b.page)) !== MERGED) throw new Error('text changed after the reloads');
  });
} catch (e) {
  err = e;
}
await finishAll([a, b], err);
