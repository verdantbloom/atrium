// Notes e2e, one person, against atrium-server and the mock model: the list (empty, pinned, recent, search, mine/shared,
// sort, rename, pin, download, delete), the editor (create, title, typing saved live over the realtime socket, the
// handshake after a reload, outside edits arriving live, preview, AI help, images), errors (a missing note), and
// attaching a note to a chat (from the note and from the composer's picker). Steps name the acceptance criteria of
// spec/features/notes.md they cover.
//
//   node e2e/notes/1-notes.mjs http://127.0.0.1:22470
// Screenshots go to $ATRIUM_SHOTS (default reports/ar-notes).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  caretToEnd,
  clearField,
  clickMenuItem,
  downloaded,
  downloadsTo,
  editorReady,
  editorText,
  noteFrames,
  noteIdFromPath,
  openAttachPicker,
  openNote,
  pngFile,
  selectLine,
  typeInEditor,
  waitSaved,
  waitServerText,
  waitText,
} from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-notes');
const base = process.argv[2];
const stamp = Date.now().toString(36).slice(-5);

const s = await launch(base, { tag: 'notes', out: SHOTS });
const { page } = s;
let seed;
let me;
let noteId;
const TEXT = '# Shopping\n- apples\n- bananas';
const rowTitles = (sel) => page.$$eval(`${sel} .notes-row-title .truncate`, (els) => els.map((e) => e.textContent));
const rowById = (id) => `[data-note-id="${id}"]`;

try {
  await s.step('sign in and open notes from the sidebar; the empty list explains notes', async () => {
    seed = await seeder(base);
    me = await seed.call('GET', '/api/v1/me');
    await signIn(s);
    await s.navigating(() => page.click('[data-testid="sidebar"] a[href="/notes"]'));
    await waitPath(s, /^\/notes$/);
    await page.waitForSelector('[data-testid="notes-empty-new"]', { visible: true });
    await shots(s, SHOTS, 'list-empty', { prepare: () => page.waitForSelector('[data-testid="notes-empty-new"]', { visible: true }) });
    await axe(s, 'list-empty');
  });

  await s.step('NOTE-18 NOTE-20: a new note opens with the title focused; typing is saved live with yjs.saved', async () => {
    await page.click('[data-testid="notes-new"]');
    await waitPath(s, /^\/notes\/[0-9a-f-]{36}$/);
    noteId = noteIdFromPath(new URL(page.url()).pathname);
    await editorReady(page);
    const focused = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focused !== 'notes-title') throw new Error(`focus on a new note: ${focused}`);
    await page.keyboard.type(`Shopping ${stamp}`);
    await typeInEditor(page, TEXT);
    await waitText(page, TEXT, 'typed text');
    await waitSaved(page);
    // The socket carried the updates with refs, each answered by yjs.saved with a growing seq; the sender gets no echo.
    const sent = noteFrames(s, noteId, { event: 'yjs.sync', dir: 'out' }).filter((f) => f.data.kind === 'update');
    const saved = noteFrames(s, noteId, { event: 'yjs.saved', dir: 'in' });
    if (!sent.length || sent.some((f) => !saved.find((x) => x.data.ref === f.ref || x.data.ref === f.data.ref))) {
      throw new Error(`updates without yjs.saved: ${JSON.stringify(sent.map((f) => f.data.ref))} / ${JSON.stringify(saved.map((f) => f.data))}`);
    }
    const seqs = saved.map((f) => f.data.seq);
    if (seqs.some((v, i) => i > 0 && v <= seqs[i - 1])) throw new Error(`seq not growing: ${seqs}`);
    if (noteFrames(s, noteId, { event: 'yjs.sync', dir: 'in' }).some((f) => f.data.kind === 'update')) throw new Error('own update echoed');
    const stored = await waitServerText(seed, noteId, TEXT);
    if (stored.title !== `Shopping ${stamp}`) throw new Error(`title: ${stored.title}`);
    if (stored.lastEditedBy?.id !== me.id) throw new Error(`lastEditedBy: ${JSON.stringify(stored.lastEditedBy)}`);
    if (stored.version !== 2) throw new Error(`version after a rename and live edits: ${stored.version}`);
  });

  await s.step('NOTE-19: after a reload the handshake (step1 both ways, step2) brings the text back', async () => {
    const since = Date.now();
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await editorReady(page);
    await waitText(page, TEXT, 'text after reload');
    const f = (kind, dir) => noteFrames(s, noteId, { event: 'yjs.sync', dir, since }).find((x) => x.data.kind === kind);
    if (!s.frames.find((x) => x.at >= since && x.type === 'subscribe' && x.topic === `note:${noteId}`)) throw new Error('no subscribe');
    if (!f('step1', 'in') || !f('step1', 'out') || !f('step2', 'in')) throw new Error('handshake frames missing');
    if (f('step2', 'out')) throw new Error('nothing was offline: no step2 should be sent');
  });

  await s.step('NOTE-15 NOTE-17: an outside edit arrives live as one update plus note.changed; live edits keep version', async () => {
    const before = await seed.call('GET', `/api/v1/notes/${noteId}`);
    const since = Date.now();
    const next = `${TEXT}\n- cherries`;
    const res = await seed.call('PATCH', `/api/v1/notes/${noteId}`, { content: next });
    if (res.content !== next || res.version !== before.version + 1) throw new Error(`PATCH answer: ${res.version} ${JSON.stringify(res.content)}`);
    await waitText(page, next, 'outside edit in the editor');
    await s.frame((x) => x.at >= since && x.event === 'note.changed' && x.data.changes?.includes('content'), { what: 'note.changed content' });
    const updates = noteFrames(s, noteId, { event: 'yjs.sync', dir: 'in', since }).filter((x) => x.data.kind === 'update');
    if (updates.length !== 1) throw new Error(`outside edit updates: ${updates.length}`);
    // If-Match with the old version is refused; typing does not change the version.
    let refused = null;
    await seed.call('PATCH', `/api/v1/notes/${noteId}`, { title: 'stale' }, undefined, { headers: { 'If-Match': `"${before.version}"` } }).catch((e) => (refused = e));
    if (refused?.status !== 412 || refused.code !== 'version_mismatch') throw new Error(`stale If-Match: ${refused?.status} ${refused?.code}`);
    await typeInEditor(page, '\n- dates');
    await waitSaved(page);
    const after = await waitServerText(seed, noteId, `${next}\n- dates`);
    if (after.version !== res.version) throw new Error(`live edits changed version: ${res.version} -> ${after.version}`);
  });

  await s.step('preview renders the Markdown', async () => {
    await page.click('[data-testid="notes-preview-toggle"]');
    await page.waitForSelector('[data-testid="notes-preview"] h1', { visible: true });
    const items = await page.$$eval('[data-testid="notes-preview"] li', (els) => els.map((e) => e.textContent));
    if (items.join(',') !== 'apples,bananas,cherries,dates') throw new Error(`preview list: ${items}`);
    await page.click('[data-testid="notes-preview-toggle"]');
    await editorReady(page);
  });

  await s.step('editor screens: shots, axe, no sideways scroll', async () => {
    await typeInEditor(page, '\n\nSome **bold** text, a [link](https://example.com) and `code`.\n> a quote');
    await waitSaved(page);
    await shots(s, SHOTS, 'editor', {
      prepare: async () => {
        await editorReady(page);
        await waitFor(async () => (await editorText(page)).includes('a quote'), { what: 'text after resize' });
      },
    });
    await axe(s, 'editor');
    await noSidewaysScroll(s, 'editor');
    await editorReady(page);
  });

  await s.step('NOTE-3: titles are trimmed; an empty title shows as Untitled and exports as "# Untitled"', async () => {
    await clearField(page, '[data-testid="notes-title"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/notes/${noteId}`)).title === '', { what: 'empty title stored' });
    const dir = await downloadsTo(page);
    await page.click('[data-testid="notes-more-menu"]');
    await clickMenuItem(page, 'notes-download');
    const file = await downloaded(dir);
    if (!file.text.startsWith('# Untitled\n\n# Shopping')) throw new Error(`export of an untitled note: ${JSON.stringify(file.text.slice(0, 40))}`);
    await page.click('[data-testid="notes-title"]');
    await page.keyboard.type(`  Plan ${stamp}  `);
    await waitFor(async () => (await seed.call('GET', `/api/v1/notes/${noteId}`)).title === `Plan ${stamp}`, { what: 'trimmed title stored' });
    await waitSaved(page);
  });

  await s.step('NOTE-4 NOTE-6 NOTE-8: list with pins, previews, search by text and title, filters', async () => {
    await seed.note({ title: `Budgeting ${stamp}`, content: 'Plans for next year.' });
    const q3 = await seed.note({ title: `Q3 numbers ${stamp}`, content: 'The budget is tight this quarter.' });
    const hello = await seed.note({ title: `Hello ${stamp}`, content: '# Hello\n\n**World**' });
    await s.goto('/notes', { waitFor: '[data-testid="notes-recent"]' });
    const preview = await page.$eval(`${rowById(hello.id)} .notes-row-preview`, (e) => e.textContent);
    if (preview !== 'Hello World') throw new Error(`preview: ${preview}`);
    // Pin from the row menu: it moves to Pinned; pins change neither version nor updatedAt.
    await page.click(`${rowById(q3.id)} [data-testid="notes-row-menu"]`);
    await clickMenuItem(page, 'notes-row-pin-toggle');
    await page.waitForSelector(`[data-testid="notes-pinned"] ${rowById(q3.id)}`, { visible: true });
    const pinnedNote = await seed.call('GET', `/api/v1/notes/${q3.id}`);
    if (!pinnedNote.pinned || pinnedNote.version !== q3.version || pinnedNote.updatedAt !== q3.updatedAt) throw new Error(`pin changed the note: ${JSON.stringify(pinnedNote)}`);
    if (await page.$(`[data-testid="notes-recent"] ${rowById(q3.id)}`)) throw new Error('a pinned note is also listed under recent');
    await shots(s, SHOTS, 'list', { prepare: () => page.waitForSelector('[data-testid="notes-pinned"]', { visible: true }) });
    await axe(s, 'list');
    await noSidewaysScroll(s, 'list');
    // One letter is too short to search (q needs 2): a hint, the list stays as it is.
    await page.type('#notes-search', 'b');
    await page.waitForSelector('.notes-search .ui-field-hint', { visible: true });
    await sleep(400);
    if (await page.$('[data-testid="notes-results"]')) throw new Error('searched with one letter');
    await page.type('#notes-search', 'udget');
    await page.waitForSelector(`[data-testid="notes-results"] ${rowById(q3.id)}`, { visible: true });
    const found = await rowTitles('[data-testid="notes-results"]');
    if (!found.includes(`Budgeting ${stamp}`) || !found.includes(`Q3 numbers ${stamp}`)) throw new Error(`search "budget": ${found}`);
    if (found.includes(`Hello ${stamp}`)) throw new Error('search matched an unrelated note');
    await clearField(page, '#notes-search');
    // "Shared with me" is empty for the admin; "Created by me" lists the admin's notes.
    await page.click('[data-testid="notes-scope-shared"]');
    await page.waitForSelector('.ui-empty', { visible: true });
    await page.click('[data-testid="notes-scope-mine"]');
    await page.waitForSelector(`[data-testid="notes-results"] ${rowById(hello.id)}`, { visible: true });
    await page.click('[data-testid="notes-scope-all"]');
    await page.waitForSelector('[data-testid="notes-pinned"]', { visible: true });
  });

  await s.step('NOTE-7: sort by title lists every note once, case-insensitively', async () => {
    await page.select('#notes-sort', 'Title');
    await waitFor(async () => (await rowTitles('[data-testid="notes-recent"]')).length > 0, { what: 'sorted list' });
    await sleep(300);
    const titles = await rowTitles('[data-testid="notes-recent"]');
    const sorted = [...titles].sort((a, b) => a.toLowerCase().localeCompare(b.toLowerCase()));
    if (titles.join('|') !== sorted.join('|')) throw new Error(`title order: ${titles}`);
    if (new Set(titles).size !== titles.length) throw new Error(`duplicates: ${titles}`);
    await page.select('#notes-sort', 'Updated');
  });

  await s.step('NOTE-32: rename, download and unpin from the list', async () => {
    const row = rowById(noteId);
    await page.waitForSelector(row, { visible: true });
    await page.click(`${row} [data-testid="notes-row-menu"]`);
    await clickMenuItem(page, 'notes-row-rename');
    await page.waitForSelector('#notes-rename-input', { visible: true });
    await clearField(page, '#notes-rename-input');
    await page.keyboard.type(`Groceries ${stamp}`);
    await page.click('[data-testid="notes-rename-save"]');
    await waitFor(async () => (await page.$eval(`${row} .notes-row-title`, (e) => e.textContent).catch(() => '')).includes(`Groceries ${stamp}`), {
      what: 'renamed row',
    });
    const dir = await downloadsTo(page);
    await page.click(`${row} [data-testid="notes-row-menu"]`);
    await clickMenuItem(page, 'notes-row-download');
    const file = await downloaded(dir);
    const stored = await seed.call('GET', `/api/v1/notes/${noteId}`);
    if (file.name !== `Groceries ${stamp}.md`) throw new Error(`file name: ${file.name}`);
    if (file.text !== `# Groceries ${stamp}\n\n${stored.content}`) throw new Error(`export: ${JSON.stringify(file.text.slice(0, 80))}`);
    const pinnedRow = await page.$('[data-testid="notes-pinned"] [data-testid="notes-row-menu"]');
    await pinnedRow.click();
    await clickMenuItem(page, 'notes-row-pin-toggle');
    await waitFor(async () => !(await page.$('[data-testid="notes-pinned"]')), { what: 'pinned section gone' });
  });

  await s.step('NOTE-29: delete from the list', async () => {
    const target = await seed.note({ title: `Old ${stamp}`, content: 'remove me' });
    await s.goto('/notes', { waitFor: rowById(target.id) });
    await page.click(`${rowById(target.id)} [data-testid="notes-row-menu"]`);
    await clickMenuItem(page, 'notes-row-delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => !(await page.$(rowById(target.id))), { what: 'row removed' });
    const gone = await seed.call('GET', `/api/v1/notes/${target.id}`).catch((e) => e);
    if (gone?.status !== 404) throw new Error(`deleted note still answers ${gone?.status}`);
  });

  await s.step('a missing note shows a clear message', async () => {
    s.expectHttp(404, /^\/api\/v1\/notes\/[0-9a-f-]+$/, 'GET');
    await s.goto('/notes/01890000-0000-7000-8000-00000000dead', { waitFor: '[data-testid="notes-editor-error"]' });
    const msg = await page.$eval('[data-testid="notes-editor-error"]', (e) => e.innerText);
    if (!/isn't available/.test(msg)) throw new Error(`missing note: ${msg}`);
    await shots(s, SHOTS, 'missing', { prepare: () => page.waitForSelector('[data-testid="notes-editor-error"]', { visible: true }) });
  });

  await s.step('NOTE-33 NOTE-34: AI help streams a suggestion for the selection; accepting it is a normal edit', async () => {
    const note = await seed.note({ title: `Release ${stamp}`, content: 'Intro line.\nThe release went out on Tuesday after we fixed the last two blocking bugs.\nOutro line.' });
    await openNote(s, note.id);
    await selectLine(page, 'The release went out');
    await page.click('[data-testid="notes-assist-toggle"]');
    await page.waitForSelector('[data-testid="notes-assist"]', { visible: true });
    const scope = await page.$eval('[data-testid="notes-assist-scope"]', (e) => e.textContent);
    if (!/selected text \(\d+ characters\)/.test(scope)) throw new Error(`scope: ${scope}`);
    // Translate needs a language: said in the form, nothing is sent.
    await page.select('#notes-assist-action', 'Translate');
    await page.click('[data-testid="notes-assist-ask"]');
    await page.waitForSelector('[data-testid="notes-assist"] .ui-field-error', { visible: true });
    if (await page.$('[data-testid="notes-assist-result"]')) throw new Error('sent without a language');
    await page.select('#notes-assist-action', 'Shorten');
    await page.select('#notes-assist-model', 'mock');
    await page.click('[data-testid="notes-assist-ask"]');
    await page.waitForSelector('[data-testid="notes-assist-result"][data-phase="done"]', { visible: true, timeout: 30000 });
    const suggestion = await page.$eval('[data-testid="notes-assist-text"]', (e) => e.textContent);
    if (!suggestion.trim()) throw new Error('empty suggestion');
    await page.mouse.move(1, 1);
    await sleep(400);
    await axe(s, 'assist');
    const unchanged = await seed.call('GET', `/api/v1/notes/${note.id}`);
    if (unchanged.content !== note.content || unchanged.version !== note.version) throw new Error('assist changed the note');
    const now = await page.$eval('[data-testid="notes-assist-text"]', (e) => e.textContent);
    await page.click('[data-testid="notes-assist-replace"]');
    const expected = `Intro line.\n${now}\nOutro line.`;
    await waitText(page, expected, 'suggestion applied');
    await waitSaved(page);
    const stored = await waitServerText(seed, note.id, expected);
    if (stored.version !== note.version) throw new Error('accepting a suggestion is a live edit: version must stay');
    await shots(s, SHOTS, 'assist', {
      prepare: async () => {
        if (!(await page.$('[data-testid="notes-assist-result"][data-phase="done"]'))) {
          await editorReady(page);
          await selectLine(page, 'Intro line.');
          await page.click('[data-testid="notes-assist-toggle"]');
          await page.select('#notes-assist-model', 'mock');
          await page.select('#notes-assist-action', 'Shorten');
          await page.click('[data-testid="notes-assist-ask"]');
          await page.waitForSelector('[data-testid="notes-assist-result"][data-phase="done"]', { visible: true, timeout: 30000 });
        }
      },
    });
  });

  await s.step('rule 24: an image added to a note is uploaded and shown in the preview', async () => {
    await editorReady(page);
    const input = await page.$('[data-testid="notes-file-input"]');
    await caretToEnd(page);
    await input.uploadFile(pngFile());
    await waitFor(async () => /!\[dot\.png\]\(\/api\/v1\/files\/[0-9a-f-]+\/content\)/.test(await editorText(page)), { what: 'image markdown' });
    await waitSaved(page);
    await page.click('[data-testid="notes-preview-toggle"]');
    await waitFor(() => page.$eval('[data-testid="notes-preview"] img', (i) => i.complete && i.naturalWidth === 2).catch(() => false), { what: 'image loaded' });
    await page.click('[data-testid="notes-preview-toggle"]');
    await editorReady(page);
  });

  await s.step('NOTE-35: "Use in chat" attaches the note; the message is sent with it', async () => {
    const note = await seed.call('GET', `/api/v1/notes/${noteId}`);
    await openNote(s, noteId);
    await page.click('[data-testid="notes-use-in-chat"]');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('[data-testid="notes-attach-count"]', { visible: true });
    await page.type('[data-testid="composer"] textarea', 'What is on my list?');
    await s.navigating(() => page.click('[data-testid="composer-send"]'));
    await waitPath(s, /^\/c\/[0-9a-f-]+$/, 20000);
    const chatId = new URL(page.url()).pathname.split('/')[2];
    await page.waitForSelector('[data-testid="message-assistant"]', { visible: true, timeout: 30000 });
    const chat = await waitFor(
      async () => {
        const c = await seed.call('GET', `/api/v1/chats/${chatId}`);
        return c.activeLeafId ? c : null;
      },
      { what: 'chat stored' },
    );
    const msgs = await seed.call('GET', `/api/v1/chats/${chatId}/messages?limit=50`).catch(() => null);
    const all = msgs?.items || chat.messages || [];
    const user = all.find((m) => m.role === 'user');
    const att = (user?.attachments || []).find((a) => a.type === 'note');
    if (att?.noteId !== note.id) throw new Error(`user message attachments: ${JSON.stringify(user?.attachments)}`);
  });

  await s.step('attach a note from the composer picker (search, attach, remove)', async () => {
    await s.goto('/', { waitFor: '[data-testid="notes-attach-btn"]' });
    await s.idle();
    await openAttachPicker(page);
    await page.type('#notes-attach-search', 'Release');
    await waitFor(async () => (await page.$$eval('[data-testid="notes-attach-item"]', (els) => els.map((e) => e.textContent))).some((t) => t.includes(`Release ${stamp}`)), {
      what: 'picker result',
    });
    const items = await page.$$('[data-testid="notes-attach-item"]');
    await items[0].click();
    await page.waitForSelector('[data-testid="notes-attach-count"]', { visible: true });
    const label = await page.$eval('[data-testid="notes-attach-btn"]', (e) => e.getAttribute('aria-label'));
    if (!/1 attached/.test(label)) throw new Error(`attach button label: ${label}`);
    await openAttachPicker(page);
    await page.click('[data-testid="notes-attached-remove"]');
    await waitFor(async () => !(await page.$('[data-testid="notes-attach-count"]')), { what: 'attachment removed' });
    await shots(s, SHOTS, 'attach-picker', {
      prepare: async () => {
        if (!(await page.$('[data-testid="notes-attach-panel"]'))) {
          await page.waitForSelector('[data-testid="notes-attach-btn"]', { visible: true });
          await openAttachPicker(page);
          await page.type('#notes-attach-search', 'Release');
        }
        await page.waitForSelector('[data-testid="notes-attach-item"]', { visible: true });
      },
    });
    await openAttachPicker(page);
    await axe(s, 'attach-picker');
    await page.keyboard.press('Escape');
  });

  await s.step('delete from the editor', async () => {
    await openNote(s, noteId);
    await page.click('[data-testid="notes-more-menu"]');
    await clickMenuItem(page, 'notes-delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await s.navigating(() => page.click('[data-testid="confirm-dialog-confirm"]'));
    await waitPath(s, /^\/notes$/);
    if (await page.$(rowById(noteId))) throw new Error('deleted note still listed');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
