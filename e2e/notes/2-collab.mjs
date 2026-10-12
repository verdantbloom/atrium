// Notes e2e, two people: sharing a note (people search, read vs edit), live co-editing over the socket (both see each
// other's text, names and cursors), a rename reaching the other tab, read-only access, and an account whose notes
// permission is turned off. Two Chrome instances: the admin and a second user.
//
//   node e2e/notes/2-collab.mjs http://127.0.0.1:21310
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-notes).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { editorText, openNote, typeInEditor, waitSaved, waitText } from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-notes');
const base = process.argv[2];
const stamp = Date.now().toString(36).slice(-5);
const BEA = { name: `Bea ${stamp}`, email: `bea-${stamp}@atrium.test`, password: 'bea-password-1' };
const TITLE = `Trip plan ${stamp}`;

const s = await launch(base, { tag: 'notes-collab', out: SHOTS });
let b = null;
const { page } = s;
let admin;
let bea;
let note;
let permissions = null;

const peers = (p) => p.$$eval('[data-testid="notes-peer"]', (els) => els.map((e) => e.getAttribute('title')));

/** Open the share dialog and wait until its people list has loaded. */
async function openShare() {
  await page.click('[data-testid="notes-access-summary"]');
  await page.waitForSelector('[data-testid="notes-access-dialog"]', { visible: true });
  await sleep(300);
}

try {
  await s.step('seed: a second user and a note', async () => {
    admin = await apiToken(base);
    bea = await api(base, admin, 'POST', '/api/v1/auths/add', { ...BEA, role: 'user' });
    note = await api(base, admin, 'POST', '/api/v1/notes/create', { title: TITLE, data: { content: { md: 'Day one: harbour walk' } } });
  });

  await s.step('share with a person who can edit', async () => {
    await signIn(s);
    await openNote(s, note.id);
    if ((await page.$eval('[data-testid="notes-access-summary"]', (e) => e.textContent)) !== 'Private') throw new Error('new note should be private');
    await openShare();
    await page.type('#notes-access-search', BEA.name);
    await page.waitForSelector('[data-testid="notes-access-result"]', { visible: true });
    await page.click('[data-testid="notes-access-result"]');
    await page.waitForSelector('[data-testid="notes-access-row"]', { visible: true });
    await page.select('[data-testid="notes-access-row"] select', 'Write');
    const shareShot = async () => {
      if (!(await page.$('[data-testid="notes-access-dialog"]'))) {
        await page.waitForSelector('[data-testid="notes-access-summary"]', { visible: true });
        await openShare();
        if (!(await page.$('[data-testid="notes-access-row"]'))) {
          await page.type('#notes-access-search', BEA.name);
          await page.waitForSelector('[data-testid="notes-access-result"]', { visible: true });
          await page.click('[data-testid="notes-access-result"]');
          await page.waitForSelector('[data-testid="notes-access-row"]', { visible: true });
          await page.select('[data-testid="notes-access-row"] select', 'Write');
        }
      }
      await sleep(250);
    };
    await shots(s, SHOTS, 'share-dialog', { prepare: shareShot });
    await shareShot();
    await axe(s, 'share-dialog');
    await page.click('[data-testid="notes-access-save"]');
    await waitFor(async () => !(await page.$('[data-testid="notes-access-dialog"]')), { what: 'dialog closed' });
    await waitFor(async () => (await page.$eval('[data-testid="notes-access-summary"]', (e) => e.textContent)) === 'Shared with 1', {
      what: 'summary',
    });
    const saved = await api(base, admin, 'GET', `/api/v1/notes/${note.id}`);
    const mine = saved.access_grants.filter((g) => g.principal_id === bea.id).map((g) => g.permission).sort();
    if (mine.join(',') !== 'read,write') throw new Error(`grants for the second user: ${mine}`);
  });

  await s.step('the other person finds it under "Shared with me" and opens it', async () => {
    b = await launch(base, { tag: 'notes-bea', out: SHOTS });
    await signIn(b, BEA);
    await b.goto('/notes', { waitFor: '[data-testid="notes-page"]' });
    await b.page.waitForSelector(`[data-note-id="${note.id}"]`, { visible: true });
    const meta = await b.page.$eval(`[data-note-id="${note.id}"] .notes-row-meta`, (e) => e.textContent);
    if (!/by Admin/.test(meta)) throw new Error(`owner not shown: ${meta}`);
    await b.page.click('[data-testid="notes-scope-shared"]');
    await b.page.waitForSelector(`[data-testid="notes-results"] [data-note-id="${note.id}"]`, { visible: true });
    await openNote(b, note.id);
    await waitFor(async () => (await editorText(b.page)) === 'Day one: harbour walk', { what: 'shared text in the second tab' });
  });

  await s.step('both see who is here', async () => {
    await waitFor(async () => (await peers(page)).includes(BEA.name), { what: 'second user in the admin presence list' });
    await waitFor(async () => (await peers(b.page)).includes('Admin'), { what: 'admin in the second presence list' });
  });

  await s.step('edits reach the other tab live, with names on cursors', async () => {
    await typeInEditor(b.page, '\nDay two: lighthouse');
    await waitFor(async () => (await editorText(page)).includes('Day two: lighthouse'), { what: 'second user edit at the admin' });
    await page.click('[data-testid="notes-editor-content"]');
    await page.keyboard.down('Control');
    await page.keyboard.press('Home');
    await page.keyboard.up('Control');
    await page.keyboard.type('Packing: boots. ', { delay: 5 });
    const expected = 'Packing: boots. Day one: harbour walk\nDay two: lighthouse';
    await waitText(page, expected, 'admin text');
    await waitText(b.page, expected, 'admin edit at the second user');
    // The other person's caret and name are drawn in the editor.
    await waitFor(
      async () => (await page.$$eval('.cm-ySelectionInfo', (els) => els.map((e) => e.textContent))).includes(BEA.name),
      { what: 'remote caret label' },
    );
    await waitSaved(page);
    await waitSaved(b.page);
    await waitFor(
      async () => (await api(base, admin, 'GET', `/api/v1/notes/${note.id}`)).data?.content?.md === expected,
      { what: 'merged text saved' },
    );
  });

  await s.step('a rename shows up in the other tab', async () => {
    await page.click('[data-testid="notes-title"]');
    await page.keyboard.press('End');
    await page.keyboard.type(' (final)');
    await waitFor(async () => (await b.page.$eval('[data-testid="notes-title"]', (e) => e.value)) === `${TITLE} (final)`, {
      what: 'title in the second tab',
    });
    await page.click('[data-testid="notes-editor-content"]');
  });

  await s.step('collaboration screens', async () => {
    const ready = async () => {
      await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
      await waitFor(async () => (await peers(page)).includes(BEA.name), { what: 'presence after reload' });
    };
    await shots(s, SHOTS, 'collab', {
      prepare: async () => {
        await ready();
        // Move the second user's caret so it is drawn in the shot.
        await b.page.click('[data-testid="notes-editor-content"]');
        await waitFor(async () => (await page.$$('.cm-ySelectionCaret')).length > 0, { what: 'remote caret' });
      },
    });
    await ready();
    await axe(s, 'collab');
    await noSidewaysScroll(s, 'collab');
  });

  await s.step('read-only access: the text is shown and can not be changed', async () => {
    await openShare();
    await page.waitForSelector('[data-testid="notes-access-row"] select', { visible: true });
    await page.select('[data-testid="notes-access-row"] select', 'Read');
    await page.click('[data-testid="notes-access-save"]');
    await waitFor(async () => !(await page.$('[data-testid="notes-access-dialog"]')), { what: 'dialog closed' });
    const grants = (await api(base, admin, 'GET', `/api/v1/notes/${note.id}`)).access_grants.filter((g) => g.principal_id === bea.id);
    if (grants.map((g) => g.permission).join(',') !== 'read') throw new Error(`grants after downgrade: ${JSON.stringify(grants)}`);
    await openNote(b, note.id);
    await b.page.waitForSelector('[data-testid="notes-readonly"]', { visible: true });
    if ((await b.page.$('[data-testid="notes-share"]')) || (await b.page.$('input[data-testid="notes-title"]'))) {
      throw new Error('read-only viewers should not get sharing or title editing');
    }
    const editable = await b.page.$eval('[data-testid="notes-editor-content"]', (e) => e.getAttribute('contenteditable'));
    if (editable !== 'false') throw new Error(`read-only editor is editable: ${editable}`);
    const before = await editorText(b.page);
    await b.page.click('[data-testid="notes-editor-content"]');
    await b.page.keyboard.type('nope');
    await sleep(500);
    if ((await editorText(b.page)) !== before) throw new Error('read-only text changed');
    // Edits by people who can write still arrive live.
    await typeInEditor(page, '\nDay three: ferry');
    await waitText(b.page, `${before}\nDay three: ferry`, 'live text for the reader');
    await waitSaved(page);
    await shots(b, SHOTS, 'read-only', {
      prepare: async () => {
        await b.page.waitForSelector('[data-testid="notes-readonly"]', { visible: true });
        await waitFor(async () => (await editorText(b.page)).includes('Day three: ferry'), { what: 'reader text' });
      },
    });
    await axe(b, 'read-only');
  });

  await s.step('offline edits are kept and sync after reconnecting', async () => {
    const before = await editorText(page);
    const cdp = await page.createCDPSession();
    const offline = (on) => cdp.send('Network.emulateNetworkConditions', { offline: on, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });
    const mark = s.problems.length;
    await offline(true);
    try {
      await waitFor(async () => /Connecting/.test(await page.$eval('#main, body', () => document.body.innerText)), { what: 'socket down' });
      await typeInEditor(page, '\nDay four: offline');
      await waitFor(() => page.$eval('[data-testid="notes-save-state"]', (e) => e.dataset.state === 'offline'), { what: 'offline state' });
      await sleep(300);
      await page.screenshot({ path: path.join(SHOTS, 'offline-1440.png') });
    } finally {
      await offline(false);
    }
    await waitSaved(page, 30000);
    const expected = `${before}\nDay four: offline`;
    await waitText(b.page, expected, 'offline edit at the reader');
    await waitFor(async () => (await api(base, admin, 'GET', `/api/v1/notes/${note.id}`)).data?.content?.md === expected, {
      what: 'offline edit saved',
    });
    // The browser logs each failed reconnect attempt while offline: those are the point of this step.
    const caused = (p) => /ERR_INTERNET_DISCONNECTED/.test(p.what);
    const kept = s.problems.slice(mark).filter((p) => !caused(p));
    s.problems.splice(mark, s.problems.length - mark, ...kept);
  });

  await s.step('notes turned off for the account', async () => {
    permissions = await api(base, admin, 'GET', '/api/v1/users/default/permissions');
    await api(base, admin, 'POST', '/api/v1/users/default/permissions', { ...permissions, features: { ...permissions.features, notes: false } });
    b.expectHttp(401, /^\/api\/v1\/notes\//, 'GET');
    await b.goto('/notes', { waitFor: '[data-testid="notes-page"]' });
    await b.page.waitForSelector('.ui-empty', { visible: true });
    const msg = await b.page.$eval('.ui-empty', (e) => e.innerText);
    if (!/aren't available/.test(msg)) throw new Error(`unexpected message: ${msg}`);
    if (await b.page.$('[data-testid="notes-new"]')) throw new Error('no "New note" when notes are off');
    await waitFor(async () => !(await b.page.$('[data-testid="sidebar"] a[href="/notes"]')), { what: 'sidebar entry hidden' });
    if (!(await b.page.$('[data-testid="sidebar"]'))) throw new Error('the user should stay signed in');
    await shots(b, SHOTS, 'notes-off', {
      prepare: async () => {
        await b.page.waitForSelector('.ui-empty', { visible: true });
      },
    });
    await axe(b, 'notes-off');
  });
} catch (err) {
  if (permissions) await api(base, admin, 'POST', '/api/v1/users/default/permissions', permissions).catch(() => {});
  if (b) {
    s.problems.push(...b.problems.map((p) => ({ ...p, step: `[second user] ${p.step}` })));
    await b.close();
  }
  await finish(s, err);
}
if (permissions) await api(base, admin, 'POST', '/api/v1/users/default/permissions', permissions);
if (b) {
  s.problems.push(...b.problems.map((p) => ({ ...p, step: `[second user] ${p.step}` })));
  await b.close();
}
await finish(s);
