// Notes e2e, two people in two browsers (the owner, an admin, and Bea, a user): sharing through the dialog, opening a
// shared note together, presence (awareness), concurrent typing, renames arriving live, leaving, a writer downgraded to
// read while the note is open, offline edits merged on reconnect, the HTTP fallback while the socket is blocked,
// access removed and the note deleted while open ("Gone"), the admin without an override, sharing rules for users, and
// notes turned off for an account. Steps name the acceptance criteria of spec/features/notes.md they cover.
//
//   node e2e/notes/2-collab.mjs http://127.0.0.1:22470
// Screenshots go to $ATRIUM_SHOTS (default reports/ar-notes).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import {
  controllableSockets,
  editorReady,
  editorText,
  noteFrames,
  openNote,
  saveState,
  typeInEditor,
  waitSaved,
  waitServerText,
  waitText,
} from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-notes');
const base = process.argv[2];
const stamp = Date.now().toString(36).slice(-5);
const TITLE = `Trip plan ${stamp}`;

const s = await launch(base, { tag: 'notes-collab', out: SHOTS });
const { page } = s;
let b = null;
let seed;
let bea;
let note;
let defaultsChanged = false;

const peers = (p) => p.$$eval('[data-testid="notes-peer"]', (els) => els.map((e) => e.getAttribute('title')));
const summary = () => page.$eval('[data-testid="notes-access-summary"]', (e) => e.textContent);

/** Open the owner's share dialog. */
async function openShare() {
  await page.click('[data-testid="notes-access-summary"]');
  await page.waitForSelector('[data-testid="notes-access-dialog"]', { visible: true });
  await sleep(200);
}

/** Save the share dialog and wait until it closed. */
async function saveShare() {
  await page.click('[data-testid="notes-access-save"]');
  await waitFor(async () => !(await page.$('[data-testid="notes-access-dialog"]')), { what: 'dialog closed' });
}

/** Problems the browser reports for requests cut off on purpose (offline): not failures of the app. */
function dropCaused(session, mark) {
  const caused = (p) => /ERR_INTERNET_DISCONNECTED|ERR_NAME_NOT_RESOLVED|net::ERR_FAILED/.test(p.what);
  const kept = session.problems.slice(mark).filter((p) => !caused(p));
  session.problems.splice(mark, session.problems.length - mark, ...kept);
}

try {
  await s.step('seed: a second user and a note the server seeded with text', async () => {
    seed = await seeder(base);
    bea = await seed.user({ name: `Bea ${stamp}` });
    note = await seed.note({ title: TITLE, content: 'Day one: harbour walk' });
  });

  await s.step('NOTE-14: the owner shares the note with a person who can edit', async () => {
    await signIn(s);
    await openNote(s, note.id);
    if ((await summary()) !== 'Private') throw new Error(`a new note should be private: ${await summary()}`);
    await openShare();
    await page.type('#notes-access-search', `Bea ${stamp}`);
    await page.waitForSelector('[data-testid="notes-access-result"]', { visible: true });
    await page.click('[data-testid="notes-access-result"]');
    await page.waitForSelector('[data-testid="notes-access-row"]', { visible: true });
    await page.select('[data-testid="notes-access-row"] select', 'write');
    const again = async () => {
      if (await page.$('[data-testid="notes-access-dialog"]')) return;
      await editorReady(page);
      await openShare();
      await page.type('#notes-access-search', `Bea ${stamp}`);
      await page.waitForSelector('[data-testid="notes-access-result"]', { visible: true });
      await page.click('[data-testid="notes-access-result"]');
      await page.select('[data-testid="notes-access-row"] select', 'write');
    };
    await shots(s, SHOTS, 'share-dialog', { prepare: again });
    await again();
    await axe(s, 'share-dialog');
    await saveShare();
    await waitFor(async () => (await summary()) === 'Shared with 1', { what: 'summary' });
    const saved = await seed.call('GET', `/api/v1/notes/${note.id}`);
    const grant = saved.access.grants.find((g) => g.principalId === bea.id);
    if (grant?.level !== 'write' || grant.principalType !== 'user') throw new Error(`grant: ${JSON.stringify(saved.access)}`);
    // The share notification is the notifications module's (rule 4): Bea gets one, linking to the note.
    await waitFor(
      async () => {
        const list = await seed.call('GET', '/api/v1/notifications?limit=20', undefined, bea);
        return (list.items || []).some((n) => JSON.stringify(n).includes(note.id));
      },
      { what: 'share notification for Bea' },
    );
  });

  await s.step('rule 6: Bea finds it under "Shared with me"; both open it at once and see the text once', async () => {
    b = await launch(base, { tag: 'notes-bea', out: SHOTS });
    await controllableSockets(b.page);
    await signIn(b, bea);
    await b.goto('/notes', { waitFor: '[data-testid="notes-page"]' });
    await b.page.click('[data-testid="notes-scope-shared"]');
    await b.page.waitForSelector(`[data-testid="notes-results"] [data-note-id="${note.id}"]`, { visible: true });
    await Promise.all([openNote(s, note.id), openNote(b, note.id)]);
    await waitText(page, 'Day one: harbour walk', 'owner text');
    await waitText(b.page, 'Day one: harbour walk', 'writer text');
    // A writer edits the title and text but can't share or delete (NOTE-11).
    if (!(await b.page.$('input[data-testid="notes-title"]'))) throw new Error('a writer should be able to rename');
    if (await b.page.$('[data-testid="notes-share"]')) throw new Error('a writer should not get the share button');
    await b.page.click('[data-testid="notes-more-menu"]');
    await b.page.waitForSelector('[data-testid="notes-download"]', { visible: true });
    if (await b.page.$('[data-testid="notes-delete"]')) throw new Error('a writer should not get delete');
    await b.page.keyboard.press('Escape');
  });

  await s.step('NOTE-26 (join): both see who else is here', async () => {
    await waitFor(async () => (await peers(page)).includes(`Bea ${stamp}`), { what: 'owner sees Bea' });
    await waitFor(async () => (await peers(b.page)).includes('Admin'), { what: 'Bea sees the owner' });
  });

  await s.step('NOTE-20 NOTE-25: both type at the same time; both end with both words, as stored', async () => {
    const since = Date.now();
    await Promise.all([typeInEditor(page, '\nAlpha from the owner'), typeInEditor(b.page, '\nBeta from Bea')]);
    let both = '';
    await waitFor(
      async () => {
        const [x, y] = await Promise.all([editorText(page), editorText(b.page)]);
        both = x;
        return x === y && x.includes('Alpha from the owner') && x.includes('Beta from Bea');
      },
      { what: 'both texts converge' },
    );
    await Promise.all([waitSaved(page), waitSaved(b.page)]);
    await waitServerText(seed, note.id, both);
    // Updates are relayed to the other person, never echoed to the sender.
    const relayed = noteFrames(b, note.id, { event: 'yjs.sync', dir: 'in', since }).filter((f) => f.data.kind === 'update');
    if (!relayed.length) throw new Error('no relayed updates at Bea');
    // The other person's cursor carries their name.
    await waitFor(() => page.$$eval('.cm-ySelectionInfo', (els) => els.map((e) => e.textContent)).then((n) => n.includes(`Bea ${stamp}`)), {
      what: "Bea's named cursor",
    });
  });

  await s.step('a rename reaches the other person live', async () => {
    await page.click('[data-testid="notes-title"]');
    await page.keyboard.press('End');
    await page.keyboard.type(' (v2)');
    await waitFor(async () => (await b.page.$eval('[data-testid="notes-title"]', (e) => e.value)) === `${TITLE} (v2)`, { what: 'title at Bea' });
  });

  await s.step('collaboration screens', async () => {
    const ready = (p) => async () => {
      await editorReady(p);
      await waitFor(async () => (await peers(p)).length > 0, { what: 'peers after resize' });
    };
    await shots(s, SHOTS, 'collab-owner', { prepare: ready(page) });
    await shots(b, SHOTS, 'collab-writer', { prepare: ready(b.page) });
    await axe(s, 'collab-owner');
    await noSidewaysScroll(s, 'collab-owner');
    await editorReady(page);
    await editorReady(b.page);
  });

  await s.step('NOTE-26 (leave): when Bea leaves, the owner sees her go', async () => {
    await waitFor(async () => (await peers(page)).includes(`Bea ${stamp}`), { what: 'Bea present' });
    await b.goto('/notes', { waitFor: '[data-testid="notes-page"]' });
    await waitFor(async () => (await peers(page)).length === 0, { timeout: 8000, what: 'Bea gone from presence' });
    await waitFor(async () => /left/.test(await page.$eval('[data-testid="notes-left"]', (e) => e.textContent)), { timeout: 3000, what: '"left" notice' });
  });

  await s.step('NOTE-10 NOTE-21: a writer downgraded to read while the note is open follows live edits read-only', async () => {
    await openNote(b, note.id);
    await openShare();
    await page.select('[data-testid="notes-access-row"] select', 'read');
    await saveShare();
    await waitSaved(b.page, 15000, 'readonly');
    await b.page.waitForSelector('[data-testid="notes-readonly"]', { visible: true });
    if (await b.page.$('input[data-testid="notes-title"]')) throw new Error('a reader should not get title editing');
    const editable = await b.page.$eval('[data-testid="notes-editor-content"]', (e) => e.getAttribute('contenteditable'));
    if (editable !== 'false') throw new Error(`read-only editor is editable: ${editable}`);
    const before = await editorText(b.page);
    await b.page.click('[data-testid="notes-editor-content"]');
    await b.page.keyboard.type('nope');
    await sleep(400);
    if ((await editorText(b.page)) !== before) throw new Error('read-only text changed');
    await typeInEditor(page, '\nDay three: ferry');
    await waitText(b.page, `${before}\nDay three: ferry`, 'live text for the reader');
    await waitSaved(page);
    // The API agrees: a reader can't change the note, but can read, export and pin it.
    for (const [method, p, body] of [
      ['PATCH', `/api/v1/notes/${note.id}`, { title: 'x' }],
      ['DELETE', `/api/v1/notes/${note.id}`],
    ]) {
      const e = await seed.call(method, p, body, bea).catch((x) => x);
      if (e?.status !== 403) throw new Error(`${method} as a reader: ${e?.status}`);
    }
    await seed.call('GET', `/api/v1/notes/${note.id}/export`, undefined, bea, { raw: true });
    await shots(b, SHOTS, 'read-only', {
      prepare: async () => {
        await waitSaved(b.page, 15000, 'readonly');
        await waitFor(async () => (await editorText(b.page)).includes('Day three: ferry'), { what: 'reader text' });
      },
    });
    await axe(b, 'read-only');
  });

  await s.step('NOTE-16: edits made offline merge with an outside edit and the other person\'s typing on reconnect', async () => {
    await seed.call('PATCH', `/api/v1/notes/${note.id}`, { access: { everyone: 'none', grants: [{ principalType: 'user', principalId: bea.id, level: 'write' }] } });
    await waitSaved(b.page, 15000, 'saved');
    const cdp = await b.page.createCDPSession();
    const offline = (on) => cdp.send('Network.emulateNetworkConditions', { offline: on, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });
    const mark = b.problems.length;
    b.expectReconnects();
    await offline(true);
    try {
      await waitFor(async () => (await saveState(b.page)) === 'offline', { timeout: 5000, what: 'Bea sees she is offline' });
      await typeInEditor(b.page, '\nDay four: offline');
      await waitSaved(b.page, 10000, 'offline');
      await b.page.screenshot({ path: path.join(SHOTS, 'offline-1440.png') });
      // Meanwhile: the owner types, and an outside edit replaces a word in the first line.
      await typeInEditor(page, '\nDay five: owner');
      await waitSaved(page);
      const current = (await waitFor(async () => {
        const n = await seed.call('GET', `/api/v1/notes/${note.id}`);
        return n.content.includes('Day five: owner') ? n : null;
      }, { what: 'owner text stored' })).content;
      await seed.call('PATCH', `/api/v1/notes/${note.id}`, { content: current.replace('harbour', 'beach') });
    } finally {
      await offline(false);
    }
    await waitSaved(b.page, 60000);
    let final = '';
    await waitFor(
      async () => {
        const [x, y] = await Promise.all([editorText(page), editorText(b.page)]);
        final = x;
        return x === y && /beach walk/.test(x) && /Day four: offline/.test(x) && /Day five: owner/.test(x) && !/harbour/.test(x);
      },
      { timeout: 20000, what: 'both copies merged' },
    );
    await waitServerText(seed, note.id, final);
    dropCaused(b, mark);
  });

  await s.step('HTTP fallback: with the socket blocked, changes go over HTTP and still reach the others live', async () => {
    const mark = b.problems.length;
    await b.page.evaluate(() => window.__notesBlockSockets(true));
    await waitSaved(b.page, 30000, 'offline').catch(() => {});
    await typeInEditor(b.page, '\nDay six: over HTTP');
    await waitText(page, (await editorText(b.page)), 'HTTP change at the owner', 40000);
    await waitSaved(b.page, 30000);
    const back = Date.now();
    await b.page.evaluate(() => window.__notesBlockSockets(false));
    await waitFor(async () => noteFrames(b, note.id, { event: 'yjs.sync', dir: 'in', since: back }).some((f) => f.data.kind === 'step2'), {
      timeout: 60000,
      what: 'handshake after the socket is back',
    });
    await waitSaved(b.page, 30000);
    dropCaused(b, mark);
  });

  await s.step('NOTE-28: removing Bea while she has the note open: she sees "Gone", the owner gets note.changed', async () => {
    await editorReady(b.page);
    const since = Date.now();
    await openShare();
    await page.click('[data-testid="notes-access-remove"]');
    await saveShare();
    await b.page.waitForSelector('[data-testid="notes-gone"]', { visible: true });
    const msg = await b.page.$eval('[data-testid="notes-gone"]', (e) => e.innerText);
    if (!/no longer shared/.test(msg)) throw new Error(`gone: ${msg}`);
    await s.frame((f) => f.at >= since && f.event === 'note.changed' && f.data.changes?.includes('access'), { what: 'note.changed access' });
    await b.frame((f) => f.at >= since && f.event === 'note.access_revoked', { what: 'note.access_revoked' });
    await sleep(500);
    await typeInEditor(page, '\nDay seven: after Bea');
    await waitSaved(page);
    await sleep(800);
    const late = noteFrames(b, note.id, { event: 'yjs.sync', dir: 'in', since: Date.now() - 1200 });
    if (late.length) throw new Error('Bea still receives updates after losing access');
    // Only at the desktop size: the phone viewport reloads the page, which (rightly) can no longer open the note.
    await b.page.screenshot({ path: path.join(SHOTS, 'gone-1440.png') });
    await axe(b, 'gone');
  });

  await s.step('NOTE-29: a note deleted while Bea has it open shows "Gone"; her pin disappears', async () => {
    const other = await seed.note({ title: `Shared ${stamp}`, content: 'to be deleted' });
    await seed.call('PATCH', `/api/v1/notes/${other.id}`, { access: { everyone: 'none', grants: [{ principalType: 'user', principalId: bea.id, level: 'read' }] } });
    await seed.call('PUT', `/api/v1/notes/${other.id}/pin`, undefined, bea);
    await openNote(b, other.id);
    await seed.call('DELETE', `/api/v1/notes/${other.id}`);
    await b.page.waitForSelector('[data-testid="notes-gone"]', { visible: true });
    const msg = await b.page.$eval('[data-testid="notes-gone"]', (e) => e.innerText);
    if (!/was deleted/.test(msg)) throw new Error(`gone: ${msg}`);
    const pins = await seed.call('GET', '/api/v1/notes?pinned=true', undefined, bea);
    if (pins.items.some((n) => n.id === other.id)) throw new Error('a deleted note is still pinned');
  });

  await s.step('NOTE-12: an admin has no override on someone else\'s private note', async () => {
    const mine = await seed.note({ title: `Private ${stamp}`, content: 'mine only' }, bea);
    s.expectHttp(404, /^\/api\/v1\/notes\/[0-9a-f-]+$/, 'GET');
    await s.goto(`/notes/${mine.id}`, { waitFor: '[data-testid="notes-editor-error"]' });
    const list = await seed.call('GET', '/api/v1/notes?ownership=all&limit=100');
    if (list.items.some((n) => n.id === mine.id)) throw new Error('admin lists a private note of another user');
  });

  await s.step('NOTE-13: a user without sharing.notes_public cannot open a note to everyone', async () => {
    const own = await seed.note({ title: `Bea's ${stamp}`, content: 'hers' }, bea);
    await openNote(b, own.id);
    await b.page.click('[data-testid="notes-access-summary"]');
    await b.page.waitForSelector('[data-testid="notes-access-dialog"]', { visible: true });
    const disabled = await b.page.$eval('#notes-access-everyone', (e) => e.disabled);
    if (!disabled) throw new Error('general access should be locked without sharing.notes_public');
    const hint = await b.page.$eval('[data-testid="notes-access-dialog"]', (e) => e.innerText);
    if (!/can't share notes with everyone/.test(hint)) throw new Error('no hint about public sharing');
    await sleep(400);
    await axe(b, 'share-dialog-user');
    await b.page.keyboard.press('Escape');
    const e = await seed.call('PATCH', `/api/v1/notes/${own.id}`, { access: { everyone: 'write', grants: [] } }, bea).catch((x) => x);
    if (e?.status !== 422 || !JSON.stringify(e.problem?.errors || []).includes('access.everyone')) throw new Error(`everyone write: ${e?.status} ${JSON.stringify(e?.problem)}`);
  });

  await s.step('NOTE-2: notes turned off for the account', async () => {
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.notes': false } });
    defaultsChanged = true;
    await b.goto('/notes', { waitFor: '[data-testid="notes-unavailable"]' });
    const msg = await b.page.$eval('[data-testid="notes-unavailable"]', (e) => e.innerText);
    if (!/aren't available on your account/.test(msg)) throw new Error(`unexpected message: ${msg}`);
    if (await b.page.$('[data-testid="notes-new"]')) throw new Error('no "New note" when notes are off');
    await waitFor(async () => !(await b.page.$('[data-testid="sidebar"] a[href="/notes"]')), { what: 'sidebar entry hidden' });
    const e = await seed.call('GET', '/api/v1/notes', undefined, bea).catch((x) => x);
    if (e?.status !== 403 || e.code !== 'permission_denied') throw new Error(`list without features.notes: ${e?.status} ${e?.code}`);
    await shots(b, SHOTS, 'notes-off', { prepare: () => b.page.waitForSelector('[data-testid="notes-unavailable"]', { visible: true }) });
    await axe(b, 'notes-off');
  });
} catch (err) {
  if (defaultsChanged) await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.notes': null } }).catch(() => {});
  if (b) {
    s.problems.push(...b.problems.map((p) => ({ ...p, step: `[Bea] ${p.step}` })));
    await b.close();
  }
  await finish(s, err);
}
if (defaultsChanged) await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.notes': null } });
if (b) {
  s.problems.push(...b.problems.map((p) => ({ ...p, step: `[Bea] ${p.step}` })));
  await b.close();
}
await finish(s);
